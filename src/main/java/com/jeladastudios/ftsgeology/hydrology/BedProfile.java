// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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
    /** LEVEL_BEDS: a low river ({@link #lowFloor}) is one whose water stands no more than this over the sea's level. */
    static final double LOW_TO = SEA_CLEAR + SEA_OVER;
    /**
     * A low river's bed across is a wider, rounder U than an upper river's: the deep line of a surveyed straight reach
     * lies 1.3 to 1.5 times as deep as the reach's mean. Its floor is of sand and smoother, in broader humps.
     */
    static final double U_LOW = 2.4, ROUGH_LOW = 0.05, ROUGH_LOW_SCALE = 14.0;
    /**
     * And finer, blocks up or down and blocks across, whatever the world's scale: where the smooth floor goes down a block
     * the edge ran on as an even line round every pool, the lines of a map.
     */
    static final double RAGGED = 0.55, RAGGED_SCALE = 6.0;
    /**
     * Along a low river pools and riffles follow one another: deeper and shallower than the mean by this share of it at
     * the most, a bend always at the deep side of it and a straight reach between two bends rather at the shallow one. A
     * pool of a surveyed river is 1.5 to 1.8 times as deep as the riffles before and after it.
     */
    static final double POOL_RISE = 0.4, BEND_POOL = 0.25, CROSSING = 0.6;
    /** A low river's bed is a riffle's, with gravel on it, where it is no deeper than this share of the network's mean. */
    static final double RIFFLE_TO = 0.7;
    /** What a low river's own mean depth is of the network's: with its deep line it carries as much water. */
    static final double LOW_MEAN = 0.95;
    /**
     * A low river's bend: half as sharp as a bend can be where the river's width is this share of the bend's radius. It
     * comes in and goes out slowly, so the deep line crosses over between two bends in a width or two. Its bar slopes up
     * to just under the water over this share of the inner side at the most, and its deep line lies no more than this
     * under the reach's mean depth.
     */
    static final double LOW_TIGHT = 0.3, LOW_BAR = 0.22, LOW_EXTRA = 2.5;
    /** On a straight reach the deep line swings from side to side, as in a bend of this sharpness at the most. */
    static final double SWING = 0.35;
    /** The way kept open along a low river's deep line, blocks either side, how deep, and how steeply it may end. */
    static final double WAY_HALF = 4.0, WAY_DEEP = 2.0, WAY_WALL = 0.8;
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
    /** Of a low river (LEVEL_BEDS): sand with gravel in it, in the deep line and on a riffle; mud, where the water is slack. */
    static final byte GRAVELLY = 4, STILL = 5;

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
        return under(v, wet, mean, bend, U_POWER + (V_POWER - U_POWER) * steep, shallow ? SHALLOW_EXTRA : 0.0, BAR_SHARE);
    }

    /**
     * As {@link #under(double, double, double, double, double, boolean)}, for a side's curve of the power {@code p}, a deep
     * line no more than {@code most} under the mean depth (0 for no such limit) and a bar over {@code bar} of the inner side.
     */
    private static double under(double v, double wet, double mean, double bend, double p, double most, double bar) {
        double room = smooth((wet - NARROW_FROM) / NARROW_OVER);
        // On a straight reach the deepest is set so the mean depth across stays the reach's own.
        double k = 1.0 + ((p + 1.0) / p - 1.0) * room;
        k += (BEND_DEEP - k) * bend * room;
        double deepest = Math.min(mean * k, mean + DEEPEST_EXTRA);
        if (most > 0.0) {
            double extra = Math.min(most, SHALLOW_SHARE * (mean * k - mean));
            deepest = Math.min(deepest, Math.max(mean, Math.min(mean + extra, 2.0 * wet * WIDTH_SHARE)));
        }
        double vt = THALWEG_SHIFT * bend * room;
        v = clamp(v, -1.0, 1.0);
        if (v >= vt) return deepest * (1.0 - Math.pow((v - vt) / (1.0 - vt), p + OUTER_STEEPEN * bend));
        double s = (vt - v) / (1.0 + vt), reach = 1.0 - bar * bend * room;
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

    /** How much deeper than its mean a low river is at a place along it, by {@code pool} (-1 to 1) and its bend (0 to 1). */
    static double along(double pool, double bend) {
        double straight = Math.max(-1.0, pool - CROSSING);
        return LOW_MEAN + POOL_RISE * (straight + (BEND_POOL - straight) * smooth(bend / 0.6));
    }

    /** How sharply a low river bends, -1 to 1, by its slow turning, radians a block, and its half width at the water. */
    static double lowBend(double slow, double wet) {
        double k = slow * 2.0 * wet;
        return k / (LOW_TIGHT + Math.abs(k));
    }

    /** A bend's sharpness with its side as its sign, with the deep line's swing on a straight reach laid in it. */
    static double swung(double bend, double swing) {
        return clamp(bend + SWING * swing * (1.0 - Math.abs(bend)), -1.0, 1.0);
    }

    /**
     * The floor of a low river (LEVEL_BEDS): a rounded U {@code mean} deep on average, times {@code along} for the pool or
     * the riffle here, its deep line toward the outer bank of a bend and a bar inside it. As {@link #floor} it is blended
     * into the flat floor by {@code amp} and keeps every wet column wet; and along the deep line there is always water
     * enough for a boat and for fish. At the sea's level ({@code level}) a part of a block of depth is laid as a whole one,
     * which a flat bed needs and this one, being drawn to its depth, has half a block taken off for.
     */
    static double lowFloor(double water, int top, double flat, double mean, double along, double v, double wet, double bend,
                           double amp, boolean level, double rough, double ragged) {
        double y = water - under(v, wet, mean * along, bend, U_LOW, LOW_EXTRA, LOW_BAR) * (1.0 + ROUGH_LOW * rough);
        y += RAGGED * ragged * Math.min(1.0, (water - y) / 2.0);
        double off = Math.abs(v - THALWEG_SHIFT * bend * smooth((wet - NARROW_FROM) / NARROW_OVER)) * wet;
        y = Math.min(y, water - Math.min(WAY_DEEP, mean) + WAY_WALL * Math.max(0.0, off - Math.min(WAY_HALF, 0.4 * wet)));
        y = flat + (y - flat) * amp + (level ? 0.5 * amp : 0.0);
        return Math.min(y, top - 0.5);
    }

    /**
     * The floor of a low river where a bar, an islet or a stone was {@code laid} on the bed an upper river has there,
     * {@code before}: as high as laid wherever it stands dry, and under the water rising to that from the low river's own
     * floor {@code f}. What was dug under the bed is dug under the low river's by as much.
     */
    static double onLow(double f, double before, double laid, int top) {
        if (laid <= before) return f + laid - before;
        double share = Math.min(1.0, (laid - before) / Math.max(1e-3, top - 0.5 - before));
        return f + (laid - f) * share;
    }

    /** What a low river's bed is: mud in the slack water behind a bar, the bar, gravel in the deep line and on riffles. */
    static byte lowKind(double v, double bend, double along, double depthHere, double mean) {
        if (bend >= BAR_FROM && v < -0.8) return STILL;
        if (bend >= BAR_FROM && v < 0 && depthHere < 0.6 * mean) return BAR;
        if (Math.abs(v) < 0.75 && (depthHere > 1.3 * mean || along < RIFFLE_TO)) return GRAVELLY;
        return PLAIN;
    }

    /** What the bed is: rock in a torrent, the bar on a bend's shallow inner side, the river's own bed elsewhere. */
    static byte kind(double v, double bend, double steep, double depthHere, double mean) {
        if (steep >= 0.5) return ROCK;
        if (v < 0 && bend >= BAR_FROM && depthHere < 0.6 * mean) return BAR;
        return PLAIN;
    }

    /** The finest step a bed's height is told in (LEVEL_BEDS), parts of a block: far under anything a block shows. */
    static final double FINEST = 16384.0;

    /**
     * A height with what the arithmetic left on its last digits taken off (LEVEL_BEDS), NaN as it is. A column's bed is a
     * weighted mean of the lengths of river near it, so along a level reach laid at exactly 59.5 one column reads
     * 59.49999999999999 and the next 59.50000000000001. Turned into blocks the one goes down and the other up, and a level
     * bed is pitted with single blocks. Told in steps as fine as {@link #FINEST} the two are the same height, and so the
     * same block, wherever the bed is read.
     */
    static double settled(double y) {
        return Math.rint(y * FINEST) / FINEST;
    }

    static double smooth(double t) {
        t = clamp(t, 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : v > hi ? hi : v;
    }
}
