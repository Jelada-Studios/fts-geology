// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

/**
 * The lava flows' clock on the client (client-smooth design section 3.2): the level's game time and the part of a tick
 * gone, slewed. When the server's time packet moves the client's game time by a tick or a few, the clock does not jump
 * with it: the step is taken up at most {@link #SLEW} tick a tick, so the drawn edge never jumps on a correction. A
 * step of {@link #RESET} ticks or more (a sleep, a command) is taken at once. Nothing of the game in here.
 */
public final class LavaClock {

    /** The most the clock is brought back to the game's time in a tick, ticks. */
    public static final double SLEW = 0.1;
    /** A step in the game's time this big or bigger is taken at once. */
    public static final long RESET = 100;

    /**
     * The furthest the clock may stand from the game's time, ticks (round 406): on a server that cannot keep twenty
     * ticks a second every time packet sets the client back by more than {@link #SLEW} takes up again before the next,
     * so the clock ran minutes ahead of the lava and the front was drawn where there was none yet.
     */
    public static final double FURTHEST = 20;

    private long last = Long.MIN_VALUE;
    private double offset;

    /** Once a client tick, with the level's game time; {@code paused} while the game stands still. */
    public void tick(long gameTime, boolean paused) {
        if (last != Long.MIN_VALUE && !paused) {
            long step = gameTime - (last + 1);
            if (Math.abs(step) >= RESET) offset = 0;
            else offset = Math.max(-FURTHEST, Math.min(FURTHEST, offset - step));
        }
        last = gameTime;
        if (offset > SLEW) offset -= SLEW;
        else if (offset < -SLEW) offset += SLEW;
        else offset = 0;
    }

    /** The clock now. */
    public double now(long gameTime, float partialTick) {
        return gameTime + partialTick + offset;
    }

    /** How far the clock is from the game's time, ticks. */
    public double offset() {
        return offset;
    }

    public void reset() {
        last = Long.MIN_VALUE;
        offset = 0;
    }
}
