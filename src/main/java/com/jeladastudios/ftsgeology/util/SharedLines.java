// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;

/**
 * Something one thread makes out of equal lines while the others that want it wait: the waiting threads take lines of it
 * themselves, and so do workers with nothing to do ({@link IdleHands}).
 *
 * <p>Every thread at a new country wants the same square of a grid at the same moment. One of them worked it out and two
 * dozen stood behind it. A line has to be a function of its number alone, written where no other line writes, and may wait
 * for nothing that waits for this: it then does not matter who works it out.</p>
 */
public final class SharedLines<T> extends CompletableFuture<T> implements IdleHands.Shared {

    private final int depth, count;
    private final IntConsumer line;
    private final AtomicInteger taken = new AtomicInteger();
    private final CountDownLatch done;
    private volatile boolean failed;

    /** {@code depth} says what a line asks for ({@link IdleHands.Shared#depth}). */
    public SharedLines(int depth, int count, IntConsumer line) {
        this.depth = depth;
        this.count = count;
        this.line = line;
        this.done = new CountDownLatch(count);
    }

    @Override
    public int depth() {
        return depth;
    }

    @Override
    public boolean open() {
        return !failed && taken.get() < count;
    }

    /** Takes lines while there are any; what fails here is worked out again by {@link #all}. */
    @Override
    public void help() {
        try {
            take();
        } catch (RuntimeException e) {
            // Told where the lines are for: the maker comes upon it again.
        }
    }

    /** What another thread makes, with a hand from this one while it waits. */
    public T helped() {
        help();
        return join();
    }

    /**
     * What this stands for, made by {@code make} on this thread and handed to every thread that waits for it. Whatever goes
     * wrong is handed to them as well, an Error (a full heap) no less than an exception: left waiting they waited for ever,
     * and with them every chunk after theirs and the saving of the world.
     */
    public T make(java.util.function.Supplier<T> make) {
        try {
            T made = make.get();
            complete(made);
            return made;
        } catch (RuntimeException | Error e) {
            completeExceptionally(e);
            throw e;
        }
    }

    /**
     * Every line, by this thread, up to {@code hands} idle workers and whoever waits for it or for anything else meanwhile. A line lost to a helper
     * that failed, or that has not come back with it in half a minute, is worked out by this thread, with all the others.
     */
    public void all(int hands) {
        IdleHands.share(this);
        try {
            IdleHands.call(hands, this::help);
            help();
        } finally {
            IdleHands.done(this);
        }
        boolean whole;
        try {
            whole = done.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
        if (failed || !whole) for (int i = 0; i < count; i++) line.accept(i);
    }

    private void take() {
        for (int i; (i = taken.getAndIncrement()) < count; ) {
            boolean ok = false;
            try {
                if (!failed) line.accept(i);
                ok = true;
            } finally {
                if (!ok) failed = true;
                done.countDown();
            }
        }
    }
}
