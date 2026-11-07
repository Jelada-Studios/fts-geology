package com.jeladastudios.ftsgeology.volcano.preview;

/**
 * The noise the caldera preview's ash cloud is carved from: a cube of {@link #SIZE} texels a side that repeats on every
 * face, four values a texel, read by the preview's shader as a 3D texture.
 *
 * <p>An erupting column is not smooth fog. It is a heap of rounded lobes, each churning over the last ("cauliflower"),
 * with smaller lobes on the big ones. Inverted cellular (Worley) noise gives exactly that: a round hump over each
 * cell's point, falling to a crease where two cells meet. So three of the four values are cellular noise at three
 * sizes, and the fourth a smooth gradient noise for the slow swirls the lobes ride on.</p>
 *
 * <ul>
 *   <li>red: the broad billows, gradient noise and cellular noise together, 4 cells a side;</li>
 *   <li>green: small puffs, cellular noise of 8, 16 and 32 cells, for the edges;</li>
 *   <li>blue: the big lobes, one layer of cellular noise, 4 cells a side;</li>
 *   <li>alpha: gradient noise of 8 cells, for where the fire shows through and for patchy condensation.</li>
 * </ul>
 *
 * <p>Pure arithmetic: made once, off the render thread, in a few tenths of a second.</p>
 */
public final class CloudNoise {

    /** Texels a side of the cube. */
    public static final int SIZE = 64;

    private CloudNoise() {}

    /** The whole cube as RGBA bytes, x fastest, then y, then z, as {@code glTexImage3D} takes it. */
    public static byte[] build(long seed) {
        byte[] out = new byte[SIZE * SIZE * SIZE * 4];
        int i = 0;
        for (int z = 0; z < SIZE; z++) {
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    double u = (x + 0.5) / SIZE, v = (y + 0.5) / SIZE, w = (z + 0.5) / SIZE;
                    double[] c = texel(seed, u, v, w);
                    for (int k = 0; k < 4; k++) out[i++] = (byte) Math.round(clamp01(c[k]) * 255);
                }
            }
        }
        return out;
    }

    /** The four values at a point of the unit cube (each axis 0 to 1, repeating). */
    static double[] texel(long seed, double u, double v, double w) {
        double cells4 = worley(seed, u, v, w, 4);
        double perlin = perlinFbm(seed + 11, u, v, w, 4, 3);
        double billows = 0.45 * perlin + 0.55 * (0.625 * cells4 + 0.25 * worley(seed + 1, u, v, w, 8)
                + 0.125 * worley(seed + 2, u, v, w, 16));
        double puffs = 0.625 * worley(seed + 3, u, v, w, 8) + 0.25 * worley(seed + 4, u, v, w, 16)
                + 0.125 * worley(seed + 5, u, v, w, 32);
        double swirl = perlinFbm(seed + 23, u, v, w, 8, 2);
        return new double[]{billows, puffs, cells4, swirl};
    }

    /**
     * Inverted cellular noise with {@code cells} cells a side, repeating over the unit cube: 1 on a cell's point, 0 a
     * cell's width or more from every point.
     */
    static double worley(long seed, double u, double v, double w, int cells) {
        double x = u * cells, y = v * cells, z = w * cells;
        int cx = (int) Math.floor(x), cy = (int) Math.floor(y), cz = (int) Math.floor(z);
        double best = 9;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int nx = cx + dx, ny = cy + dy, nz = cz + dz;
                    long h = hash(seed, Math.floorMod(nx, cells), Math.floorMod(ny, cells), Math.floorMod(nz, cells));
                    double px = nx + unit(h), py = ny + unit(h * 31 + 7), pz = nz + unit(h * 131 + 17);
                    double d = (px - x) * (px - x) + (py - y) * (py - y) + (pz - z) * (pz - z);
                    if (d < best) best = d;
                }
            }
        }
        return 1 - Math.min(1, Math.sqrt(best));
    }

    /** Gradient noise of {@code octaves} octaves from {@code cells} cells a side, 0 to 1, repeating. */
    static double perlinFbm(long seed, double u, double v, double w, int cells, int octaves) {
        double sum = 0, weight = 0.5, total = 0;
        for (int o = 0; o < octaves; o++) {
            sum += weight * perlin(seed + o * 101L, u, v, w, cells << o);
            total += weight;
            weight *= 0.5;
        }
        return 0.5 + 0.5 * sum / total * 1.4;
    }

    /** Gradient noise, about -1 to 1, repeating every {@code period} cells. */
    static double perlin(long seed, double u, double v, double w, int period) {
        double x = u * period, y = v * period, z = w * period;
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y), z0 = (int) Math.floor(z);
        double fx = x - x0, fy = y - y0, fz = z - z0;
        double sx = fade(fx), sy = fade(fy), sz = fade(fz);
        double[] corner = new double[8];
        for (int k = 0; k < 8; k++) {
            int ox = k & 1, oy = k >> 1 & 1, oz = k >> 2 & 1;
            long h = hash(seed, Math.floorMod(x0 + ox, period), Math.floorMod(y0 + oy, period),
                    Math.floorMod(z0 + oz, period));
            // One of twelve edge directions of a cube, as Perlin's improved noise uses.
            int[] g = GRADIENTS[(int) Math.floorMod(h >>> 7, 12L)];
            corner[k] = g[0] * (fx - ox) + g[1] * (fy - oy) + g[2] * (fz - oz);
        }
        double a = lerp(sx, corner[0], corner[1]), b = lerp(sx, corner[2], corner[3]);
        double c = lerp(sx, corner[4], corner[5]), d = lerp(sx, corner[6], corner[7]);
        return lerp(sz, lerp(sy, a, b), lerp(sy, c, d));
    }

    private static final int[][] GRADIENTS = {{1, 1, 0}, {-1, 1, 0}, {1, -1, 0}, {-1, -1, 0}, {1, 0, 1}, {-1, 0, 1},
            {1, 0, -1}, {-1, 0, -1}, {0, 1, 1}, {0, -1, 1}, {0, 1, -1}, {0, -1, -1}};

    private static double fade(double t) {
        return t * t * t * (t * (t * 6 - 15) + 10);
    }

    private static double lerp(double t, double a, double b) {
        return a + t * (b - a);
    }

    private static double clamp01(double v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }

    private static long hash(long seed, int x, int y, int z) {
        long h = seed * 0x9E3779B97F4A7C15L + x * 0xC2B2AE3D27D4EB4FL + y * 0x165667B19E3779F9L + z * 0x27D4EB2F165667C5L;
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return h;
    }

    /** A hash as a fraction, 0 to 1. */
    private static double unit(long h) {
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        return (h >>> 11) * 0x1.0p-53;
    }
}
