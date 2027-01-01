// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Round 394, T8: set crust goes cold in its configured days, sooner under the timelapse. */
class CrustAgeTest {

    @Test
    void threeDaysAtSpeedThree() {
        double p = CrustAge.coldChance(3.0, 3, 1);
        assertEquals(1.0 / 52.73, p, 1e-3);
        assertEquals(3.0, CrustAge.meanDays(p, 3), 1e-9);
    }

    @Test
    void timelapseShortensItByItsFactor() {
        double p1 = CrustAge.coldChance(3.0, 3, 1), p20 = CrustAge.coldChance(3.0, 3, 20);
        assertEquals(20.0, p20 / p1, 1e-9);
        assertEquals(0.15, CrustAge.meanDays(p20, 3), 1e-9);
        assertTrue(CrustAge.coldChance(0.1, 3, 20) <= 1.0);
    }
}
