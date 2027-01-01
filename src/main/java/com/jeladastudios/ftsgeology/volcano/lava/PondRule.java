// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * When the lava a flow left ponded in a hollow sets for good (round 389), with nothing of the game in it, so that it
 * can be tested on its own.
 *
 * <p>A flow ends once its vent has stopped and none of its cells is live. Lava that ran into a closed hollow, or a
 * crater, lies there metres deep under its crust, and the model cools such a pond by its surface alone: its core
 * stays over the stop temperature for many model days (a real ponded flow does as well; Kilauea Iki's lake took
 * decades to set through). The flow then never ended: a slope flow of round 389 was still running after 112 model
 * hours with 124 live cells in its pond, holding a flow slot and its share of the tick, and its pond never set into
 * rock, so a crater's lake was never a lid. A pond whose crust a player can walk on is set as far as the game is
 * concerned: {@link #SET_HOURS} model hours after the vent stopped, whatever is still live sets where it lies, over {@link #OVER_HOURS} more.</p>
 */
public final class PondRule {

    private PondRule() {}

    /**
     * Model hours after the vent stops by which a flow's last live lava sets: by then a channel has long drained and a
     * pond's crust is over a metre thick (0.078 m per root hour, Hon et al. 1994).
     */
    public static final double SET_HOURS = 24.0;

    /** Model hours over which it then goes cold, its edges first and its middle last (round 422, {@link CoolOrder}). */
    public static final double OVER_HOURS = 4.0;

    /** Whether a flow at model time {@code time}, s, whose vent stopped at {@code tEnd}, s, with {@code live} cells, sets them now. */
    public static boolean setsNow(double time, double tEnd, int live) {
        return live > 0 && time >= tEnd + SET_HOURS * 3600.0;
    }
}
