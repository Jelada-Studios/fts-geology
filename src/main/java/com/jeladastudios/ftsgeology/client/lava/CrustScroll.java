// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import java.util.Arrays;

/**
 * The moving crust of a fast channel, drawn by changing a few small pictures in the crust's texture rather than by
 * building the tiles' crust again (round 306, client-smooth design 3.3, layer 2). Plain arithmetic and arrays, with
 * nothing of the game in it, so that it can be tested on its own; {@link CrustTexture} writes the pictures and
 * {@code LavaMesh} draws from them.
 *
 * <p>Why: a channel's crust picture is moved down the flow a whole pixel at a time ({@link CrustRamp#offset}), at a
 * pixel every tick or two in a channel of speed class 8 or more. When the move lay in the vertices' texture
 * coordinates, every tile near the player that held a single such column had to have its crust built again on nearly
 * every tick, and on a flow that stood still the queue of tiles waiting never emptied: the builds the tick could afford
 * were spent on moving pictures, a few tiles a tick, and the rest waited, their plates standing still meanwhile.</p>
 *
 * <p>How: the move of a column's picture depends only on the clock and on the column's speed class and direction, and
 * the picture itself only on its material and crust frame. So for every such combination that some built tile draws,
 * one cell of sixteen by sixteen pixels is kept in the texture, beside the ramp, holding that frame already moved by the
 * combination's offset at the tick ({@link #shift}). The column's crust takes its picture from the cell, moved only by
 * its own fixed offset ({@link CrustRamp#jitter}); once a tick the cells whose offset has changed are written again and
 * sent to the graphics card, a few hundred bytes each. The tiles' vertices do not change at all while the plates raft
 * on. The picture is the same one as before, pixel for pixel: a pixel {@code p} of a column drew frame pixel
 * {@code p + own + offset}, and now draws cell pixel {@code p + own}, which holds frame pixel {@code p + own + offset}.
 * And it moves in step everywhere, every tick, where before a tile left waiting showed its plates standing.</p>
 *
 * <p>The cells are a fixed pool ({@link #CELLS}). A cell is held while any tile's built crust draws from it: every tick
 * the tiles say which cells they hold ({@link #hold}) and the rest are let go ({@link #sweep}). Should the pool be full,
 * a column gets no cell and is drawn the old way, its move in its texture coordinates, its tile built again as the
 * picture steps; the picture is the same either way.</p>
 */
public final class CrustScroll {

    /** How many cells the pool holds, and how many a row of the texture. */
    public static final int CELLS = 512, ROW = 32;
    /** Where the cells start in the texture, in pixels down: under the ramp. */
    public static final int TOP = CrustRamp.MATERIALS * CrustRamp.SIZE;
    /** The texture's size with the cells: as wide as a row of cells, as tall as the ramp and every row of cells. */
    public static final int WIDTH = ROW * CrustRamp.SIZE, HEIGHT = TOP + CELLS / ROW * CrustRamp.SIZE;
    /** Keys: material row, frame, speed class and direction, four bits each but the row's two. */
    static final int KEYS = 1 << 14;
    /** A built column's key with this bit set was drawn the old way, with no cell (the pool was full). */
    public static final int NO_CELL = 1 << 14;

    /** The cell of each key, -1 none. */
    private final int[] cellOf = new int[KEYS];
    /** The key of each cell, -1 a free cell; the offset its picture was last written at, -1 not yet. */
    private final int[] keyOf = new int[CELLS], written = new int[CELLS];
    /** The tick each cell was last held at; a cell held this tick is not let go. */
    private final long[] heldAt = new long[CELLS];
    private long tick;
    private int used;

    public CrustScroll() {
        Arrays.fill(cellOf, -1);
        Arrays.fill(keyOf, -1);
        Arrays.fill(written, -1);
        Arrays.fill(heldAt, Long.MIN_VALUE);
    }

    /** The key of a column's moving picture: its material's row, its crust frame, its speed class and its direction. */
    public static int key(int row, int frame, int speedClass, int dir) {
        return (row & 3) << 12 | (frame & 15) << 8 | (speedClass & 15) << 4 | (dir & 15);
    }

    static int rowOf(int key) { return key >> 12 & 3; }

    static int frameOf(int key) { return key >> 8 & 15; }

    static int classOf(int key) { return key >> 4 & 15; }

    static int dirOf(int key) { return key & 15; }

    /** The offset a key's picture is moved by at {@code ticks}, as {@link CrustRamp#offset} gives it. */
    public static int offsetAt(int key, double ticks) {
        return CrustRamp.offset(ticks, CrustRamp.pixelsPerTick(classOf(key)), LavaContour.angle16(dirOf(key)));
    }

    /** A cell's first pixel across and down in the texture. */
    public static int cellX(int cell) { return cell % ROW * CrustRamp.SIZE; }

    public static int cellY(int cell) { return TOP + cell / ROW * CrustRamp.SIZE; }

    /** Starts a tick: cells held from here on are kept at its sweep. */
    public void begin(long tick) {
        this.tick = tick;
    }

    /** The cell of a key, without making one; -1 none. */
    public int find(int key) {
        return cellOf[key];
    }

    /**
     * The cell of a key, made if there is none and the pool has room (its picture is then written at the tick's
     * update); -1 when the pool is full. The cell is held this tick.
     */
    public int acquire(int key) {
        int c = cellOf[key];
        if (c < 0) {
            if (used == CELLS) return -1;
            c = 0;
            while (keyOf[c] >= 0) c++;
            keyOf[c] = key;
            cellOf[key] = c;
            written[c] = -1;
            used++;
        }
        heldAt[c] = tick;
        return c;
    }

    /** Says that a built tile still draws from cell {@code c}. */
    public void hold(int c) {
        if (c >= 0 && c < CELLS && keyOf[c] >= 0) heldAt[c] = tick;
    }

    /** Lets go every cell no tile held this tick. */
    public void sweep() {
        for (int c = 0; c < CELLS; c++) {
            if (keyOf[c] < 0 || heldAt[c] == tick) continue;
            cellOf[keyOf[c]] = -1;
            keyOf[c] = -1;
            written[c] = -1;
            used--;
        }
    }

    /** The key a cell holds, -1 a free one. */
    public int keyAt(int c) {
        return keyOf[c];
    }

    /** How many cells are held. */
    public int used() {
        return used;
    }

    /**
     * Whether cell {@code c}'s picture must be written for the offset it has at {@code ticks}; if so, that offset is
     * taken as written and returned in {@code out[0]}.
     */
    public boolean due(int c, double ticks, int[] out) {
        int k = keyOf[c];
        if (k < 0) return false;
        int o = offsetAt(k, ticks);
        if (o == written[c]) return false;
        written[c] = o;
        out[0] = o;
        return true;
    }

    /** Marks every cell for writing again: the ramp under them was made again. */
    public void invalidate() {
        Arrays.fill(written, -1);
    }

    /**
     * A frame's sixteen by sixteen pixels ({@code frame}, index {@code z * 16 + x}) moved by {@code offset} (x in the
     * low four bits, z in the next four), wrapping, into {@code out}: pixel {@code (x, z)} of the cell is pixel
     * {@code (x + ox, z + oz)} of the frame, as a column's texture coordinates moved by the offset read it.
     */
    public static void shift(int[] frame, int offset, int[] out) {
        int ox = offset & 15, oz = offset >> 4 & 15;
        for (int z = 0; z < 16; z++) {
            int from = (z + oz & 15) << 4;
            for (int x = 0; x < 16; x++) out[z << 4 | x] = frame[from | (x + ox & 15)];
        }
    }
}
