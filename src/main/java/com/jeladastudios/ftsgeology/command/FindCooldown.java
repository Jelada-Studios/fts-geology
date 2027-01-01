// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

import java.util.HashMap;
import java.util.Map;

/**
 * The wait between two searches of one player ({@link PlayerFinding}): when each asker last started one, and how long
 * is left of their wait. Kept in memory only, so a restart forgets it, which costs nothing worth keeping.
 *
 * <p>Pure bookkeeping on times given to it, with nothing of the game in it, so a unit test can drive the clock.</p>
 */
public final class FindCooldown {

    /** More askers than this and the ones whose wait is over are forgotten, so the map never grows without end. */
    private static final int TIDY_OVER = 256;

    private final Map<Object, Long> started = new HashMap<>();

    /**
     * Whole seconds the asker still has to wait at {@code nowMs}, rounded up so a wait never reads 0 while it lasts;
     * 0 when they may search. A cooldown of 0 or less is no wait at all.
     */
    public synchronized long secondsLeft(Object asker, long nowMs, int cooldownSeconds) {
        if (cooldownSeconds <= 0) return 0;
        Long last = started.get(asker);
        if (last == null) return 0;
        long leftMs = last + cooldownSeconds * 1000L - nowMs;
        return leftMs <= 0 ? 0 : (leftMs + 999) / 1000;
    }

    /** The asker's search started at {@code nowMs}: their wait runs from here. */
    public synchronized void start(Object asker, long nowMs, int cooldownSeconds) {
        if (started.size() > TIDY_OVER) {
            long keep = Math.max(0, cooldownSeconds) * 1000L;
            started.values().removeIf(t -> nowMs - t >= keep);
        }
        started.put(asker, nowMs);
    }

    /** A search that could not start after all: the asker's wait is taken back to what it was before. */
    public synchronized void undo(Object asker, long nowMs) {
        started.remove(asker, nowMs);
    }

    /** How many askers are remembered, for the test. */
    synchronized int size() {
        return started.size();
    }
}
