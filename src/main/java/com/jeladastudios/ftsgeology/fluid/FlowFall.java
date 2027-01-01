// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.fluid;

/**
 * The fall the flowing texture of {@link MoltenLavaFluid} follows toward one side (round 394, round 2, T5), pure: the
 * fluid looks along each side up to {@link #REACH} blocks, past lava standing as high as its own, to the first change.
 * On a tread of a staircase, or down the middle of a channel of even depth, the neighbours stand as high, so the
 * texture stood still there and moved only at the lip of each step; looked at further off it runs down the whole flow,
 * weaker the further off the fall it follows.
 */
public final class FlowFall {

    /** Blocks along each side the fall is looked for over lava standing as high. */
    public static final int REACH = 3;
    /**
     * Blocks along each side the open edge of the sheet is looked for where the near look finds no fall (round 395,
     * reserve Y2): out on a wide flat sheet every neighbour within {@link #REACH} stands as high, so the texture stood
     * still over most of the run-out at the foot of a slope.
     */
    public static final int FAR = 12;
    /** What lies along a side: lava of the flow, room (air or a plant) with what lava lies under it, a wall. */
    public static final int SAME = 0, OPEN = 1, SHUT = 2;

    /** Blocks past the section being built that a render mod's copy of the world holds on each side (Embeddium's). */
    static final int SLICE_MARGIN = 2;

    private FlowFall() {
    }

    /**
     * Whether a world to look through, by its class's name, is a render mod's copy of one section and little round it
     * (round 406): any but the game's own classes. Past its margin such a copy answers air, and the walk to the
     * sheet's open edge took that air for the edge: lava lying still flowed toward its section's sides.
     */
    public static boolean slice(String className) {
        return !className.startsWith("net.minecraft.");
    }

    /** Whether coordinate {@code at} lies in the part such a copy holds of the section that {@code from} lies in. */
    public static boolean inSlice(int from, int at) {
        int low = (from >> 4) << 4;
        return at >= low - SLICE_MARGIN && at <= low + 15 + SLICE_MARGIN;
    }

    /**
     * The drop toward one side: the first of the {@code n} places looked at, nearest first, where lava stands at
     * another height than {@code own}, or where there is room, gives it, divided by how many blocks off it is; a
     * wall, or lava as high all the way, gives none. Room counts as lower by the whole height and by what the lava under
     * it lacks of a block, as vanilla's rule for flowing fluids does. Heights in blocks (an eighth is 0.125).
     */
    public static float drop(float own, int[] kind, float[] h, int n) {
        for (int k = 0; k < n; k++) {
            if (kind[k] == SHUT) return 0.0F;
            if (kind[k] == OPEN) return (own + (h[k] > 0.0F ? 1.0F - h[k] : 0.0F)) / (k + 1);
            if (Math.abs(own - h[k]) > 1.0E-3F) return (own - h[k]) / (k + 1);
        }
        return 0.0F;
    }

    /**
     * The pull toward one side's open edge, for a place whose near look found no fall: {@code at} is how many blocks
     * along the side, counting the first as 0, the first place that is not lava lies, walked over lava of any height,
     * and {@code kind} what it is. Room there pulls by one over the blocks to it, so the texture of a flat sheet runs
     * out toward its nearest open edge, the way a spreading sheet moves; a wall, or no end within {@link #FAR}, pulls
     * not at all.
     */
    public static float edge(int at, int kind) {
        if (kind != OPEN || at < 0 || at >= FAR) return 0.0F;
        return 1.0F / (at + 1);
    }
}
