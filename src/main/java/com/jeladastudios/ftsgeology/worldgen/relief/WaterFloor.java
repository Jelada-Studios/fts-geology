// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;

/**
 * How high a hollow may reach under a lake or a river in the relief world (WHOLE_WATERS). The game lays its lakes of
 * lava under the ground, each a bubble with air over the lava, at any height it likes, and looks only for water inside
 * the bubble itself: one came to lie two or three blocks under a lake's floor, and a player who dug sand from that floor
 * drained the lake into it. A lava tube goes by its depth under the ground, before any water stands in the lakes, and
 * did not see the bed it ran under either.
 *
 * <p>The answer is read off the river network's own numbers for the column, never off the blocks of another chunk, so
 * it is the same whichever chunk asks. The ravines and the game's own caves have a wider and softer rule of their own
 * ({@link RavineCover}).</p>
 */
public final class WaterFloor {

    /** The rock left between the top block of a bed and a hollow under it, in blocks. */
    public static final int ROCK = 6;
    /** How far past the water's edge the same is kept, in blocks: the bank a player digs from. */
    static final int SIDE = 3;
    /** How far a lake's bed is taken to lie under its water beside its shore, in blocks. */
    private static final int SHORE = 2;

    private WaterFloor() {}

    public static boolean on() {
        return Relief.active() && RiverNetwork.ready() && WorldgenRevision.has(WorldgenRevision.WHOLE_WATERS);
    }

    /** The highest block a hollow may take under a bed at the height {@code bed}, its top block lying just under that. */
    public static int under(double bed) {
        return (int) Math.floor(bed) - 2 - ROCK;
    }

    /**
     * The highest block a hollow may take at a column, or {@link Integer#MAX_VALUE} where no lake, river or old bend's
     * water lies over it or beside it.
     */
    public static int ceiling(int x, int z) {
        double bed = Double.MAX_VALUE;
        RiverNetwork.At a = RiverNetwork.at(x, z);
        if (a.distance() != Double.MAX_VALUE && !a.sunk()) {
            if (a.lake()) bed = Math.min(a.floor(), a.water() - 1);
            else if (a.distance() <= a.halfWidth() + SIDE) bed = Math.min(Math.min(a.bed(), a.water() - 1), a.floor());
            // The noise on the ground leaves a lake's floor lower than drawn in places.
            if (bed != Double.MAX_VALUE) bed = Math.min(bed, ReliefChunkGenerator.top(x, z) + 1);
        }
        if (!a.lake()) {
            double[] w = RiverNetwork.lakeBeside(x, z, SIDE);
            if (w != null) bed = Math.min(bed, w[1] - SHORE);
        }
        int left = RiverNetwork.oxbowWater(x, z);
        if (left != Integer.MIN_VALUE) bed = Math.min(bed, Math.min(left - SHORE, ReliefChunkGenerator.top(x, z) + 1));
        return bed == Double.MAX_VALUE ? Integer.MAX_VALUE : under(bed);
    }

    /** How far under its place a lava lake's bubble starts, and how wide and tall it may be: the game's own, in blocks. */
    private static final int LAKE_DOWN = 4, LAKE_WIDE = 16, LAKE_TALL = 8;
    /** The columns of a lava lake's square the water over it is looked for at, one in this many blocks. */
    private static final int LAKE_STEP = 3;
    /** How far under its first column's ground a lava lake lies for no pool to be looked for: swamps are level ground, in blocks. */
    private static final int POOL_FAR = 24;

    /**
     * Whether a lava lake the game is about to lay at a place would come nearer to the bed of a lake or a river over it
     * than {@link #ROCK} blocks, or open into its bank, or lie as near under a swamp's pool. Nothing of the world is read, so it is laid or left out whatever
     * order the chunks are made in.
     */
    public static boolean overLavaLake(net.minecraft.world.level.WorldGenLevel level, net.minecraft.world.level.chunk.ChunkGenerator generator,
                                       net.minecraft.core.BlockPos origin) {
        if (!(generator instanceof ReliefChunkGenerator) || !on()) return false;
        int top = origin.getY() - LAKE_DOWN + LAKE_TALL - 1;
        for (int dx = 0; dx < LAKE_WIDE; dx += LAKE_STEP) {
            for (int dz = 0; dz < LAKE_WIDE; dz += LAKE_STEP) {
                if (top > ceiling(origin.getX() + dx, origin.getZ() + dz)) return true;
            }
        }
        // The pools are a few blocks wide, so every column is asked, by the ground's height first: most lava lies far deeper.
        for (int dx = 0; dx < LAKE_WIDE; dx++) {
            for (int dz = 0; dz < LAKE_WIDE; dz++) {
                int x = origin.getX() + dx, z = origin.getZ() + dz, ground = ReliefChunkGenerator.top(x, z);
                if (dx == 0 && dz == 0 && top < under(ground) - POOL_FAR) return false;
                if (top > under(ground) && SwampPools.may(level, x, z, ground)) return true;
            }
        }
        return false;
    }

    /**
     * Lowers a passage's course under the ceilings over it: {@code y} the height of its middle at each step, {@code most}
     * the highest that middle may lie there ({@link Integer#MAX_VALUE} for anywhere). Where a step comes down, the steps
     * on both sides of it come down too, so the course never falls or climbs more than {@code slope} blocks a step more
     * than it did.
     */
    static void sink(double[] y, int[] most, double slope) {
        double down = 0;
        double[] by = new double[y.length];
        for (int t = 0; t < y.length; t++) {
            down = Math.max(Math.max(0, down - slope), most[t] == Integer.MAX_VALUE ? 0 : y[t] - most[t]);
            by[t] = down;
        }
        down = 0;
        for (int t = y.length - 1; t >= 0; t--) {
            down = Math.max(Math.max(0, down - slope), by[t]);
            y[t] -= down;
        }
    }

    /**
     * Takes a passage under the lakes and rivers it crosses, bored {@code reach} blocks to each side of its middle and
     * {@code up} over it: the ceilings are asked over its middle and both its sides.
     */
    public static void sink(double[] y, int[] xs, int[] zs, boolean[] sky, int reach, int up, double slope) {
        int[] most = new int[y.length];
        for (int t = 0; t < y.length; t++) {
            int c = Integer.MAX_VALUE;
            for (int ox = -1; ox <= 1; ox++) {
                for (int oz = -1; oz <= 1; oz++) c = Math.min(c, ceiling(xs[t] + ox * reach, zs[t] + oz * reach));
            }
            most[t] = c == Integer.MAX_VALUE ? c : c - up;
            // Nor does its roof fall in under water.
            if (c != Integer.MAX_VALUE) sky[t] = false;
        }
        sink(y, most, slope);
    }
}
