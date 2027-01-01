// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.block.BasaltLayerBlock;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.jeladastudios.ftsgeology.volcano.lava.EruptionLava;
import com.jeladastudios.ftsgeology.volcano.lava.FlankRule;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Locale;

/**
 * An eruption that opens on a volcano's flank (round 418, the owner's J3; its rules in {@link FlankRule}). In nature
 * the lava often leaves through a crack low on the side and not over the rim: on a shield about as often as not, on a
 * stratovolcano seldom.
 *
 * <p>The volcano's core owns one of these from the moment its waking has drawn a flank eruption until the eruption is
 * over, and saves it. It runs like this:</p>
 * <ol>
 *   <li><b>A place.</b> Bearings round the mountain are tried one a second or so ({@link #search}), each spot between 35
 *   and 75 per cent of the way down. Its chunks are asked for by a ticket and looked at when they are in, never waited
 *   for. It must be the cone's own outer slope, dry for a dozen blocks round, and nothing a player or a village built
 *   may stand near it or on the first stretch of the way its lava will take. Where no spot fits, the volcano erupts from
 *   its crater as ever.</li>
 *   <li><b>Signs.</b> While it wakes, part of its swarm of small quakes comes from under that side, and steam rises
 *   where the crack will be (drawn by the client, {@code EruptionPacket.row}).</li>
 *   <li><b>The crack</b> opens down the slope ({@link #crack}), and a row of three to six fountains unzips along it from
 *   its lower end. The lava is one flow of the model, poured from all of them; the row closes again to its lowest vent
 *   ({@link #step}).</li>
 *   <li><b>A cone</b> of cinders heaps up round that vent, open on the downhill side ({@link #heap}); the lava sets as
 *   any flow's does.</li>
 * </ol>
 * Everything is done from the core's one look a second; nothing here runs every tick.
 */
public final class FlankVent {

    /** What a look for a place came to. */
    public enum Look { SEARCHING, FOUND, NONE }

    /**
     * The mountain a flank is looked for on: its kind, its middle, the height of its top and of its foot, how wide its
     * crater is and how far out its foot lies, and the bearing and half opening of a lost flank's scar (NaN: none).
     */
    public record Edifice(VolcanoType type, int x, int z, double topY, double footY, double craterR, double footR,
                          double breach, double breachHalf) {
        double width() {
            return footR - craterR;
        }

        double height() {
            return topY - footY;
        }

        public boolean roomy() {
            return FlankRule.roomy(type, height(), width());
        }
    }

    /** Bearings tried before a volcano is left to its crater, spots tried on one, and seconds a spot's chunks are waited for. */
    private static final int BEARINGS = 14, SPOTS = 4, WAIT = 15;
    /** How near a build may stand to the crack (all that ground is waited for), and how far down the slope and how wide the lava's way is asked about, blocks. */
    private static final int BUILT_NEAR = 48, WAY_LONG = 176, WAY_WIDE = 24;
    /** What {@link #fits} says while ground it has to ask about is not in memory yet. */
    private static final String LOADING = "loading";
    /** The least the slope must fall for the lava to run off, blocks a block. */
    private static final double LEAST_SLOPE = 0.07;
    /** How far from a vent there may be no water, blocks. */
    private static final int DRY = 12;

    private static final TicketType<Long> SEEN = TicketType.create("fts_geology_flank_look", Long::compareTo, 60);

    /** Whether an operator asked for it, so that why none opens is told to the operators near. */
    public final boolean asked;
    private final long seed;
    /** The vents, the ground's top block of each, the lowest and last to close first; null until a place is found. */
    private long[] vents;
    /** The bearing down the slope, radians. */
    private double way;
    /** How steep the slope falls there, blocks a block. */
    private double slope;
    /** How long the eruption is, ticks; 0 until it opens. */
    private int length;
    /** The vents open now, and the cone's height as last heaped, quarters of a block. */
    private int open, heaped;

    private int bearing, spot, waited;
    private double out = Double.NaN;

    public FlankVent(boolean asked, long seed) {
        this.asked = asked;
        this.seed = seed;
    }

    public boolean found() {
        return vents != null;
    }

    /** The vent that stays open to the end: the block over its ground. */
    public BlockPos main() {
        return BlockPos.of(vents[0]).above();
    }

    /** Every vent of the row while it wakes, those open now once it erupts: the blocks over their ground, for the clients. */
    public long[] row() {
        if (vents == null) return new long[0];
        int n = length > 0 ? Math.max(1, open) : vents.length;
        long[] out = new long[n];
        for (int i = 0; i < n; i++) out[i] = BlockPos.of(vents[i]).above().asLong();
        return out;
    }

    private double unit(int lane) {
        long h = seed + lane * 0x9E3779B97F4A7C15L;
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        h *= 0xC4CEB9FE1A85EC53L;
        h ^= h >>> 33;
        return (h >>> 11) / (double) (1L << 53);
    }

    // ------------------------------------------------------------------ the mountain

    /** A small or middling volcano, by the shape its core keeps. */
    public static Edifice small(VolcanoType type, VolcanoSize size, BlockPos base, int summitY, int craterR, double breach, double breachHalf) {
        double height = summitY - base.getY();
        return new Edifice(type, base.getX(), base.getZ(), summitY, base.getY(), craterR, craterR + height * size.coneSlope(type),
                breach, breachHalf);
    }

    /**
     * Whether a large volcano's place in the world's plan can be asked now: its cells are worked out on their own
     * thread, never here, and asked again a second later until they are in.
     */
    public static boolean planReady(ServerLevel level, BlockPos summit) {
        return LavaCraters.plannedReady(level, summit.getX(), summit.getZ());
    }

    /** A large volcano, by the world's plan; null where none stands at this summit. */
    public static Edifice large(ServerLevel level, BlockPos summit, int craterR, double breach, double breachHalf) {
        if (!LavaCraters.planned(level)) return null;
        for (VolcanoField.Site s : VolcanoField.largeAround(level, summit.getX(), summit.getZ())) {
            if (Math.hypot(s.x() - summit.getX(), s.z() - summit.getZ()) > 48) continue;
            // An island's foot is the shore: what lies under the sea is no flank a crack can open on.
            double foot = s.setting().ocean() ? Math.max(level.getSeaLevel(), s.baseY()) : s.baseY();
            return new Edifice(s.type(), s.x(), s.z(), s.summitY(), foot, craterR, s.edificeReach(), breach, breachHalf);
        }
        return null;
    }

    // ------------------------------------------------------------------ a place for the crack

    /** Looks at one more spot, or waits for its ground; called once a second until it says FOUND or NONE. */
    public Look search(ServerLevel level, Edifice e) {
        if (vents != null) return Look.FOUND;
        if (e == null || !e.roomy()) return none(level, "no room on its flanks");
        if (bearing >= BEARINGS) return none(level, "no spot on its flanks fits");
        double a = 2.0 * Math.PI * unit(1) + bearing * 2.399963;
        double want = FlankRule.LEAST_DOWN + (FlankRule.MOST_DOWN - FlankRule.LEAST_DOWN) * (0.1 + 0.8 * unit(10 + bearing));
        if (Double.isNaN(out)) out = e.craterR() + e.width() * FlankRule.outAt(e.type(), want);
        // Never over the scar of a lost flank: its floor is a valley of its own.
        if (!Double.isNaN(e.breach()) && Math.abs(Math.IEEEremainder(a - e.breach(), 2.0 * Math.PI)) < e.breachHalf() + 0.35) return next("in the scar");
        int x = e.x() + (int) Math.round(Math.cos(a) * out), z = e.z() + (int) Math.round(Math.sin(a) * out);
        int most = GeyserConfig.LAVA_REACH_BLOCKS.get();
        if (most > 0 && out - e.craterR() > 0.6 * most) return next("past lavaReachBlocks");
        ChunkPos at = new ChunkPos(x >> 4, z >> 4);
        level.getChunkSource().addRegionTicket(SEEN, at, 4, at.toLong());
        if (!Loaded.near(level, x, z, BUILT_NEAR)) return ++waited > WAIT ? next("its ground does not load") : Look.SEARCHING;
        int y = StepClear.bareY(level, x, z);
        if (y == Integer.MIN_VALUE) return next("no ground");
        double down = FlankRule.down(y, e.topY(), e.footY());
        if (down < FlankRule.LEAST_DOWN || down > FlankRule.MOST_DOWN) {
            // Up or down the same bearing towards the height asked for.
            if (++spot >= SPOTS) return next("not between 35 and 75 per cent down");
            out = Math.max(e.craterR() + 6, Math.min(e.footR(), out + (want - down) * 0.8 * e.width()));
            waited = 0;
            return Look.SEARCHING;
        }
        String why = fits(level, e, x, z);
        // The way its lava will take is asked about too, and waited for: a house down there with nobody near it.
        if (LOADING.equals(why)) return ++waited > WAIT ? next("the ground below it does not load") : Look.SEARCHING;
        if (why != null) return next(why);
        GeysersMod.LOGGER.info(String.format(Locale.ROOT,
                "FLANK_SITE of the volcano at %d, %d: %d vents from %s, %.0f per cent of the way down, %.0f blocks out, slope %.2f",
                e.x(), e.z(), vents.length, main().toShortString(), 100 * down, Math.hypot(x - e.x(), z - e.z()), slope));
        return Look.FOUND;
    }

    private Look next(String why) {
        com.jeladastudios.ftsgeology.util.Diagnostics.info("Flank vent: bearing {} of {} is no place: {}", bearing + 1, BEARINGS, why);
        bearing++;
        spot = waited = 0;
        out = Double.NaN;
        return Look.SEARCHING;
    }

    private Look none(ServerLevel level, String why) {
        GeysersMod.LOGGER.info("FLANK_NONE {}: it erupts from its crater", why);
        return Look.NONE;
    }

    /** Whether the crack can open at a spot whose ground is in memory: the vents are set and null given, or why not. */
    private String fits(ServerLevel level, Edifice e, int x, int z) {
        double gx = (height(level, x + 10, z) - height(level, x - 10, z)) / 20.0;
        double gz = (height(level, x, z + 10) - height(level, x, z - 10)) / 20.0;
        double g = Math.hypot(gx, gz);
        if (!(g >= LEAST_SLOPE)) return "too flat";
        double dx = -gx / g, dz = -gz / g, r = Math.max(1.0, Math.hypot(x - e.x(), z - e.z()));
        // The mountain's own outer slope: a crater's inner wall and a gorge's side fall another way.
        if ((dx * (x - e.x()) + dz * (z - e.z())) / r < 0.6) return "not the outer slope";
        int n = FlankRule.vents(e.width(), unit(2)), s = FlankRule.spacing(e.width());
        long[] row = new long[n];
        int last = Integer.MIN_VALUE;
        for (int i = 0; i < n; i++) {
            double t = ((n - 1) / 2.0 - i) * s, side = i == 0 ? 0 : 1.6 * (unit(30 + i) - 0.5);
            int vx = x + (int) Math.round(dx * t - dz * side), vz = z + (int) Math.round(dz * t + dx * side);
            int vy = StepClear.bareY(level, vx, vz);
            if (vy == Integer.MIN_VALUE) return "no ground under a vent";
            // Each higher up the slope than the last, and no cliff between them.
            if (i > 0 && (vy < last - 1 || vy > last + 2 * s)) return "a step or a hollow in the row";
            last = vy;
            BlockPos p = new BlockPos(vx, vy, vz);
            if (!natural(level, p)) return "not natural ground";
            if (TerrainProbe.isTreePart(level.getBlockState(p.above()))) return "a tree on a vent";
            for (int ox = -DRY; ox <= DRY; ox += 2) {
                for (int oz = -DRY; oz <= DRY; oz += 2) {
                    if (wet(level, vx + ox, vz + oz)) return "water near";
                }
            }
            row[i] = p.asLong();
        }
        LongOpenHashSet ground = ground(level, x, z, dx, dz);
        if (!inMemory(level, ground)) return LOADING;
        if (built(level, ground)) return "a build near";
        vents = row;
        way = Math.atan2(dz, dx);
        slope = g;
        return null;
    }

    private static double height(ServerLevel level, int x, int z) {
        int y = StepClear.bareY(level, x, z);
        return y == Integer.MIN_VALUE ? Double.NaN : y;
    }

    private static boolean wet(ServerLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        BlockPos p = new BlockPos(x, y, z);
        return !level.getFluidState(p).isEmpty() || level.getBlockState(p).is(Blocks.ICE);
    }

    /** Ground the crack may cut and the cone may cover: the land's own, holding nothing and placed by nobody. */
    private static boolean natural(ServerLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return !s.isAir() && !s.hasBlockEntity() && s.getFluidState().isEmpty() && !s.is(Blocks.BEDROCK)
                && !PlayerBuilt.contains(level, p);
    }

    /**
     * The chunks asked whether anything is built there: all within {@link #BUILT_NEAR} blocks of the crack, and a strip
     * {@link #WAY_LONG} blocks long down from it. The strip follows the ground as far as it is in memory, the way lava
     * would, and runs straight on from where it is not; {@code dx, dz} is the bearing down the slope at the crack.
     */
    private static LongOpenHashSet ground(ServerLevel level, int x, int z, double dx, double dz) {
        LongOpenHashSet chunks = new LongOpenHashSet();
        square(chunks, x, z, BUILT_NEAR);
        double px = x, pz = z;
        for (int t = 0; t < WAY_LONG; t += 12) {
            px += dx * 12;
            pz += dz * 12;
            int ix = (int) Math.round(px), iz = (int) Math.round(pz);
            square(chunks, ix, iz, WAY_WIDE);
            if (!Loaded.near(level, ix, iz, 8)) continue;
            double gx = height(level, ix + 8, iz) - height(level, ix - 8, iz), gz = height(level, ix, iz + 8) - height(level, ix, iz - 8);
            double g = Math.hypot(gx, gz);
            // It turns with the slope and not at once: a bump beside the way does not send it round.
            if (!(g >= 1.0)) continue;
            double nx = 0.5 * dx - gx / g, nz = 0.5 * dz - gz / g, n = Math.hypot(nx, nz);
            if (n < 0.2) continue;
            dx = nx / n;
            dz = nz / n;
        }
        return chunks;
    }

    /** Whether all these chunks are in memory; those that are not are asked for, and never waited for here. */
    private static boolean inMemory(ServerLevel level, LongOpenHashSet chunks) {
        boolean all = true;
        for (long c : chunks) all &= Loaded.chunk(level, ChunkPos.getX(c), ChunkPos.getZ(c));
        if (all) return true;
        for (long c : chunks) level.getChunkSource().addRegionTicket(SEEN, new ChunkPos(c), 0, c);
        return false;
    }

    /**
     * Whether anything built stands in these chunks: blocks players placed, by the mod's own record of them; a village's
     * or another structure's pieces that reach the surface; and for a house from before that record was kept, walls,
     * roofs, doors and fences told by what they are ({@link EruptionHandler#isWorked}). Asked of chunks in memory only.
     */
    private static boolean built(ServerLevel level, LongOpenHashSet chunks) {
        for (long c : chunks) {
            int cx = ChunkPos.getX(c), cz = ChunkPos.getZ(c);
            if (!Loaded.chunk(level, cx, cz)) continue;
            if (PlayerBuilt.anyIn(level, cx, cz) || worked(level, cx, cz)) return true;
            if (!level.getChunk(cx, cz).hasAnyStructureReferences()) continue;
            int ground = level.getHeight(Heightmap.Types.WORLD_SURFACE, (cx << 4) + 8, (cz << 4) + 8);
            for (var start : level.structureManager().startsForStructure(new ChunkPos(cx, cz), s -> true)) {
                for (var piece : start.getPieces()) {
                    var b = piece.getBoundingBox();
                    if (b.maxY() >= ground - 6 && b.intersects(cx << 4, cz << 4, (cx << 4) + 15, (cz << 4) + 15)) return true;
                }
            }
        }
        return false;
    }

    /** Whether a worked block stands on top of any second column of a chunk; the ground's own half steps are not worked. */
    private static boolean worked(ServerLevel level, int cx, int cz) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 64; i++) {
            int x = (cx << 4) + (i & 7) * 2, z = (cz << 4) + (i >> 3) * 2;
            BlockState s = level.getBlockState(m.set(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z));
            if (!(s.getBlock() instanceof SlabBlock) && EruptionHandler.isWorked(s)) return true;
        }
        return false;
    }

    private static void square(LongOpenHashSet out, int x, int z, int r) {
        for (int cx = x - r >> 4; cx <= x + r >> 4; cx++) {
            for (int cz = z - r >> 4; cz <= z + r >> 4; cz++) out.add(ChunkPos.asLong(cx, cz));
        }
    }

    /** Whether the place found may still open: nobody has built on it or by it, or let water in, since it was found. */
    public boolean clear(ServerLevel level) {
        for (long v : vents) {
            BlockPos p = BlockPos.of(v);
            if (!Loaded.near(level, p.getX(), p.getZ(), 1)) continue;
            if (!natural(level, p) || !level.getFluidState(p.above()).isEmpty()) return false;
        }
        return !built(level, ground(level));
    }

    private LongOpenHashSet ground(ServerLevel level) {
        BlockPos m = BlockPos.of(vents[vents.length / 2]);
        return ground(level, m.getX(), m.getZ(), Math.cos(way), Math.sin(way));
    }

    /**
     * Whether the ground {@link #clear} asks about is in memory; asked for where it is not. A crack opened before it was,
     * after a restart or with nobody near, would open by a house put there since the place was found.
     */
    public boolean ready(ServerLevel level) {
        return inMemory(level, ground(level));
    }

    // ------------------------------------------------------------------ the eruption

    /** The eruption opens: {@code ticks} long, its crack torn down the slope. */
    public void begin(ServerLevel level, int ticks) {
        length = Math.max(20, ticks);
        open = 0;
        heaped = 0;
        int cut = crack(level);
        BlockPos at = main();
        level.playSound(null, at, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS, 6.0f, 0.5f);
        com.jeladastudios.ftsgeology.network.ModNetwork.shakeNear(level, at.getX(), at.getZ(), 120.0, 0.9f, 30);
        GeysersMod.LOGGER.info("FLANK_OPENS at {}: {} vents, {} blocks cut, {} s", at.toShortString(), vents.length, cut, length / 20);
    }

    /**
     * Tears the crack: a trench a block wide and one to two deep from a little under the lowest vent to a little over the
     * highest, its floor glowing. Only natural ground, never under a tree or a build. Blocks cut.
     */
    private int crack(ServerLevel level) {
        BlockPos a = BlockPos.of(vents[0]), b = BlockPos.of(vents[vents.length - 1]);
        double dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ(), d = Math.max(1.0, Math.hypot(dx, dz));
        dx /= d;
        dz /= d;
        int cut = 0;
        long lastCol = Long.MIN_VALUE;
        for (double t = -2; t <= d + 2; t += 0.5) {
            // Not ruled: it wanders half a block to either side.
            double off = 0.6 * Math.sin(t * 0.7 + 6.28 * unit(3));
            int x = (int) Math.floor(a.getX() + 0.5 + dx * t - dz * off), z = (int) Math.floor(a.getZ() + 0.5 + dz * t + dx * off);
            long col = ChunkPos.asLong(x, z);
            if (col == lastCol || !Loaded.near(level, x, z, 1)) continue;
            lastCol = col;
            int y = StepClear.bareY(level, x, z);
            if (y == Integer.MIN_VALUE || !level.getFluidState(new BlockPos(x, y + 1, z)).isEmpty()) continue;
            BlockPos p = new BlockPos(x, y, z);
            if (TerrainProbe.isTreePart(level.getBlockState(p.above()))) continue;
            int deep = 1 + (int) (1.4 * unit(100 + (x * 31 + z & 255)));
            StepClear.clear(level, x, y, z, 2);
            for (int k = 0; k < deep && natural(level, p); k++) {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                cut++;
                p = p.below();
            }
            if (natural(level, p)) level.setBlock(p, TfcCompat.translate(level, p, Blocks.MAGMA_BLOCK.defaultBlockState()), Block.UPDATE_CLIENTS);
        }
        // The vents' own ground is the crack's floor now.
        for (int i = 0; i < vents.length; i++) {
            BlockPos v = BlockPos.of(vents[i]);
            int y = StepClear.bareY(level, v.getX(), v.getZ());
            if (y != Integer.MIN_VALUE && y <= v.getY()) vents[i] = new BlockPos(v.getX(), y, v.getZ()).asLong();
        }
        return cut;
    }

    /** What this eruption pours, drawn from the eruption's own seed. */
    public static EruptionLava.Plan plan(VolcanoType type, int magnitude, long eruptionSeed) {
        return FlankRule.plan(type, magnitude, eruptionSeed);
    }

    /** Starts its lava, {@code late} ticks into the eruption; null when it runs, else why not ({@code LavaFlows.startNatural}). */
    public String pour(ServerLevel level, BlockPos summit, int craterR, EruptionLava.Plan plan, double minutes, long late) {
        int n = FlankRule.open(vents.length, late, length);
        String why = LavaFlows.startFlank(level, summit.getX(), summit.getZ(), craterR, columns(n), plan.q(), minutes, plan.kind());
        if (why == null) open = n;
        return why;
    }

    private int[] columns(int n) {
        int[] xz = new int[2 * n];
        for (int i = 0; i < n; i++) {
            BlockPos v = BlockPos.of(vents[i]);
            xz[2 * i] = v.getX();
            xz[2 * i + 1] = v.getZ();
        }
        return xz;
    }

    /**
     * A second of the eruption, {@code at} ticks into it: the row opens and closes vent by vent, the ground trembles
     * round it and the cone grows. Returns whether the row changed, so that the clients are told at once.
     */
    public boolean step(ServerLevel level, int magnitude, long at) {
        BlockPos main = main();
        double done = at / (double) Math.max(1, length);
        if (at % 100 < 20) {
            com.jeladastudios.ftsgeology.network.ModNetwork.shakeNear(level, main.getX(), main.getZ(), 70.0, 0.22f, 30);
            com.jeladastudios.ftsgeology.advancement.GeologyTrigger.awardNear(level, main.getX(), main.getZ(), 200, "eruption");
        }
        int n = FlankRule.open(vents.length, at, length);
        boolean changed = n != open;
        if (changed) {
            LavaFlow f = LavaFlows.runningAt(level, main.getX(), main.getZ(), 2);
            if (f != null) f.row(columns(n));
            if (n > open) {
                BlockPos v = BlockPos.of(vents[n - 1]).above();
                level.playSound(null, v, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS, 3.0f, 0.7f);
            }
            open = n;
        }
        heap(level, FlankRule.coneHeight(magnitude), done);
        return changed;
    }

    /**
     * Heaps the cone up to where it should stand now, wherever no lava lies: cinders, and the mod's basalt layers for the
     * last part of a block. A flow that has read such a column reads it again. Nothing is laid on water, on a build, in a
     * tree or on lava, and none far under the vent, where it would be a wall and not a cone.
     */
    private void heap(ServerLevel level, double full, double done) {
        double high = FlankRule.coneNow(full, done);
        int step = (int) Math.round(high * 4);
        if (step <= heaped) return;
        heaped = step;
        high = step / 4.0;
        BlockPos v = BlockPos.of(vents[0]);
        int r = (int) Math.ceil(FlankRule.MOUTH + 1 + FlankRule.CONE_RUN * high);
        if (!Loaded.near(level, v.getX(), v.getZ(), r + 1)) return;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                double over = FlankRule.coneAt(dx, dz, high, way);
                // On the side the slope falls away it is as thick over the old slope as it is high over the vent on the
                // other: level with it there, its foot ended in the air, a cliff of cinders on a steep mountain.
                double fall = slope * Math.max(0.0, dx * Math.cos(way) + dz * Math.sin(way));
                if (over > 0.1) heap(level, v.getX() + dx, v.getZ() + dz, v.getY() + 1 + over - fall, full + 2.5);
            }
        }
    }

    /** Heaps one column up to {@code to}, no more than {@code most} blocks of it. */
    private void heap(ServerLevel level, int x, int z, double to, double most) {
        if (LavaFlows.lavaAt(level, x, z)) return;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z);
        BlockState top = level.getBlockState(m);
        if (!top.getFluidState().isEmpty() || top.is(ModBlocks.MOLTEN_LAVA.get()) || TerrainProbe.isTreePart(top) || !natural(level, m)) return;
        // What is less than a whole block there goes under the cinders: a half step, ash, snow, the cone's own last layer.
        boolean part = top.is(ModBlocks.BASALT_LAYER.get()) || top.is(ModBlocks.VOLCANIC_ASH.get()) || top.is(Blocks.SNOW)
                || top.getBlock() instanceof SlabBlock;
        if (!part && !top.isFaceSturdy(level, m, Direction.UP)) return;
        int from = part ? m.getY() : m.getY() + 1;
        double need = to - from;
        if (need < 0.125 || need > most) return;
        int whole = (int) Math.floor(need), eighths = (int) Math.floor((need - whole) * 8);
        for (int i = 0; i <= whole; i++) {
            m.setY(from + i);
            BlockState s = level.getBlockState(m);
            if (i > 0 || !part) {
                if (!s.isAir() && !s.is(Blocks.SNOW) && !(TerrainProbe.isVegetation(s) && s.getFluidState().isEmpty()) || s.hasBlockEntity()) break;
            }
            BlockState lay;
            if (i < whole) lay = cinder(level, m);
            else if (eighths == 0) break;
            else lay = ModBlocks.BASALT_LAYER.get().defaultBlockState().setValue(BasaltLayerBlock.LAYERS, eighths);
            level.setBlock(m, lay, Block.UPDATE_CLIENTS);
        }
        LavaFlows.groundLaid(level, m);
    }

    /** Black cinders with red ones among them, the same block at a place every time. */
    private static BlockState cinder(ServerLevel level, BlockPos p) {
        int h = (p.getX() * 73428767 ^ p.getY() * 912931 ^ p.getZ() * 42317861) >>> 7 & 31;
        BlockState s = (h < 5 ? Blocks.RED_TERRACOTTA : h < 8 ? Blocks.BROWN_TERRACOTTA : h < 17 ? Blocks.BLACKSTONE : Blocks.BASALT).defaultBlockState();
        return TfcCompat.translate(level, p.immutable(), s);
    }

    // ------------------------------------------------------------------ the crater's own lava lake

    /** The most cells of a crater's lake lowered in a second. */
    private static final int CELLS_A_SECOND = 200;

    /**
     * Lowers a crater's vanilla lava lake to {@code by} blocks under its old face, a part of it a second: its top cells
     * are emptied, and where no lava lies under one it is left as black crust, the ring a sinking lake leaves round its
     * shore. {@code cells}: what is lava there between eruptions; none at or under {@code ventY} is touched, so the
     * volcano keeps the lava over its core. The cells changed.
     */
    public static long[] sink(ServerLevel level, long[] cells, int ventY, int by) {
        if (by <= 0 || cells.length == 0) return new long[0];
        int face = Integer.MIN_VALUE;
        for (long c : cells) face = Math.max(face, BlockPos.getY(c));
        it.unimi.dsi.fastutil.longs.LongArrayList gone = new it.unimi.dsi.fastutil.longs.LongArrayList();
        for (int y = face; y > face - by && y > ventY; y--) {
            for (long c : cells) {
                if (BlockPos.getY(c) != y) continue;
                BlockPos p = BlockPos.of(c);
                if (!Loaded.near(level, p.getX(), p.getZ(), 1) || LavaFlows.owns(level, p.getX(), p.getZ())) continue;
                if (!level.getBlockState(p).is(Blocks.LAVA)) continue;
                boolean under = level.getFluidState(p.below()).is(FluidTags.LAVA);
                level.setBlock(p, under ? Blocks.AIR.defaultBlockState() : ModBlocks.COOLING_LAVA_CRUST.get().defaultBlockState()
                        .setValue(com.jeladastudios.ftsgeology.block.CoolingCrustBlock.AGES, true), Block.UPDATE_CLIENTS);
                gone.add(c);
                if (gone.size() >= CELLS_A_SECOND) return gone.toLongArray();
            }
        }
        return gone.toLongArray();
    }

    /** Fills a lowered lake again, from its lowest cells up, {@code most} cells of it; the cells still to fill. */
    public static long[] fill(ServerLevel level, long[] sunk, int most) {
        long[] order = sunk.clone();
        Long[] byHeight = new Long[order.length];
        for (int i = 0; i < order.length; i++) byHeight[i] = order[i];
        java.util.Arrays.sort(byHeight, java.util.Comparator.comparingInt(BlockPos::getY));
        it.unimi.dsi.fastutil.longs.LongArrayList left = new it.unimi.dsi.fastutil.longs.LongArrayList();
        int n = 0;
        for (long c : byHeight) {
            BlockPos p = BlockPos.of(c);
            if (n >= most || !Loaded.near(level, p.getX(), p.getZ(), 1)) {
                left.add(c);
                continue;
            }
            if (LavaFlows.owns(level, p.getX(), p.getZ()) || PlayerBuilt.contains(level, p)) continue;
            BlockState s = level.getBlockState(p);
            boolean lid = s.isAir() || s.is(ModBlocks.COOLING_LAVA_CRUST.get()) || s.is(Blocks.BASALT) || s.is(Blocks.SMOOTH_BASALT)
                    || s.is(Blocks.BLACKSTONE) || s.is(Blocks.MAGMA_BLOCK) || s.is(ModBlocks.VOLCANIC_ASH.get()) || s.getFluidState().is(FluidTags.LAVA);
            if (!lid) continue;
            level.setBlock(p, TfcCompat.translate(level, p, Blocks.LAVA.defaultBlockState()), Block.UPDATE_CLIENTS);
            n++;
        }
        return left.toLongArray();
    }

    /** Has the lake the flow model keeps in the crater round {@code summit} sink so many blocks under its face, or rise back (0). */
    public static void sinkKept(ServerLevel level, BlockPos summit, int craterR, int by) {
        LavaLakes.lower(level, summit.getX(), summit.getZ(), craterR + 12, by);
    }

    // ------------------------------------------------------------------ kept with the core

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putBoolean("Asked", asked);
        t.putLong("Seed", seed);
        t.putInt("Bearing", bearing);
        if (vents != null) {
            t.putLongArray("Vents", vents);
            t.putDouble("Way", way);
            t.putDouble("Slope", slope);
            t.putInt("Length", length);
            t.putInt("Open", open);
            t.putInt("Heaped", heaped);
        }
        return t;
    }

    public static FlankVent load(CompoundTag t) {
        FlankVent f = new FlankVent(t.getBoolean("Asked"), t.getLong("Seed"));
        f.bearing = t.getInt("Bearing");
        long[] v = t.getLongArray("Vents");
        if (v.length > 0) {
            f.vents = v;
            f.way = t.getDouble("Way");
            f.slope = t.getDouble("Slope");
            f.length = t.getInt("Length");
            f.open = t.getInt("Open");
            f.heaped = t.getInt("Heaped");
        }
        return f;
    }
}
