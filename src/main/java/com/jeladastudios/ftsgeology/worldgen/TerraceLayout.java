// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Where the pools and dams of a travertine terrace stair go (worlds since {@code WorldgenRevision.TRAVERTINE_TERRACES}),
 * worked out from the ground's heights alone before a block is written, so it can be checked and tested on its own.
 *
 * <p>The water runs down the fall line from its spring. Each pool stands one block under the one above (two where the
 * stair already stands three blocks proud of the slope, a curtain wall), is one block deep, and is as long as the slope
 * gives one step: about one block of water on a slope of one in two, three on one in four, seven on one in eight, with
 * its dam the last row. Its downhill edge bulges, in one lobe or two. Where the slope is steeper than the stair the
 * stair is built out over it, never more than {@link #FILL} blocks under a pool's floor.</p>
 *
 * <p>Leak-proof by construction: every cell beside a pool's water is its own water, its dam, or a cell a higher pool
 * took, which stands solid at least as high as this pool's water. A dam that would stand more than {@link #RIM_FILL}
 * blocks over the ground, off the grid, or on ground that may not be touched, is moved one cell in.</p>
 */
public final class TerraceLayout {

    /** What a cell is. */
    public static final byte NONE = 0, WATER = 1, RIM = 2, DRY = 3, DRY_RIM = 4;
    /** Ground that may not be built on or cut: no ground, standing water, a build, the sea's level. */
    public static final int INVALID = Integer.MIN_VALUE;

    /** How far a pool cuts into ground higher than its water, and builds out under its floor over lower ground. */
    static final int CUT = 2, FILL = 2;
    /** How far a dam may stand over its ground. */
    static final int RIM_FILL = 4;
    /** A pool's length along the fall, its dam and bulge in. */
    static final int MAX_LEN = 8;
    /** How far a curtain step drops. */
    static final int CURTAIN = 2;
    /** The fewest pools a stair is built with, and the fewest water cells a pool has. */
    static final int MIN_POOLS = 3, MIN_WATER = 3;

    /** One pool: its water level, how many water cells, its length of water rows and width, and whether it is dry. */
    public record Pool(int level, int water, int rows, int width, boolean dry) {}

    final int r;
    final int size;
    final int[] ground;
    final byte[] kind;
    final int[] level;
    final short[] owner;
    final List<Pool> pools = new ArrayList<>();
    /** The cell of the spring's eye in the top pool, one block deeper; -1 for none. */
    int eye = -1;

    private TerraceLayout(int[] ground, int r) {
        this.r = r;
        this.size = 2 * r + 1;
        this.ground = ground;
        this.kind = new byte[size * size];
        this.level = new int[size * size];
        this.owner = new short[size * size];
        java.util.Arrays.fill(owner, (short) -1);
    }

    public int radius() { return r; }
    public int size() { return size; }
    public List<Pool> pools() { return pools; }
    public byte kind(int i, int j) { return kind[i * size + j]; }
    public int level(int i, int j) { return level[i * size + j]; }
    public int ground(int i, int j) { return ground[i * size + j]; }
    public int eyeCell() { return eye; }
    public boolean empty() { return pools.isEmpty(); }

    private static final double[][] DIRS = new double[16][];
    static {
        for (int k = 0; k < 16; k++) DIRS[k] = new double[]{Math.cos(k * Math.PI / 8), Math.sin(k * Math.PI / 8)};
    }

    private int g(int i, int j) {
        if (i < 0 || j < 0 || i >= size || j >= size) return INVALID;
        return ground[i * size + j];
    }

    /** The ground at a point, from the cell it falls in. */
    private int gAt(double x, double z) {
        return g((int) Math.round(x), (int) Math.round(z));
    }

    /** The mean fall per block along a direction from a point, over {@code len} blocks, three lines across. */
    private double fall(double x, double z, double[] d, int len) {
        double sum = 0;
        int n = 0;
        for (int off = -1; off <= 1; off++) {
            double ox = x - d[1] * off, oz = z + d[0] * off;
            int a = gAt(ox, oz), b = gAt(ox + d[0] * len, oz + d[1] * len);
            if (a == INVALID || b == INVALID) continue;
            sum += (a - b) / (double) len;
            n++;
        }
        return n == 0 ? Double.NaN : sum / n;
    }

    /**
     * Plans the stair from the cell in the middle of the grid.
     *
     * @param ground the ground's height for each cell, {@code ground[i * size + j]} with i along x; {@link #INVALID}
     *               where nothing may be built
     * @param r      the grid's reach from its middle; no water or dam goes within one cell of its edge
     * @param seed   the stair's own dice
     */
    public static TerraceLayout plan(int[] ground, int r, long seed) {
        TerraceLayout t = new TerraceLayout(ground, r);
        t.lay(new java.util.Random(seed));
        return t;
    }

    private void lay(java.util.Random rnd) {
        int c = r;
        int w0 = g(c, c);
        if (w0 == INVALID) return;
        // Downhill: the steepest of sixteen ways over twelve blocks.
        int dir = -1;
        double best = 0.6 / 12.0;
        for (int k = 0; k < 16; k++) {
            double f = fall(c, c, DIRS[k], 12);
            if (!Double.isNaN(f) && f > best) { best = f; dir = k; }
        }
        if (dir < 0) return;

        int width0 = 4 + rnd.nextInt(4);
        int most = 8 + rnd.nextInt(9);
        double ex = c, ez = c;
        int water = w0;
        List<int[]> built = new ArrayList<>();
        for (int p = 0; p < most; p++) {
            double[] d = DIRS[dir];
            double sl = fall(ex, ez, d, 8);
            int total = Double.isNaN(sl) || sl <= 1.0 / 7.5 ? MAX_LEN : Math.max(2, Math.min(MAX_LEN, (int) Math.round(1.0 / sl)));
            int rows = total - 1;
            int bulge = rows >= 2 ? 1 : 0;
            if (rows >= 5 && rnd.nextBoolean()) bulge = 2;
            bulge = Math.min(bulge, MAX_LEN - rows);
            int width = Math.max(3, Math.min(8, width0 + rnd.nextInt(3) - 1));
            double half = width / 2.0;
            boolean twoLobes = width >= 6 && rnd.nextBoolean();
            double back = p == 0 ? 1.5 : 2.5;

            // The cells of this pool: in its frame, on ground it can cut or build out over, not taken by a pool above.
            List<Integer> cand = new ArrayList<>();
            int reach = 12;
            int ci = (int) Math.round(ex), cj = (int) Math.round(ez);
            for (int i = ci - reach; i <= ci + reach; i++) {
                for (int j = cj - reach; j <= cj + reach; j++) {
                    if (i < 1 || j < 1 || i >= size - 1 || j >= size - 1) continue;
                    double vx = i - ex, vz = j - ez;
                    double s = vx * d[0] + vz * d[1], tt = -vx * d[1] + vz * d[0];
                    if (Math.abs(tt) >= half) continue;
                    double u = tt / half;
                    double b = twoLobes ? 1 - (2 * Math.abs(u) - 1) * (2 * Math.abs(u) - 1) : 1 - u * u;
                    if (s < -back || s >= rows - 0.5 + bulge * b) continue;
                    int idx = i * size + j;
                    if (owner[idx] >= 0) continue;
                    int gg = ground[idx];
                    if (gg == INVALID || gg > water + CUT || gg < water - 1 - FILL) continue;
                    cand.add(idx);
                }
            }
            // One body of water: the cells joined to the one nearest the entry.
            java.util.Set<Integer> body = connected(cand, ci, cj);
            // Dams that would stand too high or off good ground: the water cell beside one becomes a dam itself.
            List<Integer> eroded = new ArrayList<>();
            for (int idx : body) {
                int i = idx / size, j = idx % size;
                for (int[] o : N4) {
                    int ni = i + o[0], nj = j + o[1];
                    int nIdx = ni * size + nj;
                    if (ni >= 0 && nj >= 0 && ni < size && nj < size && (body.contains(nIdx) || owner[nIdx] >= 0)) continue;
                    if (badRim(ni, nj, water)) { eroded.add(idx); break; }
                }
            }
            body.removeAll(eroded);
            body = connected(new ArrayList<>(body), ci, cj);
            if (body.size() < MIN_WATER) break;

            short me = (short) built.size();
            for (int idx : body) { kind[idx] = WATER; level[idx] = water; owner[idx] = me; }
            int rims = 0;
            for (int idx : body) {
                int i = idx / size, j = idx % size;
                for (int[] o : N4) {
                    int nIdx = (i + o[0]) * size + (j + o[1]);
                    if (owner[nIdx] >= 0) continue;
                    kind[nIdx] = RIM;
                    level[nIdx] = water;
                    owner[nIdx] = me;
                    rims++;
                }
            }
            if (p == 0) eye = nearest(body, ci, cj);
            built.add(new int[]{water, body.size(), rows, width});

            // On past the dam: the furthest water down the middle line, and one row of dam.
            double far = -1;
            for (int idx : body) {
                int i = idx / size, j = idx % size;
                double vx = i - ex, vz = j - ez;
                if (Math.abs(-vx * d[1] + vz * d[0]) < 1.0) far = Math.max(far, vx * d[0] + vz * d[1]);
            }
            if (far < 0) far = rows - 1;
            double nx = ex + d[0] * (far + 2), nz = ez + d[1] * (far + 2);
            int gn = groundAcross(nx, nz, d);
            if (gn == INVALID || gn > water - 1 + CUT) break;   // the hill does not go on down
            int step = water - 1 - gn >= 3 ? CURTAIN : 1;
            water -= step;
            ex = nx;
            ez = nz;
            // Follow the hill a sixteenth at most each pool.
            double keep = fall(ex, ez, DIRS[dir], 8);
            int turn = dir;
            for (int k = -1; k <= 1; k += 2) {
                int dk = (dir + k + 16) & 15;
                double f = fall(ex, ez, DIRS[dk], 8);
                if (!Double.isNaN(f) && (Double.isNaN(keep) || f > keep + 0.05)) { keep = f; turn = dk; }
            }
            dir = turn;
        }
        if (built.size() < MIN_POOLS) {
            java.util.Arrays.fill(kind, NONE);
            java.util.Arrays.fill(owner, (short) -1);
            eye = -1;
            return;
        }
        // The lower pools have gone dry, the spring having moved off them: grey and empty. Now and then all run.
        int active = rnd.nextDouble() < 0.35 ? built.size()
                : Math.max(2, (int) Math.ceil(built.size() * (0.5 + 0.4 * rnd.nextDouble())));
        for (int idx = 0; idx < kind.length; idx++) {
            if (owner[idx] < active || kind[idx] == NONE) continue;
            kind[idx] = kind[idx] == WATER ? DRY : DRY_RIM;
        }
        for (int p = 0; p < built.size(); p++) {
            int[] b = built.get(p);
            pools.add(new Pool(b[0], b[1], b[2], b[3], p >= active));
        }
    }

    private static final int[][] N4 = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /** Whether a dam here could not be built for water at {@code water}: off the grid, on bad ground, or too high over it. */
    private boolean badRim(int i, int j, int water) {
        if (i < 0 || j < 0 || i >= size || j >= size) return true;
        int gg = ground[i * size + j];
        return gg == INVALID || gg < water - RIM_FILL;
    }

    /** The ground across the fall line at a point: the middle of three readings that are there. */
    private int groundAcross(double x, double z, double[] d) {
        int[] v = new int[3];
        int n = 0;
        for (int off = -1; off <= 1; off++) {
            int gg = gAt(x - d[1] * off, z + d[0] * off);
            if (gg != INVALID) v[n++] = gg;
        }
        if (n == 0) return INVALID;
        java.util.Arrays.sort(v, 0, n);
        return v[n / 2];
    }

    private int nearest(java.util.Collection<Integer> cells, int ci, int cj) {
        int best = -1;
        long bd = Long.MAX_VALUE;
        for (int idx : cells) {
            int i = idx / size, j = idx % size;
            long dd = (long) (i - ci) * (i - ci) + (long) (j - cj) * (j - cj);
            if (dd < bd || dd == bd && idx < best) { bd = dd; best = idx; }
        }
        return best;
    }

    /** The cells of {@code cand} joined, side to side, to the one nearest i, j. */
    private java.util.Set<Integer> connected(List<Integer> cand, int ci, int cj) {
        java.util.Set<Integer> all = new java.util.HashSet<>(cand);
        java.util.Set<Integer> out = new java.util.LinkedHashSet<>();
        if (all.isEmpty()) return out;
        int start = nearest(all, ci, cj);
        ArrayDeque<Integer> q = new ArrayDeque<>();
        q.add(start);
        out.add(start);
        while (!q.isEmpty()) {
            int idx = q.poll();
            int i = idx / size, j = idx % size;
            for (int[] o : N4) {
                int ni = i + o[0], nj = j + o[1];
                if (ni < 0 || nj < 0 || ni >= size || nj >= size) continue;
                int n = ni * size + nj;
                if (all.contains(n) && out.add(n)) q.add(n);
            }
        }
        return out;
    }

    /**
     * Whether every water cell is held on all four sides by its own water or by a cell planned solid at least as high
     * as the water, or by natural ground at least that high: what {@link #plan} promises. For the tests.
     */
    public boolean sealed() {
        for (int idx = 0; idx < kind.length; idx++) {
            if (kind[idx] != WATER) continue;
            int i = idx / size, j = idx % size, w = level[idx];
            for (int[] o : N4) {
                int ni = i + o[0], nj = j + o[1];
                if (ni < 0 || nj < 0 || ni >= size || nj >= size) return false;
                int n = ni * size + nj;
                if (kind[n] == WATER && owner[n] == owner[idx]) continue;
                if (kind[n] == RIM || kind[n] == DRY_RIM) { if (level[n] < w) return false; continue; }
                if (kind[n] == WATER || kind[n] == DRY) { if (level[n] - 1 < w) return false; continue; }
                if (ground[n] == INVALID || ground[n] < w) return false;
            }
        }
        return true;
    }
}
