// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.util.ColumnCache;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.RawGround;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Where the groundwater is.
 *
 * <p>The water table is a subdued replica of the topography: it rises under hills and falls under
 * valleys, with far less relief. Where it wants to stand above the local ground the water comes out
 * as a spring, so springs land on valley floors and at the foot of scarps. How far below the land it
 * sits is a climate reading: a couple of blocks in a rainforest, tens in a desert.</p>
 *
 * <p>Pure maths, like {@link com.jeladastudios.ftsgeology.tectonics.TectonicMap}: the regional
 * surface comes from the chunk generator's base height, which loads nothing.</p>
 */
public final class WaterTable {

    private WaterTable() {}

    /**
     * A groundwater reading for one column.
     *
     * @param head         Y the water surface WANTS to be at, before the land gets in the way.
     *                     Above {@code localSurface} this is what drives a spring.
     * @param tableY       Y the water actually sits at: {@code head} capped at the land surface.
     * @param localSurface generator surface height of this column.
     * @param regional     mean surface height over the ring - what recharges the aquifer.
     * @param base         lowest surface height on the ring - the drain the water runs to.
     * @param unsaturated  thickness of dry ground above the table, in blocks, from the climate.
     */
    public record Sample(int head, int tableY, int localSurface, int regional, int base,
                         int unsaturated) {

        /**
         * True where the water surface stands at or above the land: a spring line. Ground at or
         * below sea level is excluded, since the table there is just the sea.
         */
        public boolean isSpringLine(int seaLevel) {
            return localSurface > seaLevel && head >= localSurface;
        }

        /** Blocks of dry ground between the surface and the water. What a well has to be dug. */
        public int depthToWater() {
            return Math.max(0, localSurface - tableY);
        }
    }

    // === Public API =========================================================

    /**
     * The groundwater picture for a column. Never returns null; if the generator cannot answer,
     * falls back to a flat table at sea level, which is what a world with no relief would have.
     */
    public static Sample sample(ServerLevel level, int blockX, int blockZ) {
        int sea = level.getSeaLevel();
        // Switched off, the world behaves as if it had no groundwater model at all: a flat table at
        // sea level, no spring lines anywhere, and every caller falls back to its older rule.
        if (!GeyserConfig.WATER_TABLE_ENABLED.get()) return new Sample(sea, sea, sea, sea, sea, 0);
        try {
            ServerChunkCache chunkSource = level.getChunkSource();

            int local = heightAt(chunkSource, level, blockX, blockZ);
            if (local == UNKNOWN) {
                incomplete();
                return new Sample(sea, sea, sea, sea, sea, 0);
            }

            // Eight neighbours on a ring, plus this column. The MEAN of them is what recharges the
            // aquifer - the land rain falls on. The MINIMUM is the drain it runs to. The offsets are whole
            // lattice steps, so each of them is a point some other sample reads as its own middle.
            int sum = local, base = local, count = 1;
            for (int[] o : RING) {
                int h = heightAt(chunkSource, level, blockX + o[0] * GRID, blockZ + o[1] * GRID);
                if (h == UNKNOWN) {
                    incomplete();
                    continue;
                }
                sum += h;
                count++;
                base = Math.min(base, h);
            }
            int regional = Math.round(sum / (float) count);

            int unsaturated = unsaturatedThickness(chunkSource, level, blockX, blockZ, local);

            // The table rises from the local drain towards the recharge area, damped: a subdued
            // replica of the land. The datum is the drain, not sea level, since a plateau discharges
            // to the valley beside it.
            double subdual = GeyserConfig.WATER_TABLE_SUBDUAL.get();
            int head = (int) Math.round(base + (regional - base) * subdual) - unsaturated;

            // Only a coastal aquifer is held at sea level. Inland the table may drop below the valley
            // floor, which is what a dry valley is.
            if (base < sea) head = Math.max(head, sea);
            head = Math.max(head, level.getMinBuildHeight() + 1);

            // Water cannot stand above the land. Where it wants to, it comes out instead - which is
            // what isSpringLine() reads off the uncapped head.
            int tableY = Math.min(head, local);

            return new Sample(head, tableY, local, regional, base, unsaturated);
        } catch (Throwable t) {
            return new Sample(sea, sea, sea, sea, sea, 0);
        }
    }

    /**
     * Cached {@link #sample}, on the {@link #GRID} lattice.
     *
     * <p>A sample costs a stack of generator height lookups and each of those runs a whole noise column, so
     * anything that walks a chunk calls this one. It was three quarters of everything the mod spent on the
     * server thread in the twenty-second round and still two per cent of it in the twenty-fourth, and the
     * spark said why: the ring cost five times the column in the middle. The two were kept on different
     * grids, so a ring point was never any other sample's middle and nothing was read once. Now every height
     * lands on one lattice and is kept there.</p>
     */
    public static Sample sampleCached(ServerLevel level, int blockX, int blockZ) {
        int gx = blockX & ~(GRID - 1), gz = blockZ & ~(GRID - 1);
        long key = ColumnCache.key(gx, gz);
        Sample hit = CACHE.get(key);
        PROVISIONAL.get()[1] = false;
        if (hit != null) return hit;
        PROVISIONAL.get()[0] = false;
        Sample s = sample(level, gx, gz);
        // Read off the coarse ground where a tile was not built yet, or with ground of it not loaded: answered, not kept,
        // so a later question reads it right.
        if (!PROVISIONAL.get()[0]) CACHE.put(key, s);
        return s;
    }

    /**
     * Whether every height a sample here reads is the relief world's own ground tile, in worlds made since
     * SEEDED_SITES; the missing tiles are built off the server's thread meanwhile, and the caller comes back. On the
     * server's thread a sample reads the coarse ground wherever a tile has dropped out of the cache, so a spring
     * decided there came out on one ground one time and on the other the next.
     */
    public static boolean groundReady(ServerLevel level, int blockX, int blockZ) {
        if (!RawGround.relief() || !GeologyWorld.isOwn(level) || !com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision
                .has(com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SEEDED_SITES)) return true;
        int gx = blockX & ~(GRID - 1), gz = blockZ & ~(GRID - 1);
        boolean ready = tileReady(gx, gz);
        for (int[] o : RING) ready &= tileReady(gx + o[0] * GRID, gz + o[1] * GRID);
        return ready;
    }

    private static final java.util.Set<Long> BUILDING = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static boolean tileReady(int x, int z) {
        if (!Double.isNaN(com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.groundIfTiled(x, z))) return true;
        int shift = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.SHIFT;
        long key = ColumnCache.key(x >> shift, z >> shift);
        if (BUILDING.add(key)) {
            net.minecraft.Util.backgroundExecutor().execute(() -> {
                try {
                    com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.tileAt(x, z);
                } finally {
                    BUILDING.remove(key);
                }
            });
        }
        return false;
    }

    /**
     * Set while a sample is worked out if any height of it was the coarse ground's (see {@link #surfaceAt}), or missing;
     * and, second, if one was missing.
     */
    private static final ThreadLocal<boolean[]> PROVISIONAL = ThreadLocal.withInitial(() -> new boolean[2]);

    private static void incomplete() {
        boolean[] p = PROVISIONAL.get();
        p[0] = true;
        p[1] = true;
    }

    /** Whether the last answer given on this thread was worked out without some of the ground round it, not loaded then. */
    public static boolean lastIncomplete() {
        return PROVISIONAL.get()[1];
    }

    /** Y of the water table, capped at the land. Shorthand for {@code sampleCached(..).tableY()}. */
    public static int tableY(ServerLevel level, int blockX, int blockZ) {
        return sampleCached(level, blockX, blockZ).tableY();
    }

    /**
     * As {@link #tableY}, for the server thread with a deadline: a column whose sample is not worked out yet is worked
     * out only while there is time left, and otherwise answered with {@link Integer#MIN_VALUE}. A sample reads the
     * generator's heights round it; in ground nobody had asked about, a quake's look over one chunk's slopes asked for
     * enough of them to hold the server for two seconds.
     */
    public static int tableYBefore(ServerLevel level, int blockX, int blockZ, long deadline) {
        Sample hit = CACHE.get(ColumnCache.key(blockX & ~(GRID - 1), blockZ & ~(GRID - 1)));
        if (hit != null) {
            PROVISIONAL.get()[1] = false;
            return hit.tableY();
        }
        if (System.nanoTime() > deadline) return Integer.MIN_VALUE;
        return sampleCached(level, blockX, blockZ).tableY();
    }

    /** True where groundwater reaches the surface and would discharge. */
    public static boolean isSpringLine(ServerLevel level, int blockX, int blockZ) {
        return sampleCached(level, blockX, blockZ).isSpringLine(level.getSeaLevel());
    }

    /** Dropped alongside the other tectonic caches when a server stops. */
    public static void clearCache() {
        CACHE.clear();
        HEIGHTS.clear();
    }

    // === Internals ==========================================================

    /** Blocks between the points any height is read on, samples included. */
    private static final int GRID = 32;

    /**
     * The ring, in lattice steps: four on the axes at three steps out (96 blocks), four on the diagonals at two.
     *
     * <p>Measured when the ring was first drawn: at 32 blocks it never leaves a valley and no springs appear;
     * at 96 it spans a Terralith valley while ignoring single hills.</p>
     */
    private static final int[][] RING = {
            {3, 0}, {-3, 0}, {0, 3}, {0, -3},
            {2, 2}, {2, -2}, {-2, 2}, {-2, -2}};

    /** Fixed tables, not maps that empty themselves when they fill: a distant-horizon mod fills them all day. */
    private static final ColumnCache<Sample> CACHE = new ColumnCache<>(14);
    private static final ColumnCache<int[]> HEIGHTS = new ColumnCache<>(16);

    /** Counted so this class's cost can be read off a run: it was three quarters of the mod's tick. */
    private static final java.util.concurrent.atomic.LongAdder COLUMNS =
            new java.util.concurrent.atomic.LongAdder();

    /** How many whole noise columns the groundwater model has asked the generator for. */
    public static long noiseColumns() {
        return COLUMNS.sum();
    }

    /**
     * Generator surface height, answered without loading or generating the chunk.
     *
     * <p>In the mod's own world types the ground is read off the raw offset instead, the same pure function the rivers
     * are traced down. A base-height query builds a whole noise chunk for one column -- the spark put seven tenths of
     * this class's cost in that constructor alone -- and the groundwater is a blunt regional field that has no use for
     * the few blocks of three-dimensional noise the full query adds.</p>
     */
    private static int surfaceAt(ServerChunkCache chunkSource, ServerLevel level, int x, int z) {
        if (RawGround.ready() && GeologyWorld.isOwn(level)) {
            // The relief world: the ground's own tile where it is built (the chunks round a player have built theirs),
            // and on the server's thread, where it is not, the coarse ground for now, not kept. Asked exactly, every
            // column built a valley tile with its drainage there (round 174's spark: three and a half per cent).
            // Off it the same tile is built, so every thread reads one ground and the table is the same whoever asks first.
            if (RawGround.relief()) {
                double g = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.groundIfTiled(x, z);
                if (!Double.isNaN(g)) return (int) Math.floor(g) + 1;
                if (level.getServer().isSameThread()) {
                    PROVISIONAL.get()[0] = true;
                    return (int) Math.floor(RawGround.coarseAt(x, z)) + 1;
                }
                return (int) Math.floor(com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.tileAt(x, z).heightAt(x, z)) + 1;
            }
            return (int) Math.floor(RawGround.heightAt(x, z)) + 1;
        }
        // Another mod's world, asked on the server's own thread (the soil water does every tick): only what is loaded.
        // Its generator's base height can take seconds where it has to work the ground out first, and with
        // cgputerrain's it held the tick until it had (its port notes, 2026-10-15).
        if (level.getServer().isSameThread()) {
            net.minecraft.world.level.chunk.LevelChunk chunk = chunkSource.getChunkNow(x >> 4, z >> 4);
            return chunk == null ? UNKNOWN : chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15) + 1;
        }
        COLUMNS.increment();
        return chunkSource.getGenerator().getBaseHeight(
                x, z, Heightmap.Types.WORLD_SURFACE_WG, level, chunkSource.randomState());
    }

    /**
     * A height on the lattice, read once and kept. Both the middle of a sample and the ring it averages come
     * through here, which is the point of it: the water table is a blunt regional field by its own definition,
     * so reading it on one coarse lattice costs a chunk a quarter of a noise column instead of six, and a point
     * read for one sample's ring is the next sample's middle already answered.
     */
    private static int heightAt(ServerChunkCache chunkSource, ServerLevel level, int x, int z) {
        int gx = Math.floorDiv(x, GRID) * GRID;
        int gz = Math.floorDiv(z, GRID) * GRID;
        long key = ColumnCache.key(gx, gz);
        int[] hit = HEIGHTS.get(key);
        if (hit != null) return hit[0];
        boolean was = PROVISIONAL.get()[0];
        PROVISIONAL.get()[0] = false;
        int h = surfaceAt(chunkSource, level, gx, gz);
        boolean coarse = PROVISIONAL.get()[0];
        PROVISIONAL.get()[0] = was || coarse;
        if (h != UNKNOWN && !coarse) HEIGHTS.put(key, new int[]{h});
        return h;
    }

    /** A column not loaded in another mod's world, asked on the server's thread: left out, not guessed. */
    private static final int UNKNOWN = Integer.MIN_VALUE;

    /**
     * Thickness of dry ground above the table, from biome temperature and rainfall, so it matches
     * the landscape a player sees.
     */
    private static int unsaturatedThickness(ServerChunkCache chunkSource, ServerLevel level,
                                            int x, int z, int surface) {
        int temperate = GeyserConfig.WATER_TABLE_DEPTH_TEMPERATE.get();
        try {
            Climate.Sampler sampler = chunkSource.randomState().sampler();
            BiomeSource biomes = chunkSource.getGenerator().getBiomeSource();
            int sampleY = Math.max(surface - 2, level.getSeaLevel());
            Holder<Biome> holder = biomes.getNoiseBiome(
                    QuartPos.fromBlock(x), QuartPos.fromBlock(sampleY), QuartPos.fromBlock(z),
                    sampler);
            Biome biome = holder.value();

            int arid = GeyserConfig.WATER_TABLE_DEPTH_ARID.get();
            int humid = GeyserConfig.WATER_TABLE_DEPTH_HUMID.get();

            // No rainfall at all is the desert case: nothing recharges the aquifer from above, so
            // the table sits far down and springs are rare enough to be landmarks.
            if (!biome.hasPrecipitation()) {
                // Hot deserts are the deepest; cold dry ground (peaks, tundra) far less so, because
                // there is little evaporation to take the meltwater away again.
                return biome.getBaseTemperature() >= 1.0F ? arid : temperate;
            }

            // With rainfall, warmth decides how much of it stays: a jungle keeps its water at the
            // surface, a temperate wood drains steadily, a frozen biome is somewhere between.
            float t = biome.getBaseTemperature();
            double warmth = Mth.clamp((t - 0.3) / 0.7, 0.0, 1.0);
            return (int) Math.round(temperate + (humid - temperate) * warmth);
        } catch (Throwable ignored) {
            return temperate;
        }
    }
}
