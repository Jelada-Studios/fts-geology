// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import java.util.Arrays;

/**
 * What a tile's last full build worked out of the crust's shape, kept so that the crust alone can be built again when
 * only its frames or its moved pictures have changed (round 306, client-smooth design 3.3, layer 2), and the rule for
 * which way a tile is built. Plain arithmetic and arrays, with nothing of the game in it, so that it can be tested on
 * its own.
 *
 * <p>The crust lies over the molten sheet a hair higher and follows it exactly: the same corner heights, the same
 * rectangles of pixels where the edge cuts a block, the same walls where the sheet steps down or ends. All of that comes
 * from the heights, the edge's pixels and the band of detail, none of it from the crust state. Heights settle while the
 * crust state goes on ramping slowly in every column, so most of the time a tile's crust wants building again while its
 * sheet does not. The full build is then mostly wasted: it works out the ring of heights, every corner, every rectangle
 * and every wall again, only to find them as they were. So the full build leaves them here, per column, and the crust
 * is laid again from them with its new frames and pictures, and its buffer alone sent to the graphics card.</p>
 *
 * <p>Because both builds lay the crust from these same numbers, by the same code, the crust a crust-only build draws is
 * exactly the one a full build would have drawn over the same sheet: the same quads in the same places, a frame's
 * pixels taken the same way. What it can never do is follow a sheet that has changed: whatever changes the sheet makes
 * the tile want a full build ({@link #path}), and a full build makes the cache afresh.</p>
 *
 * <p>The geometry is kept for every column the sheet draws, crusted or not, since a column with no crust yet may skin
 * over at any tick. The light of each crusted column is kept too, packed as the vertices carry it; see
 * {@code LavaMesh.buildCrust} for when it is read again.</p>
 */
public final class CrustCache {

    /** The ways a tile is built in a tick: not at all, its crust alone, or the whole of it. */
    public static final int NONE = 0, CRUST = 1, FULL = 2;

    /**
     * Which way a tile is built this tick. {@code dirty}: something changed the sheet itself (a pixel of the edge came
     * in, a packet rewrote columns, the band of detail changed, the textures were reloaded, a neighbour's border
     * stepped); {@code heights}: a column's drawn height stepped a sixteenth; {@code crust}: only a column's crust frame
     * or moved picture changed; {@code cached}: the last full build's geometry is kept. A tile that wants a full build
     * always gets one; the crust alone only when nothing else changed and the geometry it needs is there.
     */
    public static int path(boolean dirty, boolean heights, boolean crust, boolean cached) {
        if (dirty || heights) return FULL;
        if (!crust) return NONE;
        return cached ? CRUST : FULL;
    }

    /**
     * The way a tile queued for {@code planned} is built when its turn comes, {@code dirty} whether it wants a full
     * build by then: a tile built before it in the same tick may have stepped a height on their shared border and so
     * marked it. A crust-only build is then made a full one, never the other way round.
     */
    public static int atTurn(int planned, boolean dirty) {
        return planned == CRUST && dirty ? FULL : planned;
    }

    /**
     * Whether the tick's budget lets one more tile be built: the first always is; another only when the time spent so
     * far and what a build of its kind has taken on the mean ({@code nextMs}, 0 while none is known) stay within the
     * budget. So the tick stops before a build that would run it over, rather than after.
     */
    public static boolean withinBudget(int built, double spentMs, double nextMs, double budgetMs) {
        return built == 0 || spentMs + nextMs <= budgetMs;
    }

    /** The floats kept for a wall: its two ends' x, z and heights, and the first and last pixel along it. */
    static final int WALL = 10;

    /** Whether the cache holds a full build's geometry. */
    public boolean valid;
    /** Whether the sheet drew the column at the last full build: the columns that have geometry here. */
    final boolean[] drawn = new boolean[256];
    /** The column's four corner heights over the mesh's height, as the sheet's quads have them, four a column. */
    final float[] corners = new float[256 * 4];
    /** The block the column's light is read at: the one at the top of its surface. */
    final int[] lightY = new int[256];
    /** The crust's light at the column, packed as the vertices carry it; read with the column's present frame. */
    final int[] light = new int[256];
    /** Where the column's rectangles of pixels start and end in {@link #rects}, in rectangles. */
    final int[] rectFrom = new int[256], rectTo = new int[256];
    /** Where the column's walls start and end in {@link #walls}, in walls. */
    final int[] wallFrom = new int[256], wallTo = new int[256];
    /** The rectangles, four bytes each: first pixel across, first row, the pixel and the row after the last (0 to 16). */
    byte[] rects = new byte[4 * 256];
    /** The crust's walls, {@link #WALL} floats each, already moved a hair outside the sheet's walls. */
    float[] walls = new float[WALL * 64];
    int rectCount, wallCount;

    /** Starts a full build's geometry: every column without any. */
    public void begin() {
        valid = false;
        rectCount = wallCount = 0;
        Arrays.fill(drawn, false);
        Arrays.fill(rectFrom, 0);
        Arrays.fill(rectTo, 0);
        Arrays.fill(wallFrom, 0);
        Arrays.fill(wallTo, 0);
    }

    /**
     * Starts column {@code i}'s geometry, its corners {@code c} (four, as the sheet's quads take them) and the block its
     * light is read at. Its rectangles and walls follow, before the next column is started.
     */
    public void column(int i, float[] c, int lightY) {
        drawn[i] = true;
        System.arraycopy(c, 0, corners, 4 * i, 4);
        this.lightY[i] = lightY;
        rectFrom[i] = rectTo[i] = rectCount;
        wallFrom[i] = wallTo[i] = wallCount;
    }

    /** A rectangle of pixels of column {@code i}, its last started. */
    public void rect(int i, int i0, int j0, int i1, int j1) {
        if (4 * rectCount + 4 > rects.length) rects = Arrays.copyOf(rects, rects.length * 2);
        int o = 4 * rectCount++;
        rects[o] = (byte) i0;
        rects[o + 1] = (byte) j0;
        rects[o + 2] = (byte) i1;
        rects[o + 3] = (byte) j1;
        rectTo[i] = rectCount;
    }

    /** A crust wall of column {@code i}, its last started: the ends' places and heights, and its pixels along. */
    public void wall(int i, float ax, float az, float a0, float a1, float bx, float bz, float b0, float b1, int p0, int p1) {
        if (WALL * wallCount + WALL > walls.length) walls = Arrays.copyOf(walls, walls.length * 2);
        int o = WALL * wallCount++;
        walls[o] = ax;
        walls[o + 1] = az;
        walls[o + 2] = a0;
        walls[o + 3] = a1;
        walls[o + 4] = bx;
        walls[o + 5] = bz;
        walls[o + 6] = b0;
        walls[o + 7] = b1;
        walls[o + 8] = p0;
        walls[o + 9] = p1;
        wallTo[i] = wallCount;
    }

    /** Ends a full build's geometry: from now on the crust can be built from it alone. */
    public void end() {
        valid = true;
    }

    /** Column {@code i}'s corners into {@code out} (four). */
    public void corners(int i, float[] out) {
        System.arraycopy(corners, 4 * i, out, 0, 4);
    }

    /** The rectangle {@code r}'s value {@code k} (0 to 3: first pixel, first row, pixel after, row after). */
    public int rectAt(int r, int k) {
        return rects[4 * r + k];
    }

    /** The wall {@code w}'s value {@code k} (0 to {@link #WALL} - 1). */
    public float wallAt(int w, int k) {
        return walls[WALL * w + k];
    }
}
