// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.ColumnCache;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Old hydrothermal explosion craters in the geothermal basins (worlds since {@code WorldgenRevision.EXPLOSION_CRATERS}):
 * a round pit fifteen to thirty blocks across where steam under the basin once blew the ground out, as at Pocket Basin
 * or the Mary Bay craters of Yellowstone, long since filled with water, its rim the rubble the blast threw out --
 * gravel, broken country rock, cobbles and lumps of the basin's sinter -- heaped highest at the lip and thinning out
 * over the flat round it.
 *
 * <p>Where they go is a rule on a grid of {@link #CELL}-block cells: a die per cell from the world's seed, a hashed
 * place and size in it, and then the ground asked about only for the few cells the dice pick. The water's level comes
 * from the generator's own map of the ground round the rim, not from any block, so every chunk the crater reaches
 * agrees on it whichever is made first. Each chunk then digs and heaps its own columns only, from that level and its
 * own column's ground and dice, and nothing of a neighbour is read or written: safe under threaded decoration (C2ME)
 * and the same in any order.</p>
 *
 * <p>Built in the underground decoration step, after the large volcanoes and before trees and plants, so nothing grows
 * in the water or on the rubble. The basin paint, the fumarole fields and the soil later in the top layer step leave
 * a crater's ground alone ({@link #claims}); hot springs, geysers, block geysers and terraces keep clear of it
 * ({@link #near}).</p>
 */
public final class ExplosionCraters {

    private ExplosionCraters() {}

    /** The grid a crater is rolled on, blocks. */
    static final int CELL = 64;

    /** The bowl's radius, blocks, before its outline wobbles: fifteen to thirty across. */
    static final int MIN_R = 7, MAX_R = 15;

    /** How much the round outline may wander in or out, as a share of the radius. */
    static final double WOBBLE = 0.11;

    /** How far the thrown rubble reaches past the rim, as a share of the radius. */
    static final double EJECTA = 0.8;

    /** The furthest any crater reaches from its middle, blocks. */
    static final int MAX_REACH = reach(MAX_R);

    /** How much the map's ground may rise and fall round a site, blocks: a basin's flat, not a slope or a bank. */
    static final int FLAT = 5;

    /**
     * The heat beside a rift's crack a crater needs, some forty blocks out in a geothermal field, and a plume basin's
     * depth; and the heat the census takes a field's ground by when it counts the basins.
     */
    static final double FIELD_HEAT = 0.30, PLUME_DEPTH = 0.45, BASIN_HEAT = 0.40;

    /** How far the bowl keeps from a rift's crack and from a river's channel, blocks. */
    static final int CRACK_GAP = 6, RIVER_GAP = 6;

    /** How far past a large volcano's mountain a crater's whole reach keeps. */
    static final int VOLCANO_GAP = 32;

    /** How many chunks round the site a surface structure (a village, an outpost) may not be planned in. */
    static final int STRUCTURE_CHUNKS = 4;

    private static final long SALT = 0x6C3A9E15D07B42F1L, PLACE_SALT = 0x19B7E2A4C5D3F806L, COLUMN_SALT = 0x4F2E81C9A6B35D07L;

    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /**
     * One crater: its middle, its radius, the level of its water and how deep the bowl goes under it at the middle, and
     * the turn of its wobbled outline.
     */
    public record Crater(int x, int z, int r, int water, int depth, double phase) {
        /** The bowl's edge at this bearing from the middle, blocks. */
        public double radiusAt(double angle) {
            return r * (1.0 + 0.07 * Math.sin(3 * angle + phase) + 0.04 * Math.sin(5 * angle - 2 * phase));
        }

        public int reach() {
            return ExplosionCraters.reach(r);
        }

        /** The lowest level the bowl is lined to: two under the deepest floor. */
        int low() {
            return water - depth - 2;
        }
    }

    /** How far a crater of this radius reaches: its widest wobbled edge, its rubble and a block. */
    static int reach(int r) {
        return (int) Math.ceil(r * (1.0 + WOBBLE)) + (int) Math.ceil(EJECTA * r) + 1;
    }

    /** Whether the running world lays them. */
    static boolean on() {
        return WorldgenRevision.has(WorldgenRevision.EXPLOSION_CRATERS) && GeyserConfig.HOTSPOTS_ENABLED.get()
                && !com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.active();
    }

    /** {@link #on()} in this level: the overworld only, as the cells are cached by the seed every dimension shares. */
    static boolean on(ServerLevel level) {
        return on() && net.minecraft.world.level.Level.OVERWORLD.equals(level.dimension());
    }

    // === Where ===============================================================

    /** The share of the cells a wide basin (a plume's, an arc's) keeps after its second die. */
    static final double WIDE_SHARE = 0.3;

    private static final long WIDE_SALT = 0x2D4B6F8091A3C5E7L;

    /** Whether a cell in a wide basin passes its second die. */
    static boolean widePass(long seed, int cx, int cz) {
        return SeedHash.rand01(SeedHash.mix(cellHash(seed, cx, cz) ^ WIDE_SALT)) < WIDE_SHARE;
    }

    static long cellHash(long seed, int cx, int cz) {
        return SeedHash.hash(seed, cx, cz, SALT);
    }

    /** Whether a cell's die gives it a crater to try. */
    static boolean rolled(long seed, int cx, int cz, double chance) {
        return SeedHash.rand01(cellHash(seed, cx, cz)) < chance;
    }

    /** A cell's candidate: {x, z, radius}, from the seed alone. */
    static int[] candidate(long seed, int cx, int cz) {
        long h = SeedHash.mix(cellHash(seed, cx, cz) ^ PLACE_SALT);
        int x = cx * CELL + (int) ((h >>> 8) & (CELL - 1));
        int z = cz * CELL + (int) ((h >>> 20) & (CELL - 1));
        int r = MIN_R + (int) Long.remainderUnsigned(h >>> 32, MAX_R - MIN_R + 1);
        return new int[] {x, z, r};
    }

    /** The turn of a crater's outline and its depth under the water, from the seed: {phase in hundredths, depth}. */
    static int[] shape(long seed, int cx, int cz, int r) {
        long h = SeedHash.mix(cellHash(seed, cx, cz) ^ (PLACE_SALT * 3));
        int phase = (int) Long.remainderUnsigned(h, 628);
        int depth = 2 + r / 4 + (int) ((h >>> 40) & 1);
        return new int[] {phase, depth};
    }

    /**
     * Whether a neighbouring cell's candidate, rolled too, stands so near that the two would meet, and wins by its hash:
     * the dice alone decide, so it is the same from every chunk. A neighbour that loses on its own ground later still
     * keeps this one out.
     */
    static boolean crowded(long seed, int cx, int cz, double chance) {
        int[] c = candidate(seed, cx, cz);
        long own = cellHash(seed, cx, cz);
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                if (i == 0 && j == 0) continue;
                if (!rolled(seed, cx + i, cz + j, chance)) continue;
                int[] o = candidate(seed, cx + i, cz + j);
                if (Math.hypot(o[0] - c[0], o[1] - c[1]) >= reach(c[2]) + reach(o[2])) continue;
                if (Long.compareUnsigned(cellHash(seed, cx + i, cz + j), own) < 0) return true;
            }
        }
        return false;
    }

    private record Held(long seed, Crater crater) {}

    /** The answer for each cell rolled, refusals too. Worked out, then put: nothing is computed inside the table. */
    private static final ColumnCache<Held> CACHE = new ColumnCache<>(14);

    public static void clear() {
        CACHE.clear();
    }

    /** Counted for the cost readout: cells whose die fell, craters, and why the others were turned down. */
    private static final LongAdder ROLLED = new LongAdder(), SITED = new LongAdder(), CHUNKS = new LongAdder(),
            COLUMNS = new LongAdder();
    private static final Map<String, LongAdder> REFUSED = new ConcurrentHashMap<>();

    public static String summary() {
        StringBuilder sb = new StringBuilder("explosion craters: ").append(ROLLED.sum()).append(" cells rolled, ")
                .append(SITED.sum()).append(" sited, ").append(CHUNKS.sum()).append(" chunk parts, ")
                .append(COLUMNS.sum()).append(" columns");
        REFUSED.forEach((k, v) -> sb.append(", ").append(v.sum()).append(' ').append(k));
        return sb.toString();
    }

    /** The crater a cell has, or null: the die first, then the ground, once a session for each cell. */
    static Crater site(ServerLevel level, int cx, int cz) {
        if (!on(level)) return null;
        double chance = GeyserConfig.EXPLOSION_CRATER_CHANCE.get();
        long seed = level.getSeed();
        if (chance <= 0 || !rolled(seed, cx, cz, chance)) return null;
        long key = ColumnCache.key(cx, cz);
        Held held = CACHE.get(key);
        if (held != null && held.seed == seed) return held.crater;
        // On the server's thread (a spring keeping clear, a command) the ground is worked out exactly, as a chunk made
        // there reads it: off the light tiles the water's level, and so the answer, would not be the chunks'.
        boolean server = level.getServer() != null && level.getServer().isSameThread();
        if (server) com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.enterExact();
        Crater c;
        String[] why = new String[1];
        try {
            c = evaluate(level, seed, cx, cz, chance, why);
        } finally {
            if (server) com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.exitExact();
        }
        if (CACHE.get(key) == null) {
            ROLLED.increment();
            if (c != null) SITED.increment();
            else REFUSED.computeIfAbsent(why[0], k -> new LongAdder()).increment();
        }
        CACHE.put(key, new Held(seed, c));
        if (c != null) com.jeladastudios.ftsgeology.util.Diagnostics.info("Explosion crater at {},{}: radius {}, water {}, depth {}",
                c.x(), c.z(), c.r(), c.water(), c.depth());
        return c;
    }

    /**
     * The rule for a cell's candidate: in a basin, off a rift's crack, rivers, volcanoes, named mountains and planned
     * villages, on flat dry ground. {@code chance} &lt;= 0 leaves the neighbours' dice out (the census's "would fit").
     */
    static Crater evaluate(ServerLevel level, long seed, int cx, int cz, double chance, String[] why) {
        int[] c = candidate(seed, cx, cz);
        int x = c[0], z = c[1], r = c[2];
        int reach = reach(r);
        int bowl = (int) Math.ceil(r * (1.0 + WOBBLE));
        if (chance > 0 && crowded(seed, cx, cz, chance)) return no(why, "crowded");
        if (!GeothermalBasin.craterGround(level, x, z)) return no(why, "not in a basin");
        // A plume's or an arc's basin runs on for kilometres, a field beside a crack for a few hundred blocks: there a
        // second die keeps them as rare to the square kilometre as along the crack.
        // A geothermal field is no wider than those (THERMAL_FIELDS).
        if (!GeothermalBasin.crackField(x, z) && !com.jeladastudios.ftsgeology.worldgen.relief.ThermalFields.on(x, z)
                && !widePass(seed, cx, cz)) return no(why, "a wide basin's die");
        if (NamedMountain.near(x, z) != null) return no(why, "a named mountain");
        if (com.jeladastudios.ftsgeology.volcano.VolcanoField.largeMargin(level, x, z) < reach + VOLCANO_GAP)
            return no(why, "a volcano");
        // A rift's crack: the bowl and its lip off the crack's edge, and no cell of the crack under any of it.
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()) {
            double off = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.stripDistance(x, z, 64.0);
            if (off >= 0 && off < bowl + CRACK_GAP) return no(why, "the crack");
            int lip = bowl + CRACK_GAP;
            for (int dx = -lip; dx <= lip; dx += 2) {
                for (int dz = -lip; dz <= lip; dz += 2) {
                    if (dx * dx + dz * dz > lip * lip) continue;
                    if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.inCrack(x + dx, z + dz)) return no(why, "the crack");
                }
            }
        }
        // Rivers and their lakes: nothing of the crater over a channel or within a few blocks of one.
        if (com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()) {
            for (int dx = -reach; dx <= reach; dx += 4) {
                for (int dz = -reach; dz <= reach; dz += 4) {
                    if (dx * dx + dz * dz > reach * reach) continue;
                    if (com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(x + dx, z + dz).within(RIVER_GAP)) return no(why, "a river");
                }
            }
        }
        // The map's ground round the rim and inside: flat, dry, over the sea.
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (int k = 0; k < 16; k++) {
            double a = k * Math.PI / 8;
            for (int ring : new int[] {bowl + 1, bowl + 3}) {
                int px = x + (int) Math.round(ring * Math.cos(a)), pz = z + (int) Math.round(ring * Math.sin(a));
                int t = mapTop(level, px, pz);
                if (t == Integer.MIN_VALUE || wet(level, px, pz, t)) return no(why, "water");
                lo = Math.min(lo, t);
                hi = Math.max(hi, t);
            }
        }
        for (int k = 0; k < 9; k++) {
            double a = k * Math.PI / 4;
            int px = k == 8 ? x : x + (int) Math.round(r * 0.5 * Math.cos(a));
            int pz = k == 8 ? z : z + (int) Math.round(r * 0.5 * Math.sin(a));
            int t = mapTop(level, px, pz);
            if (t == Integer.MIN_VALUE || wet(level, px, pz, t)) return no(why, "water");
            hi = Math.max(hi, t);
        }
        if (hi - lo > FLAT) return no(why, "not flat");
        if (lo <= level.getSeaLevel() + 3) return no(why, "at sea level");
        if (structureNear(level, x >> 4, z >> 4)) return no(why, "a structure");
        int[] s = shape(seed, cx, cz, r);
        return new Crater(x, z, r, lo - 1, s[1], s[0] / 100.0);
    }

    private static Crater no(String[] why, String reason) {
        why[0] = reason;
        return null;
    }

    /**
     * {@link #mapTop}, exact on the server's thread too: there the generator otherwise answers off its light tiles
     * (ServerThreadGround), which read a mountainside some blocks smoother than it is.
     */
    static int exactTop(ServerLevel level, int x, int z) {
        com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.enterExact();
        try {
            return mapTop(level, x, z);
        } finally {
            com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.exitExact();
        }
    }

    /** The top block of the ground at a column as the generator lays it, before anything is built on it. */
    static int mapTop(ServerLevel level, int x, int z) {
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()) {
            return com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator.top(x, z);
        }
        var source = level.getChunkSource();
        return source.getGenerator().getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, source.randomState()) - 1;
    }

    /** Whether the generator stands water over a column's ground: the sea, a crack's water. */
    static boolean wet(ServerLevel level, int x, int z, int top) {
        return surface(level, x, z) > top;
    }

    /**
     * Whether a village, an outpost or another surface structure is planned within {@link #STRUCTURE_CHUNKS} chunks: by
     * the structure sets' own placement grids, the plan and not the built pieces, so every chunk agrees.
     */
    static boolean structureNear(ServerLevel level, int chunkX, int chunkZ) {
        var state = level.getChunkSource().getGeneratorState();
        boolean strict = WorldgenRevision.has(WorldgenRevision.FITTING_STRUCTURES);
        for (var set : state.possibleStructureSets()) {
            boolean surface = false;
            for (var entry : set.value().structures()) {
                if (entry.structure().value().step() == net.minecraft.world.level.levelgen.GenerationStep.Decoration.SURFACE_STRUCTURES) {
                    surface = true;
                    break;
                }
            }
            if (!surface || !state.hasStructureChunkInRange(set, chunkX, chunkZ, STRUCTURE_CHUNKS)) continue;
            if (!strict || set.unwrapKey().map(k -> k.location().getNamespace().equals("minecraft")).orElse(true)
                    || standsNear(level, state, set.value(), chunkX, chunkZ)) return true;
        }
        return false;
    }

    /**
     * Whether a place of a structure set's grid near a chunk is one where the biome lets a structure of it stand
     * (FITTING_STRUCTURES). A grid holds every place it might use in the whole world: in a pack with a dozen structure mods
     * there was one within reach of nearly any spot, most of them for a country lying nowhere near, and hardly a giant
     * pool or an old crater was left.
     */
    private static boolean standsNear(ServerLevel level, net.minecraft.world.level.chunk.ChunkGeneratorStructureState state,
                                      net.minecraft.world.level.levelgen.structure.StructureSet set, int chunkX, int chunkZ) {
        for (int i = chunkX - STRUCTURE_CHUNKS; i <= chunkX + STRUCTURE_CHUNKS; i++) {
            for (int j = chunkZ - STRUCTURE_CHUNKS; j <= chunkZ + STRUCTURE_CHUNKS; j++) {
                if (!set.placement().isStructureChunk(state, i, j)) continue;
                int x = (i << 4) + 8, z = (j << 4) + 8, y = surface(level, x, z);
                var biome = level.getChunkSource().getGenerator().getBiomeSource().getNoiseBiome(x >> 2, y >> 2, z >> 2,
                        level.getChunkSource().randomState().sampler());
                for (var entry : set.structures()) {
                    var s = entry.structure().value();
                    if (s.step() == net.minecraft.world.level.levelgen.GenerationStep.Decoration.SURFACE_STRUCTURES
                            && s.biomes().contains(biome)) return true;
                }
            }
        }
        return false;
    }

    /** The map's own surface at a column, water and all. */
    private static int surface(ServerLevel level, int x, int z) {
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()) {
            return com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator.surfaceWg(x, z);
        }
        var source = level.getChunkSource();
        return source.getGenerator().getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, source.randomState()) - 1;
    }

    /** The craters reaching into a box of columns. */
    static List<Crater> touching(ServerLevel level, int minX, int minZ, int maxX, int maxZ) {
        List<Crater> out = new ArrayList<>(1);
        if (!on(level)) return out;
        for (int cx = Math.floorDiv(minX - MAX_REACH, CELL); cx <= Math.floorDiv(maxX + MAX_REACH, CELL); cx++) {
            for (int cz = Math.floorDiv(minZ - MAX_REACH, CELL); cz <= Math.floorDiv(maxZ + MAX_REACH, CELL); cz++) {
                Crater c = site(level, cx, cz);
                if (c == null) continue;
                int reach = c.reach();
                if (c.x() + reach < minX || c.x() - reach > maxX || c.z() + reach < minZ || c.z() - reach > maxZ) continue;
                out.add(c);
            }
        }
        return out;
    }

    /**
     * Whether a crater's reach comes within {@code margin} blocks of here: for the features built later on the server's
     * thread (a hot spring's pools, a geyser's flat), which would dig through its rim.
     */
    public static boolean near(ServerLevel level, int x, int z, int margin) {
        if (!on(level)) return false;
        for (Crater c : touching(level, x - margin, z - margin, x + margin, z + margin)) {
            if (Math.hypot(x - c.x(), z - c.z()) <= c.reach() + margin) return true;
        }
        return false;
    }

    private record Memo(long seed, int cx, int cz, List<Crater> craters) {}

    private static final ThreadLocal<Memo> MEMO = new ThreadLocal<>();

    /** Whether a column is a crater's own ground, which the paint of the top layer step leaves as the crater laid it. */
    public static boolean claims(ServerLevel level, int x, int z) {
        if (!on(level)) return false;
        int cx = x >> 4, cz = z >> 4;
        Memo m = MEMO.get();
        if (m == null || m.cx != cx || m.cz != cz || m.seed != level.getSeed()) {
            m = new Memo(level.getSeed(), cx, cz, touching(level, cx << 4, cz << 4, (cx << 4) + 15, (cz << 4) + 15));
            MEMO.set(m);
        }
        for (Crater c : m.craters) {
            if (laysOn(level.getSeed(), c, x, z)) return true;
        }
        return false;
    }

    /**
     * Whether a crater lays anything on a column: all of its bowl and wall, and of the ground the rubble reaches the
     * columns its die covers, the same die the rubble is laid by. Out among the scattered lumps the basin's own floor
     * goes on; kept off the whole reach, the flat round a crater was a ring of bare grass.
     */
    static boolean laysOn(long seed, Crater c, int x, int z) {
        Part part = part(c, x, z);
        if (part == Part.NONE) return false;
        if (part != Part.EJECTA) return true;
        double dx = x - c.x(), dz = z - c.z();
        double out = (Math.sqrt(dx * dx + dz * dz) - c.radiusAt(Math.atan2(dz, dx))) / (EJECTA * c.r());
        RandomSource die = RandomSource.create(SeedHash.columnSeed(seed ^ COLUMN_SALT, x, z));
        return die.nextDouble() < cover(out);
    }

    // === What each column gets ================================================

    /** What a column of a crater is: nothing, the bowl under water, the wall round it, or the thrown rubble. */
    enum Part { NONE, BOWL, WALL, EJECTA }

    /** A column's part of a crater, from where it lies alone. */
    static Part part(Crater c, int x, int z) {
        double dx = x - c.x(), dz = z - c.z();
        double d = Math.sqrt(dx * dx + dz * dz);
        if (d > c.reach()) return Part.NONE;
        double rr = c.radiusAt(Math.atan2(dz, dx));
        if (d < rr) return Part.BOWL;
        if (d < rr + 2) return Part.WALL;
        return (d - rr) / (EJECTA * c.r()) < 1.0 ? Part.EJECTA : Part.NONE;
    }

    /** The bowl's floor at a column: a block under the water at its edge, {@code depth} under it at the middle. */
    static int floorY(Crater c, int x, int z) {
        double dx = x - c.x(), dz = z - c.z();
        double t = Math.sqrt(dx * dx + dz * dz) / c.radiusAt(Math.atan2(dz, dx));
        return c.water() - Math.max(1, (int) Math.round(c.depth() * (1.0 - t * t)));
    }

    /**
     * How high the rubble stands over the ground, before a column's own die: heaped at the lip (two and a half blocks for
     * the smallest crater, four for the largest), falling away to nothing at the reach.
     */
    static double heap(Crater c, double out) {
        return (1.5 + c.r() / 6.0) * Math.exp(-3.0 * out);
    }

    /** The share of the columns this far out that get any rubble: all of them near the lip, a scatter at the reach. */
    static double cover(double out) {
        return Math.exp(-2.5 * Math.max(0.0, out - 0.25));
    }

    /** Digs and heaps this chunk's columns of the craters that reach it, at generation. */
    public static int generate(WorldGenLevel level, ChunkPos cp) {
        ServerLevel model = level.getLevel();
        if (!on(model)) return 0;
        int x0 = cp.getMinBlockX(), z0 = cp.getMinBlockZ();
        int laid = 0;
        for (Crater c : touching(model, x0, z0, x0 + 15, z0 + 15)) {
            int n = 0;
            for (int dx = 0; dx < 16; dx++) {
                for (int dz = 0; dz < 16; dz++) {
                    if (column(level, model, c, x0 + dx, z0 + dz)) n++;
                }
            }
            if (n > 0) {
                CHUNKS.increment();
                COLUMNS.add(n);
            }
            laid += n;
        }
        return laid;
    }

    /** One column of a crater; true if anything was written. */
    static boolean column(WorldGenLevel level, ServerLevel model, Crater c, int x, int z) {
        Part part = part(c, x, z);
        if (part == Part.NONE) return false;
        int g = StepClear.bareY(level, x, z);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        RandomSource die = RandomSource.create(SeedHash.columnSeed(level.getSeed() ^ COLUMN_SALT, x, z));
        BlockState rock = countryRock(level, x, g == Integer.MIN_VALUE ? c.water() : g, z);
        int water = c.water();
        // A crater laid into a live world finds the land's own half steps; the generator's comes before them.
        if (part == Part.BOWL || part == Part.WALL) StepClear.off(level, x, g, z);
        switch (part) {
            case BOWL -> {
                int floor = floorY(c, x, z);
                // Lined under the floor down past the deepest water, so no cave opens into it.
                for (int y = c.low(); y < floor; y++) fillOpen(level, m.set(x, y, z), rock);
                set(level, m.set(x, floor, z), floorBlock(model, x, z, die));
                for (int y = floor + 1; y <= water; y++) set(level, m.set(x, y, z), Blocks.WATER.defaultBlockState());
                // The ground over the water, and anything standing on it, blown away.
                int top = g == Integer.MIN_VALUE ? water + FLAT + 2 : Math.max(g, water) + 3;
                for (int y = water + 1; y <= top; y++) {
                    BlockState s = level.getBlockState(m.set(x, y, z));
                    if (!s.isAir() && !s.is(Blocks.BEDROCK) && !EruptionHandler.isPlayerPlaced(s)) {
                        level.setBlock(m, Blocks.AIR.defaultBlockState(), com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.airFlags(s));
                    }
                }
                // A tree over it, which only a crater laid into a live world finds (the generator's comes before trees).
                int sky = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                for (int y = top + 1; y <= sky; y++) {
                    BlockState s = level.getBlockState(m.set(x, y, z));
                    if (s.isAir()) continue;
                    if (!TerrainProbe.isTreePart(s) && !TerrainProbe.isVegetation(s)) break;
                    level.setBlock(m, Blocks.AIR.defaultBlockState(), FLAGS);
                    TerrainProbe.dropUnheldAbove(level, m, FLAGS);
                }
                return true;
            }
            case WALL -> {
                // Solid from the lined bottom to a block over the water whatever the ground does here, then the heap.
                for (int y = c.low(); y <= water + 1; y++) fillOpen(level, m.set(x, y, z), y > (g == Integer.MIN_VALUE ? c.low() - 1 : g)
                        ? rubble(model, x, z, die, rock) : rock);
                int base = Math.max(g == Integer.MIN_VALUE ? water + 1 : g, water + 1);
                heapOn(level, model, x, base, z, (int) Math.floor(heap(c, 0.0) + 0.8 * (die.nextDouble() - 0.5)), die, rock, m);
                return true;
            }
            default -> {
                if (g == Integer.MIN_VALUE) return false;
                if (!level.getBlockState(m.set(x, g + 1, z)).getFluidState().isEmpty()) return false;
                if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.inCrack(x, z)) return false;
                double dx = x - c.x(), dz = z - c.z();
                double out = (Math.sqrt(dx * dx + dz * dz) - c.radiusAt(Math.atan2(dz, dx))) / (EJECTA * c.r());
                if (die.nextDouble() >= cover(out)) return false;
                BlockState here = level.getBlockState(m.set(x, g, z));
                if (here.is(Blocks.BEDROCK) || EruptionHandler.isPlayerPlaced(here)) return false;
                // A lump thrown further than the rest now and then: a block standing on its own out on the flat.
                double h = heap(c, out) + 0.8 * (die.nextDouble() - 0.5) + (die.nextInt(40) == 0 ? 1.0 : 0.0);
                StepClear.off(level, x, g, z);
                set(level, m.set(x, g, z), rubble(model, x, z, die, rock));
                heapOn(level, model, x, g, z, (int) Math.floor(h), die, rock, m);
                return true;
            }
        }
    }

    /** Stacks {@code h} blocks of rubble on the ground at {@code g}, into air only. */
    private static void heapOn(WorldGenLevel level, ServerLevel model, int x, int g, int z, int h, RandomSource die,
                               BlockState rock, BlockPos.MutableBlockPos m) {
        for (int i = 1; i <= h; i++) {
            BlockState s = level.getBlockState(m.set(x, g + i, z));
            if (!s.isAir() && !TerrainProbe.isVegetation(s)) return;
            set(level, m, rubble(model, x, z, die, rock));
        }
    }

    /**
     * What the blast threw out: gravel, cobbles, broken pieces of the rock under the basin, lumps of the basin's own
     * sinter (travertine over limestone) and its crust.
     */
    static BlockState rubble(ServerLevel level, int x, int z, RandomSource die, BlockState rock) {
        double r = die.nextDouble();
        if (r < 0.35) return Blocks.GRAVEL.defaultBlockState();
        if (r < 0.60) return Blocks.COBBLESTONE.defaultBlockState();
        if (r < 0.75) return rock;
        if (r < 0.90) return (ThermalDeposit.travertine(level, x, z) ? ModBlocks.TRAVERTINE.get() : ModBlocks.SINTER.get()).defaultBlockState();
        return ModBlocks.SINTER_CRUST.get().defaultBlockState();
    }

    /** The bowl's floor: gravel and clay settled out of the water, a lump of the deposit here and there. */
    private static BlockState floorBlock(ServerLevel level, int x, int z, RandomSource die) {
        double r = die.nextDouble();
        if (r < 0.5) return Blocks.GRAVEL.defaultBlockState();
        if (r < 0.85) return Blocks.CLAY.defaultBlockState();
        return (ThermalDeposit.travertine(level, x, z) ? ModBlocks.TRAVERTINE.get() : ModBlocks.SINTER.get()).defaultBlockState();
    }

    /** The first real rock down a column from its ground, under the soil and loose stuff; stone if none is near. */
    static BlockState countryRock(WorldGenLevel level, int x, int g, int z) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int y = g; y > g - 16 && y > level.getMinBuildHeight(); y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir() || !s.getFluidState().isEmpty() || loose(s)) continue;
            if (s.is(Blocks.BEDROCK) || s.hasBlockEntity() || EruptionHandler.isPlayerPlaced(s)) break;
            return s;
        }
        return Blocks.STONE.defaultBlockState();
    }

    private static boolean loose(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL) || s.is(Blocks.CLAY) || s.is(Blocks.MUD)
                || s.is(BlockTags.TERRACOTTA) || s.is(BlockTags.SNOW) || s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS)
                || s.is(Blocks.COARSE_DIRT) || s.is(Blocks.PODZOL) || TerrainProbe.isVegetation(s)
                || s.is(ModBlocks.SINTER.get()) || s.is(ModBlocks.SINTER_CRUST.get()) || s.is(ModBlocks.TRAVERTINE.get())
                || s.is(Blocks.CALCITE) || s.is(Blocks.MOSSY_COBBLESTONE) || s.is(Blocks.COBBLESTONE);
    }

    /** Lays a block where there is air or a fluid (a cave, its water), never over a build or bedrock. */
    private static void fillOpen(WorldGenLevel level, BlockPos p, BlockState s) {
        BlockState here = level.getBlockState(p);
        if (here.isAir() || !here.getFluidState().isEmpty() || TerrainProbe.isVegetation(here)) set(level, p, s);
    }

    private static void set(WorldGenLevel level, BlockPos p, BlockState s) {
        BlockState here = level.getBlockState(p);
        if (here.is(Blocks.BEDROCK) || EruptionHandler.isPlayerPlaced(here)) return;
        level.setBlock(p, s, com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.airFlags(here));
    }

    // === For trying it out =====================================================

    /**
     * {@code /geology debug craters <half>}: over a square round here, the cells whose die fell, the craters they gave and
     * why the others were refused, the cells that would fit with every die, and the basins (geothermal ground of a
     * crater's kind, joined on an eight-block grid) they stand in.
     */
    public static String census(ServerLevel level, int x0, int z0, int half) {
        long seed = level.getSeed();
        double chance = GeyserConfig.EXPLOSION_CRATER_CHANCE.get();
        int rolled = 0, sited = 0, fit = 0;
        Map<String, Integer> why = new java.util.TreeMap<>();
        List<Crater> found = new ArrayList<>();
        for (int cx = Math.floorDiv(x0 - half, CELL); cx <= Math.floorDiv(x0 + half, CELL); cx++) {
            for (int cz = Math.floorDiv(z0 - half, CELL); cz <= Math.floorDiv(z0 + half, CELL); cz++) {
                int[] c = candidate(seed, cx, cz);
                if (!GeothermalBasin.craterGround(level, c[0], c[1], true)) continue;
                String[] w = new String[1];
                if (evaluate(level, seed, cx, cz, 0.0, w) != null) fit++;
                if (!rolled(seed, cx, cz, chance)) continue;
                rolled++;
                String[] w2 = new String[1];
                Crater k = evaluate(level, seed, cx, cz, chance, w2);
                if (k != null) {
                    sited++;
                    found.add(k);
                } else {
                    why.merge(w2[0] == null ? "?" : w2[0], 1, Integer::sum);
                }
            }
        }
        // Basins: columns of a crater's kind of ground on a grid of eight blocks or more, joined where they touch.
        int step = Math.max(8, half / 512), n = 2 * half / step + 1;
        boolean[] in = new boolean[n * n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                in[i * n + j] = GeothermalBasin.craterGround(level, x0 - half + i * step, z0 - half + j * step, true, BASIN_HEAT);
            }
        }
        int[] label = new int[n * n];
        int basins = 0;
        StringBuilder sizes = new StringBuilder();
        java.util.ArrayDeque<Integer> q = new java.util.ArrayDeque<>();
        int[] craterBasin = new int[found.size()];
        for (int start = 0; start < n * n; start++) {
            if (!in[start] || label[start] != 0) continue;
            int id = ++basins, cells = 0;
            label[start] = id;
            q.add(start);
            while (!q.isEmpty()) {
                int p = q.poll();
                cells++;
                int pi = p / n, pj = p % n;
                for (int di = -1; di <= 1; di++) {
                    for (int dj = -1; dj <= 1; dj++) {
                        int a = pi + di, b = pj + dj;
                        if (a < 0 || b < 0 || a >= n || b >= n) continue;
                        int k = a * n + b;
                        if (in[k] && label[k] == 0) {
                            label[k] = id;
                            q.add(k);
                        }
                    }
                }
            }
            if (sizes.length() < 400) sizes.append(cells * step * step).append(' ');
        }
        int big = 0;
        int[] count = new int[basins + 1];
        for (int p = 0; p < n * n; p++) if (label[p] > 0) count[label[p]]++;
        for (int b = 1; b <= basins; b++) if (count[b] * step * step >= 2048) big++;
        StringBuilder list = new StringBuilder();
        for (int i = 0; i < found.size(); i++) {
            Crater k = found.get(i);
            int bi = Math.round((k.x() - (x0 - half)) / (float) step), bj = Math.round((k.z() - (z0 - half)) / (float) step);
            // The nearest basin within sixty-four blocks: a crater stands off the field's hot core, beside it.
            int best = 0;
            double bestD = Double.MAX_VALUE;
            int rad = Math.max(1, 64 / step);
            for (int a = bi - rad; a <= bi + rad; a++) {
                for (int b = bj - rad; b <= bj + rad; b++) {
                    if (a < 0 || b < 0 || a >= n || b >= n || label[a * n + b] == 0) continue;
                    double dd = (a - bi) * (a - bi) + (b - bj) * (b - bj);
                    if (dd < bestD) {
                        bestD = dd;
                        best = label[a * n + b];
                    }
                }
            }
            craterBasin[i] = best;
            list.append(String.format(java.util.Locale.ROOT, " [%d,%d r%d w%d d%d basin %d]", k.x(), k.z(), k.r(), k.water(), k.depth(), craterBasin[i]));
        }
        return String.format(java.util.Locale.ROOT,
                "craters round %d,%d (half %d, chance %.3f): %d cells rolled in basin ground, %d sited, %d would fit with every die; refused %s;"
                        + " basins %d (%d of 2048+ blocks), sizes %s;%s",
                x0, z0, half, chance, rolled, sited, fit, why, basins, big, sizes.toString().trim(), list);
    }

    /**
     * {@code /geology place crater}: a crater here on loaded ground, its level from the map as at generation, without
     * the dice or the basin's rule; for looking at one and for the leak tests.
     */
    public static boolean placeAt(ServerLevel level, int x, int z, int r) {
        int bowl = (int) Math.ceil(r * (1.0 + WOBBLE));
        int lo = Integer.MAX_VALUE;
        for (int k = 0; k < 16; k++) {
            double a = k * Math.PI / 8;
            int px = x + (int) Math.round((bowl + 1) * Math.cos(a)), pz = z + (int) Math.round((bowl + 1) * Math.sin(a));
            int t = StepClear.bareY(level, px, pz);
            if (t == Integer.MIN_VALUE) return false;
            lo = Math.min(lo, t);
        }
        Crater c = new Crater(x, z, r, lo - 1, 2 + r / 4, (SeedHash.rand01(SeedHash.hash(level.getSeed(), x, z, SALT)) * 6.28));
        int reach = c.reach();
        if (!RetrogenHandler.areaLoaded(level, (x - reach) >> 4, (z - reach) >> 4, (x + reach) >> 4, (z + reach) >> 4)) return false;
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) column(level, level, c, x + dx, z + dz);
        }
        return true;
    }
}
