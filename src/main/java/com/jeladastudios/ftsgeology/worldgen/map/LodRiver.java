// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.map;

/**
 * Where a river's water stands, far off, by the river water fill's own rule (RiverWater): a column by a river holds its
 * water where the channel's floor there lies at least half a block under the water's top block. The floor is flat
 * across the bed and climbs two blocks a block up the sides, so the water reaches past the bed's edge until the floor
 * comes up to it.
 *
 * <p>The terrain map once drew a river's water at the samples in its flat bed alone, and between samples took the
 * water of any neighbour standing over the blended ground. In the mountains that made a river's banks wet a block or
 * two too far wherever a neighbour sample upstream stood higher, and left the water short where the bed ran between
 * samples (round 333). The floor itself is no line between samples -- flat over the bed, steep past it -- and read
 * straight between a sample in the bed and one on the bank it stood too high, and the water too narrow. What is read
 * between samples is how far past the bed's edge each lies, the bed and the water's top; the floor is worked out from
 * them at the column.</p>
 */
final class LodRiver {

    private LodRiver() {}

    /** How steeply a channel's sides climb past its flat bed, blocks a block (RiverPieces.WALL). */
    static final double WALL = 2.0;

    /**
     * The channel's floor at a column {@code edge} blocks past the edge of its flat bed (negative inside it), as the
     * channel is cut (RiverNetwork.At.flatFloor): flat across the bed, then up the sides.
     */
    static double floor(double bed, double edge) {
        return bed + WALL * Math.max(0.0, edge);
    }

    /** Whether a channel floor of {@code floor} holds water whose top is at {@code water}. */
    static boolean holds(double floor, double water) {
        return floor <= Math.floor(water) - 0.5;
    }

    /**
     * How far past its bed's edge a column of the far view lies that stands for {@code step} blocks a side, for its water:
     * {@code edge} itself where a column is a block. Coarser, a river narrower than the columns fell between most of them
     * and was a row of blue dots: nearly as wide as a column it is drawn at least as wide as keeps it whole, and narrower
     * than {@link #LEAST} of one it is left out. {@code half} is half its bed's width (NaN where not known).
     */
    static double seen(double edge, double half, double bed, double water, int step) {
        if (step <= 1 || Double.isNaN(half)) return edge;
        double wet = half + (Math.floor(water) - 0.5 - bed) / WALL;
        if (2.0 * wet < LEAST * step) return Double.POSITIVE_INFINITY;
        return edge - Math.max(0.0, WHOLE * step - wet);
    }

    /** Whether a column {@code step} blocks a side may be drawn wet by {@link #seen} at all, so far past the bed's edge. */
    static boolean near(double edge, double bed, double water, int step) {
        return edge - WHOLE * step <= (water - bed) / WALL;
    }

    /** How far past the bed's edge, read between the samples, no river runs between them that they do not show themselves. */
    static final double NARROW = MapTile.STEP * 1.5;

    /** The least share of a column's side a river must be wide to be drawn, and the half width, in columns, that keeps it whole. */
    private static final double LEAST = 0.75, WHOLE = 0.55;

    /** The surface of a river's bed under {@code depth} blocks of water, as the map draws any bed: sand, gravel when deep. */
    static String bed(int depth) {
        return depth > 6 ? "minecraft:gravel" : "minecraft:sand";
    }
}
