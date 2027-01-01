// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The game's own background workers that have nothing to do, asked to take some of a long piece of work off the one thread
 * that is at it.
 *
 * <p>The game decides where structures stand one chunk at a time on a single thread, and that thread is the first to ask a
 * new country for its rivers: for as long as it took, forty seconds at the worst seen, one worker counted a whole
 * catchment while the two dozen beside it slept and the server's thread stood waiting for the chunk. No thread is made
 * here and nothing is waited for: whoever calls does its work as it always did, and finds the parts a helper got to first
 * already done. A helper may therefore only be given what the caller, or any other worker, would ask for itself, whose
 * answer does not depend on who asks. Where every worker is busy nobody is called, and a helper that comes too late looks
 * whether there is still something to do and goes.</p>
 */
public final class IdleHands {

    private IdleHands() {}

    /** The helpers called and not yet gone. */
    private static final AtomicInteger OUT = new AtomicInteger();
    /** Set while a world is being let go or opened: its helpers' answers are nobody's any more. */
    private static volatile boolean sentHome;
    private static final ThreadLocal<boolean[]> HELPING = ThreadLocal.withInitial(() -> new boolean[1]);

    /**
     * Calls up to {@code most} workers, no more than are idle, each to run {@code job} once. The job has to look for
     * itself whether there is still something to do, and must not count on being run at all. How many were called.
     */
    public static int call(int most, Runnable job) {
        // The start map works with threads of its own while no world runs, and lets go of the tables when they are done.
        if (sentHome || com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.preview() != null) return 0;
        // Nor while a world's named places are still being looked for: a helper would read another ground than the caller.
        if (!com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.settled()) return 0;
        ExecutorService workers = net.minecraft.Util.backgroundExecutor();
        int n = Math.max(0, Math.min(most, idle(workers)));
        for (int i = 0; i < n; i++) {
            OUT.incrementAndGet();
            try {
                workers.execute(() -> help(job));
            } catch (RuntimeException e) {
                // Closing down: the work is done without help.
                OUT.decrementAndGet();
                return i;
            }
        }
        return n;
    }

    /**
     * Calls idle workers to a list of {@code count} parts the caller is about to go through from the first to the last:
     * they take them from the last on, one each at a time, until the caller is through and closes the shift.
     */
    public static Shift from(int count, int most, java.util.function.IntConsumer part) {
        Shift shift = new Shift(count);
        if (count > 1) {
            call(Math.min(most, count - 1), () -> {
                for (int i; !shift.over && (i = shift.left.decrementAndGet()) > 0; ) part.accept(i);
            });
        }
        return shift;
    }

    /** Parts being taken from the far end by helpers; closed when the caller has been through them all. */
    public static final class Shift implements AutoCloseable {
        private final AtomicInteger left;
        private volatile boolean over;

        private Shift(int count) {
            left = new AtomicInteger(count);
        }

        @Override
        public void close() {
            over = true;
        }
    }

    /**
     * Work under way that a thread standing and waiting for something else may take a part of. Where a whole country is new
     * every worker waits for one of them, and a call for idle ones ({@link #call}) finds nobody: they are asked here.
     */
    public interface Shared {

        /**
         * How deep the ground it asks lies: the rivers' tiles 0, what is read of the ground under them 1, the valleys' tiles
         * 2, the hollows' 3, and {@link #PLATES} for what asks no ground at all. A part of one never waits for anything of
         * a lesser depth, so a thread may take it that others at a lesser depth wait for.
         */
        int depth();

        /** Whether somebody stands still until it is done, rather than it being asked for later. */
        default boolean urgent() {
            return true;
        }

        /** Whether there is a part left to take. */
        boolean open();

        /** Takes a part, or as many as there are. */
        void help();
    }

    /** See {@link Shared#depth}. */
    public static final int GROUND = 1, VALLEYS = 2, HOLLOWS = 3, PLATES = 9;

    private static final java.util.Set<Shared> UNDER_WAY = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Makes some work known to those that wait; whoever does so takes it back with {@link #done}. */
    public static void share(Shared work) {
        UNDER_WAY.add(work);
    }

    public static void done(Shared work) {
        UNDER_WAY.remove(work);
    }

    /**
     * While another thread makes what this one wants: takes parts of the work under way that lies no less deep than
     * {@code depth}, the deepest first and what nobody stands still for last, until it is there.
     */
    public static void meanwhile(java.util.concurrent.CompletableFuture<?> theirs, int depth) {
        long until = System.nanoTime() + 30_000_000_000L;
        while (!theirs.isDone() && System.nanoTime() < until
                && com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.settled()) {
            Shared next = null;
            for (Shared work : UNDER_WAY) {
                if (work.depth() < depth || !work.open()) continue;
                if (next == null || work.urgent() && !next.urgent()
                        || work.urgent() == next.urgent() && work.depth() > next.depth()) next = work;
            }
            if (next != null) {
                next.help();
                continue;
            }
            try {
                theirs.get(1, java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (java.util.concurrent.TimeoutException e) {
                // Still at it: looked again.
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (java.util.concurrent.ExecutionException e) {
                return;
            }
        }
    }

    /** For the stall report: the helpers called and not yet gone. */
    public static int out() {
        return OUT.get();
    }

    private static int idle(ExecutorService workers) {
        if (!(workers instanceof ForkJoinPool pool)) return 1;
        // Those standing and waiting for another's work leave their place to somebody else: only the running ones count.
        return pool.getParallelism() - pool.getRunningThreadCount() - pool.getQueuedSubmissionCount();
    }

    private static void help(Runnable job) {
        boolean[] helping = HELPING.get();
        boolean was = helping[0];
        helping[0] = true;
        try {
            if (!sentHome) job.run();
        } catch (RuntimeException | StackOverflowError | OutOfMemoryError e) {
            // Whatever went wrong goes wrong for the thread the work is for too, and is told there; a full heap may have
            // hit the helper alone, and nobody would ever hear of it.
            if (e instanceof Error) GenerationFailures.helper(e);
        } finally {
            helping[0] = was;
            OUT.decrementAndGet();
        }
    }

    /** Whether this thread is a helper whose world is being let go: it stops at the next step. */
    public static boolean stopped() {
        return sentHome && HELPING.get()[0];
    }

    /**
     * Sends every helper home and waits until they have gone, before the tables they read are emptied for another world.
     * They look every few milliseconds of their work, so this is over at once; should one hang all the same, the world is
     * not kept waiting for more than ten seconds.
     */
    public static void sendHome() {
        sentHome = true;
        try {
            long until = System.nanoTime() + 10_000_000_000L;
            while (OUT.get() > 0 && System.nanoTime() < until) Thread.sleep(2);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            sentHome = false;
        }
    }
}
