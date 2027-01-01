// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The front an old strip of lava ends in where it comes to water. */
class StripEndsTest {

    @Test
    void frontIsSteepAtTheWaterAndFallsBackUpTheStrip() {
        assertTrue(StripEnds.front(1.0) >= 2, "steep at the water");
        int most = 0, last = Integer.MAX_VALUE;
        for (double left = 1.0; left < StripEnds.FRONT_LONG; left += 1.0) {
            int high = StripEnds.front(left);
            most = Math.max(most, high);
            if (left >= 4.0) {
                assertTrue(high <= last, "falls back up the strip");
                assertTrue(last == Integer.MAX_VALUE || last - high <= 1, "no step but a block behind the front");
                last = high;
            }
        }
        assertEquals((int) StripEnds.FRONT_HIGH, most);
        assertTrue(last <= 1);
    }

    @Test
    void noFrontOffTheStripOrFarFromWater() {
        assertEquals(0, StripEnds.front(-3.0));
        assertEquals(0, StripEnds.front(0.0));
        assertEquals(0, StripEnds.front(StripEnds.FRONT_LONG));
        assertEquals(0, StripEnds.front(Double.POSITIVE_INFINITY));
        assertEquals(0, StripEnds.front(Double.NaN));
    }
}
