// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

/**
 * The plain arithmetic of the smooth lava look, with nothing of the game in it, so that it can be tested on its own
 * (round 306, client-smooth design sections 2.1, 2.2 and 3.3).
 *
 * <p>A flow reaches the client as an arrival time for each column: the tick at which lava gets there. The drawn edge is
 * where that time is now. Between column centres the arrival is taken bilinearly, and each of the sixteen by sixteen
 * pixels of a block is tested against it on its own, with a fixed noise added to the arrival so that the edge breaks
 * into lobes as a real front does. A pixel once inside stays inside (the latch): lava does not draw back, and a late
 * revision of the arrival only holds the edge still. Behind the edge the flow's surface rises as a plastic toe does,
 * {@code h(d) = H sqrt(d / L)}, and stands at its full thickness from {@code L} on.</p>
 *
 * <p>Pixels inside are laid as rectangles, a row's run at a time and carried on down the rows below while the run stays
 * the same, as the river foam's runs are; a whole block is one quad.</p>
 */
public final class LavaContour {

    private LavaContour() {}

    /** Pixels to a block's side, as the game's textures. */
    public static final int PX = 16;
    /** The arrival of a column lava is not expected to reach: far past any tick a flow lasts. */
    public static final double NEVER = 1e9;

    // === The toe ===========================================================

    /**
     * The flow's thickness at {@code d} blocks behind its edge, for a full thickness {@code h} reached at {@code l}
     * blocks behind it: Nye's plastic profile as Hulme (1974) applied it to lava. Nothing ahead of the edge.
     */
    public static double toe(double d, double h, double l) {
        if (d <= 0) return 0;
        if (l <= 0 || d >= l) return h;
        return h * Math.sqrt(d / l);
    }

    /**
     * How far behind its edge a flow takes to reach its full thickness, in the units of {@code h}:
     * {@code L = rho g H^2 / (2 tau_y)}, for a thickness in metres, a density in kg/m^3 and a yield strength in Pa.
     */
    public static double toeLength(double h, double rho, double yield) {
        return rho * 9.81 * h * h / (2 * yield);
    }

    // === The edge ==========================================================

    /** The bilinear mean of four values at the corners of a unit square, at {@code (fx, fz)} in it. */
    public static double bilinear(double a00, double a10, double a01, double a11, double fx, double fz) {
        double top = a00 + (a10 - a00) * fx, bottom = a01 + (a11 - a01) * fx;
        return top + (bottom - top) * fz;
    }

    /**
     * The arrival at pixel {@code (i, j)} of a block, from the arrivals of the block's column and its eight neighbours,
     * {@code a[(dz + 1) * 3 + dx + 1]}: bilinear between the centres of the four columns round the pixel's centre.
     */
    public static double arriveAt(double[] a, int i, int j) {
        double u = (i + 0.5) / PX - 0.5, v = (j + 0.5) / PX - 0.5;
        int cx = u < 0 ? 0 : 1, cz = v < 0 ? 0 : 1;
        double fx = u < 0 ? u + 1 : u, fz = v < 0 ? v + 1 : v;
        return bilinear(a[cz * 3 + cx], a[cz * 3 + cx + 1], a[(cz + 1) * 3 + cx], a[(cz + 1) * 3 + cx + 1], fx, fz);
    }

    /** The pace taken where none can be measured, ticks a block, and the fastest and slowest: the server's own. */
    public static final double FIRST_PACE = 100.0, FASTEST = 2.0, SLOWEST = 12000.0;

    /**
     * Gives the neighbours lava will never reach an arrival past the block's own (round 385), so that the edge runs on
     * to the block's outer face instead of stopping at its centre. Between a column with lava and one with none the
     * arrival was {@link #NEVER}, taken bilinearly an astronomic time: no pixel past the margin column's centre line
     * was ever reached, while the server writes the whole column as lava. So the outer half of every margin block was
     * drawn by the block alone, thin, untinted and eighth-stepped; on a staircase, a paper-thin wedge on each tread.
     *
     * <p>Such a neighbour now arrives a pace after the block ({@code a[4]}), a diagonal one the root of two paces: the
     * edge passes the block's far side half a pace after its centre, as the server reckons when it writes the block's
     * first lava ({@code LavaArrivals.showAt}), and stops there, since that neighbour's own column holds nothing to
     * draw. The pace is the most ticks a block the front took from any neighbour that had lava before it, as the
     * server takes it, or {@link #FIRST_PACE} where none had. Nothing changes where the block itself has none.</p>
     */
    public static void reach(double[] a) {
        double c = a[4];
        if (c >= NEVER) return;
        double pace = 0;
        for (int k = 0; k < 9; k++) {
            if (k == 4 || a[k] >= c) continue;
            pace = Math.max(pace, (c - a[k]) / ((k & 1) == 1 ? 1.0 : SQRT2));
        }
        if (pace <= 0) pace = FIRST_PACE;
        pace = Math.max(FASTEST, Math.min(SLOWEST, pace));
        for (int k = 0; k < 9; k++) {
            if (k != 4 && a[k] >= NEVER) a[k] = c + pace * ((k & 1) == 1 ? 1.0 : SQRT2);
        }
    }

    private static final double SQRT2 = Math.sqrt(2.0);

    /** A block wholly outside the edge: no pixel of it is reached yet. */
    public static final int OUTSIDE = 0;
    /** A block the edge crosses: tested pixel by pixel. */
    public static final int CROSSING = 1;
    /** A block wholly inside: every pixel reached, noise and all. */
    public static final int INSIDE = 2;

    /**
     * Where a block stands against the edge at {@code now}, from its nine arrivals and the largest delay the noise may
     * add ({@code amp} ticks). Every pixel's arrival lies between the least and the most of the nine.
     */
    public static int classify(double[] a, double now, double amp) {
        double lo = a[0], hi = a[0];
        for (int k = 1; k < 9; k++) {
            lo = Math.min(lo, a[k]);
            hi = Math.max(hi, a[k]);
        }
        if (lo > now) return OUTSIDE;
        if (hi + amp <= now) return INSIDE;
        return CROSSING;
    }

    /**
     * Brings the latch of a block the edge crosses up to {@code now}: every pixel not yet inside whose arrival, with its
     * noise ({@code noise[j * 16 + i]}, 0 to 1, times {@code amp} ticks), is at or before now is set. Pixels already
     * set stay set whatever the arrivals say. A quarter of the block lies between the same four column centres, so a
     * quarter wholly outside is passed over and one wholly inside is set without a test. How many pixels were set.
     */
    public static int cut(double[] a, double now, double amp, float[] noise, long[] latch) {
        int added = 0;
        for (int q = 0; q < 4; q++) {
            int qi = q & 1, qj = q >> 1;
            double c00 = a[qj * 3 + qi], c10 = a[qj * 3 + qi + 1], c01 = a[(qj + 1) * 3 + qi], c11 = a[(qj + 1) * 3 + qi + 1];
            double lo = Math.min(Math.min(c00, c10), Math.min(c01, c11));
            if (lo > now) continue;
            boolean all = Math.max(Math.max(c00, c10), Math.max(c01, c11)) + amp <= now;
            for (int j = qj * 8; j < qj * 8 + 8; j++) {
                for (int i = qi * 8; i < qi * 8 + 8; i++) {
                    int bit = j * PX + i;
                    long m = 1L << (bit & 63);
                    if ((latch[bit >> 6] & m) != 0) continue;
                    if (all || arriveAt(a, i, j) + amp * noise[bit] <= now) {
                        latch[bit >> 6] |= m;
                        added++;
                    }
                }
            }
        }
        return added;
    }

    /** Whether every pixel of a latch is set. */
    public static boolean full(long[] latch) {
        return (latch[0] & latch[1] & latch[2] & latch[3]) == -1L;
    }

    /** Whether pixel {@code (i, j)} of a latch is set. */
    public static boolean set(long[] latch, int i, int j) {
        int bit = j * PX + i;
        return (latch[bit >> 6] & 1L << (bit & 63)) != 0;
    }

    // === The noise =========================================================

    /**
     * A fixed value for a pixel of the world, 0 to 1, that gives the edge its lobes: smooth noise in cells a little
     * under a block across, a finer one in cells of five pixels, and a pixel's own speck, so that the edge has toes and
     * lobes and a ragged pixel line. A hash of the pixel's place alone: the same every frame and for every player.
     */
    public static float noise(int wx, int wz) {
        double n = 0.6 * value(wx, wz, 12, 11) + 0.3 * value(wx, wz, 5, 12) + 0.1 * hash(wx, wz, 13);
        return (float) Math.min(0.999999, Math.max(0, n));
    }

    /** The noise of the 256 pixels of block {@code (bx, bz)}, row by row. */
    public static void fillNoise(int bx, int bz, float[] out) {
        for (int j = 0; j < PX; j++) {
            for (int i = 0; i < PX; i++) out[j * PX + i] = noise(bx * PX + i, bz * PX + j);
        }
    }

    /** Smooth value noise in cells {@code cell} pixels across. */
    private static double value(int x, int z, int cell, int salt) {
        int ix = Math.floorDiv(x, cell), iz = Math.floorDiv(z, cell);
        double tx = (x - ix * cell + 0.5) / cell, tz = (z - iz * cell + 0.5) / cell;
        tx = tx * tx * (3 - 2 * tx);
        tz = tz * tz * (3 - 2 * tz);
        return bilinear(hash(ix, iz, salt), hash(ix + 1, iz, salt), hash(ix, iz + 1, salt), hash(ix + 1, iz + 1, salt), tx, tz);
    }

    /** 0 to 1, fixed for a place and a salt. */
    static double hash(int x, int z, int salt) {
        long h = x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL ^ salt * 0x632BE59BD9B4E019L;
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return (h & 0xFFFFFF) / (double) 0x1000000;
    }

    // === The rows ==========================================================

    /**
     * Lays the set pixels of a latch as rectangles, in cells of {@code cell} pixels (1, 2, 4, 8 or 16; a cell is set
     * where the pixel at its centre is): each row's runs of set cells, a run carried on down from the row above while it
     * starts and ends in the same place. Four ints a rectangle into {@code out}, first pixel across, first row, and the
     * pixel and row after the last; how many rectangles. {@code out} holds 4 * 128 ints at most.
     */
    public static int rects(long[] latch, int cell, int[] out) {
        int n = PX / cell, half = cell / 2, count = 0;
        // The rectangles open from the row above: their first cell, last cell + 1, and index in out.
        int[] open = new int[3 * (n + 1)], next = new int[3 * (n + 1)];
        int opened = 0;
        for (int r = 0; r < n; r++) {
            int made = 0;
            int c = 0;
            while (c < n) {
                if (!set(latch, c * cell + half, r * cell + half)) {
                    c++;
                    continue;
                }
                int start = c;
                while (c < n && set(latch, c * cell + half, r * cell + half)) c++;
                int at = -1;
                for (int k = 0; k < opened; k++) {
                    if (open[3 * k] == start && open[3 * k + 1] == c) {
                        at = open[3 * k + 2];
                        break;
                    }
                }
                if (at >= 0) {
                    out[4 * at + 3] = (r + 1) * cell;
                } else {
                    at = count++;
                    out[4 * at] = start * cell;
                    out[4 * at + 1] = r * cell;
                    out[4 * at + 2] = c * cell;
                    out[4 * at + 3] = (r + 1) * cell;
                }
                next[3 * made] = start;
                next[3 * made + 1] = c;
                next[3 * made + 2] = at;
                made++;
            }
            int[] t = open;
            open = next;
            next = t;
            opened = made;
        }
        return count;
    }

    // === The surface =======================================================

    /**
     * The height of a block's corner, as the game's fluids set theirs: the mean of the columns of the flow that meet
     * there ({@code has}), NaN where none does.
     */
    public static double corner(double a, boolean ha, double b, boolean hb, double c, boolean hc, double d, boolean hd) {
        double sum = 0;
        int n = 0;
        if (ha) { sum += a; n++; }
        if (hb) { sum += b; n++; }
        if (hc) { sum += c; n++; }
        if (hd) { sum += d; n++; }
        return n == 0 ? Double.NaN : sum / n;
    }

    /** A column's top when it is not in the flow, as {@link FlowView#ABSENT}. */
    public static final short ABSENT = Short.MIN_VALUE;

    /**
     * The value at {@code td} between three snapshots' values {@code a} (at {@code ta}), {@code b}, {@code c}, oldest
     * first; a value {@link FlowView#ABSENT} is a column not yet in the flow then, and the next one known is taken.
     */
    public static double between(double td, long ta, short a, long tb, short b, long tc, short c) {
        if (b == ABSENT || td >= tc || tc <= tb) return c;
        if (td >= tb) return b + (c - b) * ((td - tb) / (double) (tc - tb));
        if (a == ABSENT || tb <= ta) return b;
        if (td <= ta) return a;
        return a + (b - a) * ((td - ta) / (double) (tb - ta));
    }

    /** Smoothstep, 0 to 1 over 0 to 1. */
    public static double smooth(double t) {
        if (t <= 0) return 0;
        if (t >= 1) return 1;
        return t * t * (3 - 2 * t);
    }

    /** The sixteenth of a turn (east 0, counted towards south, as the packet's direction steps) nearest a heading. */
    public static int dir16(double dx, double dz) {
        double a = Math.atan2(dz, dx);
        return Math.floorMod((int) Math.round(a / (Math.PI / 8)), 16);
    }

    /** A sixteenth of a turn as an angle in radians. */
    public static double angle16(int k) {
        return (k & 15) * (Math.PI / 8);
    }

    /**
     * The flowing sprite's place, in its own pixels (0 to 16), under the point {@code (fx, fz)} of a block whose lava
     * runs at {@code angle} (radians from east towards south), turned as the game's own fluid renderer turns it: its
     * four corners take the UVs vanilla gives them, and every point between takes the same affine map, so a block cut
     * into pixels shows the same texture as a whole one. {@code out[0]} U, {@code out[1]} V.
     */
    public static void flowUv(double angle, double fx, double fz, double[] out) {
        double turn = angle - Math.PI / 2;
        double s = Math.sin(turn) * 0.25, c = Math.cos(turn) * 0.25;
        out[0] = 8 + 16 * (-c - s + 2 * c * fx + 2 * s * fz);
        out[1] = 8 + 16 * (-c + s + 2 * c * fz - 2 * s * fx);
    }
}
