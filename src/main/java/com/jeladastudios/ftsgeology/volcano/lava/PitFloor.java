// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import java.util.Arrays;

/**
 * The floor of the pit a lava vent is asked for in (round 355, the owner's fourth point): lava started in a crater must
 * rise in it as a pond and leave over the lowest point of its rim, so its vent belongs on the crater's floor, not on
 * the column a player happened to point at on the crater's inner wall.
 *
 * <h2>How the pit is found</h2>
 * A priority flood from the asked column over the ground round it, out to {@code radius} columns: columns are taken
 * lowest level first, a column's level being the highest ground on the lowest way to it from the start (Barnes et al.
 * 2014, priority-flood). The level at which the flood first reaches the edge of the circle is the pit's spill level,
 * the height of the lowest notch in its rim, and the columns taken below that level are the pit. Where the asked
 * column stands no lower than the way out (on a slope or a rim) there is no pit: the vent stays where it was asked.
 * A pit shallower than {@code minDepth}, a dip in the ground rather than a crater, leaves the vent where it was asked
 * too. Columns with no ground (NaN: water, a trunk, unloaded ground) are walls the flood does not cross.
 *
 * <p>The new vent is the pit's lowest column, the nearest to the asked one where several are as low. Pure: heights
 * come from a function, so tests can give it a bowl, a slope or a breached crater. Bounded: at most
 * {@code (2 radius + 1)^2} columns are read, once, when a flow starts.</p>
 */
public final class PitFloor {

    /** What the search found. {@code moved} false leaves the vent where it was asked; the other fields still say why. */
    public static final class Result {
        /** The vent: the pit's lowest column, or the asked one. */
        public final int x, z;
        /** Whether the vent was moved to a pit's floor. */
        public final boolean moved;
        /** The pit's floor and spill level (its rim's lowest notch), in the ground's units; NaN where not found. */
        public final double floor, spill;
        /** The rim's lowest notch: the column on the way out that stands at the spill level. */
        public final int notchX, notchZ;
        /** Columns in the pit, under the spill level. */
        public final int columns;
        /**
         * What the pit holds up to its spill level: the sum over its columns of the spill level less their ground, in
         * the ground's units times columns (multiply by a column's area for a volume).
         */
        public final double hold;

        /** The columns in the pit, by their place in the search's square, and that square's middle and radius. */
        private boolean[] in;
        private int midX, midZ, radius;

        /** How far round the asked place it was searched, columns. */
        public int searched() {
            return radius;
        }

        /** Whether column {@code (cx, cz)} is in the pit, its ground under the spill level (round 407). */
        public boolean has(int cx, int cz) {
            int dx = cx - midX, dz = cz - midZ;
            if (in == null || Math.abs(dx) > radius || Math.abs(dz) > radius) return false;
            return in[(dz + radius) * (2 * radius + 1) + dx + radius];
        }

        Result(int x, int z, boolean moved, double floor, double spill, int notchX, int notchZ, int columns, double hold) {
            this.x = x;
            this.z = z;
            this.moved = moved;
            this.floor = floor;
            this.spill = spill;
            this.notchX = notchX;
            this.notchZ = notchZ;
            this.columns = columns;
            this.hold = hold;
        }
    }

    private static final int[] DX = {1, 1, 0, -1, -1, -1, 0, 1};
    private static final int[] DZ = {0, 1, 1, 1, 0, -1, -1, -1};

    private PitFloor() {}

    /** No pit looked for: the vent stays where it is asked (round 418, a crack on a mountain's flank). */
    public static Result none(int x, int z) {
        return new Result(x, z, false, Double.NaN, Double.NaN, x, z, 0, 0.0);
    }

    /**
     * Finds the floor of the pit round {@code x, z}.
     *
     * @param ground   the ground's top at a column, NaN where there is none
     * @param radius   how far out the flood looks, columns; a crater wider than this is not seen whole
     * @param minDepth how deep a pit must be under its spill level to count, in the ground's units
     */
    public static Result find(LavaGround ground, int x, int z, int radius, double minDepth) {
        double g0 = ground.top(x, z);
        if (Double.isNaN(g0)) return new Result(x, z, false, Double.NaN, Double.NaN, x, z, 0, 0.0);
        int n = 2 * radius + 1;
        double[] g = new double[n * n];
        Arrays.fill(g, Double.NaN);
        boolean[] read = new boolean[n * n];
        double[] level = new double[n * n];
        Arrays.fill(level, Double.POSITIVE_INFINITY);
        boolean[] taken = new boolean[n * n];
        int[] from = new int[n * n];
        int c0 = radius * n + radius;
        g[c0] = g0;
        read[c0] = true;
        // A binary heap of cells by level, ties by the order they were put in, so the search is the same each time.
        Heap heap = new Heap(64);
        level[c0] = g0;
        heap.push(g0, c0);
        double spill = Double.NaN;
        int exit = -1;
        while (heap.size > 0) {
            double l = heap.topLevel();
            int i = heap.pop();
            if (taken[i]) continue;
            taken[i] = true;
            int dx = i % n - radius, dz = i / n - radius;
            if (dx * dx + dz * dz >= radius * radius) {
                spill = l;
                exit = i;
                break;
            }
            for (int d = 0; d < 8; d++) {
                int nx = dx + DX[d], nz = dz + DZ[d];
                int j = (nz + radius) * n + nx + radius;
                if (taken[j]) continue;
                if (!read[j]) {
                    read[j] = true;
                    g[j] = ground.top(x + nx, z + nz);
                }
                if (Double.isNaN(g[j])) continue;
                double lj = Math.max(l, g[j]);
                if (lj < level[j]) {
                    level[j] = lj;
                    from[j] = i;
                    heap.push(lj, j);
                }
            }
        }
        if (exit < 0) return new Result(x, z, false, Double.NaN, Double.NaN, x, z, 0, 0.0);
        // The notch: on the way the flood went out, walked back from the edge, the highest column nearest the pit.
        int notch = exit;
        for (int i = exit; ; i = from[i]) {
            if (g[i] >= g[notch]) notch = i;
            if (i == c0) break;
        }
        int nX = x + notch % n - radius, nZ = z + notch / n - radius;
        // The pit: columns taken under the spill level. Its lowest, nearest the asked column where several are as low.
        int best = -1, columns = 0;
        double floor = Double.POSITIVE_INFINITY;
        int bestD2 = Integer.MAX_VALUE;
        double hold = 0.0;
        boolean[] in = new boolean[n * n];
        for (int i = 0; i < n * n; i++) {
            if (!taken[i] || !(level[i] < spill)) continue;
            in[i] = true;
            columns++;
            hold += spill - g[i];
            int dx = i % n - radius, dz = i / n - radius;
            int d2 = dx * dx + dz * dz;
            if (g[i] < floor || g[i] == floor && d2 < bestD2) {
                floor = g[i];
                best = i;
                bestD2 = d2;
            }
        }
        if (best < 0 || spill - floor < minDepth) {
            return new Result(x, z, false, best < 0 ? g0 : floor, spill, nX, nZ, columns, hold);
        }
        Result found = new Result(x + best % n - radius, z + best / n - radius, true, floor, spill, nX, nZ, columns, hold);
        found.in = in;
        found.midX = x;
        found.midZ = z;
        found.radius = radius;
        return found;
    }

    /** A small binary min-heap of (level, cell, order). */
    private static final class Heap {
        double[] lv;
        int[] cell;
        long[] order;
        int size;
        long next;

        Heap(int cap) {
            lv = new double[cap];
            cell = new int[cap];
            order = new long[cap];
        }

        boolean less(int a, int b) {
            return lv[a] < lv[b] || lv[a] == lv[b] && order[a] < order[b];
        }

        void swap(int a, int b) {
            double t = lv[a]; lv[a] = lv[b]; lv[b] = t;
            int c = cell[a]; cell[a] = cell[b]; cell[b] = c;
            long o = order[a]; order[a] = order[b]; order[b] = o;
        }

        void push(double l, int c) {
            if (size == lv.length) {
                lv = Arrays.copyOf(lv, size * 2);
                cell = Arrays.copyOf(cell, size * 2);
                order = Arrays.copyOf(order, size * 2);
            }
            lv[size] = l;
            cell[size] = c;
            order[size] = next++;
            int i = size++;
            while (i > 0) {
                int p = (i - 1) >> 1;
                if (!less(i, p)) break;
                swap(i, p);
                i = p;
            }
        }

        double topLevel() {
            return lv[0];
        }

        int pop() {
            int top = cell[0];
            size--;
            if (size > 0) {
                lv[0] = lv[size];
                cell[0] = cell[size];
                order[0] = order[size];
                int i = 0;
                while (true) {
                    int l = 2 * i + 1, r = l + 1, m = i;
                    if (l < size && less(l, m)) m = l;
                    if (r < size && less(r, m)) m = r;
                    if (m == i) break;
                    swap(i, m);
                    i = m;
                }
            }
            return top;
        }
    }
}
