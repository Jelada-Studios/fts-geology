// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.weather;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** A weather system too far off to be felt is passed over, and none that is felt. */
class AtmosphereReachTest {

    @Test
    void whatIsPassedOverIsTooFaintToTell() {
        double s = 3000, deepest = 22 * 1.4;
        assertFalse(Atmosphere.beyond(0, 0, s));
        assertFalse(Atmosphere.beyond(2 * s, 2 * s, s));
        for (double d = 0; d < 10 * s; d += 50) {
            double left = deepest * Math.exp(-d * d / (2 * s * s));
            if (Atmosphere.beyond(d, 0, s)) assertTrue(left < 0.015, "at " + d);
        }
        assertTrue(Atmosphere.beyond(4.1 * s, 0, s));
    }
}
