// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

/**
 * How a river's bed and a lake's meet under the water, and how a river's bed comes up to its banks (MEETING_BEDS). The
 * two beds are worked out apart: the river's across its channel ({@link BedProfile}), the lake's by its shore
 * ({@link LakeShelf}). Beside a lake the river's bed was left flat, a tub four blocks deep with upright sides; the lake
 * began at its own shore's wading depth right across the mouth; and where the river's course went on under the lake it
 * was dug there at its full depth. Each of the three met the next in a straight wall.
 *
 * <p>Here all three are one shape. Toward a lake, over the last {@link #REACH} blocks to its shore, the river's bed goes
 * over into the round bed a mouth has at the shore ({@link RiverPieces#mouthDepth}), and that same bed runs on under the
 * lake, a block shallower for every few blocks out, until the lake's own floor is the deeper one. Everywhere along a
 * river wide enough for it the floor falls away from the water's edge as a slope and not as a wall.</p>
 *
 * <p>Only the ground under the water changes: every column that held water holds it still, a block of it at the least,
 * and no other column does. Pure numbers here; {@code RiverNetwork} reads them for one column at a time.</p>
 */
final class MeetingBeds {

    private MeetingBeds() {}

    /** From how far off a lake's shore a river's bed begins to go over into its mouth's, blocks. */
    static final double REACH = 38.0;
    /** Waters whose levels differ by no more than this meet; a river running lower or higher beside a lake is not in it. */
    static final double LEVEL = 1.0;
    /** How deep the water is at its very edge, and how much deeper for each block in from there: a slope, not a wall. */
    static final double EDGE = 0.5, SLOPE = 0.75;
    /** A stream narrower than this from its middle to the water's edge has no room for the slope; it has it in full SIDE_OVER wider. */
    static final double SIDE_FROM = 2.5, SIDE_OVER = 3.0;
    /** The least depth the slope leaves in a channel's middle: a boat's. */
    static final double BOAT = 2.0;

    /** How far a river's bed has gone over into its mouth's {@code out} blocks from the lake's shore: 1 at the shore, 0 from REACH on. */
    static double share(double out) {
        return 1.0 - BedProfile.smooth(out / REACH);
    }

    /**
     * The depth of a river's bed that is {@code depth} deep by its own profile and {@code mean} deep as it was laid,
     * {@code in} blocks in from the water's edge of a channel {@code wet} blocks from its middle to that edge, where
     * {@code share} of it is its mouth's. In the channel's middle, and in the boat's way ({@code way} blocks
     * past its side), a boat's depth is left, sloping up from there as the sides do.
     */
    static double depth(double depth, double mean, double in, double wet, double share, double way) {
        double q = Math.max(0.0, Math.min(wet, in));
        if (share > 0.0) depth += (RiverPieces.mouthDepth(mean, 1.0 - q / wet, 0.0) - depth) * share;
        double room = BedProfile.smooth((wet - SIDE_FROM) / SIDE_OVER);
        double slope = Math.max(EDGE + SLOPE * q, Math.min(BOAT, mean) - SLOPE * Math.max(0.0, Math.min(way, wet - 1.0 - q)));
        return depth > slope ? depth + (slope - depth) * room : depth;
    }

    /**
     * The depth of a bed laid flat {@code depth} deep, with the slope of its sides alone laid on it ({@link #depth}): what
     * the far view draws between its samples, which knows neither the river's own profile nor a lake's share there.
     */
    static double sloped(double depth, double in, double wet) {
        double q = Math.max(0.0, Math.min(wet, in)), slope = EDGE + SLOPE * q;
        return depth > slope ? depth + (slope - depth) * BedProfile.smooth((wet - SIDE_FROM) / SIDE_OVER) : depth;
    }

    /**
     * How far in from the water's edge a column stands: from the edge of the channel it is nearest to, {@code own} blocks
     * inside the flat of its bed, or, where two channels run together, of the one it stands deepest in, {@code other}
     * blocks inside that one's ({@code wall} blocks lie between a bed's flat and the water's edge). So no ridge is left
     * between two rivers that join.
     */
    static double in(double own, double other, double wall) {
        return Math.max(own, other) + wall;
    }
}
