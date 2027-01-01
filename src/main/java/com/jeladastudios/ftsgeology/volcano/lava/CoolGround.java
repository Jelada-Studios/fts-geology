// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * The cooled ground of a lava flow evened out (round 355, the owner's third point): a set flow should lie on the land
 * as snow does, a smooth slope of layers that steps down with the ground under it and thins away at its edge, not as
 * a skin with lumps and holes in it.
 *
 * <h2>The rule</h2>
 * Every height here is in eighths of a block. For two columns side by side, A and B, with grounds {@code gA, gB} and set
 * surfaces {@code sA, sB} (ground and rock), A may stand over B by at most one eighth more than its ground does:
 * {@code sA - sB <= max(0, gA - gB) + 1}, and the same the other way round. On level ground the two differ by an
 * eighth at most. Down a step the rock may be as thick above as below, or an eighth thicker, so that a sheet of even
 * thickness steps down the slope as the ground does, the way snow layers do; it may be thicker below the step than
 * above (lava stands in the hollow at the foot of a step and in a crater), but its surface never stands more than an
 * eighth over the column above the step: a pond's surface is flat. The ground just past the flow's edge, where no lava
 * lay, counts as a column with no rock: an edge column on level ground, or over a drop, is an eighth thick at most,
 * and one against a bank may stand as high as the bank and an eighth over it.
 *
 * <h2>How it is evened out</h2>
 * While a pair breaks the rule, an eighth goes from the higher surface to the lower one, so the rock is moved, not
 * made or lost; a column that gives always keeps one eighth, so no hole opens where the lava lay, and a column where
 * the lava lay and set into nothing (its film) may be given rock. Where an edge column stands too high over the ground
 * beyond, its eighth goes to the lowest column of the flow beside it that lies two eighths or more under it, and is
 * taken off where there is none. Each move lowers the sum of the squared surfaces, and each cut the rock, so it ends;
 * columns are looked at again only when they or a neighbour changed. Columns with no known ground (water, a trunk, a
 * column the flow never read) are no part of the rule.
 *
 * <h2>Hollows fill (round 385)</h2>
 * A set flow does not lie on the land as an even slab: lava fills the lows first, and a cooled sheet buries the small
 * pits and troughs it ran over. So a column of the flow in a hollow ({@link #hollowAt}: along one axis the ground
 * rises on both sides, by half a block to two blocks, within {@link #REACH} columns) is filled as a pond is: a
 * neighbour of the flow on higher ground may stand over it by an eighth at most ({@link #fitsInto}), its rock going
 * down into the hollow, and the columns round that neighbour giving to it in turn by the rule above. A staircase is
 * no hollow (each step has a lower one beside it), so a flow on a slope keeps its sheet.
 *
 * <p>Pure: a rectangle of columns, worked over as many calls of {@link #step} as the time allows.</p>
 */
public final class CoolGround {

    /**
     * Metres of lava a column is drawn and set with, for {@code metres} modelled and the config's thickness scale (round
     * 375): only the first {@link #SCALED_UPTO} metres are scaled, so a thin Hawaiian sheet shows thick enough to read
     * while a pond's surface stays where the model has it, a fraction of a block over its spill point, and does not
     * stand above a crater's rim as a block of lava twice as deep as the lake.
     */
    public static double shownDepth(double metres, double scale) {
        return metres + (scale - 1.0) * Math.min(Math.max(0.0, metres), SCALED_UPTO);
    }

    /** The model's metres of lava shown as {@code shown} metres: {@link #shownDepth} the other way round (round 407). */
    public static double meltOf(double shown, double scale) {
        if (!(shown > 0.0)) return 0.0;
        return shown >= scale * SCALED_UPTO ? shown - (scale - 1.0) * SCALED_UPTO : shown / scale;
    }

    /** Metres of lava the thickness scale applies to. */
    public static final double SCALED_UPTO = 2.0;

    /** A column where the lava lay, which holds rock and may give and take it. */
    public static final byte IN = 1;
    /** A column past the flow's edge with a known ground and no rock: it bounds the flow and takes nothing. */
    public static final byte OUT = 2;
    /** A column with no known ground: no part of the rule. The default. */
    public static final byte FREE = 0;

    private static final int[] DX = {1, -1, 0, 0}, DZ = {0, 0, 1, -1};

    private final int w, h;
    private final byte[] kind;
    private final int[] ground, rock;
    private final boolean[] queued;
    /** The columns of the flow that lie in a hollow ({@link #hollowAt}), found when the work starts. */
    private final boolean[] hollow;
    private int[] queue;
    private int head, tail;
    private boolean started;
    private long ops;

    /** Eighths moved from one column to another, and taken off at the edge; columns found in a hollow. */
    public long moved, cut, hollows;

    public CoolGround(int w, int h) {
        this.w = w;
        this.h = h;
        this.kind = new byte[w * h];
        this.ground = new int[w * h];
        this.rock = new int[w * h];
        this.queued = new boolean[w * h];
        this.hollow = new boolean[w * h];
        this.queue = new int[Math.max(16, w * h + 1)];
    }

    /** How far along an axis a hollow's sides are looked for, columns; the least and most they rise, eighths. */
    public static final int REACH = 2, LEAST_RISE = 4, MOST_RISE = 16;

    /**
     * The rule between two columns of the flow when the second ({@code sB} over {@code gB}) lies in a hollow
     * ({@code hollowB}): a column on higher ground stands over it by an eighth at most, as over a pond; else
     * {@link #fits}.
     */
    public static boolean fitsInto(int sA, int gA, int sB, int gB, boolean hollowB) {
        if (hollowB && gA > gB) return sA - sB <= 1;
        return fits(sA, gA, sB, gB);
    }

    /**
     * Whether the column at {@code (x, z)} of the grounds given ({@code ground[z * w + x]}, {@code known} where a column
     * has a ground at all) lies in a hollow: along x or along z the ground rises on both sides, within {@link #REACH}
     * columns, by {@link #LEAST_RISE} to {@link #MOST_RISE} eighths, and falls on neither side before it rises.
     */
    public static boolean hollowAt(int[] ground, boolean[] known, int w, int h, int x, int z) {
        return rises(ground, known, w, h, x, z, 1, 0) && rises(ground, known, w, h, x, z, -1, 0)
                || rises(ground, known, w, h, x, z, 0, 1) && rises(ground, known, w, h, x, z, 0, -1);
    }

    private static boolean rises(int[] ground, boolean[] known, int w, int h, int x, int z, int dx, int dz) {
        int g = ground[z * w + x];
        for (int k = 1; k <= REACH; k++) {
            int bx = x + dx * k, bz = z + dz * k;
            if (bx < 0 || bz < 0 || bx >= w || bz >= h) return false;
            int b = bz * w + bx;
            if (!known[b] || ground[b] < g) return false;
            int rise = ground[b] - g;
            if (rise >= LEAST_RISE) return rise <= MOST_RISE;
        }
        return false;
    }

    /** Whether surface {@code sA} over ground {@code gA} keeps the rule against a column beside it. */
    public static boolean fits(int sA, int gA, int sB, int gB) {
        return sA - sB <= Math.max(0, gA - gB) + 1;
    }

    /**
     * The kind a column of the set flow takes: {@link #IN} where it has set into rock and the lava lay there, whether
     * molten lava was ever shown on it or it froze before its first lava was due to be shown (a front's cell may set
     * while its arrival still waits for the client's drawn edge) and so went straight to rock with thickness;
     * {@link #OUT} where no lava was shown and no rock set, the ground beyond the edge; {@link #FREE} otherwise (a
     * column still molten). A column that set with rock is never taken for the ground beyond: that would put a false
     * edge inside the flow, at the bare ground's height, and thin the rock of the columns round it.
     */
    public static byte kindOf(boolean lavaShown, boolean rockNow, int rockEighths) {
        if (rockNow && (lavaShown || rockEighths > 0)) return IN;
        if (!lavaShown && rockEighths <= 0) return OUT;
        return FREE;
    }

    public int width() {
        return w;
    }

    public int height() {
        return h;
    }

    /** Sets a column: its kind, its ground and its rock in eighths (rock is kept only for {@link #IN}). */
    public void set(int x, int z, byte k, int groundEighths, int rockEighths) {
        int i = z * w + x;
        kind[i] = k;
        ground[i] = groundEighths;
        rock[i] = k == IN ? Math.max(0, rockEighths) : 0;
    }

    /** The column's rock in eighths, as evened out so far. */
    public int rock(int x, int z) {
        return rock[z * w + x];
    }

    /**
     * Works until every column keeps the rule or the deadline ({@link System#nanoTime}) has passed; true once it is
     * done. {@code Long.MAX_VALUE} works it out in one go.
     */
    public boolean step(long deadline) {
        if (!started) {
            started = true;
            boolean[] known = new boolean[w * h];
            for (int i = 0; i < w * h; i++) known[i] = kind[i] != FREE;
            for (int i = 0; i < w * h; i++) {
                if (kind[i] != IN) continue;
                hollow[i] = hollowAt(ground, known, w, h, i % w, i / w);
                if (hollow[i]) hollows++;
                push(i);
            }
        }
        long most = 64L * w * h + 1024L;
        int n = 0;
        while (head != tail) {
            if ((++n & 255) == 0 && System.nanoTime() >= deadline) return false;
            int a = pop();
            look(a);
            if (++ops > most) {
                // Cannot happen (every change lowers a bounded sum); a guard so that a bug never holds the server.
                head = tail;
                return true;
            }
        }
        return true;
    }

    /** Keeps the rule between a column and each of its four neighbours, both ways. */
    private void look(int a) {
        if (kind[a] != IN) return;
        int ax = a % w, az = a / w;
        for (int d = 0; d < 4; d++) {
            int bx = ax + DX[d], bz = az + DZ[d];
            if (bx < 0 || bz < 0 || bx >= w || bz >= h) continue;
            int b = bz * w + bx;
            if (kind[b] == IN) {
                boolean changed = false;
                while (!fitsInto(ground[a] + rock[a], ground[a], ground[b] + rock[b], ground[b], hollow[b]) && rock[a] > 1) {
                    rock[a]--;
                    rock[b]++;
                    moved++;
                    changed = true;
                }
                while (!fitsInto(ground[b] + rock[b], ground[b], ground[a] + rock[a], ground[a], hollow[a]) && rock[b] > 1) {
                    rock[b]--;
                    rock[a]++;
                    moved++;
                    changed = true;
                }
                if (changed) {
                    push(a);
                    push(b);
                }
            } else if (kind[b] == OUT) {
                boolean changed = false;
                while (!fits(ground[a] + rock[a], ground[a], ground[b], ground[b]) && rock[a] > 1) {
                    int c = lowestBeside(a);
                    rock[a]--;
                    if (c >= 0) {
                        rock[c]++;
                        moved++;
                        push(c);
                    } else {
                        cut++;
                    }
                    changed = true;
                }
                if (changed) push(a);
            }
        }
    }

    /** The neighbour of the flow with the lowest surface two eighths or more under this column's; -1 for none. */
    private int lowestBeside(int a) {
        int ax = a % w, az = a / w;
        int best = -1, bestS = ground[a] + rock[a] - 1;
        for (int d = 0; d < 4; d++) {
            int bx = ax + DX[d], bz = az + DZ[d];
            if (bx < 0 || bz < 0 || bx >= w || bz >= h) continue;
            int b = bz * w + bx;
            if (kind[b] != IN) continue;
            int s = ground[b] + rock[b];
            if (s < bestS) {
                bestS = s;
                best = b;
            }
        }
        return best;
    }

    private void push(int i) {
        if (queued[i]) return;
        queued[i] = true;
        queue[tail] = i;
        tail = (tail + 1) % queue.length;
    }

    private int pop() {
        int i = queue[head];
        head = (head + 1) % queue.length;
        queued[i] = false;
        return i;
    }
}
