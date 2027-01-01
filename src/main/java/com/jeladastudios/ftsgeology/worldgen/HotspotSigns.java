// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;

import com.jeladastudios.ftsgeology.block.SteamVentBlock;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.tectonics.HotspotMap;
import com.jeladastudios.ftsgeology.tectonics.GeothermalSuitability;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.tectonics.TectonicMap;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The ground telling you geothermal heat is under it, long before you see a geyser: fumarole fields
 * of chimneys, mud, sulfur staining and pale crust.
 *
 * <p>Plumes stay rare, since the default spacing is already denser than Earth's hotspots; this makes
 * them findable by reading the landscape instead.</p>
 *
 * <p>A field is seeded from the chunk it starts in. Every chunk it crosses walks it the same way and
 * paints only its own cells, so a field runs across chunk borders and comes out the same whichever
 * chunk is built first.</p>
 */
public final class HotspotSigns {

    private HotspotSigns() {}

    /** Below this share of plume strength the ground says nothing at all. */
    private static final double THRESHOLD = 0.12;

    /** Chance that a given chunk in the heart of a dome starts a field. */
    private static final double FIELD_CHANCE = 0.055;

    /** The share of the ground's heat that vents between the geothermal fields (THERMAL_FIELDS). */
    private static final double BETWEEN_FIELDS = 0.35;

    /** How many chunks away a field can start and still reach this one: 15 + 33 + 4 blocks. */
    private static final int REACH_CHUNKS = 3;

    private static final long FIELD_SALT = 0x5F0E3A1D7C2B9E41L;

    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /**
     * Paints this chunk's share of every fumarole field that reaches it. A field follows the crack
     * letting the steam up: it walks a bearing for twenty or thirty blocks and lays bands out from
     * that line, chimneys and mud on the trace, sulfur beside it, pale crust at the edges.
     */
    public static void generate(WorldGenLevel level, ChunkPos cp) {
        ServerLevel model = level.getLevel();
        CALLS.increment();
        // Not on or around a large volcano: its flanks are its own ground, and a chimney near the
        // summit ends up hanging over the crater once it is carved. A caldera's floor is the exception. The
        // volcano's edge is asked about cell by cell in paint; only a chunk well inside it is skipped whole.
        int mx = cp.getMiddleBlockX(), mz = cp.getMiddleBlockZ();
        boolean stations = crackStationsOn();
        // Beside a relief rift's crack its fields stop at the mountain itself, not at the edge of its apron.
        boolean nearCrack = stations
                && com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackAt(mx, mz, 16 * REACH_CHUNKS + 24) != null;
        double margin = nearCrack ? com.jeladastudios.ftsgeology.volcano.VolcanoField.bodyMargin(model, mx, mz)
                : com.jeladastudios.ftsgeology.volcano.VolcanoField.largeMargin(model, mx, mz);
        if (margin < -GeothermalBasin.VOLCANO_FADE - 16
                && !com.jeladastudios.ftsgeology.volcano.VolcanoField.onCalderaFloor(model, mx, mz)) {
            EARLY.increment();
            return;
        }
        long seed = level.getSeed();
        for (int ox = -REACH_CHUNKS; ox <= REACH_CHUNKS; ox++) {
            for (int oz = -REACH_CHUNKS; oz <= REACH_CHUNKS; oz++) {
                int sx = cp.x + ox, sz = cp.z + oz;
                long h = SeedHash.hash(seed, sx, sz, FIELD_SALT);
                double roll = SeedHash.rand01(h);
                // Rolled before the map is asked, since most chunks start nothing whatever the ground.
                if (roll > FIELD_CHANCE * 4.0 * (stations ? 1.0 : RIFT_BOOST)) continue;

                int cx = (sx << 4) + 8, cz = (sz << 4) + 8;
                // Any geothermal ground counts: a plume, a spreading ridge or a subduction arc.
                double plume = HotspotMap.sample(model, cx, cz).strength();
                double boundary = boundaryHeat(model, cx, cz);
                // A relief rift's crack has its fields at stations along its lip (below), not by the dice.
                if (stations && boundary > plume
                        && com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.axisHeat(cx, cz) >= 0) continue;
                double strength = Math.max(plume, boundary);
                // In a world with geothermal fields the vents crowd into them, a few left between (THERMAL_FIELDS).
                if (com.jeladastudios.ftsgeology.worldgen.relief.ThermalFields.on(cx, cz)) {
                    strength = Math.max(BETWEEN_FIELDS * strength, com.jeladastudios.ftsgeology.worldgen.relief.ThermalFields.depth(cx, cz));
                }
                if (strength <= THRESHOLD) continue;
                // Squared, so fields cluster towards the middle of a dome and thin out at the rim.
                double intensity = strength * strength;
                if (roll > FIELD_CHANCE * intensity * 4.0 * (stations ? 1.0 : riftBoost(cx, cz))) continue;

                RandomSource rng = RandomSource.create(SeedHash.mix(h));
                int x = (sx << 4) + rng.nextInt(16);
                int z = (sz << 4) + rng.nextInt(16);
                // Not on a named mountain's own body or its snow (round 186, see NamedMountain). Read off the terrain
                // from before anything was decorated, so every chunk the field reaches into decides alike.
                NamedMountain mountain = NamedMountain.near(x, z);
                if (mountain != null && mountain.heatOff(level, x, level.getHeight(
                        net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG, x, z) - 1, z)) continue;
                if (ox == 0 && oz == 0) DICE.increment();
                field(level, cp, x, z, rng, h);
            }
        }
        if (stations) crackStations(level, cp, seed);
    }

    /**
     * Fumarole fields at stations along a relief rift's crack (round 173): one at the lip, on one side or the other, every
     * {@link #STATION} blocks along the axis in a geothermal field, every other one between the fields, each a trace
     * along the crack. By the dice on the band's heat they fell anywhere in it, thrice as often as elsewhere, and none
     * followed the crack.
     */
    private static void crackStations(WorldGenLevel level, ChunkPos cp, long seed) {
        int mx = cp.getMiddleBlockX(), mz = cp.getMiddleBlockZ();
        if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackAt(mx, mz, 16 * REACH_CHUNKS + 24) == null) return;
        for (int ox = -REACH_CHUNKS; ox <= REACH_CHUNKS; ox++) {
            for (int oz = -REACH_CHUNKS; oz <= REACH_CHUNKS; oz++) {
                int sx = cp.x + ox, sz = cp.z + oz;
                int[] at = station(seed, sx, sz);
                for (int i = 0; i + 1 < at.length; i += 2) {
                    long h = SeedHash.hash(seed, sx, sz, FIELD_SALT ^ 0x51A7105L);
                    RandomSource rng = RandomSource.create(SeedHash.mix(h));
                    if (ox == 0 && oz == 0) AT_STATIONS.increment();
                    ON_CRACK.set(Boolean.TRUE);
                    try {
                        field(level, cp, at[i], at[i + 1], rng, h, crackBearing(at[i], at[i + 1]) + (rng.nextDouble() - 0.5) * Math.PI / 9);
                    } finally {
                        ON_CRACK.set(Boolean.FALSE);
                    }
                }
            }
        }
    }

    /** Whether the field being painted is at a station on a rift's crack, whose ground runs up to a volcano's mountain. */
    private static final ThreadLocal<Boolean> ON_CRACK = ThreadLocal.withInitial(() -> Boolean.FALSE);

    /** Counted for the cost readout: fields laid by the dice and at stations, their cells painted, cells refused. */
    static final java.util.concurrent.atomic.LongAdder CALLS = new java.util.concurrent.atomic.LongAdder(), EARLY = new java.util.concurrent.atomic.LongAdder();
    static final java.util.concurrent.atomic.LongAdder DICE = new java.util.concurrent.atomic.LongAdder(),
            AT_STATIONS = new java.util.concurrent.atomic.LongAdder(), PAINTED = new java.util.concurrent.atomic.LongAdder(),
            REFUSED = new java.util.concurrent.atomic.LongAdder();

    public static String summary() {
        return String.format(java.util.Locale.ROOT, "fumarole fields (%d chunks, %d by a volcano): %d by the dice, %d at stations; %d cells painted, %d refused",
                CALLS.sum(), EARLY.sum(), DICE.sum(), AT_STATIONS.sum(), PAINTED.sum(), REFUSED.sum());
    }

    /** Blocks between the stations along a crack in a geothermal field; twice that between the fields. */
    private static final double STATION = 128.0;
    private static final int[] NONE = new int[0];
    private static final java.util.Map<Long, int[]> STATIONS = java.util.Collections.synchronizedMap(
            new java.util.LinkedHashMap<>(4096, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<Long, int[]> e) {
                    return size() > 16384;
                }
            });

    /**
     * The station a chunk holds, its lip column; empty if none. Of the lip's columns near a station's place along the
     * axis, on either side and in whichever chunk, only the nearest to it is the station: each chunk's own best made two
     * where the place fell on a chunk's border, and one on each side of the crack made them twice as thick as meant.
     */
    private static int[] station(long seed, int sx, int sz) {
        long key = ((long) sx << 32) ^ (sz & 0xFFFFFFFFL) ^ seed * 31;
        int[] hit = STATIONS.get(key);
        if (hit != null) return hit;
        double[] own = candidate(seed, sx, sz);
        int[] made = NONE;
        if (own.length > 0) {
            boolean beaten = false;
            for (int ox = -2; ox <= 2 && !beaten; ox++) {
                for (int oz = -2; oz <= 2; oz++) {
                    if (ox == 0 && oz == 0) continue;
                    double[] o = candidate(seed, sx + ox, sz + oz);
                    if (o.length > 0 && Math.hypot(o[0] - own[0], o[1] - own[1]) < STATION_APART && better(o, own)) {
                        beaten = true;
                        break;
                    }
                }
            }
            if (!beaten) made = new int[] {(int) own[0], (int) own[1]};
        }
        STATIONS.put(key, made);
        return made;
    }

    /** How far apart two lip columns must be to be two stations: the crack's width and its lip on both sides. */
    private static final double STATION_APART = 32.0;

    /** Whether lip column {@code a} is nearer its station's place than {@code b}, ties broken by position. */
    private static boolean better(double[] a, double[] b) {
        if (a[2] != b[2]) return a[2] < b[2];
        return a[0] != b[0] ? a[0] < b[0] : a[1] < b[1];
    }

    private static final java.util.Map<Long, double[]> CANDIDATES = java.util.Collections.synchronizedMap(
            new java.util.LinkedHashMap<>(4096, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<Long, double[]> e) {
                    return size() > 16384;
                }
            });

    /** A chunk's lip column nearest a station's place along the axis, {x, z, how far off the place}; empty if none. */
    private static double[] candidate(long seed, int sx, int sz) {
        long key = ((long) sx << 32) ^ (sz & 0xFFFFFFFFL) ^ seed * 31;
        double[] hit = CANDIDATES.get(key);
        if (hit != null) return hit;
        double[] made = findCandidate(seed, sx, sz);
        CANDIDATES.put(key, made);
        return made;
    }

    private static double[] findCandidate(long seed, int sx, int sz) {
        int cx = (sx << 4) + 8, cz = (sz << 4) + 8;
        if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackAt(cx, cz, 24) == null) return new double[0];
        // The lip's own columns: just off the crack's edge, where the station's place along the axis falls. Found by the
        // chunk's middle, half the stations fell between two chunks' middles and were lost.
        double[] best = null;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = (sx << 4) + dx, z = (sz << 4) + dz;
                double[] q = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackAt(x, z, 4);
                // On the crack's lip, where the fissure is: not in a trough stretch, whose heat lies over the lakes.
                if (q == null || q[3] < 0.5 || Math.abs(q[1] - 1.5) > 1.0) continue;
                long j = (long) Math.floor(q[0] / STATION);
                if (q[2] < 0.5 && (j & 1) != 0) continue;
                double st = j * STATION + STATION * (0.3 + 0.4 * SeedHash.rand01(SeedHash.hash(seed, (int) j, (int) (j >> 32), 0x57A7L)));
                double d = Math.abs(q[0] - st);
                if (d >= 3.0) continue;
                double[] c = {x, z, d};
                if (best == null || better(c, best)) best = c;
            }
        }
        return best == null ? new double[0] : best;
    }

    /** Which way the crack runs at a place: the way its axis's distance along grows. */
    private static double crackBearing(int x, int z) {
        double[] e = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackAt(x + 4, z, 80);
        double[] w = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackAt(x - 4, z, 80);
        double[] s = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackAt(x, z + 4, 80);
        double[] n = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackAt(x, z - 4, 80);
        if (e == null || w == null || s == null || n == null) return 0.0;
        return Math.atan2(s[0] - n[0], e[0] - w[0]);
    }

    /**
     * How hard a plate boundary is venting here, on the plume-strength scale. Only rifts and
     * subduction arcs, the settings with shallow magma under them.
     */
    private static double boundaryHeat(ServerLevel level, int x, int z) {
        return GeothermalSuitability.boundaryHeat(level, x, z);
    }

    /** How much oftener a fumarole field starts on the heat beside a continental rift's crack (RIFT_FIELDS). */
    private static final double RIFT_BOOST = 3.0;

    /** {@link #RIFT_BOOST} on the heat of a relief rift's crack in a world with RIFT_FIELDS, 1 elsewhere. */
    private static double riftBoost(int x, int z) {
        if (!com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                || !com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIFT_FIELDS)) {
            return 1.0;
        }
        return com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.axisHeat(x, z) > 0 ? RIFT_BOOST : 1.0;
    }

    /**
     * Which way a fracture trace runs: along the fault where a boundary's heat feeds the field, give or take
     * fifteen degrees; out from the plume over a hotspot, as its dikes run; round the ring fault on a caldera
     * floor; and anywhere at all where none of those holds.
     */
    private static double fieldBearing(ServerLevel model, int x, int z, RandomSource rng) {
        double jitter = (rng.nextDouble() - 0.5) * Math.PI / 6;
        var ring = com.jeladastudios.ftsgeology.volcano.VolcanoField.nearestLarge(model, x, z);
        if (ring != null && com.jeladastudios.ftsgeology.volcano.VolcanoField.onCalderaFloor(model, x, z)) {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.debug("Fumarole field at {},{}: round the ring fault", x, z);
            return Math.atan2(z - ring.z(), x - ring.x()) + Math.PI / 2 + jitter;
        }
        double heat = boundaryHeat(model, x, z);
        double plume = HotspotMap.plumeStrength(model, x, z);
        if (heat > 0 && heat >= plume) {
            PlateSample plate = TectonicMap.sampleCached(model, x, z);
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.debug("Fumarole field at {},{}: along the {} strike, off by {} degrees",
                    x, z, plate.faultType(), Math.round(Math.toDegrees(jitter)));
            return Math.atan2(plate.faultStrikeZ(), plate.faultStrikeX()) + jitter;
        }
        double[] centre = HotspotMap.plumeCentre(model, x, z);
        if (centre != null) {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.debug("Fumarole field at {},{}: radial from the plume", x, z);
            return Math.atan2(z - centre[1], x - centre[0]) + jitter;
        }
        return rng.nextDouble() * Math.PI * 2;
    }

    /** Whether a relief rift's cracks carry their fumarole fields at stations (RIFT_FIELDS, round 173). */
    private static boolean crackStationsOn() {
        return com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIFT_FIELDS);
    }

    /** One fumarole field, a fracture trace with its alteration haloes, painted where it crosses this chunk. */
    private static void field(WorldGenLevel level, ChunkPos cp, int x, int z, RandomSource rng, long fieldHash) {
        field(level, cp, x, z, rng, fieldHash, fieldBearing(level.getLevel(), x, z, rng));
    }

    /** The same, its trace starting along {@code bearing}. */
    private static void field(WorldGenLevel level, ChunkPos cp, int x, int z, RandomSource rng, long fieldHash, double bearing) {
        int length = 14 + rng.nextInt(20);
        int halfWidth = 2 + rng.nextInt(3);
        int minX = cp.getMinBlockX(), minZ = cp.getMinBlockZ();

        for (int t = 0; t < length; t++) {
            // The trace wanders, the way a crack does.
            bearing += (rng.nextDouble() - 0.5) * 0.22;
            double dx = Math.cos(bearing), dz = Math.sin(bearing);
            int cx = x + (int) Math.round(dx * t);
            int cz = z + (int) Math.round(dz * t);

            for (int w = -halfWidth; w <= halfWidth; w++) {
                // Perpendicular to the trace.
                int px = cx + (int) Math.round(-dz * w);
                int pz = cz + (int) Math.round(dx * w);
                if (px < minX || px > minX + 15 || pz < minZ || pz > minZ + 15) continue;
                int band = Math.abs(w);

                // The cell's own dice, so the walk above rolls the same in every chunk it crosses.
                RandomSource cell = RandomSource.create(SeedHash.columnSeed(fieldHash, px, pz));
                // Thin out towards the edge of the band so it has no hard border.
                double keep = 1.0 - (band / (double) (halfWidth + 1));
                if (cell.nextDouble() > keep) continue;

                paint(level, px, pz, band, cell);
            }
        }
    }

    /**
     * One cell of a field, chosen by how far it is from the fracture trace.
     *
     * @param band 0 on the trace itself, rising outward
     */
    private static void paint(WorldGenLevel level, int x, int z, int band, RandomSource rng) {
        // An old explosion crater's rubble and water are its own (EXPLOSION_CRATERS).
        if (ExplosionCraters.claims(level.getLevel(), x, z)) return;
        boolean bare = com.jeladastudios.ftsgeology.tectonics.ThermalBiomes.isCaldera(level.getLevel(), x, z);
        int g = StepClear.bareY(level, x, z);
        if (g == Integer.MIN_VALUE || g <= level.getSeaLevel() || TerrainProbe.hasFluidAbove(level, x, z)) {
            REFUSED.increment();
            return;
        }

        BlockPos at = new BlockPos(x, g, z);
        BlockState here = level.getBlockState(at);
        if (here.is(Blocks.BEDROCK)) return;
        if (EruptionHandler.isPlayerPlaced(here)) return;
        if (volcanic(here)) return;                               // a volcano's own rock
        // The trace wanders over its own column more than once: a vent it has built keeps its mouth.
        if (SteamVents.keeps(here)) return;
        // A field runs out along a large volcano's circle, not along the chunk grid.
        if (rng.nextDouble() >= (ON_CRACK.get() ? GeothermalBasin.bodyClearance(level.getLevel(), x, z)
                : GeothermalBasin.volcanoClearance(level.getLevel(), x, z))) {
            REFUSED.increment();
            return;
        }
        PAINTED.increment();

        StepClear.cover(level, x, g, z, 1);

        if (band == 0) {
            // On the trace: where the steam comes out.
            if (rng.nextInt(5) == 0) {
                // No room for one (FITTED_SPRINGS): the crust the steam lays where it seeps out.
                if (!chimney(level, at, rng) && SteamVents.on()) set(level, at, ModBlocks.SINTER_CRUST.get().defaultBlockState());
                return;
            }
            // Mud pots sit in mud. On their own they read as one block stamped over and over;
            // mixed with the vanilla article they read as a wet patch with pots in it.
            int roll = rng.nextInt(6);
            set(level, at, roll == 0 ? ModBlocks.MUD_POT.get().defaultBlockState()
                    : roll <= 2 && !bare ? Blocks.MUD.defaultBlockState()
                    : ModBlocks.SINTER_CRUST.get().defaultBlockState());
        } else if (band == 1) {
            // Beside it: sulfur condensing out of the vapour.
            // Sinter crust alone where sulfur is turned off as an ore (disabledOres).
            set(level, at, rng.nextInt(3) == 0 || OreFilter.disabled(ModBlocks.NATIVE_SULFUR.get())
                    ? ModBlocks.SINTER_CRUST.get().defaultBlockState()
                    : ModBlocks.NATIVE_SULFUR.get().defaultBlockState());
        } else {
            // Out at the edge: ground the runoff has bleached, dying into ordinary soil.
            // In a caldera there is no soil to die into: the altered ground runs out into gravel.
            set(level, at, rng.nextInt(4) == 0
                    ? (bare ? Blocks.GRAVEL : Blocks.COARSE_DIRT).defaultBlockState()
                    : ModBlocks.SINTER_CRUST.get().defaultBlockState());
        }
    }

    /** Rock a volcano laid down, which geothermal paint leaves alone. */
    public static boolean volcanic(BlockState s) {
        return s.is(Blocks.BASALT) || s.is(Blocks.SMOOTH_BASALT) || s.is(Blocks.BLACKSTONE)
                || s.is(Blocks.TUFF) || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.OBSIDIAN)
                || s.is(ModBlocks.COOLING_LAVA_CRUST.get());
    }

    /**
     * A two or three block chimney of the mineral its own steam has laid down.
     *
     * @return whether it was built: it wants free air to stand in, and since FITTED_SPRINGS room of its own
     *         ({@link SteamVents#room})
     */
    public static boolean chimney(LevelAccessor level, BlockPos ground, RandomSource rng) {
        BlockState base = ModBlocks.STEAM_VENT.get().defaultBlockState()
                .setValue(SteamVentBlock.PART, SteamVentBlock.Part.BASE);
        BlockState neck = base.setValue(SteamVentBlock.PART, SteamVentBlock.Part.NECK);
        BlockState cap = base.setValue(SteamVentBlock.PART, SteamVentBlock.Part.CAP);

        boolean tall = rng.nextBoolean();
        // Room to stand up in? A chimney half buried in a hillside looks like a mistake.
        int need = tall ? 3 : 2;
        for (int i = 1; i <= need; i++) {
            if (!level.getBlockState(ground.above(i)).isAir()) return false;
        }
        if (SteamVents.on() && !SteamVents.room(level, ground, need)) return false;

        set(level, ground, base);
        if (tall) {
            set(level, ground.above(1), neck);
            set(level, ground.above(2), cap);
        } else {
            set(level, ground.above(1), cap);
        }
        return true;
    }

    private static void set(LevelAccessor level, BlockPos at, BlockState state) {
        level.setBlock(at, TfcCompat.translate(level, at, state), FLAGS);
    }
}
