package com.jeladastudios.ftsgeology.quake;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The intensity equation (round 179): Allen, Wald and Worden's rupture-distance set as published, held at magnitude 7.9
 * above. The numbers are the equation's own, worked out by hand (docs/test-tools/r179/Ipe.java).
 */
class FeltShakingTest {

    @Test
    void publishedRuptureDistanceSet() {
        // A magnitude 7, ten kilometres down, twelve kilometres from the rupture: Mercalli VII to VIII.
        assertEquals(7.42, FeltShaking.mercalliAt(7.0, 12.0, 10.0), 0.01);
        assertEquals(6.53, FeltShaking.mercalliAt(6.0, 12.0, 10.0), 0.01);
        assertEquals(5.55, FeltShaking.mercalliAt(5.0, 12.0, 10.0), 0.01);
        // A magnitude 5 is felt a hundred kilometres out (III).
        assertEquals(3.41, FeltShaking.mercalliAt(5.0, 100.0, 10.0), 0.01);
    }

    @Test
    void nearFieldSaturatesAndNeverWeakensWithSize() {
        assertEquals(8.17, FeltShaking.mercalliAt(8.0, 0.0, 10.0), 0.01);
        for (double km : new double[] {0, 1, 5, 12, 25, 50, 100, 200, 400}) {
            double last = -10;
            for (double m = 4.0; m <= 9.5; m += 0.1) {
                double mmi = FeltShaking.mercalliAt(m, km, 10.0);
                assertTrue(mmi >= last - 1e-3, "M" + m + " at " + km + " km shook less than a smaller quake");
                last = mmi;
            }
        }
    }

    @Test
    void fallsOffWithDistance() {
        for (double m = 4.0; m <= 9.5; m += 0.5) {
            double last = 20;
            for (double km = 0; km <= 1000; km += 5) {
                double mmi = FeltShaking.mercalliAt(m, km, 10.0);
                assertTrue(mmi <= last + 1e-9, "M" + m + " shook harder at " + km + " km than nearer");
                last = mmi;
            }
        }
    }

    @Test
    void modScaleRoundTrip() {
        // Mercalli = 1.35 I - 1, the mod's intensity scale.
        assertEquals(3.0, FeltShaking.fromMercalli(3.05), 1e-9);
        assertEquals(5.0, FeltShaking.fromMercalli(5.75), 1e-9);
    }
}
