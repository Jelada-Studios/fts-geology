package com.jeladastudios.ftsgeology.client;

/**
 * A line of text too long for its place, slid along so that all of it can be read: it rests at its start, slides a
 * pixel a tick until its end shows, rests there, and slides back. A line that fits does not move.
 */
final class TextSlide {
    private TextSlide() {}

    /** How many ticks the line rests at either end. */
    static final int REST = 30;

    /**
     * How far left the line is drawn of its place at {@code tick}, in pixels, where it is {@code over} pixels longer
     * than the place: nothing for a line that fits, never more than {@code over}.
     */
    static int shift(int over, int tick) {
        if (over <= 0) return 0;
        int phase = Math.floorMod(tick, 2 * (REST + over));
        if (phase < REST) return 0;
        if (phase < REST + over) return phase - REST;
        if (phase < 2 * REST + over) return over;
        return over - (phase - 2 * REST - over);
    }
}
