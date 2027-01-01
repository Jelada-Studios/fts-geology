// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Work shared between the threads that want the same: made once, and by the waiting thread itself where its maker failed. */
class SharedWorkTest {
    private final ConcurrentHashMap<Long, CompletableFuture<String>> making = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, String> kept = new ConcurrentHashMap<>();
    private final AtomicInteger times = new AtomicInteger();

    private String ask(long k, Runnable during) {
        return DrainageLattice.shared(making, k, () -> kept.get(k), v -> kept.put(k, v), () -> {
            times.incrementAndGet();
            during.run();
            return "made " + k;
        });
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void madeOnceForAll() throws Exception {
        List<CompletableFuture<String>> all = new ArrayList<>();
        for (int i = 0; i < 6; i++) all.add(CompletableFuture.supplyAsync(() -> ask(7, () -> sleep(150)), r -> new Thread(r).start()));
        for (CompletableFuture<String> f : all) assertEquals("made 7", f.get());
        assertEquals(1, times.get());
        assertTrue(making.isEmpty());
    }

    @Test
    void madeAgainWhereTheMakerFailed() throws Exception {
        CountDownLatch begun = new CountDownLatch(1);
        Thread maker = new Thread(() -> assertThrows(IllegalArgumentException.class, () -> ask(3, () -> {
            begun.countDown();
            sleep(200);
            throw new IllegalArgumentException("stopped");
        })));
        maker.start();
        begun.await();
        assertEquals("made 3", ask(3, () -> {}));
        maker.join();
        assertEquals("made 3", kept.get(3L));
        assertTrue(making.isEmpty());
    }
}
