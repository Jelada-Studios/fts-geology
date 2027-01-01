// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

/**
 * Seeded 2D simplex noise in about -1..1 (Gustavson's formulation, gradients picked by hashing the lattice point
 * instead of a permutation table, so any seed and salt make a different field with nothing stored). Simplex rather
 * than value noise because its lattice is triangular: a value noise's square cells show as lines along the axes in a
 * shaded relief, and the relief world is judged by exactly such pictures.
 */
public final class Simplex {

    private Simplex() {}

    private static final double F2 = 0.5 * (Math.sqrt(3.0) - 1.0);
    private static final double G2 = (3.0 - Math.sqrt(3.0)) / 6.0;
    /** Twelve directions round the circle; a hash picks one per lattice point. */
    private static final double[] GX = new double[12], GZ = new double[12];

    static {
        for (int i = 0; i < 12; i++) {
            double a = Math.PI * 2.0 * (i + 0.5) / 12.0;
            GX[i] = Math.cos(a);
            GZ[i] = Math.sin(a);
        }
    }

    /** Noise at a point already in lattice units (features about one unit across). */
    public static double at(long salt, double x, double z) {
        double s = (x + z) * F2;
        int i = floor(x + s), j = floor(z + s);
        double t = (i + j) * G2;
        double x0 = x - (i - t), z0 = z - (j - t);
        int i1, j1;
        if (x0 > z0) { i1 = 1; j1 = 0; } else { i1 = 0; j1 = 1; }
        double x1 = x0 - i1 + G2, z1 = z0 - j1 + G2;
        double x2 = x0 - 1.0 + 2.0 * G2, z2 = z0 - 1.0 + 2.0 * G2;
        double n = corner(salt, i, j, x0, z0) + corner(salt, i + i1, j + j1, x1, z1) + corner(salt, i + 1, j + 1, x2, z2);
        return 70.0 * n;
    }

    private static double corner(long salt, int i, int j, double x, double z) {
        double t = 0.5 - x * x - z * z;
        if (t <= 0) return 0.0;
        int g = gradient(salt, i, j);
        t *= t;
        return t * t * (GX[g] * x + GZ[g] * z);
    }

    private static int gradient(long salt, int i, int j) {
        long h = salt ^ i * 0x9E3779B97F4A7C15L ^ j * 0xC2B2AE3D27D4EB4FL;
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return (int) ((h >>> 33) % 12);
    }

    /** Noise with features about {@code scale} blocks across. */
    public static double noise(long salt, double x, double z, double scale) {
        return at(salt, x / scale, z / scale);
    }

    /**
     * Fractal sum: {@code octaves} layers, each half the size and {@code gain} times the amplitude of the last, each
     * turned against the one before so no direction is favoured. Normalised to about the range of one layer.
     */
    public static double fbm(long salt, double x, double z, double scale, int octaves, double gain) {
        double sum = 0, amp = 1, norm = 0, fx = x / scale, fz = z / scale;
        for (int o = 0; o < octaves; o++) {
            sum += amp * at(salt + o * 0x632BE59BD9B4E019L, fx, fz);
            norm += amp;
            amp *= gain;
            // Turn by an irrational angle and double: the lattices of the layers never line up.
            double nx = 1.6 * fx - 1.2 * fz, nz = 1.2 * fx + 1.6 * fz;
            fx = nx;
            fz = nz;
        }
        return sum / norm;
    }

    private static int floor(double v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }
}
