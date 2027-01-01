// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import java.util.Arrays;

/**
 * The order in which the lava a stopped flow leaves molten goes cold (round 422), with nothing of the game in it, so
 * that it can be tested on its own.
 *
 * <p>A flow that is stopped, or whose pond has lain a day, sets where it lies: nothing in it moves any more. Its rock
 * was then written as fast as the writes allowed, one chunk section after the other, and the lava still on a new island
 * turned to rock in ten seconds in squares of sixteen by sixteen. Lava goes cold from its edges in and from its thin
 * parts first (the time a sheet takes to set through goes with the square of its thickness), the front farthest from
 * the vent before the lava that came last, and the channel and the vent, where it is hottest and deepest, at the end.
 * So each molten column has a share of the setting's time by how far it lies from the edge of the melt, how thick it
 * is, how near the vent and whether a channel ran there, with a slow wave and a grain of chance over it, so that the
 * edge of the melt draws in unevenly and never along a straight line. The shares are spread evenly: as many columns set
 * in the first minute as in the last.</p>
 */
public final class CoolOrder {

    private CoolOrder() {}

    /** What each reason counts for: the way to the melt's edge, the thickness, the nearness of the vent, a channel. */
    private static final double EDGE = 0.42, THICK = 0.16, NEAR = 0.24, CHANNEL = 0.08;
    /** The vent itself, on top of being near it: how much, and how far round it that reaches, columns. */
    private static final double VENT = 0.25, VENT_R = 9;
    /** The slow wave over it, how long it is, columns, and the grain of chance. */
    private static final double WAVE = 0.16, WAVE_LONG = 9, GRAIN = 0.07;
    /** Columns from the edge from which a column counts as deep inside, at the least. */
    private static final double INSIDE = 4;

    /** When a column's open lava skins over and when it shows its hot crust, as shares of its own time to rock. */
    public static final double SKINS = 0.62, CRUSTS = 0.84;

    /**
     * The share of the setting's time, over 0 to 1, at which each column is rock. {@code x} and {@code z}: the columns
     * still molten, each once; {@code thick}: their lava, eighths; {@code channel}: whether a channel ran there.
     */
    public static float[] shares(int[] x, int[] z, int[] thick, boolean[] channel, int ventX, int ventZ, long seed) {
        int n = x.length;
        float[] out = new float[n];
        if (n == 0) return out;
        int[] edge = edges(x, z);
        int[] e = edge.clone(), t = thick.clone();
        Arrays.sort(e);
        Arrays.sort(t);
        double inside = Math.max(INSIDE, e[(int) (0.95 * (n - 1))] / 3.0), deep = Math.max(8, t[(int) (0.95 * (n - 1))]);
        double far = 1;
        for (int i = 0; i < n; i++) far = Math.max(far, Math.hypot(x[i] - ventX, z[i] - ventZ));
        long[] order = new long[n];
        for (int i = 0; i < n; i++) {
            double r = Math.hypot(x[i] - ventX, z[i] - ventZ);
            double h = Math.min(1, thick[i] / deep);
            double s = EDGE * Math.min(1, edge[i] / 3.0 / inside) + THICK * h * h + NEAR * (1 - r / far)
                    + VENT * Math.exp(-r / VENT_R) + (channel[i] ? CHANNEL : 0)
                    + WAVE * wave(x[i], z[i], seed) + GRAIN * unit(x[i], z[i], seed ^ 0x6A1AL);
            // Its place in the line: the score first, then the column's own number, so that no two are the same.
            order[i] = (long) (s * 1e6) << 32 | i;
        }
        Arrays.sort(order);
        for (int k = 0; k < n; k++) out[(int) order[k]] = (k + 1) / (float) n;
        return out;
    }

    /**
     * How far each column lies from the edge of the melt, in thirds of a column (the chamfer distance 3-4): 3 for one
     * with a side that is not molten.
     */
    static int[] edges(int[] x, int[] z) {
        int n = x.length, x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (int i = 0; i < n; i++) {
            x0 = Math.min(x0, x[i]);
            x1 = Math.max(x1, x[i]);
            z0 = Math.min(z0, z[i]);
            z1 = Math.max(z1, z[i]);
        }
        // A ring of cold ground all round, so that no look leaves the field.
        int w = x1 - x0 + 3, h = z1 - z0 + 3;
        int[] d = new int[w * h];
        for (int i = 0; i < n; i++) d[(z[i] - z0 + 1) * w + x[i] - x0 + 1] = Integer.MAX_VALUE / 2;
        for (int c = w + 1; c < d.length - w - 1; c++) {
            if (d[c] == 0) continue;
            d[c] = Math.min(d[c], Math.min(Math.min(d[c - 1], d[c - w]) + 3, Math.min(d[c - w - 1], d[c - w + 1]) + 4));
        }
        for (int c = d.length - w - 2; c > w; c--) {
            if (d[c] == 0) continue;
            d[c] = Math.min(d[c], Math.min(Math.min(d[c + 1], d[c + w]) + 3, Math.min(d[c + w + 1], d[c + w - 1]) + 4));
        }
        int[] out = new int[n];
        for (int i = 0; i < n; i++) out[i] = d[(z[i] - z0 + 1) * w + x[i] - x0 + 1];
        return out;
    }

    /** A smooth wave over the ground, 0 to 1, turned off the axes: straight along them its squares showed. */
    private static double wave(int x, int z, long seed) {
        double fx = (0.8 * x + 0.6 * z) / WAVE_LONG, fz = (0.8 * z - 0.6 * x) / WAVE_LONG;
        int ix = (int) Math.floor(fx), iz = (int) Math.floor(fz);
        double u = fx - ix, v = fz - iz;
        u = u * u * (3 - 2 * u);
        v = v * v * (3 - 2 * v);
        double a = unit(ix, iz, seed) * (1 - u) + unit(ix + 1, iz, seed) * u;
        double b = unit(ix, iz + 1, seed) * (1 - u) + unit(ix + 1, iz + 1, seed) * u;
        return a * (1 - v) + b * v;
    }

    /** A seeded number in [0, 1) for a place. */
    private static double unit(int x, int z, long seed) {
        long k = seed ^ x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL;
        k = (k ^ k >>> 30) * 0xBF58476D1CE4E5B9L;
        k = (k ^ k >>> 27) * 0x94D049BB133111EBL;
        return ((k ^ k >>> 31) >>> 11) / (double) (1L << 53);
    }
}
