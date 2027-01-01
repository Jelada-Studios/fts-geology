// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** How long a player's search may work before it stops. */
class SearchBudgetTest {

    private static final long S = 1_000_000_000L;

    /** A clock the test moves by hand. */
    private static final class Clock {
        long now = 5 * S;
    }

    @Test
    void workUpToTheBudgetIsAllowed() {
        Clock c = new Clock();
        SearchBudget b = new SearchBudget(20 * S, () -> c.now);
        assertFalse(b.spent());
        c.now += 20 * S;
        assertFalse(b.spent());
        assertFalse(b.cut());
        c.now += 1;
        assertTrue(b.spent());
        assertTrue(b.cut());
    }

    @Test
    void waitingForTheServerIsNotWork() {
        Clock c = new Clock();
        SearchBudget b = new SearchBudget(20 * S, () -> c.now);
        c.now += 30 * S;
        b.waited(15 * S);   // 15 s of work, 15 s waiting
        assertFalse(b.spent());
        c.now += 5 * S;     // 20 s of work
        assertFalse(b.spent());
        c.now += S;
        assertTrue(b.spent());
    }

    @Test
    void theWholeSearchIsHeldToFiveTimesTheWork() {
        Clock c = new Clock();
        SearchBudget b = new SearchBudget(20 * S, () -> c.now);
        c.now += 100 * S;
        b.waited(99 * S);   // a server behind all the while: 1 s of work in 100 s
        assertFalse(b.spent());
        c.now += 1;
        b.waited(1);
        assertTrue(b.spent());
    }

    @Test
    void onceSpentItStaysSpent() {
        Clock c = new Clock();
        SearchBudget b = new SearchBudget(S, () -> c.now);
        c.now += 2 * S;
        assertTrue(b.spent());
        b.waited(10 * S);   // a wait reported late gives no time back
        assertTrue(b.spent());
    }

    @Test
    void negativeWaitsAndReachAreIgnored() {
        Clock c = new Clock();
        SearchBudget b = new SearchBudget(S, () -> c.now);
        b.waited(-50 * S);
        c.now += S;
        assertFalse(b.spent());
        b.reached(-96);
        assertEquals(0, b.reached());
        b.reached(4800);
        assertEquals(4800, b.reached());
    }

    @Test
    void aHugeBudgetDoesNotOverflow() {
        Clock c = new Clock();
        SearchBudget b = new SearchBudget(Long.MAX_VALUE / 2, () -> c.now);
        c.now += 1_000_000 * S;
        assertFalse(b.spent());
    }
}
