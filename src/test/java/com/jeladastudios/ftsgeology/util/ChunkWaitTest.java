// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkWaitTest {

    private static final long S = 1_000_000_000L, LIMIT = 60 * S;

    /** Looks every five seconds from {@code from} on for {@code n} looks; how many reports it asked for. */
    private static int looks(StallReport.ChunkWait w, long from, int n, long made, boolean missing) {
        int told = 0;
        for (int i = 0; i < n; i++) if (w.look(from + i * 5 * S, made, () -> missing, LIMIT) > 0) told++;
        return told;
    }

    /** Chunks missing and none made for a minute: told once, and again only after one was made meanwhile. */
    @Test
    void toldOnceAnEvent() {
        StallReport.ChunkWait w = new StallReport.ChunkWait();
        assertEquals(0, looks(w, 0, 12, 7, true));
        assertTrue(w.look(60 * S, 7, () -> true, LIMIT) >= LIMIT);
        assertEquals(0, looks(w, 65 * S, 40, 7, true));
        assertEquals(1, looks(w, 265 * S, 40, 8, true));
    }

    /** Nothing to tell while chunks come, while none is missing, or across a pause without ticks. */
    @Test
    void silentWhileAllIsWell() {
        StallReport.ChunkWait w = new StallReport.ChunkWait();
        for (int i = 0; i < 100; i++) assertEquals(0, w.look(i * 5 * S, i, () -> true, LIMIT));
        assertEquals(0, looks(new StallReport.ChunkWait(), 0, 100, 3, false));
        w = new StallReport.ChunkWait();
        assertEquals(0, looks(w, 0, 10, 3, true));
        assertEquals(0, looks(w, 600 * S, 10, 3, true));
    }

    /** The chunks round the players are not looked at while others are being made. */
    @Test
    void notLookedForWhileMade() {
        StallReport.ChunkWait w = new StallReport.ChunkWait();
        for (int i = 0; i < 10; i++) {
            w.look(i * 5 * S, i, () -> {
                throw new AssertionError("looked");
            }, LIMIT);
        }
    }
}
