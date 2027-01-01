// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

import net.minecraft.server.MinecraftServer;

import java.util.function.BooleanSupplier;

/**
 * A long search off the server thread giving way to the game: while the server has fallen behind, or has not ticked for
 * a while -- held up in a tick, waiting for a chunk the generator's workers have not finished -- the search waits, at
 * most so long at a time, and the workers have the processor. It costs nothing while the server keeps time.
 *
 * <p>The volcano search ({@code /geology field}) has done this since it first ran long; a player's {@code /geology find}
 * does it too (round 352), since a thread's priority alone gives no way: a Linux server's Java leaves every thread at the
 * same priority unless it is told otherwise. One pace belongs to one search, which calls it from one thread.</p>
 */
final class ServerPace {

    /**
     * Over this many ms a tick on average the server is behind; with no new tick for this long it is held up in one;
     * how long a wait lasts before a look; the most a wait lasts.
     */
    static final float BEHIND_MS = 45f;
    static final long STUCK_NS = 150_000_000L, PACE_MS = 100, PACE_MOST_MS = 30_000;

    /** The last tick count seen, and when it was first seen (nanos). */
    private volatile int seenTick = -1;
    private volatile long seenAt;

    /**
     * Waits while the server is behind or held up, until it keeps time again, the search is stopped, or
     * {@link #PACE_MOST_MS} have gone by. Returns how long it waited, in nanoseconds: 0 when the server keeps time.
     */
    long pace(MinecraftServer server, BooleanSupplier stopped) {
        long from = System.nanoTime();
        boolean slept = false;
        for (long waited = 0; waited < PACE_MOST_MS && !stopped.getAsBoolean(); waited += PACE_MS) {
            int tick = server.getTickCount();
            long now = System.nanoTime();
            if (tick != seenTick) {
                seenTick = tick;
                seenAt = now;
            }
            boolean stuck = now - seenAt > STUCK_NS;
            if (!stuck && server.getAverageTickTime() <= BEHIND_MS) break;
            try {
                slept = true;
                Thread.sleep(PACE_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return slept ? System.nanoTime() - from : 0;
    }
}
