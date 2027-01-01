// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import java.util.Arrays;

/**
 * A lake's shore under its water (LAKE_SHELVES). A lake's floor was the hollow it stands in, cut two blocks under the
 * water wherever the hollow was shallower: at the water's edge the ground fell those two blocks at once, all the way
 * round every lake, and in a narrow valley the hollow's own side fell on from there, six to nineteen blocks deep a
 * few blocks from the bank. A real shore shelves: wading depth for the first few paces, then deeper.
 *
 * <p>Here the water may stand a block deep for the first four blocks from the shore, two for the next four and three
 * to twelve blocks out, and from there half a block deeper for every block further in; where the hollow is shallower
 * than that it is the floor, as before. A narrow lake is shallow for the same reason: thirty blocks across, no
 * column of it is further than fifteen from a shore, so none is deeper than five. Only the ground under the water is
 * raised: the water's level and the columns it covers are what they were.</p>
 *
 * <p>How far a column lies from the shore is read off the lake's own grid of depths ({@link RiverPieces.LakeMask}),
 * worked out once a lake: the line where its depth is nothing, found on the grid's edges, and the distance carried
 * from there over the grid. Nothing of the world is read.</p>
 */
public final class LakeShelf {

    private LakeShelf() {}

    /** Blocks of shore to each block of depth on the shelf. */
    static final double TREAD = 4.0;
    /** How far out the shelf runs, blocks, and how deep the water stands at its edge. */
    static final double REACH = 12.0;
    static final int EDGE = 3;
    /** Blocks deeper for each block further in, past the shelf. */
    static final double DROP = 0.5;

    /**
     * The most blocks of water over a column {@code d} blocks in from the shore: 1 at the water's edge (and for a
     * column the grid puts on the shore itself, or just past it).
     */
    public static int depth(double d) {
        if (!(d > 0)) return 1;
        if (d <= REACH) return Math.max(1, (int) Math.ceil(d / TREAD));
        return EDGE + (int) Math.ceil((d - REACH) * DROP);
    }

    /**
     * The distance to the shore at every point of a lake's grid and of one ring round it, in blocks: over 0 under the
     * water, under 0 on dry ground. {@code depth} is the lake's grid of {@code wi} by {@code wk} points {@code grid}
     * blocks apart, how deep the water stands at each (at or under 0, or NaN, where it is dry); {@code lift} how far
     * over the lake's level a raised part's water stands at each point, or null: where two parts of different levels
     * meet is a shore too, the water falling from one to the other there. The answer is {@code wi + 2} by
     * {@code wk + 2}, the lake's first point at 1, 1.
     */
    static float[] distances(float[] depth, float[] lift, int wi, int wk, int grid) {
        int w = wi + 2, h = wk + 2;
        float[] v = new float[w * h];
        Arrays.fill(v, -grid);
        float[] up = lift == null ? null : new float[w * h];
        for (int b = 0; b < wk; b++) {
            for (int a = 0; a < wi; a++) {
                float d = depth[a + wi * b];
                int k = a + 1 + (b + 1) * w;
                v[k] = Float.isNaN(d) ? -grid : d;
                if (up != null) up[k] = lift[a + wi * b];
            }
        }
        float[] out = new float[w * h];
        Arrays.fill(out, Float.MAX_VALUE);
        // The shore's crossings of the grid's edges, each stamped on the points round it at its true distance.
        for (int j = 0; j < h; j++) {
            for (int i = 0; i < w; i++) {
                int k = i + j * w;
                if (i + 1 < w) cross(v, up, out, w, h, grid, k, k + 1, i, j, 1, 0);
                if (j + 1 < h) cross(v, up, out, w, h, grid, k, k + w, i, j, 0, 1);
            }
        }
        // Carried on from there, a step along the grid and a step across it at their own lengths, there and back.
        float side = grid, slant = (float) (grid * Math.sqrt(2.0));
        for (int j = 0; j < h; j++) {
            for (int i = 0; i < w; i++) {
                int k = i + j * w;
                float d = out[k];
                if (i > 0) d = Math.min(d, add(out[k - 1], side));
                if (j > 0) {
                    d = Math.min(d, add(out[k - w], side));
                    if (i > 0) d = Math.min(d, add(out[k - w - 1], slant));
                    if (i + 1 < w) d = Math.min(d, add(out[k - w + 1], slant));
                }
                out[k] = d;
            }
        }
        for (int j = h - 1; j >= 0; j--) {
            for (int i = w - 1; i >= 0; i--) {
                int k = i + j * w;
                float d = out[k];
                if (i + 1 < w) d = Math.min(d, add(out[k + 1], side));
                if (j + 1 < h) {
                    d = Math.min(d, add(out[k + w], side));
                    if (i + 1 < w) d = Math.min(d, add(out[k + w + 1], slant));
                    if (i > 0) d = Math.min(d, add(out[k + w - 1], slant));
                }
                out[k] = d;
            }
        }
        for (int k = 0; k < out.length; k++) {
            // A grid with no shore on it at all holds no water: its ring is dry.
            if (out[k] == Float.MAX_VALUE) out[k] = grid;
            if (!(v[k] > 0)) out[k] = -out[k];
        }
        return out;
    }

    private static float add(float d, float step) {
        return d == Float.MAX_VALUE ? d : d + step;
    }

    /** A shore's crossing of the edge from point {@code k} to point {@code n}, if it crosses it. */
    private static void cross(float[] v, float[] up, float[] out, int w, int h, int grid, int k, int n,
                              int i, int j, int di, int dj) {
        boolean wet = v[k] > 0, other = v[n] > 0;
        double t;
        if (wet != other) t = v[k] / (double) (v[k] - v[n]);
        else if (wet && up != null && Math.abs(up[k] - up[n]) > 0.01f) t = 0.5;
        else return;
        double cx = (i + di * t) * grid, cz = (j + dj * t) * grid;
        int ci = (int) Math.floor(cx / grid), cj = (int) Math.floor(cz / grid);
        for (int b = cj - 2; b <= cj + 3; b++) {
            if (b < 0 || b >= h) continue;
            for (int a = ci - 2; a <= ci + 3; a++) {
                if (a < 0 || a >= w) continue;
                float d = (float) Math.hypot(a * (double) grid - cx, b * (double) grid - cz);
                if (d < out[a + b * w]) out[a + b * w] = d;
            }
        }
    }

    /**
     * How far outside the shore a dry place lies, blocks, on the grid or off it. The grid ends one step past the lake's own
     * points, and from there the way goes on straight from the nearest place on its edge: a shade too far beside a corner,
     * never a jump. Under 0 in the water.
     */
    static double outside(float[] shore, int w, int h, double fx, double fz, int grid) {
        double ix = Math.max(0.0, Math.min(w - 1.0 - 1e-6, fx)), iz = Math.max(0.0, Math.min(h - 1.0 - 1e-6, fz));
        double off = ix == fx && iz == fz ? 0.0 : Math.hypot(fx - ix, fz - iz) * grid;
        return off - read(shore, w, h, ix, iz, -grid);
    }

    /** The distance read between the grid's points, from the four round a place given in grid steps from the ring's first point. */
    static double read(float[] shore, int w, int h, double fx, double fz, double none) {
        int i0 = (int) Math.floor(fx), k0 = (int) Math.floor(fz);
        if (i0 < 0 || k0 < 0 || i0 >= w - 1 || k0 >= h - 1) return none;
        double tx = fx - i0, tz = fz - k0;
        double a = shore[i0 + k0 * w], b = shore[i0 + 1 + k0 * w], c = shore[i0 + (k0 + 1) * w], d = shore[i0 + 1 + (k0 + 1) * w];
        double top = a + (b - a) * tx, bottom = c + (d - c) * tx;
        return top + (bottom - top) * tz;
    }
}
