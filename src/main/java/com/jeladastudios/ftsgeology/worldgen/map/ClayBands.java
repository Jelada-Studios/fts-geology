// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.map;

/**
 * The badlands' banded clay as the far view keeps it. Its colour is the height's: the game lays {@link #COUNT} bands one on
 * another and shifts the pile up and down by a slow noise of the column. A map tile knows a column in every four, and with
 * the colour of that column's own height kept for the ground round it the bands on every slope broke into squares four
 * blocks a side (block 440). So a sample keeps only that it is banded and how far its bands are shifted
 * ({@link MapTile}), and each column of the far view is given the colour of its own height.
 */
public final class ClayBands {

    /** What a banded surface is called until its height is known: no block's name. */
    public static final String NAME = "fts_geology:banded_terracotta";
    /** How many bands lie one on another before they come again. */
    public static final int COUNT = 192;

    private ClayBands() {}

    /** Which band of the pile a block at {@code y} lies in, the pile shifted by {@code shift}. */
    static int index(int y, int shift) {
        return Math.floorMod(y + shift, COUNT);
    }

    /** How far the game shifts the pile where its noise for that is {@code noise}. */
    static int shift(double noise) {
        return (int) Math.round(noise * 4.0);
    }
}
