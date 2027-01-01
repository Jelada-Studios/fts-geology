// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** How the ash cloud's size answers the time it takes on the graphics card (round 234). */
class CloudBudgetTest {

    @Test
    void overTheBudgetItShrinksByTheSquareRoot() {
        // Four times over: the pixels go with the square of the scale, so half the size.
        assertEquals(0.5, CloudBudget.next(1, 24, 6), 1e-9);
        // A little over: a step or two down.
        double s = CloudBudget.next(1, 7.5, 6);
        assertTrue(s < 1 && s >= 0.85, "scale " + s);
    }

    @Test
    void wellUnderItGrowsBackAStepAtATime() {
        assertEquals(0.75, CloudBudget.next(0.7, 2, 6), 1e-9);
        assertEquals(1, CloudBudget.next(1, 0.5, 6), 1e-9);
    }

    @Test
    void nearTheBudgetItHolds() {
        assertEquals(0.8, CloudBudget.next(0.8, 5, 6), 1e-9);
        assertEquals(0.8, CloudBudget.next(0.8, 6.5, 6), 1e-9);
    }

    @Test
    void neverUnderHalfAndOffMeansOff() {
        assertEquals(CloudBudget.LEAST, CloudBudget.next(0.5, 100, 6), 1e-9);
        assertEquals(0.65, CloudBudget.next(0.65, 100, 0), 1e-9);
        assertEquals(0.65, CloudBudget.next(0.65, -1, 6), 1e-9);
    }
}
