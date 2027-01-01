// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Round 389: a pond sets a day after its vent stopped, never while it pours or once nothing is live. */
class PondRuleTest {

    @Test
    void aPondSetsADayAfterTheVentStopped() {
        double tEnd = 3600.0;
        assertFalse(PondRule.setsNow(tEnd + 23.9 * 3600.0, tEnd, 124));
        assertTrue(PondRule.setsNow(tEnd + 24.0 * 3600.0, tEnd, 124));
        assertFalse(PondRule.setsNow(tEnd + 100.0 * 3600.0, tEnd, 0));
        assertFalse(PondRule.setsNow(0.0, Double.POSITIVE_INFINITY, 10));
    }
}
