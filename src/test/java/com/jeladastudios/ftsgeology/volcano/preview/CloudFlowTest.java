// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CloudFlowTest {

    /** A read that is seen moves on smoothly: never put back to a new place, nor jumped along, while it has weight. */
    @Test
    void aReadIsOnlyPutBackWhileUnseen() {
        double dt = 0.01;
        for (int layer = 0; layer < 4; layer++) {
            float[] last = CloudFlow.clock(0, layer);
            for (double t = dt; t < 200; t += dt) {
                float[] c = CloudFlow.clock(t, layer);
                // The first read, seen while its weight is above 0.
                if (c[0] > 0 && last[0] > 0) {
                    assertEquals(last[1] + dt, c[1], 1e-3, "first read jumped at " + t + " layer " + layer);
                    assertEquals(last[3], c[3], 0, "first read moved in the noise while seen, at " + t);
                }
                // The second, seen while the first's weight is below 1.
                if (c[0] < 1 && last[0] < 1) {
                    assertEquals(last[2] + dt, c[2], 1e-3, "second read jumped at " + t + " layer " + layer);
                }
                last = c;
            }
        }
    }

    @Test
    void readsStayWithinHalfAPeriodAndMostlyAlone() {
        for (int layer = 0; layer < 4; layer++) {
            double period = CloudFlow.PERIOD[layer];
            int alone = 0, n = 0;
            for (double t = 0; t < 720; t += 0.05) {
                float[] c = CloudFlow.clock(t, layer);
                assertTrue(Math.abs(c[1]) <= period / 2 + 1e-4 && Math.abs(c[2]) <= period / 2 + 1e-4);
                assertTrue(c[0] >= 0 && c[0] <= 1);
                if (c[0] == 0 || c[0] == 1) alone++;
                n++;
            }
            // The fade takes a fifth of the time; one read alone the rest.
            double share = alone / (double) n;
            assertTrue(share > 0.75 && share < 0.85, "layer " + layer + ": " + share);
        }
    }
}
