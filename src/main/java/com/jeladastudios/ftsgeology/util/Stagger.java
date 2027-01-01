// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

/**
 * Spreads a block entity's periodic work over the ticks by where it stands. A machine that does its work every
 * {@code every} ticks and starts on the tick it is loaded keeps step for good with every other one loaded on that
 * tick (the server starting, a player arriving at a base with a dozen machines), and they all do their work on one
 * tick in {@code every}. After its first round each one waits a gap of its own instead, picked by its position, and
 * keeps the usual pace after that.
 */
public final class Stagger {

    private Stagger() {}

    /**
     * The ticks to wait after the first round of work before the second, from 1 up to {@code every}: the same for the
     * same position every time, and spread evenly over the positions of a base, near ones and far ones alike.
     */
    public static int gap(long pos, int every) {
        if (every <= 1) return 1;
        long h = pos * 0x9E3779B97F4A7C15L;
        h ^= h >>> 29;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 32;
        return 1 + (int) Math.floorMod(h, (long) every);
    }
}
