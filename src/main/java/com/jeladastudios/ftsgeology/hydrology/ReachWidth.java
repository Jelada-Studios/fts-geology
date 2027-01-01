// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.util.ValueNoise;

/**
 * A river's width along its course (RIVER_REACHES, round 308). The network lays a river's width once a length, twenty
 * blocks of it at the normal world's layout, and holds the change from one length to the next down hard, so a river ran
 * between two ruled lines for hundreds of blocks: its width only ever changed where a tributary came in. A real river
 * is not like that. Measured along one, its width wanders a tenth to two fifths either way of its mean, in humps a few
 * of its own widths long, and its two banks are uneven on their own a little besides. The narrow stretches are the deep
 * pools and the wide ones the shallow riffles (Richards 1976), not the other way round.
 *
 * <p>So the width a column is told is the network's width times a factor that wanders slowly along the river, read at
 * the river's middle beside the column (the same for both banks), plus a quarter of a block of each bank's own
 * unevenness. The factor stays within a fifth narrower and a quarter wider, and never more than three blocks either way
 * in the relief world; a stream under a block and a half either side keeps its width, as it is a rill in the meadow,
 * not a river. Near another river, a join, a lake's way or a pond the wander fades out, so two rivers' edges meet as
 * the network laid them. The lengths, their water, their width and the river's course are untouched: only which
 * columns at the river's edge are wet changes.</p>
 *
 * <p>The sizes of the humps are fixed, a small one for a stream and a large one for a broad river blended by its width:
 * a size worked out from the width itself would slide the whole noise along the river wherever the width changed. Pure
 * numbers here; {@code RiverNetwork.look} finds the river's middle beside a column and how near other water is.</p>
 */
final class ReachWidth {
    private ReachWidth() {}

    /** No wander on a stream narrower than FROM_HALF either side, all of it from FROM_HALF + OVER_HALF (times the world's width). */
    static final double FROM_HALF = 0.6, OVER_HALF = 0.6;
    /**
     * The size of the humps along the river, blocks (times the world's width): SMALL for a stream, LARGE for a broad
     * river, blended by its half width from SCALE_FROM over SCALE_OVER more (times the world's width).
     */
    static final double SCALE_SMALL = 16.0, SCALE_LARGE = 40.0;
    static final double SCALE_FROM = 1.6, SCALE_OVER = 2.4;
    /**
     * The factor on the half width: e to the SPREAD times the noise (-1 to 1, its spread about 0.43), held between
     * NARROW_MOST and WIDE_MOST and never more than BLOCKS_MOST blocks (times the world's width) either way.
     */
    static final double SPREAD = 0.40, NARROW_MOST = 0.80, WIDE_MOST = 1.25, BLOCKS_MOST = 1.2;
    /** Each bank's own unevenness, blocks (not times the world's width), in humps EDGE_SCALE across (times the world's width). */
    static final double EDGE_ROUGH = 0.25, EDGE_SCALE = 8.0;
    /**
     * Near another river, a join or a pond the wander fades: none APART past its edge, all of it APART_OVER further
     * (times the world's width). Lengths further than APART_LOOK past their own edge need not be listed.
     */
    static final double APART = 2.0, APART_OVER = 4.0, APART_LOOK = APART + APART_OVER;
    /**
     * Toward lengths that are not the river's own course (a river joining, a lake's way in or out, a lake's disc): the
     * share of the column's weight on the river's own lengths at which the wander begins, all of it CHANNEL_OVER more.
     */
    static final double CHANNEL_FROM = 0.5, CHANNEL_OVER = 0.4;
    /** Never wider than the widest a length can be laid (times the world's width): inside what the network reads. */
    static final double HALF_MOST = RiverPieces.HALF_GROWN * RiverPieces.POOL_WIDE;
    /** Never narrower than the network's own narrowest stream, blocks either side (a river already narrower keeps its own). */
    static final double HALF_LEAST = 0.75;
    /**
     * The shaped bed deepens where the river is narrowed and shoals where it is widened (the pools and the riffles), by
     * this share of the change, between DEEP_LEAST and DEEP_MOST of the reach's own mean depth.
     */
    static final double POOL_DEEPEN = 1.0, DEEP_LEAST = 0.75, DEEP_MOST = 1.4;

    /**
     * The factor along the river at its middle ({@code fx}, {@code fz}), for a river {@code hw} blocks either side, in a
     * world {@code h} times the normal's width. The same for every column whose river's middle is that point.
     */
    static double factor(double fx, double fz, double hw, double h) {
        int x = (int) Math.floor(fx), z = (int) Math.floor(fz);
        double u = BedProfile.smooth((hw - SCALE_FROM * h) / (SCALE_OVER * h));
        double n = (1.0 - u) * ValueNoise.noise(x + 5113, z - 9029, SCALE_SMALL * h)
                + u * ValueNoise.noise(x - 2711, z + 6151, SCALE_LARGE * h);
        return BedProfile.clamp(Math.exp(SPREAD * n), NARROW_MOST, WIDE_MOST);
    }

    /** One bank's own unevenness at a column, blocks: EDGE_ROUGH times the noise there. */
    static double edge(int cx, int cz, double h) {
        return EDGE_ROUGH * ValueNoise.noise(cx - 433, cz + 1777, EDGE_SCALE * h);
    }

    /**
     * The half width at a column ({@code cx}, {@code cz}) whose river's middle beside it is ({@code fx}, {@code fz}):
     * the network's {@code hw}, varied along the river, the variation taken {@code fade} (0 none, 1 all) of the way.
     */
    static double half(double hw, double fx, double fz, int cx, int cz, double fade, double h) {
        double a = BedProfile.smooth((hw - FROM_HALF * h) / (OVER_HALF * h)) * fade;
        if (a <= 0) return hw;
        double d = BedProfile.clamp(hw * (factor(fx, fz, hw, h) - 1.0), -BLOCKS_MOST * h, BLOCKS_MOST * h);
        d += edge(cx, cz, h);
        return BedProfile.clamp(hw + a * d, Math.min(hw, HALF_LEAST), HALF_MOST * h);
    }

    /**
     * Whether a river {@code trend} blocks either side, as the network laid it, wanders at all: {@link #half} gives a
     * narrower one back as it is, whatever the fade, so nothing else of the wander need be worked out for it.
     */
    static boolean wanders(double trend, double h) {
        return trend > FROM_HALF * h;
    }

    /**
     * Where a drawn lake's edge is taken to be for the wander, blocks past its nearest grid point under water: for a lake
     * standing well over the river ({@code higher}), the far side of the rim the river's wall is kept off within
     * ({@code keep} and half a grid step, as {@code RiverNetwork.besideHigherLake} reads it); for any other, a grid step
     * in from that point, never past the water's own edge.
     */
    static double lakeEdge(int grid, boolean higher, double keep) {
        return higher ? keep + grid * 0.5 : grid;
    }

    /**
     * How far past a drawn lake's edge ({@link #lakeEdge}) a column {@code toWater} blocks from its nearest grid point
     * under water stands, for {@link #apartFade}: none on a higher lake's rim, so the width there is the network's.
     */
    static double lakeApart(double toWater, int grid, boolean higher, double keep) {
        if (toWater == Double.MAX_VALUE) return Double.MAX_VALUE;
        return Math.max(0.0, toWater - lakeEdge(grid, higher, keep));
    }

    /** How much of the wander is left with another river or pond {@code apart} blocks past its edge (MAX_VALUE for none). */
    static double apartFade(double apart, double h) {
        return apart == Double.MAX_VALUE ? 1.0 : BedProfile.smooth((apart - APART * h) / (APART_OVER * h));
    }

    /** How much of the wander is left with {@code share} of the column's weight on the river's own course. */
    static double channelFade(double share) {
        return BedProfile.smooth((share - CHANNEL_FROM) / CHANNEL_OVER);
    }

    /**
     * The mean depth the shaped bed is laid for where the river is {@code hw} either side and the network laid it
     * {@code trend}: deeper on a narrowed stretch, shallower on a widened one; {@code mean} itself where the two agree.
     */
    static double depth(double mean, double trend, double hw) {
        if (trend == hw || hw <= 0) return mean;
        return mean * BedProfile.clamp(1.0 + POOL_DEEPEN * (trend / hw - 1.0), DEEP_LEAST, DEEP_MOST);
    }
}
