// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.util.ValueNoise;

/**
 * The lake in an extinct cone's crater (CRATER_LAKES), as a real one lies: Crater Lake, Lake Toba's small cousins, the
 * maars of the Eifel. The bowl was turned on a lathe, one smooth curve from rim to middle, and the water stood in it as a
 * level disc; above the snow line it froze into one flat white plate, a thing set down on the mountain rather than a lake
 * of it. Here the shore shelves: a band of shallows a block or two deep over gravel and black sand, wider here and
 * narrower there, and a drop to the deep water in the middle. Rock islets stand out of it where the old crater floor
 * was rough; one dead stratocone in three or so has a small cinder cone of its own standing in the water off its middle,
 * as Wizard Island does; and a strand of gravel, tuff and black sand runs round it at the water. Where it is cold its
 * top freezes as a lake does, not as a plate: bare grey ice swept clear by the wind, snow drifted on it thickest along
 * the sheltered shore, and pressure ridges of packed ice near the shore where the sheet has pushed against it, its
 * shallows frozen to the bottom.
 *
 * <p>Pure: every column from the crater's place and bowl alone, so a crater built a chunk at a time in any order is one
 * lake, and the far view draws the same one (VolcanoBuilder.mapCone).</p>
 */
final class CraterLake {

    private CraterLake() {}

    /** What the top of a column of the crater is: left as the cone has it, or one of these. */
    static final byte KEEP = 0, GRAVEL = 1, BLACK_SAND = 2, TUFF = 3, BLACKSTONE = 4, BASALT = 5;
    /** What a frozen lake's top cell is. */
    static final byte ICE = 1, SNOW = 2, PACKED_ICE = 3;

    /** The shelf's width, as a share of the lake's radius, at its narrowest and its widest. */
    static final double SHELF_LEAST = 0.15, SHELF_MOST = 0.30;
    /** How deep the drop off the shelf goes at once, and the least the middle lies under the water, blocks. */
    static final int DROP = 3, DEEPEST_LEAST = 4;
    /** Where the islets' noise stands them out of the water, how far out from the middle they may stand, and their shoals. */
    static final double ISLET = 0.6, ISLET_REACH = 0.8, SHOAL = 0.5;
    /** The highest an islet stands over the water, blocks. */
    static final int ISLET_TALLEST = 3;
    /** Water this shallow or shallower freezes to its bed. */
    static final int FROZEN_SOLID = 2;
    /** Water this shallow or shallower is near enough the shore to be pushed up into pressure ridges. */
    static final int RIDGE_DEPTH = 3;
    /** The cinder cone: one crater in this many has one, and its height over the water, blocks. */
    static final int CONE_ONE_IN = 3, CONE_LOWEST = 5, CONE_HIGHEST = 10;

    /**
     * One dead crater's lake.
     *
     * @param cx,cz   the crater's middle
     * @param lakeY   the water's top cell
     * @param rise    how far the rim stands over the water at the bowl's own curve, blocks
     * @param depth   how deep the bowl is at its middle under the rim, blocks
     * @param craterR the crater's radius
     * @param cone    whether a cinder cone may stand in it: a stratocone's
     * @param hash    the place's own dice
     * @param ragged  whether its islets are drawn on turned, wandering lines ({@link #isletNoise}); not in older worlds
     */
    record Lake(int cx, int cz, int lakeY, int rise, double depth, double craterR, boolean cone, long hash, boolean ragged) {}

    /** A crater's lake from its place, its summit and water, how deep its bowl is and its radius. */
    static Lake of(int cx, int cz, int summitY, int lakeY, double depth, double craterR, boolean strato, boolean ragged) {
        long h = mix(cx * 0x632BE59BD9B4E019L ^ cz * 0x85157AF5L ^ 0xC12A7E1AL);
        return new Lake(cx, cz, lakeY, Math.max(1, summitY - lakeY), Math.max(1.0, depth), Math.max(1.0, craterR), strato, h, ragged);
    }

    /**
     * How far out the water reaches over the bowl's own curve, as a share of the crater's radius: where the bowl, rounded
     * to the block, first lies under the water.
     */
    static double shore(Lake l) {
        return Math.sqrt(Math.max(0.05, 1.0 - (l.rise + 0.5) / l.depth));
    }

    /**
     * The top of a column of the crater, {@code s} of the way from its middle to its rim, where the bowl alone would
     * leave it at {@code bowl}: where that is under the water the shelf, the deep middle or an islet; the cinder cone
     * wherever it stands. Ground the bowl leaves over the water is the rim, and holds the lake in: it is never lowered.
     */
    static int top(Lake l, int x, int z, double s, int bowl) {
        int t = bowl;
        if (bowl < l.lakeY) {
            double shore = shore(l), u = s / shore;
            double width = SHELF_LEAST + (SHELF_MOST - SHELF_LEAST) * unitNoise(x + off(l, 1), z - off(l, 2), Math.max(8.0, l.craterR * 0.5));
            double from = 1.0 - width;
            if (u >= from) {
                // The shelf: two blocks of water on its inner side and one on its outer, along a ragged line. A bay the
                // bowl's own roughness let the water into past the shore is shelf too.
                double k = (u - from) / width + 0.25 * ValueNoise.noise(x - off(l, 3), z + off(l, 4), 4.0);
                t = l.lakeY - (k < 0.5 ? 2 : 1);
            } else {
                // Off the shelf, the deep water: a drop at once, then on down to the middle.
                double v = u / from;
                int deepest = Math.max(DEEPEST_LEAST, (int) Math.round(l.depth - l.rise + 1));
                double fall = Math.max(0, deepest - DROP) * (1.0 - v * v);
                // Uneven, but no more than the fall itself near the drop, so the middle is always the deepest.
                fall += 0.8 * ValueNoise.noise(x + off(l, 5), z + off(l, 6), 5.0) * Math.min(1.0, fall / 2.0);
                t = Math.min(l.lakeY - DROP - (int) Math.round(fall), l.lakeY - DROP);
            }
            // Rock islets where the old floor stood up, ringed with shoals; never out by the shore.
            if (s < ISLET_REACH) {
                double n = isletNoise(l, x, z, Math.max(6.0, l.craterR * 0.35));
                if (n > ISLET) t = l.lakeY + 1 + Math.min(ISLET_TALLEST - 1, (int) ((n - ISLET) / (1.0 - ISLET) * ISLET_TALLEST));
                else if (n > SHOAL) t = Math.max(t, l.lakeY - 1);
            }
        }
        int cone = coneTop(l, x, z);
        return cone == Integer.MIN_VALUE ? t : Math.max(t, cone);
    }

    /**
     * The noise the islets stand out of. Its lattice lies along the axes, and in a wide crater, whose cells are twenty
     * blocks and more, an islet was a bar or a right angle with straight shores. In a {@link Lake#ragged} lake the
     * lattice is turned by the crater's own angle and the place read wanders off it, so the shores bend.
     */
    static double isletNoise(Lake l, int x, int z, double scale) {
        if (!l.ragged) return ValueNoise.noise(x + off(l, 7), z - off(l, 8), scale);
        double ang = 0.3 + unit(l.hash >>> 12) * (Math.PI / 2 - 0.6), dx = x - l.cx, dz = z - l.cz;
        double u = dx * Math.cos(ang) - dz * Math.sin(ang) + 0.35 * scale * ValueNoise.noise(x + off(l, 17), z - off(l, 18), scale * 0.55);
        double v = dx * Math.sin(ang) + dz * Math.cos(ang) + 0.35 * scale * ValueNoise.noise(x - off(l, 19), z + off(l, 20), scale * 0.55);
        return ValueNoise.noise((int) Math.round(u) + off(l, 7), (int) Math.round(v) - off(l, 8), scale);
    }

    /**
     * The crater's cinder cone, if it has one: its middle, its radius at the water and its height over it; null where
     * there is none. Off the crater's middle, and small enough to stand in the water on every side, whichever way the
     * crater's bays wander.
     */
    static double[] cone(Lake l) {
        if (!l.cone || Math.floorMod(l.hash >>> 5, CONE_ONE_IN) != 0) return null;
        // The water's radius where the crater's bays bite in furthest: six tenths of its own.
        double water = l.craterR * shore(l) * 0.6;
        double r = Math.min(9.0, water * 0.4);
        if (r < 3.5) return null;
        double out = water * (0.15 + 0.3 * unit(l.hash >>> 20));
        double ang = unit(l.hash >>> 32) * Math.PI * 2;
        int high = CONE_LOWEST + (int) Math.floorMod(l.hash >>> 44, CONE_HIGHEST - CONE_LOWEST + 1);
        // No steeper than a cinder cone stands, or it is a spike.
        high = Math.max(CONE_LOWEST, Math.min(high, (int) Math.round(r * 1.1)));
        return new double[] {l.cx + Math.cos(ang) * out, l.cz + Math.sin(ang) * out, r, high};
    }

    /** The top of the cinder cone at a column, or MIN_VALUE off it: shoals round its foot, a small crater on its top. */
    static int coneTop(Lake l, int x, int z) {
        double[] k = cone(l);
        if (k == null) return Integer.MIN_VALUE;
        double d = Math.hypot(x - k[0], z - k[1]), r = k[2], high = k[3];
        if (d >= r + 1.5) return Integer.MIN_VALUE;
        if (d >= r) return l.lakeY - 1;
        // From its rim at its full height down to the water at its foot; inside the rim its crater, a dip a block or
        // two deep.
        double mouth = r * 0.22;
        double h = d >= mouth ? high * (1.0 - (d - mouth) / (r - mouth)) : high - 1.0 - (mouth - d) / mouth;
        h += 0.3 * ValueNoise.noise(x + off(l, 9), z + off(l, 10), 2.5);
        return h < 0.5 ? l.lakeY - 1 : l.lakeY + (int) Math.round(h);
    }

    /**
     * What a column's top is laid with in the crater, at {@code top}: the cinder cone's dark scoria, the shelf's gravel
     * and black sand, a little gravel on the deep bed, and the strand of gravel, tuff and black sand at the water and a
     * block over it; elsewhere what the cone gives it.
     */
    static byte ground(Lake l, int x, int z, int top) {
        double n = ValueNoise.noise(x + off(l, 11), z - off(l, 12), 4.0);
        if (top > l.lakeY + 1 && coneTop(l, x, z) == top) {
            return n > 0.3 ? BLACKSTONE : n > -0.25 ? BASALT : TUFF;
        }
        if (top < l.lakeY) {
            int depth = l.lakeY - top;
            if (depth <= FROZEN_SOLID) return n > 0.0 ? BLACK_SAND : GRAVEL;
            return n > 0.4 ? GRAVEL : KEEP;
        }
        if (top <= l.lakeY + 1) return n > 0.2 ? BLACK_SAND : n > -0.35 ? GRAVEL : TUFF;
        return KEEP;
    }

    /**
     * The top cell of a frozen lake at a column on bearing {@code ang} from the crater's middle over {@code depth}
     * blocks of water: snow drifted on the ice, thickest on the sheltered side, where the wind drops it, and in the
     * shallows; pressure ridges of packed ice near the shore; bare ice between.
     */
    static byte ice(Lake l, int x, int z, double ang, int depth) {
        if (depth <= RIDGE_DEPTH && Math.abs(ValueNoise.noise(x + off(l, 13), z + off(l, 14), 7.0)) < 0.06) return PACKED_ICE;
        double lee = unit(l.hash >>> 8) * Math.PI * 2;
        double drift = 0.42 + 0.14 * Math.cos(ang - lee) + (depth <= FROZEN_SOLID ? 0.1 : 0.0);
        return unitNoise(x - off(l, 15), z + off(l, 16), 6.0) < drift ? SNOW : ICE;
    }

    /** 0..1 noise. */
    private static double unitNoise(int x, int z, double scale) {
        return 0.5 + 0.5 * ValueNoise.noise(x, z, scale);
    }

    /** A lattice offset of this crater's own, for one of its noises, so no two craters share their shores. */
    private static int off(Lake l, int k) {
        return (int) Math.floorMod(mix(l.hash + k * 0x9E3779B97F4A7C15L), 1 << 20);
    }

    private static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static double unit(long bits) {
        return (bits & 0xFFF) / 4096.0;
    }
}
