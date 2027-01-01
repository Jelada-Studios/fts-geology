// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CalderaDebrisTest {
    @Test void hollowIsDeepestInTheMiddleAndNothingAtItsRim() {
        assertEquals(4, YellowstoneSigns.dropAt(0, 0, 7, 4));
        assertEquals(0, YellowstoneSigns.dropAt(7, 0, 7, 4));
        assertEquals(0, YellowstoneSigns.dropAt(6, 6, 7, 4));
        for (int d = 0; d < 7; d++) assertTrue(YellowstoneSigns.dropAt(d, 0, 7, 4) >= YellowstoneSigns.dropAt(d + 1, 0, 7, 4));
    }

    @Test void thrownBlocksLeaveOutwardAndUp() {
        double[] lo = CalderaDebris.speed(0, 0), hi = CalderaDebris.speed(1, 1);
        assertEquals(0.45, lo[0], 1e-9);
        assertEquals(1.05, hi[0], 1e-9);
        assertTrue(lo[1] > 0 && hi[1] < 0.6);
    }

    @Test void aBlockThrownFromNearTheBombGoesFasterThanOneFromFarOff() {
        double[] near = CalderaDebris.burstSpeed(0.5, 0.5, 1), far = CalderaDebris.burstSpeed(0.5, 0.5, 8);
        assertTrue(near[0] > far[0] && near[1] > far[1]);
        assertTrue(near[1] > 0 && far[1] > 0);
    }

    @Test void aThrowHeadingForAKeptPlaceIsTurnedAsideAndOtherwiseLeftAlone() {
        assertArrayEquals(new double[]{1, 0}, CalderaDebris.away(0, 0, 1, 0), 1e-9);
        CalderaDebris.keepClear = new double[]{20, 0};
        try {
            double[] u = CalderaDebris.away(0, 0, 1, 0);
            assertTrue(u[0] < Math.cos(Math.toRadians(40)), "still at the kept place: " + u[0]);
            assertEquals(1, Math.hypot(u[0], u[1]), 1e-9);
            assertArrayEquals(new double[]{0, 1}, CalderaDebris.away(0, 0, 0, 1), 1e-9);
        } finally {
            CalderaDebris.keepClear = null;
        }
    }
}
