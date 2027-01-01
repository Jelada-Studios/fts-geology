// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

/**
 * The plain arithmetic of the crust on a lava flow, with nothing of the game in it, so that it can be tested on its own
 * (round 306, client-smooth design sections 3.3, layer 2, and 5).
 *
 * <p>The crust is drawn as a sheet with holes over the molten surface. Its picture is a ramp of sixteen frames a
 * material, made by the client from sprites it already has: frame {@code k} keeps a pixel where the pixel's crack value
 * is under {@code k / 16} and leaves it clear elsewhere, so that the lava below shows through. The crack value is one
 * fixed pattern, high along a network of cells, so that the cracks between the plates are the last to skin over, as
 * on a real pahoehoe surface, where the glow lasts longest in the cracks. The values are ranks, each pixel its own, so
 * frame {@code k} covers exactly {@code 16 k} pixels: each step of the ramp is a dissolve of the same size.</p>
 *
 * <p>A pixel that has skinned over is first the warm crust (our cooling lava crust), then, a few frames later, the
 * cracked glowing rock (vanilla's magma), and at last the material's cold rock; so the plates darken from their middles
 * outwards while the edges of the plates keep their glow. Each column takes its frame from its crust state; the margins
 * of a flow are two frames ahead, as the stagnant margins of a channel crust first and build the levees (Hulme 1974;
 * Sparks, Pinkerton and Hulme 1976). In a channel running faster than a pixel every two ticks the crust's picture is
 * moved along the flow a whole pixel at a time, so that the plates raft downstream.</p>
 */
public final class CrustRamp {

    private CrustRamp() {}

    /** Pixels a side of a frame, and frames a material. */
    public static final int SIZE = 16, FRAMES = 16;
    /** The materials of the packet's header: pahoehoe basalt, aa basalt, blocky andesite, lava under water. */
    public static final int MATERIALS = 4;
    /** The stages a covered pixel is drawn in: warm crust, cracked glowing rock, cold rock. */
    public static final int WARM = 0, CRACKED = 1, COLD = 2;
    /** Frames after a pixel skins over that it turns cracked, and cold (in the ramp's own frames). */
    static final int CRACKED_AFTER = 3, COLD_AFTER = 7;
    /** The plates of the pattern: centres a frame holds, on the sixteen-pixel torus. */
    static final int CELLS = 4;
    /** The frame a channel's column shows at the least, so that plates are seen rafting on an open channel. */
    public static final int CHANNEL_PLATES = 5;
    /** How many frames a margin (levee) column is ahead of its crust. */
    public static final int MARGIN_AHEAD = 2;
    /** The slowest a channel's crust is moved, in pixels a tick: a pixel every two ticks. */
    public static final double SCROLL_LEAST = 0.5;

    private static float[] pattern;

    /** The crack value of each pixel, index {@code z * 16 + x}, 0 to 1, every value a different one. Fixed. */
    public static synchronized float[] pattern() {
        if (pattern == null) pattern = makePattern(0x306C0057L);
        return pattern;
    }

    /**
     * Makes a crack pattern from a seed: for every pixel the gap between its nearest and second nearest cell centre on
     * the torus (small along the borders between cells), turned to ranks, the pixels nearest a border ranking highest.
     * A hash breaks ties.
     */
    static float[] makePattern(long seed) {
        double[] cx = new double[CELLS], cz = new double[CELLS];
        for (int c = 0; c < CELLS; c++) {
            cx[c] = unit(seed, 2 * c) * SIZE;
            cz[c] = unit(seed, 2 * c + 1) * SIZE;
        }
        int n = SIZE * SIZE;
        double[] key = new double[n];
        for (int z = 0; z < SIZE; z++) {
            for (int x = 0; x < SIZE; x++) {
                double d1 = Double.MAX_VALUE, d2 = Double.MAX_VALUE;
                for (int c = 0; c < CELLS; c++) {
                    double dx = wrap(x + 0.5 - cx[c]), dz = wrap(z + 0.5 - cz[c]);
                    double d = Math.sqrt(dx * dx + dz * dz);
                    if (d < d1) {
                        d2 = d1;
                        d1 = d;
                    } else if (d < d2) {
                        d2 = d;
                    }
                }
                // Small gap = on a crack: ranks high. A little of the hash roughens the plates' edges.
                key[z * SIZE + x] = -(d2 - d1) + 0.25 * (unit(seed ^ 0x5bd1e995L, 1000 + z * SIZE + x) - 0.5);
            }
        }
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        java.util.Arrays.sort(order, (a, b) -> Double.compare(key[a], key[b]));
        float[] out = new float[n];
        for (int r = 0; r < n; r++) out[order[r]] = (r + 0.5f) / n;
        return out;
    }

    /** The shortest way across the torus. */
    private static double wrap(double d) {
        d = d % SIZE;
        if (d > SIZE / 2.0) d -= SIZE;
        if (d < -SIZE / 2.0) d += SIZE;
        return d;
    }

    /** A number in [0, 1) from a seed and an index. */
    static double unit(long seed, int i) {
        long h = seed * 0x9E3779B97F4A7C15L + i * 0xC2B2AE3D27D4EB4FL;
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return (h >>> 11) * 0x1.0p-53;
    }

    /** Whether a pixel of crack value {@code v} is covered in frame {@code k}. */
    public static boolean covered(float v, int k) {
        return v < k / (float) FRAMES;
    }

    /**
     * The stage a covered pixel of crack value {@code v} is drawn in, in frame {@code k}: how many frames ago it
     * skinned over decides it. -1 where it is not covered.
     */
    public static int stage(float v, int k) {
        if (!covered(v, k)) return -1;
        int since = k - (int) Math.ceil(v * FRAMES - 1e-6);
        return since >= COLD_AFTER ? COLD : since >= CRACKED_AFTER ? CRACKED : WARM;
    }

    /**
     * The frame a column shows: its crust state (0 molten to 255 set) in sixteen steps, a margin {@link #MARGIN_AHEAD}
     * frames on, a fast channel at least {@link #CHANNEL_PLATES}; never past the last frame.
     */
    public static int frame(int crust, boolean margin, boolean channel) {
        int k = Math.max(0, Math.min(255, crust)) * FRAMES / 256;
        if (margin) k += MARGIN_AHEAD;
        if (channel) k = Math.max(k, CHANNEL_PLATES);
        return Math.min(FRAMES - 1, k);
    }

    /** The speed of a packet speed class (1 to 15; 0 still), in pixels a tick: class k runs 2^(k-8) blocks a second. */
    public static double pixelsPerTick(int speedClass) {
        if (speedClass <= 0) return 0;
        return Math.pow(2, speedClass - 8) * SIZE / 20.0;
    }

    /** Whether a column's crust is moved: a channel's, running a pixel every two ticks or faster. */
    public static boolean scrolls(boolean channel, int speedClass) {
        return channel && pixelsPerTick(speedClass) >= SCROLL_LEAST - 1e-9;
    }

    /**
     * How far, in whole pixels along x and z, a channel's crust has been moved at {@code ticks}, running at {@code
     * pixelsPerTick} towards {@code angle} (radians from east towards south): each axis by whole pixels, wrapped into
     * 0 to 15, x in the low four bits and z in the next four. Being whole pixels, the picture never smears.
     */
    public static int offset(double ticks, double pixelsPerTick, double angle) {
        double d = Math.floor(ticks * pixelsPerTick);
        int ox = (int) Math.floorMod(Math.round(d * Math.cos(angle)), SIZE);
        int oz = (int) Math.floorMod(Math.round(d * Math.sin(angle)), SIZE);
        return oz << 4 | ox;
    }

    /**
     * Two offsets of the crust picture added, each axis on its own and wrapped into 0 to 15, x in the low four bits and
     * z in the next four, as {@link #offset} and {@link #jitter} give them.
     */
    public static int add(int a, int b) {
        return ((a >> 4) + (b >> 4) & 15) << 4 | ((a & 15) + (b & 15) & 15);
    }

    /**
     * A column's own offset of the crust picture, whole pixels in x (low four bits) and z (next four), from a hash of
     * its place: the same pattern in every block would show the blocks' grid on a wide crust.
     */
    public static int jitter(int x, int z) {
        long h = (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL) ^ 0x306L;
        h ^= h >>> 29;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 32;
        return (int) (h & 0xFF);
    }

    /**
     * Splits the run of pixels {@code from} to {@code to} (0 to 16, {@code from < to}) of a block whose picture is moved
     * by {@code off} pixels where the picture wraps, so that no quad reads past its frame into the next one: two ints a
     * piece into {@code out}, the piece's first pixel and the pixel after its last, and the picture's pixel at its
     * first; three a piece. How many pieces, one or two.
     */
    public static int split(int from, int to, int off, int[] out) {
        int wrapAt = SIZE - Math.floorMod(off, SIZE);
        int n = 0;
        if (wrapAt > from && wrapAt < to) {
            out[0] = from;
            out[1] = wrapAt;
            out[2] = Math.floorMod(from + off, SIZE);
            out[3] = wrapAt;
            out[4] = to;
            out[5] = 0;
            n = 2;
        } else {
            out[0] = from;
            out[1] = to;
            out[2] = Math.floorMod(from + off, SIZE);
            n = 1;
        }
        return n;
    }

    /**
     * The glow of the crust in block light, 0 to 15, from the column's frame: full while the crust is thin, falling in
     * six steps to none on the last frames (design section 5: the colour of hot rock steps from yellow to dull red and
     * to none under the Draper point).
     */
    public static int glow(int frame) {
        if (frame <= 2) return 15;
        if (frame <= 5) return 13;
        if (frame <= 8) return 11;
        if (frame <= 11) return 9;
        if (frame <= 13) return 6;
        return 3;
    }
}
