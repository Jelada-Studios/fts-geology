// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.particle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The foam under a high fall: further than a step's, never thicker than at its foot. */
class FallFoamRulesTest {

    @Test
    void lowFallsKeepTheStepsFoam() {
        for (int h = 0; h < FallFoamRules.LEAST_FALL; h++) {
            assertEquals(0, FallFoamRules.reach(h));
            assertEquals(0f, FallFoamRules.amount(h, 0));
        }
        assertEquals(1f, FallFoamRules.after(0));
        assertEquals(0f, FallFoamRules.after(FallFoamRules.afterMost() + 1));
    }

    @Test
    void aHigherFallFoamsFurther() {
        int was = FallFoamRules.afterMost();
        for (int h = FallFoamRules.LEAST_FALL; h < 60; h++) {
            int reach = FallFoamRules.reach(h);
            assertTrue(reach >= was && reach <= FallFoamRules.MOST, h + " blocks high: " + reach);
            was = reach;
        }
        assertEquals(9, FallFoamRules.reach(11));
        assertEquals(FallFoamRules.MOST, FallFoamRules.reach(40));
    }

    @Test
    void itThinsDownTheRiverAndIsNeverUnderAStepsFoam() {
        for (int h = FallFoamRules.LEAST_FALL; h < 40; h++) {
            assertEquals(1f, FallFoamRules.amount(h, 0), 1e-6);
            for (int k = 1; k <= FallFoamRules.reach(h); k++) {
                float a = FallFoamRules.amount(h, k);
                assertTrue(a < FallFoamRules.amount(h, k - 1) && a > 0f, h + " high, " + k + " on: " + a);
                assertTrue(a >= FallFoamRules.after(k) - 1e-6, h + " high, " + k + " on: " + a);
            }
            assertEquals(0f, FallFoamRules.amount(h, FallFoamRules.reach(h) + 1));
        }
    }

    @Test
    void itsPixelsGrowWithDistance() {
        assertEquals(1, FallFoamRules.step(3, 14));
        assertEquals(2, FallFoamRules.step(20, 14));
        assertEquals(4, FallFoamRules.step(50, 14));
        for (int d = 0; d < 64; d++) assertEquals(0, 16 % FallFoamRules.step(d, 14));
    }

    @Test
    void stillWaterCarriesItsFoamOutFromTheFall() {
        // A fall along the east side: the foam goes west, slower further off.
        double[] by = FallFoamRules.outward((e, s) -> e == 1), off = FallFoamRules.outward((e, s) -> e == 3);
        assertTrue(by[0] < -0.8 && Math.abs(by[1]) < 1e-9);
        assertTrue(off[0] < -0.2 && off[0] > by[0]);
        assertTrue(FallFoamRules.outward((e, s) -> false) == null);
    }
}
