// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;

/**
 * What a bent river's channel looks like along its way (LOOSE_RIVERS, round 412): how wide it runs, the islets it parts
 * round, the gravel laid dry inside a bend, the stones in a steep one, and the way through all of it a boat can keep to.
 *
 * <p>A real gravel river is anything but a ditch of one width: over fourteen measured reaches the wet width changed by a
 * third to a half of itself from place to place, three quarters of the Bitterroot's length shows a dry bar, and half of it
 * runs in two arms. On a plain the river is quieter: sand inside the bends, now and then an islet.</p>
 *
 * <p>All of it hangs on the river's middle beside a column, never on the column's nearest length, so {@link #at} works it
 * out once at every place a length begins or ends and {@code RiverNetwork} reads it off along the length: a column costs
 * no noise for it, and two columns across from one another agree. Pure numbers, no blocks.</p>
 */
final class RiverBed {
    private RiverBed() {}

    /** How strongly the width changes along the river, and over how many rulers ({@link RiverSwing#ruler}). */
    static final double SPREAD = 0.85, WIDE_WAVE = 4.5, SMALL_WAVE = 0.37, SMALL_SHARE = 0.35;
    /** The narrowest and widest it may come out, over what the network laid; and never narrower than this, blocks either side. */
    static final double NARROW_MOST = 0.62, WIDE_MOST = 2.0, HALF_LEAST = 0.75;
    /** How much wider the river runs round an islet and past a dry bar, for the ground they take. */
    static final double ISLE_WIDEN = 1.5, BAR_WIDEN = 0.8;
    /** Fall a block from which a river carries gravel, and over how much more it is all gravel. */
    static final double GRAVEL_FROM = 0.0012, GRAVEL_OVER = 0.004;
    /** The rulers between islets, and between the small ones beside them. */
    static final double ISLE_WAVE = 7.0, SECOND_WAVE = 4.9, SIDE_WAVE = 11.0, BAR_WAVE = 5.0;
    /** The most of its wet half width an islet takes, a small one, and a dry bar. */
    static final double ISLE_MOST = 0.42, SECOND_MOST = 0.2, BAR_MOST = 0.46;
    /** An islet's top over the water, blocks: at its smallest, more for its size, at the most. */
    static final double TOP_LEAST = 0.25, TOP_SHARE = 0.11, TOP_MOST = 1.7;
    /** How far under the water's top block an islet too narrow to stand out of the water ends. */
    private static final double SHOAL = 1.0;
    /** What bars and islets together leave open: a way this wide on a river that has one, blocks. */
    static final double OPEN_LEAST = 9.5;
    /** Half the boat's way, blocks, how deep it is kept, and how steeply its sides may come up. */
    static final double WAY_HALF = 3.5, WAY_DEEP = 2.0, WAY_WALL = 1.2;
    /** A river this many blocks either side has a boat's way; a narrower one is no river for a boat. */
    static final double WAY_FROM = 3.0;

    /**
     * What the channel is at one place of a river's line: its turning about here and more slowly, radians a block, over 0
     * toward its right; how much it is a gravel river and how much a torrent, 0 to 1; what its width is multiplied by; the
     * islet it parts round, as the share of the wet half width it takes and where its middle lies across, -1 the left edge
     * to 1 the right; a smaller one beside it; and the share a dry bar takes inside the bend. For the low rivers' beds
     * (LEVEL_BEDS): whether it is a pool here or a riffle, 1 the deepest pool to -1 the shallowest riffle; which side of a
     * straight reach the deep line keeps to, as a bend's sign is; and how far it is from the sea, 0 at its shore to 1
     * inland.
     */
    record Bed(float bend, float slow, float gravel, float torrent, float wide, float isle, float isleAt, float second,
               float secondAt, float bar, float pool, float swing, float inland) {

        Bed(float bend, float slow, float gravel, float torrent, float wide, float isle, float isleAt, float second,
            float secondAt, float bar) {
            this(bend, slow, gravel, torrent, wide, isle, isleAt, second, secondAt, bar, 0f, 0f, 0f);
        }

        /** This channel with the pools and riffles of a low river along it ({@link RiverBed#pools}). */
        Bed low(double pool, double swing, double inland) {
            return new Bed(bend, slow, gravel, torrent, wide, isle, isleAt, second, secondAt, bar, (float) pool, (float) swing,
                    (float) inland);
        }

        /** The channel {@code t} of the way from this place to {@code to}, on the same river. */
        Bed toward(Bed to, float t) {
            if (this == to || t <= 0f) return this;
            if (t >= 1f) return to;
            return new Bed(bend + (to.bend - bend) * t, slow + (to.slow - slow) * t, gravel + (to.gravel - gravel) * t,
                    torrent + (to.torrent - torrent) * t, wide + (to.wide - wide) * t, isle + (to.isle - isle) * t,
                    isleAt + (to.isleAt - isleAt) * t, second + (to.second - second) * t,
                    secondAt + (to.secondAt - secondAt) * t, bar + (to.bar - bar) * t, pool + (to.pool - pool) * t,
                    swing + (to.swing - swing) * t, inland + (to.inland - inland) * t);
        }
    }

    /**
     * How far apart the pools of a low river lie, and how far apart the places where its deep line has gone over to the
     * same side again, in rulers of the river. Surveyed rivers have a pool every five to twelve widths.
     */
    static final double POOL_WAVE = 6.0, SWING_WAVE = 9.0;

    /** Pool (over 0, to 1) or riffle (to -1) at a place of a low river's line, by the river's own ruler; irregular. */
    static double pools(long seed, double x, double z, double half) {
        return Math.max(-1.0, Math.min(1.0, 1.3 * RiverSwing.band(seed ^ 0x9001L, x, z, RiverSwing.ruler(half), POOL_WAVE)));
    }

    /** Which side of a straight reach the deep line of a low river keeps to at a place of its line, -1 to 1. */
    static double swing(long seed, double x, double z, double half) {
        return Math.max(-1.0, Math.min(1.0, 1.3 * RiverSwing.band(seed ^ 0x5316L, x, z, RiverSwing.ruler(half), SWING_WAVE)));
    }

    /** How much a river of this fall and width is a gravel river, 0 to 1: a torrent is less of one, a brook none. */
    static double gravel(double slope, double half) {
        return RiverSwing.ease((slope - GRAVEL_FROM) / GRAVEL_OVER) * (1.0 - 0.6 * RiverSwing.ease((slope - 0.05) / 0.05))
                * RiverSwing.ease((half - 1.8) / 2.5);
    }

    /** How much a river of this fall is a torrent, 0 to 1. */
    static double torrent(double slope) {
        return RiverSwing.ease((slope - 0.025) / 0.05);
    }

    /** The channel at a place of a river's line, {@code half} blocks either side as the network laid it. */
    static Bed at(long seed, double x, double z, double half, double bend, double slow, double slope) {
        double g = gravel(slope, half), t = torrent(slope), w = RiverSwing.ruler(half), wet = RiverSwing.wet(half);
        double isle = 0, second = 0, side = 0, bar = 0;
        if (g > 0) {
            isle = Math.min(ISLE_MOST, 0.75 * g * Math.max(0.0, RiverSwing.band(seed ^ 0x15A1L, x, z, w, ISLE_WAVE) - 0.22) / 0.6);
            second = Math.min(SECOND_MOST, 0.5 * g * RiverSwing.ease((half - 5.0) / 4.0)
                    * Math.max(0.0, RiverSwing.band(seed ^ 0x15A2L, x, z, w, SECOND_WAVE) - 0.3) / 0.6);
            if (isle + second > 0) side = Math.tanh(5.0 * RiverSwing.band(seed ^ 0x15A3L, x, z, w, SIDE_WAVE));
        }
        double turn = RiverSwing.ease((Math.abs(slow) * wet - 0.06) / 0.34) * RiverSwing.ease((half - 1.6) / 2.0);
        if (turn > 0) {
            bar = Math.max(0.0, Math.min(BAR_MOST, (0.36 + 0.08 * g) * turn
                    * (1.0 + 0.9 * RiverSwing.band(seed ^ 0x15A7L, x, z, w, BAR_WAVE))));
        }
        // An islet gives way to the bar of a bend on its own side: beside one it left a pointed slot of water between them.
        // Where the side they lie on changes there is none, or it ran slantwise across the river into the other bank's bar.
        double set = RiverSwing.ease(1.4 * Math.abs(side));
        isle *= set;
        second *= set;
        double beside = side * Math.signum(slow) * RiverSwing.ease((bar - 0.08) / 0.14);
        isle *= 1.0 - Math.max(0.0, beside);
        second *= 1.0 - Math.max(0.0, -beside);
        // What stands in the river leaves a way open.
        double most = Math.max(0.25, 1.0 - OPEN_LEAST / wet), all = bar + isle + second, keep = all <= most ? 1.0 : most / all;
        bar *= keep;
        isle *= keep;
        second *= keep;
        double n = RiverSwing.band(seed ^ 0xB3DL, x, z, w, WIDE_WAVE)
                + SMALL_SHARE * RiverSwing.band(seed ^ 0xB3EL, x, z, w, WIDE_WAVE * SMALL_WAVE);
        double wide = Math.exp(SPREAD * (0.62 + 0.4 * Math.max(g, t)) * n) * (1.0 + ISLE_WIDEN * (isle + second)) * (1.0 + BAR_WIDEN * bar);
        return new Bed((float) bend, (float) slow, (float) g, (float) t, (float) Math.max(NARROW_MOST, Math.min(WIDE_MOST, wide)),
                (float) isle, (float) (0.24 * side), (float) second, (float) (-0.52 * side), (float) bar);
    }

    /**
     * The half width at a column whose river runs {@code half} either side as the network laid it and {@code wide} times
     * that here, the change laid {@code fade} (0 none, 1 all) in full; with the edge's own small unevenness at the column.
     */
    static double half(double half, double wide, double fade, int x, int z) {
        double w = RiverSwing.ruler(half);
        double rough = Math.min(1.3, 0.09 * w) * ValueNoise.noise(x - 433, z + 1777, Math.max(4.0, 0.35 * w));
        return Math.max(Math.min(half, HALF_LEAST), half + fade * (half * (wide - 1.0) + rough));
    }

    /**
     * The ground of the islets over the bed at a place {@code v} across (-1 the left edge of the water to 1 the right);
     * NaN off them.
     */
    static double islet(double v, Bed b, double share, double water, double bed, double wet) {
        double best = Double.NaN;
        for (int k = 0; k < 2; k++) {
            double size = share * (k == 0 ? b.isle : b.second), at = k == 0 ? b.isleAt : b.secondAt;
            if (size < 0.05) continue;
            double u = (v - at) / size;
            if (Math.abs(u) >= 1.0) continue;
            double top = water + Math.min(TOP_MOST, TOP_LEAST + TOP_SHARE * size * wet);
            // One hardly wider than a boat is a shoal under the water, not a wall standing in it.
            double y = bed + (top - bed) * Math.min(1.0, 1.9 * (1.0 - u * u)) * RiverSwing.ease(size * wet - 1.0);
            if (!(best > y)) best = y;
        }
        return best;
    }

    /**
     * The ground of the dry bar inside a bend, {@code v} across toward the bend's inner side (1 its edge), the bar taking
     * {@code bar} of the wet half width twice over: up from the bed {@code bed} to the water's edge {@code edge}, and half
     * a block over it toward the bank on a broad one. NaN off it.
     */
    static double pointBar(double v, double bar, double edge, double bed) {
        double in = 1.0 - 2.0 * bar;
        if (bar <= 0.04 || v <= in - 0.35) return Double.NaN;
        double q = (v - in) / 0.35;
        return q < 0 ? bed + (edge - bed) * (1.0 + q) * (1.0 + q) : edge + (v > 0.8 && 2.0 * bar > 0.5 ? 0.6 : 0.0);
    }

    /**
     * How thickly stones lie in a river that carries gravel and is no torrent, against a torrent's; how high a stone may
     * stand over the water's top block, blocks (its top block is one over it at the most); and how high the tallest of
     * them is from its foot. A river is stony in its rapids; its still pools and its lakes have none.
     */
    static final double STONES_GRAVEL = 0.05, STONE_OVER = 1.4, STONE_TALL = 2.3;
    /** How many of the places for a small stone, and for a broad one, hold one in the thick of a torrent. */
    private static final double SMALL_STONES = 0.25, BROAD_STONES = 0.10;

    /** How far past its own edge another river is looked for, and how near none of all this is laid (times the world's width). */
    static final double APART_LOOK = 12.0, APART = 2.0, APART_OVER = 4.0;

    /** How much of the channel's own shape is left with another river {@code apart} blocks past its edge, for a river {@code half} either side. */
    static double apartFade(double apart, double half, double h) {
        return apart == Double.MAX_VALUE ? 1.0 : RiverSwing.ease((apart - APART * h) / Math.max(APART_OVER * h, 0.9 * half));
    }

    /** How much of the channel's own shape is left {@code over} blocks over the sea: none in a mouth, all of it a little way up. */
    static double seaFade(double over) {
        return RiverSwing.ease((over - 0.6) / 1.8);
    }

    /**
     * How much further off than it is a place of the same river counts, {@code along} blocks up or down it, for a river
     * {@code half} either side: nothing where the river is so far along that it has come round beside itself, and so far
     * off that it is no other river ({@link #APART_LOOK}) where it only runs on. It goes over from one to the other along
     * the river: told by a yes or a no, a bar was cut off in a notch at the length where the answer changed.
     */
    static double runsOn(double along, double half, double h) {
        double w = RiverSwing.ruler(half);
        return (APART_LOOK * h + half) * (1.0 - RiverSwing.ease((along - 5.0 * w) / (4.0 * w)));
    }

    /** Whether a length is the same river's a little further up or down than {@code best}: the short lengths of one bent line. */
    static boolean follows(RiverNetwork.Point p, RiverNetwork.Point best) {
        return p.shape() != null && best.shape() != null && Math.abs(p.fromHead() - best.fromHead()) < 40.0;
    }

    /** Over how much more turning a bend's banks come in: over little, the back of a bar was cut off in a straight line across it. */
    static final double BANK_OVER = 0.6;

    /** How strongly the banks lie by the bend, under 0 toward the left: all of it at a tight one, a radius of a width and a half. */
    static double bankBend(double slow, double wet) {
        return Math.signum(slow) * RiverSwing.ease((Math.abs(slow) * 2.0 * wet - 0.08) / BANK_OVER);
    }

    /**
     * The bed at a column with its islets, its bars and its stones on it, {@code laid} (0 to 1) of them. {@code across} is
     * where it lies, -1 the left edge of the water to 1 the right; {@code top} the water's top block, {@code bed} the bed
     * as it is without them, of {@code was}, and {@code mean} the channel's depth; null where none reaches. The boat's way is kept open through them, and nothing
     * ends within half a block under the water's top: such a column would hold no water and stand a block low.
     */
    static Laid lay(long seed, int x, int z, Bed b, double laid, double across, double water, int top, double bed, double mean,
                    double wet, double half, byte was) {
        double y = bed;
        boolean rock = false;
        double isle = islet(across, b, laid, water, bed, wet);
        if (isle > top - 0.5 && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.BROAD_ISLETS)
                && !isletOut(across - 1.0 / wet, b, laid, water, top, bed, mean, wet)
                && !isletOut(across + 1.0 / wet, b, laid, water, top, bed, mean, wet)) {
            // One block wide at the water's top it is a post in the stream, not an islet: it stays a shoal, two blocks
            // down, so that the dry season's lower water covers it as well.
            isle = top - SHOAL;
        }
        if (isle > y) y = isle;
        double bar = pointBar(b.slow > 0 ? across : -across, laid * b.bar, top + 0.5, bed);
        if (bar > y) y = bar;
        double many = (STONES_GRAVEL * b.gravel + b.torrent) * laid;
        if (many > 0.03) {
            double stone = Math.min(top + STONE_OVER, water + stone(seed, x, z, many, half, mean));
            if (stone > y) {
                y = stone;
                rock = true;
            }
        }
        double most = wayFloor(Math.abs(across - way(b, wet)) * wet, wayHalf(wet), top, mean);
        // Through the bed's own bar as well, where the way changes sides between two bends.
        if (y > most) y = Math.max(water - mean, most);
        if (y == bed) return null;
        if (y < bed) return new Laid(y, BedProfile.PLAIN);
        if (y > top - 0.5 && y < top + 0.02) y = top + 0.02;
        return new Laid(y, rock ? BedProfile.ROCK : y > top - 1.5 ? BedProfile.BAR : was);
    }

    /** Whether an islet stands out of the water at {@code v} across, the boat's way cut through it ({@link #lay}). */
    private static boolean isletOut(double v, Bed b, double laid, double water, int top, double bed, double mean, double wet) {
        return islet(v, b, laid, water, bed, wet) > top - 0.5
                && wayFloor(Math.abs(v - way(b, wet)) * wet, wayHalf(wet), top, mean) > top - 0.5;
    }

    /**
     * Whether a dry column by the water's edge, on either side of it, lies behind a bar inside the bend, and is the bar's
     * ground too: {@code across} the wet width as in {@link #lay}, over 1 past it.
     */
    static boolean behindBar(Bed b, double laid, double across, double wet) {
        double v = b.slow > 0 ? across : -across;
        return laid * b.bar > 0.04 && v > 0.0 && Math.abs(v - 1.0) * wet < 2.0;
    }

    /**
     * MEETING_BEDS: how far a column of the channel {@code across} stands from the dry edge of the bar inside the bend,
     * blocks toward the river's middle; {@link Double#MAX_VALUE} where no bar stands out of the water. The bar's edge is
     * the water's edge there, so the bed falls away from it as from the bank.
     */
    static double fromBar(Bed b, double laid, double across, double wet, int top, double bed, double mean) {
        double bar = laid * b.bar, deep = top + 0.5 - bed;
        if (bar <= 0.04 || deep <= 1.0) return Double.MAX_VALUE;
        double side = b.slow > 0 ? 1.0 : -1.0;
        // Where the bar comes up through the water (pointBar), or, further in, where the boat's way leaves off cutting it.
        double dry = 1.0 - 2.0 * bar + 0.35 * (Math.sqrt(1.0 - 1.0 / deep) - 1.0);
        double way = side * way(b, wet) + (wayHalf(wet) + Math.max(0.0, Math.min(WAY_DEEP, 0.6 * mean) - 0.5) / WAY_WALL) / wet;
        dry = Math.max(dry, way);
        return dry >= 1.0 ? Double.MAX_VALUE : (dry - side * across) * wet;
    }

    /** How far a column {@code across} the channel lies off the side of the boat's way, blocks; 0 in it. */
    static double offWay(Bed b, double across, double wet) {
        return Math.max(0.0, Math.abs(across - way(b, wet)) * wet - wayHalf(wet));
    }

    /** What stands on the bed at a column: how high, and what it is made of. */
    record Laid(double y, byte kind) {}

    /** Where the boat's way lies across, -1 to 1: off the inner side of a bend, and round the wider side of an islet. */
    static double way(Bed b, double wet) {
        double isle = Math.signum(b.isleAt) * Math.min(1.0, Math.abs(b.isleAt) / 0.1) * Math.min(1.0, b.isle / 0.1);
        return -0.45 * Math.tanh(b.slow * 2.0 * wet / 0.15 + 1.5 * isle);
    }

    /** Half the boat's way, blocks, in a river {@code wet} blocks either side at the water. */
    static double wayHalf(double wet) {
        return Math.min(WAY_HALF, 0.45 * wet);
    }

    /**
     * How high the bed may stand {@code off} blocks from the middle of the boat's way in water whose top block is
     * {@code top}, {@code mean} deep: {@link #WAY_DEEP} blocks under it in the way, and up again past its side.
     */
    static double wayFloor(double off, double wayHalf, int top, double mean) {
        return top - Math.min(WAY_DEEP, 0.6 * mean) + WAY_WALL * Math.max(0.0, off - wayHalf);
    }

    /**
     * How far the top of a stone at this column stands over the water, under 0 below it; NaN where there is none.
     * {@code many} is how thickly they lie, 0 to 1; none stands in water {@code deep} blocks deep that is far deeper than the
     * stone is wide. Each stone has its own place and size, worked out from the seed, and
     * every chunk it reaches into lays its own part of it.
     */
    static double stone(long seed, int x, int z, double many, double half, double deep) {
        double best = Double.NaN;
        for (int c = 0; c < (half < 4.0 ? 1 : 2); c++) {
            int cell = c == 0 ? 6 : 13, cx = Math.floorDiv(x, cell), cz = Math.floorDiv(z, cell);
            for (int i = cx - 1; i <= cx + 1; i++) {
                for (int j = cz - 1; j <= cz + 1; j++) {
                    long h = SeedHash.hash(seed, i, j, 0x570EL + c);
                    if (SeedHash.rand01(h) > many * (c == 0 ? SMALL_STONES : BROAD_STONES) * (half > 6.0 ? 0.6 : 1.0)) continue;
                    double px = (i + SeedHash.rand01(SeedHash.mix(h ^ 1))) * cell, pz = (j + SeedHash.rand01(SeedHash.mix(h ^ 2))) * cell;
                    double u = SeedHash.rand01(SeedHash.mix(h ^ 3)), r = c == 0 ? 0.75 + 0.9 * u : 1.6 + 1.2 * u;
                    if (deep > 1.4 * r + 1.5) continue;
                    double q = Math.hypot(x + 0.5 - px, z + 0.5 - pz) / r;
                    if (q >= 1.0) continue;
                    // Flat: a broad one is no taller than a small one.
                    double y = -1.2 + Math.min(STONE_TALL, r + 0.9) * Math.sqrt(1.0 - q * q);
                    if (!(best > y)) best = y;
                }
            }
        }
        return best;
    }
}
