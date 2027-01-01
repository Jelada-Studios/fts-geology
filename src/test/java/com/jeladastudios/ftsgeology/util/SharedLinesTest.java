// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SharedLinesTest {

    /** Every line is worked out once, whoever helps, and all of them are there when the maker goes on. */
    @Test
    void everyLineOnce() throws Exception {
        for (int round = 0; round < 200; round++) {
            int n = 97;
            AtomicIntegerArray made = new AtomicIntegerArray(n);
            SharedLines<Integer> lines = new SharedLines<>(IdleHands.PLATES, n, made::incrementAndGet);
            CompletableFuture<?>[] waiting = new CompletableFuture[4];
            for (int i = 0; i < waiting.length; i++) waiting[i] = CompletableFuture.supplyAsync(lines::helped);
            lines.all(0);
            for (int i = 0; i < n; i++) assertEquals(1, made.get(i));
            lines.complete(7);
            for (CompletableFuture<?> w : waiting) assertEquals(7, w.get());
        }
    }

    /** A line a helper failed at is worked out again by the maker, with the rest the failure kept back. */
    @Test
    void failedLineAgain() {
        AtomicInteger calls = new AtomicInteger();
        boolean[] there = new boolean[20];
        SharedLines<Integer> lines = new SharedLines<>(IdleHands.PLATES, there.length, i -> {
            if (calls.getAndIncrement() == 3) throw new IllegalStateException();
            there[i] = true;
        });
        lines.help();
        lines.all(0);
        for (boolean b : there) assertTrue(b);
    }

    /** An Error in the making reaches the maker and everyone who waits, instead of leaving them waiting. */
    @Test
    void errorReachesTheWaiting() throws Exception {
        for (Throwable wrong : new Throwable[] {new OutOfMemoryError("test"), new StackOverflowError(), new IllegalStateException("test")}) {
            SharedLines<Integer> lines = new SharedLines<>(IdleHands.PLATES, 3, i -> {});
            CompletableFuture<Integer> waiting = CompletableFuture.supplyAsync(lines::helped);
            Throwable told = assertThrows(Throwable.class, () -> lines.make(() -> {
                lines.all(0);
                if (wrong instanceof Error e) throw e;
                throw (RuntimeException) wrong;
            }));
            assertSame(wrong, told);
            ExecutionException e = assertThrows(ExecutionException.class, () -> waiting.get(10, TimeUnit.SECONDS));
            Throwable cause = e.getCause();
            assertSame(wrong, cause instanceof CompletionException ? cause.getCause() : cause);
        }
    }

    /** What is made is handed to the maker and to everyone who waits. */
    @Test
    void madeReachesTheWaiting() throws Exception {
        SharedLines<Integer> lines = new SharedLines<>(IdleHands.PLATES, 3, i -> {});
        CompletableFuture<Integer> waiting = CompletableFuture.supplyAsync(lines::helped);
        assertEquals(5, lines.make(() -> 5));
        assertEquals(5, waiting.get(10, TimeUnit.SECONDS));
    }
}
