// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import java.util.Arrays;

/**
 * One chunk's worth of lava cells, 16 by 16 block columns, kept as struct-of-arrays so the inner loop runs over flat
 * primitive arrays. A cell is addressed inside its tile by {@code lx | lz << 4}. Each tile knows its eight
 * neighbours, so the flux loop crosses a chunk edge, straight or diagonal, without a map look-up.
 *
 * <p>About 60 bytes a cell, 15 KB a tile (server-model 4.2). Only the model writes these arrays.
 */
final class Tile {

    static final int CELLS = 256;

    /** Ground read for this cell (its {@link #base} is valid). */
    static final int GROUND = 1;
    /** The cell holds lava that is still part of the flow (awake or asleep). */
    static final int LIVE = 1 << 1;
    /** The cell takes part in the flux passes. */
    static final int AWAKE = 1 << 2;
    /** Live but left out of the flux passes; its cooling is caught up in closed form when it wakes (plan 3.2). */
    static final int SLEEP = 1 << 3;
    /** Queued for the apply pass this substep although not awake (new lava, woken, or fed by a vent). */
    static final int QUEUED = 1 << 4;
    /** The cell's lava has frozen at least once; its rock is in {@link #solid}. */
    static final int FROZEN = 1 << 5;
    /** A vent cell. */
    static final int VENT = 1 << 6;
    /** Aa: once set it never turns back while the cell is live (Peterson and Tilling 1980). */
    static final int AA = 1 << 7;
    /** A stagnant margin beside moving lava, which cools as crust and freezes first (Hulme 1974). */
    static final int LEVEE = 1 << 8;
    /** Steady fast outflow: an open channel. */
    static final int CHANNEL = 1 << 9;
    /** The crust is thicker than 0.1 m: drawn as dark crust with glowing cracks. */
    static final int CRUSTED = 1 << 10;
    /** The ground could not be read when it was asked for; no lava goes in until the driver reads it again. */
    static final int BLOCKED = 1 << 11;
    /** Test and driver hook: the surface is kept torn whatever the flux, as if a channel ran through it. */
    static final int HELD_OPEN = 1 << 12;
    /** The surface was torn in the last substep. */
    static final int TORN = 1 << 13;
    /** Lava heaped up near the furthest it may run ({@link LavaGrid#setEdge}): while there is any, the vents hold back. */
    static final int EDGE = 1 << 14;

    final int tx, tz, index;
    /** Neighbour tiles by direction, see {@link LavaGrid#DX}; null until lava needs to look there. */
    final Tile[] nb = new Tile[8];

    /** Ground top plus the seeded roughness, metres above the flow's origin. */
    final float[] base = new float[CELLS];
    /** Lava frozen in this cell so far, metres; it is ground to the lava that comes after. */
    final float[] solid = new float[CELLS];
    /** Molten lava thickness, metres. */
    final float[] h = new float[CELLS];
    /** Core temperature, K. For a sleeping cell, its temperature when it fell asleep. */
    final float[] temp = new float[CELLS];
    /** Model seconds since the surface was last torn; the crust is {@code 0.0779 sqrt(hours)} m. Asleep: at sleep. */
    final float[] age = new float[CELLS];
    /** Pass 1 results: volume in and out this substep, m3; heat carried in (volume times temperature), m3 K. */
    final float[] vin = new float[CELLS];
    final float[] vout = new float[CELLS];
    final float[] heatIn = new float[CELLS];
    /**
     * The heading of the lava in a cell (round 394, round 2, T1): the way its lava came, as the volume-weighted mean of
     * the headings its inflow brought, a vector of length one when all came one way and less when it came from many;
     * and this substep's inflow headings times their volumes, m3.
     */
    final float[] headX = new float[CELLS], headZ = new float[CELLS];
    final float[] inHX = new float[CELLS], inHZ = new float[CELLS];
    /** Volume that came in from aa cells this substep, m3. */
    final float[] aaIn = new float[CELLS];
    /** Model time the cell first got lava, s; NaN never. */
    final float[] firstLava = new float[CELLS];
    /** Model time a sleeping cell fell asleep, and the time it will freeze unless woken, s. */
    final float[] sleepAt = new float[CELLS];
    final float[] freezeAt = new float[CELLS];
    /** Substeps with almost no outflow beside moving lava (levee test). */
    final short[] calm = new short[CELLS];
    /** Substeps with no inflow and no outflow (sleep and stall tests). */
    final short[] still = new short[CELLS];
    /** Substeps of channel outflow in a row. */
    final short[] chan = new short[CELLS];
    /** Main outflow direction last substep, 0..7, or -1. */
    final byte[] dir = new byte[CELLS];
    final int[] flags = new int[CELLS];
    /** Live cells in this tile. */
    int live;

    Tile(int tx, int tz, int index) {
        this.tx = tx;
        this.tz = tz;
        this.index = index;
        Arrays.fill(firstLava, Float.NaN);
        Arrays.fill(dir, (byte) -1);
    }

    int worldX(int c) {
        return (tx << 4) + (c & 15);
    }

    int worldZ(int c) {
        return (tz << 4) + (c >>> 4);
    }
}
