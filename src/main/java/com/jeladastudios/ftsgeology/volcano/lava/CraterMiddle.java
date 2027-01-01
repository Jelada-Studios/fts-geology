// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * The middle of a crater's lake, or of its floor (round 416): where an eruption's column, its fountain and its bombs
 * come from. A crater was a funnel turned on a lathe, with the volcano's core in its middle; since craters have a ragged
 * rim and a lake with bays off to one side, the core's column may lie near the shore or on the wall.
 *
 * <p>Pure: a square of cells, each of the lake or not. Of the lake's parts the largest is taken; of its cells, one well
 * away from its shore, as near as such a one comes to the middle of the whole. The plain mean of a lake shaped like a
 * horn may lie on dry land, and the cell farthest from every shore may lie in one wide bay of it.</p>
 */
public final class CraterMiddle {

    /** How far from the shore the middle has to be, as a share of the farthest any cell is. */
    static final double WELL_IN = 0.6;
    /** How far from the shore a place chosen before may be and still be kept, as a share of the farthest any cell is. */
    static final double KEPT_IN = 0.4;

    /**
     * What was found: the chosen cell, how many cells its part has, and whether it is the place asked to be kept.
     * {@code part}: 0 for a cell of no part of it, else how many cells it is from the shore, 1 at the shore.
     */
    public record Found(int cell, int size, boolean kept, int[] part) {}

    private CraterMiddle() {}

    /**
     * The middle of the largest part of {@code in}, a square of {@code n} by {@code n} cells ({@code x * n + z}), or null
     * where no cell is of it. {@code keep}: a cell chosen before, kept while it is still well inside (-1 for none), so
     * that a lake that rises or spreads does not send its eruption's column from place to place.
     */
    public static Found of(boolean[] in, int n, int keep) {
        int[] label = new int[n * n], queue = new int[n * n];
        int best = 0, size = 0, labels = 0;
        for (int i = 0; i < in.length; i++) {
            if (!in[i] || label[i] != 0) continue;
            int count = fill(in, label, queue, n, i, ++labels);
            if (count > size) {
                size = count;
                best = labels;
            }
        }
        if (best == 0) return null;
        int[] away = away(label, queue, n, best);
        long sx = 0, sz = 0;
        int most = 0;
        for (int i = 0; i < away.length; i++) {
            if (away[i] == 0) continue;
            sx += i / n;
            sz += i % n;
            most = Math.max(most, away[i]);
        }
        if (keep >= 0 && keep < away.length && away[keep] > 0 && away[keep] >= KEPT_IN * most) return new Found(keep, size, true, away);
        double mx = sx / (double) size, mz = sz / (double) size, least = Double.MAX_VALUE;
        int cell = -1;
        for (int i = 0; i < away.length; i++) {
            if (away[i] == 0 || away[i] < WELL_IN * most) continue;
            double dx = i / n - mx, dz = i % n - mz, d = dx * dx + dz * dz;
            if (d < least) {
                least = d;
                cell = i;
            }
        }
        return new Found(cell, size, false, away);
    }

    /**
     * The lowest a column of lava may stand and be the lake's, by how many columns stand at each height ({@code count},
     * from the lowest up): two under the height most stand at, a step up and a step down counted with it. A lake is flat
     * and most of its columns stand at one height; the flow it spills over the rim goes down the mountain, joined to it by
     * its sides, and taken with it drew the middle out towards the slope. 0 where there is no lava.
     */
    public static int lowest(int[] count) {
        int at = 0, most = 0;
        for (int y = 0; y < count.length; y++) {
            int n = count[y] + (y > 0 ? count[y - 1] : 0) + (y + 1 < count.length ? count[y + 1] : 0);
            // The higher of two alike: the lake is over what runs out of it.
            if (n > 0 && n >= most) {
                most = n;
                at = y;
            }
        }
        return Math.max(0, at - 2);
    }

    /** Labels the cells joined to one by their sides; returns how many. */
    private static int fill(boolean[] in, int[] label, int[] queue, int n, int from, int as) {
        int head = 0, tail = 0;
        queue[tail++] = from;
        label[from] = as;
        while (head < tail) {
            int c = queue[head++], x = c / n, z = c % n;
            for (int k = 0; k < 4; k++) {
                int o = beside(n, x, z, k);
                if (o < 0 || !in[o] || label[o] != 0) continue;
                label[o] = as;
                queue[tail++] = o;
            }
        }
        return tail;
    }

    /** How many cells each of a part's is from its shore, 1 at the shore (the square's edge is shore too), 0 for the others. */
    private static int[] away(int[] label, int[] queue, int n, int part) {
        int[] away = new int[n * n];
        int head = 0, tail = 0;
        for (int i = 0; i < label.length; i++) {
            if (label[i] != part) continue;
            for (int k = 0; k < 4; k++) {
                int o = beside(n, i / n, i % n, k);
                if (o >= 0 && label[o] == part) continue;
                away[i] = 1;
                queue[tail++] = i;
                break;
            }
        }
        while (head < tail) {
            int c = queue[head++];
            for (int k = 0; k < 4; k++) {
                int o = beside(n, c / n, c % n, k);
                if (o < 0 || label[o] != part || away[o] != 0) continue;
                away[o] = away[c] + 1;
                queue[tail++] = o;
            }
        }
        return away;
    }

    private static int beside(int n, int x, int z, int k) {
        int ox = x + (k == 0 ? 1 : k == 1 ? -1 : 0), oz = z + (k == 2 ? 1 : k == 3 ? -1 : 0);
        return ox < 0 || oz < 0 || ox >= n || oz >= n ? -1 : ox * n + oz;
    }
}
