// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

/**
 * The noise the caldera preview's ash cloud is carved from: a cube of {@link #SIZE} texels a side that repeats on every
 * face, four values a texel, read by the preview's shader as a 3D texture; and a small cube of {@link #DETAIL_SIZE}
 * texels a side, one value a texel, read at a much higher frequency for the finest billows on the lobes' edges.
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
 * <p>The cube was 64 texels a side; at 128 the big lobes, some forty blocks to a texel before, come out twice as
 * finely, which shows on the lobes nearest the eye (at the HIGH and ULTRA qualities; MEDIUM and LOW read the cube's
 * half-size level, the 64 texels of old). The values are the same functions of the place in the cube, so the cloud
 * keeps its shapes. The detail cube is cellular noise of 4, 8 and 16 cells: billows a few tens of blocks across,
 * read only where the ray is near a lobe's surface.</p>
 *
 * <p>Pure arithmetic: made once, off the render thread, some 1.6 seconds on one core. The big cube's slices were shared
 * out over the common pool's threads all at once, and the eruption's first second had every core busy with it while
 * the game made its chunks: the start of a great eruption froze for most of a second. Now a {@link Slices} makes them
 * a few at a time, one task after another on the game's own worker pool, well before the cloud is first drawn; and
 * the cube's smaller levels ({@link #mips}) are made here too, so the graphics card is handed them ready and does not
 * work them out in one frame.</p>
 */
public final class CloudNoise {

    /** Texels a side of the cube; the shader's CUBE must say the same. */
    public static final int SIZE = 128;
    /** Texels a side of the detail cube. */
    public static final int DETAIL_SIZE = 32;

    private CloudNoise() {}

    /** The whole cube as RGBA bytes, x fastest, then y, then z, as {@code glTexImage3D} takes it. */
    public static byte[] build(long seed) {
        return build(seed, SIZE);
    }

    /** A cube of this many texels a side, all its slices of z in turn, on the calling thread. */
    static byte[] build(long seed, int size) {
        Slices slices = new Slices(seed, size);
        slices.next(size);
        return slices.cube();
    }

    /**
     * The big cube made a few slices of z at a time, so the work can be handed out in small tasks one after another
     * rather than all at once over every core. Each slice is its own: {@link #make} makes any run of them, and two
     * threads may make two runs that do not overlap at once ({@link #next} goes on in order, one thread at a time).
     */
    public static final class Slices {
        private final Field field;
        private final int size;
        private final byte[] out;
        private int made;

        public Slices(long seed) {
            this(seed, SIZE);
        }

        Slices(long seed, int size) {
            this.field = new Field(seed);
            this.size = size;
            this.out = new byte[size * size * size * 4];
        }

        /** Makes up to {@code n} more slices, in order; whether the cube is then whole. */
        public boolean next(int n) {
            int to = Math.min(size, made + n);
            make(made, to);
            made = to;
            return done();
        }

        /** Makes slices {@code from} to {@code to} (not counting it), whatever was made before. */
        public void make(int from, int to) {
            double[] c = new double[4];
            for (int z = from; z < Math.min(to, size); z++) {
                int i = z * size * size * 4;
                for (int y = 0; y < size; y++) {
                    for (int x = 0; x < size; x++) {
                        field.texel((x + 0.5) / size, (y + 0.5) / size, (z + 0.5) / size, c);
                        for (int k = 0; k < 4; k++) out[i++] = (byte) Math.round(clamp01(c[k]) * 255);
                    }
                }
            }
        }

        /** Slices of z in the whole cube. */
        public int size() {
            return size;
        }

        public boolean done() {
            return made >= size;
        }

        /** The cube as RGBA bytes, x fastest, as {@link CloudNoise#build(long)} gives it (whole once all are made). */
        public byte[] cube() {
            return out;
        }
    }

    /**
     * A cube's smaller levels, each half the last a side, down to one texel: level 1 first. Each texel the plain mean
     * of the eight it stands for, rounded, channel by channel; a box filter, as the graphics card's own
     * {@code glGenerateMipmap} makes them, so the far billows read the same.
     *
     * @param cube     the cube, x fastest, then y, then z; {@code channels} bytes a texel
     * @param size     texels a side, a power of two
     * @param channels bytes a texel
     */
    public static byte[][] mips(byte[] cube, int size, int channels) {
        int levels = Integer.numberOfTrailingZeros(size);
        byte[][] out = new byte[levels][];
        byte[] from = cube;
        int n = size;
        for (int l = 0; l < levels; l++) {
            int m = n / 2;
            byte[] to = new byte[m * m * m * channels];
            int i = 0;
            for (int z = 0; z < m; z++) {
                for (int y = 0; y < m; y++) {
                    for (int x = 0; x < m; x++) {
                        for (int k = 0; k < channels; k++) {
                            int sum = 0;
                            for (int dz = 0; dz < 2; dz++) {
                                for (int dy = 0; dy < 2; dy++) {
                                    int row = (((2 * z + dz) * n + 2 * y + dy) * n + 2 * x) * channels + k;
                                    sum += (from[row] & 0xFF) + (from[row + channels] & 0xFF);
                                }
                            }
                            to[i++] = (byte) ((sum + 4) >> 3);
                        }
                    }
                }
            }
            out[l] = to;
            from = to;
            n = m;
        }
        return out;
    }

    /**
     * The detail cube, one byte a texel, x fastest: billows of inverted cellular noise at 4, 8 and 16 cells a side,
     * each half as strong as the one before, so the edge of a lobe breaks into rounded heads and not into wisps.
     */
    public static byte[] buildDetail(long seed) {
        int n = DETAIL_SIZE;
        byte[] out = new byte[n * n * n];
        int i = 0;
        for (int z = 0; z < n; z++) {
            for (int y = 0; y < n; y++) {
                for (int x = 0; x < n; x++) {
                    out[i++] = (byte) Math.round(clamp01(detail(seed, (x + 0.5) / n, (y + 0.5) / n, (z + 0.5) / n)) * 255);
                }
            }
        }
        return out;
    }

    /** The detail cube's value at a point of the unit cube (each axis 0 to 1, repeating). */
    static double detail(long seed, double u, double v, double w) {
        return (4 * worley(seed + 41, u, v, w, 4) + 2 * worley(seed + 42, u, v, w, 8) + worley(seed + 43, u, v, w, 16)) / 7;
    }

    /** The four values at a point of the unit cube (each axis 0 to 1, repeating). */
    static double[] texel(long seed, double u, double v, double w) {
        double[] c = new double[4];
        texel(seed, u, v, w, c);
        return c;
    }

    /** The four values at a point of the unit cube, into {@code c}. */
    static void texel(long seed, double u, double v, double w, double[] c) {
        new Field(seed).texel(u, v, w, c);
    }

    /**
     * The cube's noises for one seed, with each cellular noise's points and each gradient noise's directions worked
     * out once beforehand, a table a noise: the same values as {@link #worley} and {@link #perlin} give, read from the
     * tables in place of hashing every neighbour of every texel again (which made the 128-texel cube some three times
     * slower).
     */
    static final class Field {
        final double[] w4, w8, w16, p8, p16, p32;
        final int[][] billowWays = new int[3][], swirlWays = new int[2][];

        Field(long seed) {
            w4 = points(seed, 4);
            w8 = points(seed + 1, 8);
            w16 = points(seed + 2, 16);
            p8 = points(seed + 3, 8);
            p16 = points(seed + 4, 16);
            p32 = points(seed + 5, 32);
            for (int o = 0; o < 3; o++) billowWays[o] = ways(seed + 11 + o * 101L, 4 << o);
            for (int o = 0; o < 2; o++) swirlWays[o] = ways(seed + 23 + o * 101L, 8 << o);
        }

        void texel(double u, double v, double w, double[] c) {
            double cells4 = worley(w4, 4, u, v, w);
            double perlin = fbm(billowWays, 4, u, v, w);
            double billows = 0.45 * perlin + 0.55 * (0.625 * cells4 + 0.25 * worley(w8, 8, u, v, w)
                    + 0.125 * worley(w16, 16, u, v, w));
            double puffs = 0.625 * worley(p8, 8, u, v, w) + 0.25 * worley(p16, 16, u, v, w)
                    + 0.125 * worley(p32, 32, u, v, w);
            double swirl = fbm(swirlWays, 8, u, v, w);
            c[0] = billows;
            c[1] = puffs;
            c[2] = cells4;
            c[3] = swirl;
        }

        private static double fbm(int[][] ways, int cells, double u, double v, double w) {
            double sum = 0, weight = 0.5, total = 0;
            for (int o = 0; o < ways.length; o++) {
                sum += weight * perlin(ways[o], cells << o, u, v, w);
                total += weight;
                weight *= 0.5;
            }
            return 0.5 + 0.5 * sum / total * 1.4;
        }
    }

    /** Each cell's point, x y z in turn, cells x fastest: where {@link #worley} puts them. */
    private static double[] points(long seed, int cells) {
        double[] p = new double[cells * cells * cells * 3];
        int i = 0;
        for (int z = 0; z < cells; z++) {
            for (int y = 0; y < cells; y++) {
                for (int x = 0; x < cells; x++) {
                    long h = hash(seed, x, y, z);
                    p[i++] = unit(h);
                    p[i++] = unit(h * 31 + 7);
                    p[i++] = unit(h * 131 + 17);
                }
            }
        }
        return p;
    }

    /** Inverted cellular noise from a table of {@link #points}: the same as the hashing {@link #worley}. */
    private static double worley(double[] points, int cells, double u, double v, double w) {
        double x = u * cells, y = v * cells, z = w * cells;
        int cx = (int) Math.floor(x), cy = (int) Math.floor(y), cz = (int) Math.floor(z);
        double best = 9;
        for (int dz = -1; dz <= 1; dz++) {
            int nz = cz + dz, mz = Math.floorMod(nz, cells);
            for (int dy = -1; dy <= 1; dy++) {
                int ny = cy + dy, my = Math.floorMod(ny, cells);
                for (int dx = -1; dx <= 1; dx++) {
                    int nx = cx + dx;
                    int k = ((mz * cells + my) * cells + Math.floorMod(nx, cells)) * 3;
                    double ex = nx + points[k] - x, ey = ny + points[k + 1] - y, ez = nz + points[k + 2] - z;
                    double d = ex * ex + ey * ey + ez * ez;
                    if (d < best) best = d;
                }
            }
        }
        return 1 - Math.min(1, Math.sqrt(best));
    }

    /** Each lattice corner's gradient, one of {@link #GRADIENTS}, corners x fastest: as {@link #perlin} picks them. */
    private static int[] ways(long seed, int period) {
        int[] g = new int[period * period * period];
        int i = 0;
        for (int z = 0; z < period; z++) {
            for (int y = 0; y < period; y++) {
                for (int x = 0; x < period; x++) g[i++] = (int) Math.floorMod(hash(seed, x, y, z) >>> 7, 12L);
            }
        }
        return g;
    }

    /** Gradient noise from a table of {@link #ways}: the same as the hashing {@link #perlin}. */
    private static double perlin(int[] ways, int period, double u, double v, double w) {
        double x = u * period, y = v * period, z = w * period;
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y), z0 = (int) Math.floor(z);
        double fx = x - x0, fy = y - y0, fz = z - z0;
        int ax = Math.floorMod(x0, period), bx = Math.floorMod(x0 + 1, period);
        int ay = Math.floorMod(y0, period) * period, by = Math.floorMod(y0 + 1, period) * period;
        int az = Math.floorMod(z0, period) * period * period, bz = Math.floorMod(z0 + 1, period) * period * period;
        double c000 = corner(ways[az + ay + ax], fx, fy, fz), c100 = corner(ways[az + ay + bx], fx - 1, fy, fz);
        double c010 = corner(ways[az + by + ax], fx, fy - 1, fz), c110 = corner(ways[az + by + bx], fx - 1, fy - 1, fz);
        double c001 = corner(ways[bz + ay + ax], fx, fy, fz - 1), c101 = corner(ways[bz + ay + bx], fx - 1, fy, fz - 1);
        double c011 = corner(ways[bz + by + ax], fx, fy - 1, fz - 1);
        double c111 = corner(ways[bz + by + bx], fx - 1, fy - 1, fz - 1);
        double sx = fade(fx), sy = fade(fy), sz = fade(fz);
        double a = lerp(sx, c000, c100), b = lerp(sx, c010, c110);
        double c = lerp(sx, c001, c101), d = lerp(sx, c011, c111);
        return lerp(sz, lerp(sy, a, b), lerp(sy, c, d));
    }

    private static double corner(int way, double x, double y, double z) {
        int[] g = GRADIENTS[way];
        return g[0] * x + g[1] * y + g[2] * z;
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
