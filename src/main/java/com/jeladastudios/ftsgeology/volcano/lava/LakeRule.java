// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import com.jeladastudios.ftsgeology.volcano.VolcanoActivity;

/**
 * What becomes of a crater's lava lake once its vent stops (round 395, the owner's first point), with nothing of the
 * game in it, so that it can be tested on its own. Lava in a crater leaves the general cooling rule
 * ({@link PondRule}, {@link ShowRule}): the lake is the volcano's, and goes by how alive the volcano is.
 *
 * <ul>
 * <li><b>Active</b> ({@link #MOLTEN}): the lake stays molten for good, as Erta Ale's and Nyiragongo's have for
 *     decades: a hot face, a ring of crust at its shore, plates of crust drifting slowly across it ({@link LakeLook}),
 *     and its light.</li>
 * <li><b>Dormant</b> ({@link #LID}): the lake crusts over slowly into a lid, from its shore inwards, in about
 *     {@link #LID_DAYS} game days; the melt stays under it. When the volcano wakes, the new flow's gas and rising lava
 *     blow the lid apart (the lid rule, {@link LidRule}) and the lava rises in the crater again.</li>
 * <li><b>Extinct</b> ({@link #SETS}): no lake is kept; the crater's lava sets as any pond does.</li>
 * </ul>
 *
 * <p>A crater no volcano answers for (a hollow a command poured lava into) goes by its seed: about one in five keeps a
 * molten lake ({@link LakeLook#permanent}), the rest crust over into a lid.</p>
 */
public final class LakeRule {

    private LakeRule() {}

    /** The lake's fates: stays molten, crusts into a lid, sets. */
    public static final byte MOLTEN = 0, LID = 1, SETS = 2;
    /** Game days a dormant volcano's lake takes to crust over from shore to middle. */
    public static final double LID_DAYS = 1.0;
    /** Game ticks in a day. */
    static final double DAY_TICKS = 24000.0;
    /**
     * How far a dome's lid has closed as it rises (round 399, {@code EruptionLava.Crater#DOME}): a dome is stiff lava
     * crusted over almost at once, so its lake starts under a lid this far closed, only its middle open, and closes the
     * rest over the next five game hours or so.
     */
    public static final double DOME_SHARE = 0.8;

    /** The age, game ticks, a dome's lake is given so that its lid has closed over {@link #DOME_SHARE} of it. */
    public static long domeAge() {
        return Math.round(DOME_SHARE * LID_DAYS * DAY_TICKS);
    }

    /** The fate of a crater's lake by its volcano's activity; {@code null}: no volcano, by the crater's seed. */
    public static byte fate(VolcanoActivity activity, boolean seededMolten) {
        if (activity == null) return seededMolten ? MOLTEN : LID;
        return switch (activity) {
            case ACTIVE -> MOLTEN;
            case DORMANT -> LID;
            case EXTINCT -> SETS;
        };
    }

    /** Whether a lake of this fate is kept as a lake once its flow ends (molten or under its lid). */
    public static boolean kept(byte fate) {
        return fate == MOLTEN || fate == LID;
    }

    /** How far a dormant lake's lid has closed, 0 to 1, after {@code ageTicks} game ticks of the lake's own clock. */
    public static double lidShare(double ageTicks) {
        return Math.max(0.0, Math.min(1.0, ageTicks / (LID_DAYS * DAY_TICKS)));
    }

    /**
     * Whether column {@code (x, z)} of a dormant lake, {@code edge} columns from its shore (1 at the shore), is under
     * the lid once the lid has closed over {@code share} of the lake: the shore first, the middle last, in seeded
     * patches, so that the lid grows in from the rim as plates freeze to it. Every column is under it at share 1.
     */
    public static boolean underLid(int x, int z, int edge, double share, long seed) {
        if (share >= 1.0) return true;
        if (share <= 0.0) return false;
        double inward = Math.min(1.0, Math.max(0, edge - 1) / (double) (LakeLook.RIM_MOST + 2));
        double at = 0.6 * inward + 0.4 * LakeLook.value(x / 3.0, z / 3.0, seed ^ 0x11DL);
        return share >= at;
    }

    /**
     * The look of a column of a kept lake: the molten lake's own look ({@code moltenLook}, {@link LakeLook#look}), or
     * the hot crust where a dormant lake's lid has closed over it.
     */
    public static int look(byte fate, int moltenLook, int x, int z, int edge, double ageTicks, long seed) {
        if (fate == LID && underLid(x, z, edge, lidShare(ageTicks), seed)) return LakeLook.HOT;
        return moltenLook;
    }

    /**
     * Whether a column in a crater's pit is its lake's (round 407): {@code ground} is its floor and {@code spill} the
     * level the lake spills at, in eighths, {@code depth} the eighths of lava on it. A floor half a block or more under
     * the spill level is, with half a block of lava or more; and at its brim the lake covers the last ledges under the
     * rim too, however thinly, which set into a ring of rock before.
     */
    public static boolean pond(int ground, int depth, double spill) {
        if (depth <= 0) return false;
        if (ground + depth >= spill - 8) return true;
        return ground <= spill - 4 && depth >= 4;
    }
}
