// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Lava over a step spreads a little to its sides (round 399, Y2). */
class StepSpreadTest {

    private static double sum(double[] v) {
        double s = 0.0;
        for (double x : v) s += x;
        return s;
    }

    @Test
    void aStepGivesItsSidesALittle() {
        double[] v = new double[8], rate = new double[8], cap = new double[8];
        v[0] = 1.0; rate[0] = 1.2;                       // east, over the step
        rate[2] = 0.2; rate[6] = 0.2;                    // south and north, level ledge with room
        rate[4] = 0.1;                                   // back west
        java.util.Arrays.fill(cap, 10.0);
        FlowSteer.stepSpread(v, rate, cap, 0.8, 0.06);
        assertEquals(1.0, sum(v), 1e-12);
        assertEquals(0.03, v[2], 1e-12);
        assertEquals(0.03, v[6], 1e-12);
        assertEquals(0.0, v[4], 0.0);
        assertTrue(v[0] > 0.9);
    }

    @Test
    void aSlopeIsLeftAsItIs() {
        double[] v = new double[8], rate = new double[8], cap = new double[8];
        v[0] = 1.0; rate[0] = 0.3; rate[2] = 0.1;
        java.util.Arrays.fill(cap, 10.0);
        FlowSteer.stepSpread(v, rate, cap, 0.8, 0.06);
        assertEquals(1.0, v[0], 0.0);
        assertEquals(0.0, v[2], 0.0);
    }
}
