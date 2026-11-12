package com.jeladastudios.ftsgeology.hydrology;

/**
 * The shape of a river's bed under its water, across the channel (BED_PROFILES, round 243). The channel used to be cut
 * flat across its bed and up two blocks for every block out at the sides: a box, the same at every bend. A real river's
 * bed is not flat. Seen across it:
 * <ul>
 *   <li>on a straight reach of a lowland river, a wide shallow U: the floor nearly flat in the middle, rising quickly at
 *   the sides;</li>
 *   <li>on a steep mountain stream, a narrow V over rock, the water running in the middle of it;</li>
 *   <li>at a bend, the deepest line (the thalweg) swings toward the outer bank, which the current undercuts into a steep
 *   cut bank; the river there is two to three times as deep as on average (pools). On the inner bank the current is
 *   slow and drops its load: a point bar of sand and gravel slopes gently up out of the deep to just under the water.</li>
 * </ul>
 * Only the floor under the water changes. The water, the width and every column's being wet or dry stay as the river
 * network laid them: where the flat floor held water this floor holds water too, at least a block of it. Pure numbers
 * here; {@code RiverNetwork.look} works out where a column stands across its channel and how sharply the river bends.
 */
final class BedProfile {
    private BedProfile() {}

    /** The shape across: the power of the side's curve, a U on a gentle river and a V on a torrent. */
    static final double U_POWER = 4.0, V_POWER = 1.2;
    /** How far the deepest line swings toward the outer bank at the tightest bend: this share of the wet half width. */
    static final double THALWEG_SHIFT = 0.5;
    /** The deepest line at the tightest bend over the reach's mean depth; never more than DEEPEST_EXTRA blocks deeper. */
    static final double BEND_DEEP = 2.6, DEEPEST_EXTRA = 8.0;
    /**
     * SHALLOW_BEDS: the deepest line never more than this under the reach's mean depth, half as far under it as the
     * bend alone would set it, and never deeper than this share of the wet width (the reach's own depth it always
     * keeps).
     */
    static final double SHALLOW_EXTRA = 3.0, SHALLOW_SHARE = 0.5, WIDTH_SHARE = 1.0 / 3.0;
    /** The cut bank: the outer side's curve the steeper by this at the tightest bend. */
    static final double OUTER_STEEPEN = 3.0;
    /** The point bar: this share of the inner side up at the water at the tightest bend; called a bar from BAR_FROM. */
    static final double BAR_SHARE = 0.45, BAR_FROM = 0.25;
    /** A rill keeps its depth: the profile comes in over wet half widths from NARROW_FROM to NARROW_FROM + NARROW_OVER. */
    static final double NARROW_FROM = 2.0, NARROW_OVER = 4.0;
    /** The floor's roughness, a share of the depth, and the size of its humps in blocks (times the world's width). */
    static final double ROUGH = 0.15, ROUGH_SCALE = 6.0;
    /** A bend counted tightest where the channel's width is this share of its radius (meanders run 2-3 widths round). */
    static final double TIGHT = 0.4;
    /** Fall per block from which a river runs as a torrent, a V over rock; all torrent STEEP_OVER further on. */
    static final double STEEP_FROM = 0.03, STEEP_OVER = 0.12;
    /** Near the sea a river is left as it was (its mouth has its own rules): none at the sea's level + SEA_CLEAR. */
    static final double SEA_CLEAR = 4.0, SEA_OVER = 3.0;
    /**
     * Near another river (one joining, or joined), a lake, or a spring's eye the bed eases back to flat from APART blocks
     * past its edge over APART_OVER (or the wet half width), so two beds never meet in a step.
     */
    static final double APART = 2.0, APART_OVER = 6.0;

    /**
     * BED_EASE: how far along the river water laid out by design is looked for, in steps of DESIGN_STEP blocks; the bed
     * is flat within the first step of it and shaped in full past the last.
     */
    static final int DESIGN_STEPS = 8;
    static final double DESIGN_STEP = 3.0;

    /** The share of the shaping left where designed water lies {@code step} steps along the river, 1 the nearest. */
    static double designEase(int step) {
        return smooth((step - 1) / (double) DESIGN_STEPS);
    }
    /** Lengths this close in width count as the same river further on, not as another one. */
    static final double KIN_WIDTH = 0.35;
    /** A river shallower than this keeps its flat bed. */
    static final double LEAST_DEPTH = 0.75;

    /** Kinds of bed, for what lies on it (RiverWater.sediment). */
    static final byte PLAIN = 0, BAR = 1, ROCK = 2;

    /** The angle from one direction to the next, positive turning from +x toward +z. */
    static double turn(double ux, double uz, double vx, double vz) {
        return Math.atan2(ux * vz - uz * vx, ux * vx + uz * vz);
    }

    /** How sharply the river bends here, -1 to 1: its turn over a length (its curvature), against its own width. */
    static double bend(double theta, double length, double wet) {
        return clamp(theta / length * 2.0 * wet / TIGHT, -1.0, 1.0);
    }

    /**
     * Blocks under the water at {@code v} across the wet width (-1 the inner bank, +1 the outer), for a channel
     * {@code wet} blocks either side of its middle and {@code mean} deep on average, bending {@code bend} (0 to 1) and
     * as steep as {@code steep} (0 gentle to 1 a torrent). 0 on the bar's top.
     */
    static double under(double v, double wet, double mean, double bend, double steep) {
        return under(v, wet, mean, bend, steep, false);
    }

    /** As {@link #under(double, double, double, double, double)}; with {@code shallow} the deep line held up (SHALLOW_BEDS). */
    static double under(double v, double wet, double mean, double bend, double steep, boolean shallow) {
        double p = U_POWER + (V_POWER - U_POWER) * steep;
        double room = smooth((wet - NARROW_FROM) / NARROW_OVER);
        // On a straight reach the deepest is set so the mean depth across stays the reach's own.
        double k = 1.0 + ((p + 1.0) / p - 1.0) * room;
        k += (BEND_DEEP - k) * bend * room;
        double deepest = Math.min(mean * k, mean + DEEPEST_EXTRA);
        if (shallow) {
            double extra = Math.min(SHALLOW_EXTRA, SHALLOW_SHARE * (mean * k - mean));
            deepest = Math.min(deepest, Math.max(mean, Math.min(mean + extra, 2.0 * wet * WIDTH_SHARE)));
        }
        double vt = THALWEG_SHIFT * bend * room;
        v = clamp(v, -1.0, 1.0);
        if (v >= vt) return deepest * (1.0 - Math.pow((v - vt) / (1.0 - vt), p + OUTER_STEEPEN * bend));
        double s = (vt - v) / (1.0 + vt), reach = 1.0 - BAR_SHARE * bend * room;
        if (s >= reach) return 0.0;
        // At the tightest bend the bar slopes straight up from the deep.
        return deepest * (1.0 - Math.pow(s / reach, p + (1.0 - p) * bend));
    }

    /**
     * The floor's height: the profile under the water {@code water}, blended into the flat floor {@code flat} by
     * {@code amp} (0 the flat floor, 1 the profile), roughened by {@code rough} (-1 to 1), and always under the water's
     * top block by half a block at least, so the column stays as wet as it was.
     */
    static double floor(double water, int top, double flat, double mean, double v, double wet,
                        double bend, double steep, double amp, double rough) {
        return floor(water, top, flat, mean, v, wet, bend, steep, amp, rough, false);
    }

    /** As the floor above; with {@code shallow} the deep line held up (SHALLOW_BEDS). */
    static double floor(double water, int top, double flat, double mean, double v, double wet,
                        double bend, double steep, double amp, double rough, boolean shallow) {
        double y = water - under(v, wet, mean, bend, steep, shallow) * (1.0 + ROUGH * rough);
        y = flat + (y - flat) * amp;
        return Math.min(y, top - 0.5);
    }

    /** What the bed is: rock in a torrent, the bar on a bend's shallow inner side, the river's own bed elsewhere. */
    static byte kind(double v, double bend, double steep, double depthHere, double mean) {
        if (steep >= 0.5) return ROCK;
        if (v < 0 && bend >= BAR_FROM && depthHere < 0.6 * mean) return BAR;
        return PLAIN;
    }

    static double smooth(double t) {
        t = clamp(t, 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : v > hi ? hi : v;
    }
}
