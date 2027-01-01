// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import java.util.concurrent.CancellationException;

/**
 * A thread whose long searches for a world's named places can be called off half way ({@link #check}): the map on the
 * world creation screen looks for them for a seed the player may change, or leave, a moment later. On any other thread
 * a search runs to its end as it always has.
 */
public final class SearchThread extends Thread {

    private volatile boolean over;

    public SearchThread(Runnable run, String name) {
        super(run, name);
        setDaemon(true);
    }

    /** Calls off what the thread is searching for: it ends at its next step with a {@link CancellationException}. */
    public void callOff() {
        over = true;
    }

    /** Asked once a candidate by a search: ends it where it runs on such a thread and has been called off. */
    public static void check() {
        if (Thread.currentThread() instanceof SearchThread t && t.over) throw new CancellationException("search called off");
    }
}
