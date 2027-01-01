// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** A fall out of a lake's held level laid as a ramp through the lake's shelf (round 244, LAKE_LIPS). */
class LakeLipTest {

    @Test
    void theRampComesDownEvenlyFromTheLakeToTheLowerWater() {
        double[] w = {100, 100, 100, 100, 80, 78};
        RiverPieces.rampDown(w, 1, 3, w[4]);
        assertArrayEquals(new double[]{100, 100, 90, 80, 80, 78}, w, 1e-9);
        // Never rising along the river.
        for (int k = 1; k < w.length; k++) assertTrue(w[k] <= w[k - 1]);
    }

    @Test
    void aPointAlreadyLowerIsNotRaised() {
        double[] w = {100, 99, 70, 97, 60};
        RiverPieces.rampDown(w, 0, 3, w[4]);
        assertEquals(70, w[2], 1e-9);
        assertEquals(60, w[3], 1e-9);
        assertTrue(w[1] < 99);
    }

    @Test
    void oneLengthOfShelfIsOneStraightRamp() {
        double[] w = {64, 64, 50};
        RiverPieces.rampDown(w, 0, 1, w[2]);
        assertArrayEquals(new double[]{64, 50, 50}, w, 1e-9);
    }
}
