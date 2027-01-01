// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

/**
 * FILL_EDGES. The outline of a filled hollow's plain, free of the nodes it was filled on.
 *
 * <p>A hollow no lake is kept in is filled on nodes a hundred and twenty-eight blocks apart ({@link ReliefBasins}) with a
 * plain that rises away from its outlet. Far from the outlet that plain stands blocks over the ground beside the hollow, and
 * it is laid out over that ground for four nodes and no further. Four nodes counted along the lattice's rows and across its
 * squares is a square, so the plain ended there in sides a kilometre long along the axes with square corners between them;
 * read evenly between two nodes, each side was as straight as a ruler; and a lake against it had that side for a shore.
 *
 * <p>Here the plain's edge is found again on a field with no axes in it: how much of the country within a few nodes of a
 * column the plain covers, weighed by distance, which turns a square corner into a wide curve. How far a column lies from
 * that rounded edge is told from it, and the edge is then moved in and out by a noise as broad as a bay of a big lake, with
 * smaller ones on it. Out past the old edge the plain is laid on at its own height; behind it, it is taken off again as far
 * as the ground under it. Where a plain ends because the ground comes up to meet it there is no edge to move, and nothing
 * is.
 *
 * <p>The drainage does not read it. Both lattices, the valleys' and the rivers', are worked out on the fill as it was
 * ({@link #straight}), so every river runs where it ran and every lake stands at the level it stood at. A plain is not worn
 * back round a river, whose water stands by the height the plain had; and a lake may follow the ground into a bay worn out
 * of the plain, for that ground was dry only while the plain lay on it (hydrology.RiverPieces).
 *
 * <p>A pure function of the place and the seed.
 */
public final class FillEdges {
    private FillEdges() {}

    /** Blocks between the nodes: the hollows' own. */
    static final double CELL = 128.0;
    /** How far round a column the plain is looked for, in nodes; the weight falls to nothing there. */
    static final int ROUND = 5;
    /** The spread of that weight across a straight edge, in blocks: what tells a distance from a share. */
    static final double SPREAD = 0.316 * ROUND * CELL;
    /** How far the edge moves out into the open and back into the plain at most, in blocks. */
    static final double OUT = 240.0, BACK = 360.0;
    /** The breadth of the broadest bays, in blocks; three finer waves lie on them, each half as broad as the last. */
    private static final double BAYS = 1100.0;
    /**
     * How broad the edge's long swings are, how far they carry it back and out, in blocks. Out less far than back:
     * a cape right across a narrow lake cuts it in two.
     */
    private static final double SWINGS = 3000.0, SWING = 300.0, SWING_OUT = 120.0;
    /** How much of a plain between two lakes of different levels is left standing, half of it, in blocks. */
    private static final double NECK = 100.0;
    /** How deep the shallow hollows of a plain are at most and how broad they are, in blocks. */
    static final double HOLLOWS = 0.8, HOLLOWS_WIDE = 900.0;
    /** How far from a river's floor a plain begins to sink in its hollows and from where it sinks whole, in blocks. */
    private static final double SINK_FROM = 120.0, SINK_WHOLE = 320.0;
    /** How wide the plain's slope down to the open ground is, in blocks. */
    static final double SLOPE = 128.0;
    /** How deep the fill at a node must be for the plain to be there whole, in blocks. */
    static final double WHOLE = 2.0;
    /** How far a plain must stand over the ground beside it to have an edge at all, and to have it whole, in blocks. */
    private static final double EDGE_FROM = 0.8, EDGE_WHOLE = 2.4;
    /**
     * How near a river's floor the plain is not worn back at all, in blocks: from there the edge may go back by as much as
     * the river is further off, so a river comes out to the lake on a headland of its own, as rivers do.
     */
    private static final double RIVER_NEAR = 60.0;
    /** How far out the small capes of an edge held by a river stand and how broad they are, and how softly it is held. */
    private static final double CAPES = 70.0, CAPES_WIDE = 300.0, SOFT = 50.0;
    /** How high over the sea a plain's edge begins to move, and from where it moves whole, in blocks. */
    private static final double SEA_FROM = 8.0, SEA_CLEAR = 14.0;

    /** What the nodes know: how much the ground is raised at one, and the ground there with that on it, in blocks. */
    interface Nodes {
        double fill(int i, int j);

        double top(int i, int j);

        /** Half the way between two lakes of different levels by way of the node ({@link ReliefValleys#neck}). */
        default double neck(int i, int j) {
            return ReliefValleys.REACH;
        }
    }

    /** Where the nodes' four numbers ({@link #node}) are kept: an array, and the place in it a node's begin. */
    interface Kept {
        double[] of(int i, int j);

        int at(int i, int j);
    }

    /** Set while the ground is read for a drainage, which is worked out on the fill as it was. */
    private static final ThreadLocal<boolean[]> STRAIGHT = ThreadLocal.withInitial(() -> new boolean[1]);

    static boolean on() {
        return com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.FILL_EDGES);
    }

    /** A reading of the ground made with every plain as it was filled: what the drainages are worked out on. */
    static double straight(java.util.function.DoubleSupplier ground) {
        boolean[] s = STRAIGHT.get();
        boolean was = s[0];
        s[0] = true;
        try {
            return ground.getAsDouble();
        } finally {
            s[0] = was;
        }
    }

    /**
     * What a node hands to the columns round it: the share of the country round it the plain covers, the plain's height
     * there, and how far the plain stands over the ground it does not cover, into {@code out} at {@code o}.
     */
    static void node(Nodes n, int i, int j, double[] out, int o) {
        double all = 0, in = 0, high = 0, open = 0, over = 0;
        for (int pass = 0; pass < 2; pass++) {
            double plain = in > 0 ? high / in : 0.0;
            if (pass == 1 && !(in > 0)) break;
            for (int a = -ROUND + 1; a < ROUND; a++) {
                for (int b = -ROUND + 1; b < ROUND; b++) {
                    double r2 = (a * a + b * b) / (double) (ROUND * ROUND);
                    if (r2 >= 1) continue;
                    double w = (1 - r2) * (1 - r2) * (1 - r2);
                    double is = ReliefGround.clamp(n.fill(i + a, j + b) / WHOLE, 0.0, 1.0);
                    if (pass == 0) {
                        all += w;
                        in += w * is;
                        if (is > 0) high += w * is * n.top(i + a, j + b);
                    } else if (is < 1) {
                        open += w * (1 - is);
                        over += w * (1 - is) * Math.max(0.0, plain - n.top(i + a, j + b));
                    }
                }
            }
        }
        out[o] = in / all;
        out[o + 1] = in > 0 ? high / in : Double.NEGATIVE_INFINITY;
        out[o + 2] = open > 0 ? over / open : 0.0;
        out[o + 3] = in > 0 && in < all ? n.neck(i, j) : ReliefValleys.REACH;
    }

    /**
     * The nodes' four numbers at a column, read smoothly between the nine nodes round it, into {@code out}; false where no
     * plain is near, or nothing but plain.
     */
    static boolean read(Kept kept, double x, double z, double[] out) {
        double fx = x / CELL - 0.5, fz = z / CELL - 0.5;
        int i0 = (int) Math.floor(fx + 0.5), j0 = (int) Math.floor(fz + 0.5);
        double tx = fx - i0, tz = fz - j0, share = 0, plain = 0, over = 0, neck = 0;
        for (int a = -1; a <= 1; a++) {
            double wx = a == 0 ? 0.75 - tx * tx : 0.5 * (0.5 + a * tx) * (0.5 + a * tx);
            for (int b = -1; b <= 1; b++) {
                double w = wx * (b == 0 ? 0.75 - tz * tz : 0.5 * (0.5 + b * tz) * (0.5 + b * tz));
                double[] p = kept.of(i0 + a, j0 + b);
                int at = kept.at(i0 + a, j0 + b);
                neck += w * p[at + 3];
                if (!(p[at] > 0)) continue;
                share += w * p[at];
                plain += w * p[at] * p[at + 1];
                over += w * p[at + 2];
            }
        }
        if (!(share > 1e-4) || share > 0.9999) return false;
        out[0] = share;
        out[1] = plain / share;
        out[2] = over;
        out[3] = neck;
        return true;
    }

    /** How far inside a straight edge a column lies that has this share of plain round it, in blocks; below 0 outside. */
    static double inside(double share) {
        double s = ReliefGround.clamp(share, 1e-4, 1 - 1e-4);
        // The inverse of the bell curve's running sum, near enough (Tukey's lambda).
        return SPREAD * (Math.pow(s, 0.135) - Math.pow(1 - s, 0.135)) / 0.1975;
    }

    /**
     * How much a column is raised or, below 0, lowered from the fill as it was, in blocks: {@code share}, {@code plain} and
     * {@code over} are the nodes' three read there, {@code fill} the fill itself, {@code top} the broad ground with it on, and
     * {@code wave} how far the edge is moved, in blocks, out into the open or, below 0, back.
     */
    static double change(double share, double plain, double over, double fill, double top, double wave) {
        double edge = ReliefGround.smooth((over - EDGE_FROM) / (EDGE_WHOLE - EDGE_FROM))
                * ReliefGround.smooth((top - ReliefGround.SEA - SEA_FROM) / (SEA_CLEAR - SEA_FROM));
        if (!(edge > 0)) return 0.0;
        double at = inside(share), moved = at + wave;
        double on = ReliefGround.clamp(moved / SLOPE + 0.5, 0.0, 1.0);
        // Deep in the plain it stands as it was filled; its height there is not the mean of the country round it.
        double deep = ReliefGround.smooth((at - BACK - 0.5 * SLOPE) / SLOPE);
        double whole = Math.max(fill, plain - (top - fill));
        return edge * (1 - deep) * (on * whole - fill);
    }

    /** The edge's noise at a column, -1 to 1. */
    static double wave(long seed, double x, double z) {
        return ReliefGround.clamp(1.7 * Simplex.fbm(seed ^ 0xED6E5L, x, z, BAYS, 4, 0.55), -1.0, 1.0);
    }

    /**
     * How far the edge is moved at a column with no river near, in blocks: the bays, and long swings under them. The
     * bays alone wander about a line that stays where it was, so a side several kilometres long was seen from far as
     * the straight line it had been.
     */
    static double wander(long seed, double x, double z) {
        double wave = wave(seed, x, z);
        double swing = ReliefGround.clamp(1.9 * Simplex.fbm(seed ^ 0x5714E5L, x, z, SWINGS, 2, 0.35), -1.0, 1.0);
        return ReliefGround.clamp(wave * (wave > 0 ? OUT : BACK) + swing * (swing > 0 ? SWING_OUT : SWING), -BACK, OUT);
    }

    /**
     * How far a filled plain sinks at a column in its shallow hollows, in blocks. A lake against a plain that rises a
     * block in half a kilometre has its shore along a line of level, and with nothing on the plain that line ran dead
     * straight. The plain only sinks: raised by half a block, it came up through a lake's shallows and cut the lake in two.
     */
    static double sunk(long seed, double x, double z, double fill) {
        double whole = ReliefGround.smooth(fill / WHOLE);
        if (!(whole > 0)) return 0.0;
        return HOLLOWS * whole * ReliefGround.clamp(0.5 + 0.9 * Simplex.fbm(seed ^ 0x53E11L, x, z, HOLLOWS_WIDE, 3, 0.5), 0.0, 1.0);
    }

    /** How far a column lies from the floor of the nearest river that does not run in a lake there, in blocks. */
    private static double river(int x, int z) {
        return ReliefValleys.tile(x >> ReliefGround.SHIFT, z >> ReliefGround.SHIFT).floorOffLakes(x, z);
    }

    private static final ThreadLocal<double[]> READ = ThreadLocal.withInitial(() -> new double[4]);

    /** How much a column's ground is moved from the fill as it was, in blocks; 0 for a drainage and in an older world. */
    static double shift(int x, int z, double fill, double base) {
        if (!on() || STRAIGHT.get()[0]) return 0.0;
        double sunk = sunk(Relief.seed(), x, z, fill);
        // A river's bank is not let down under its water: only a lake's may be.
        if (sunk > 0) sunk *= ReliefGround.smooth((river(x, z) - SINK_FROM) / (SINK_WHOLE - SINK_FROM));
        double[] r = READ.get();
        if (!ReliefBasins.edge(x, z, r)) return -sunk;
        double wave = wander(Relief.seed(), x, z);
        // Where a river's hold could bring the edge out to this column, and further than the wave has it, the river is asked.
        if (wave < CAPES + SOFT && inside(r[0]) + CAPES + SOFT > -0.5 * SLOPE) {
            // Held there it still has small capes, out into the open only; and it goes over to being held without a corner.
            double held = CAPES * ReliefGround.clamp(0.5 + 0.9 * Simplex.fbm(Relief.seed() ^ 0xCA9E5L, x, z, CAPES_WIDE, 3, 0.5), 0.0, 1.0)
                    - Math.max(0.0, Math.min(river(x, z), r[3] - NECK) - RIVER_NEAR);
            double off = Math.max(0.0, 1.0 - Math.abs(wave - held) / SOFT);
            wave = Math.max(wave, held) + 0.25 * SOFT * off * off;
        }
        return change(r[0], r[1], r[2], fill, base + fill, wave) - sunk;
    }
}
