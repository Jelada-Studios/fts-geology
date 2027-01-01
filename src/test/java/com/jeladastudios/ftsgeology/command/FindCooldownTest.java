// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** A player's wait between two searches. */
class FindCooldownTest {

    @Test
    void aFirstSearchNeverWaits() {
        FindCooldown c = new FindCooldown();
        assertEquals(0, c.secondsLeft("a", 1_000_000, 60));
    }

    @Test
    void theWaitCountsDownInWholeSeconds() {
        FindCooldown c = new FindCooldown();
        c.start("a", 1_000_000, 60);
        assertEquals(60, c.secondsLeft("a", 1_000_000, 60));
        assertEquals(60, c.secondsLeft("a", 1_000_001, 60));   // rounded up: never 0 while it lasts
        assertEquals(1, c.secondsLeft("a", 1_059_999, 60));
        assertEquals(0, c.secondsLeft("a", 1_060_000, 60));
        // Another asker has their own wait.
        assertEquals(0, c.secondsLeft("b", 1_000_001, 60));
    }

    @Test
    void zeroIsNoWait() {
        FindCooldown c = new FindCooldown();
        c.start("a", 5000, 0);
        assertEquals(0, c.secondsLeft("a", 5000, 0));
    }

    @Test
    void aSearchThatCouldNotStartIsTakenBack() {
        FindCooldown c = new FindCooldown();
        c.start("a", 5000, 60);
        c.undo("a", 5000);
        assertEquals(0, c.secondsLeft("a", 5001, 60));
    }

    @Test
    void finishedWaitsAreForgotten() {
        FindCooldown c = new FindCooldown();
        for (int i = 0; i < 300; i++) c.start("p" + i, 0, 60);
        c.start("late", 120_000, 60);
        assertTrue(c.size() <= 2, "size " + c.size());
        assertEquals(60, c.secondsLeft("late", 120_000, 60));
    }
}
