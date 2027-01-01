// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

import java.util.function.LongSupplier;

/**
 * How long a player's {@code /geology find} may work before it stops and says how far out it got (round 352).
 *
 * <p>The spiral of {@link FindCommands#search} reaches about 21000 blocks before it gives up, and each of its points can
 * be costly: a hot spot asks the generator's ground at every point, and one that was not there took five and a half
 * minutes on a test server. A player who asked for it again after each wait held the server's one place for a player's
 * search almost all the time. So the work a player's search does is held to {@code playerFindSeconds}; the time it spends
 * waiting for a server that has fallen behind ({@link ServerPace}) does not count, but the whole of it, waits and all,
 * is held to {@link #WALL_TIMES} times that, so a server behind for good still gets the place back.</p>
 *
 * <p>Pure: the clock is handed in, in nanoseconds, so a test can run it. One budget belongs to one search on one
 * thread.</p>
 */
final class SearchBudget {

    /** The whole of a search, waits and all, may last this many times its work. */
    static final int WALL_TIMES = 5;

    private final LongSupplier clock;
    private final long work, wall, start;
    private long waited;
    private boolean cut;
    private int reached;

    /** A budget of {@code workNanos} of work, starting now on this clock. */
    SearchBudget(long workNanos, LongSupplier clock) {
        this.clock = clock;
        this.work = workNanos;
        this.wall = workNanos > Long.MAX_VALUE / WALL_TIMES ? Long.MAX_VALUE : workNanos * WALL_TIMES;
        this.start = clock.getAsLong();
    }

    /** A budget of so many seconds of work on the system's clock. */
    static SearchBudget seconds(int seconds) {
        return new SearchBudget(seconds * 1_000_000_000L, System::nanoTime);
    }

    /** Time the search spent waiting for the server, in nanoseconds, which is not work. */
    void waited(long nanos) {
        if (nanos > 0) waited += nanos;
    }

    /** Whether the budget is spent: once it is, it stays so, and the search is cut short. */
    boolean spent() {
        if (cut) return true;
        long all = clock.getAsLong() - start;
        if (all - waited > work || all > wall) cut = true;
        return cut;
    }

    /** Whether the search was cut short by its budget. */
    boolean cut() {
        return cut;
    }

    /** How far out, in blocks, the search had looked all the way round when it stopped. */
    int reached() {
        return reached;
    }

    void reached(int blocks) {
        reached = Math.max(0, blocks);
    }
}
