// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

    @Test
    void strongShakingWakesSleepers() {
        // Mercalli VI on the mod's scale is (6 + 1) / 1.35.
        double six = FeltShaking.fromMercalli(6.0);
        assertTrue(FeltShaking.wakesSleepers(six, 6.0));
        assertTrue(FeltShaking.wakesSleepers(six + 0.5, 6.0));
        // Read on the whole class the S wave's line tells: 5.51 shows as VI and wakes, 5.49 shows as V and does not.
        assertTrue(FeltShaking.wakesSleepers(FeltShaking.fromMercalli(5.51), 6.0));
        assertEquals(6, FeltShaking.mercalli(FeltShaking.fromMercalli(5.51)));
        assertFalse(FeltShaking.wakesSleepers(FeltShaking.fromMercalli(5.49), 6.0));
        assertEquals(5, FeltShaking.mercalli(FeltShaking.fromMercalli(5.49)));
        // A light quake felt indoors (IV) wakes nobody at the default, a sleeper at 4.
        assertFalse(FeltShaking.wakesSleepers(FeltShaking.fromMercalli(4.0), 6.0));
        assertTrue(FeltShaking.wakesSleepers(FeltShaking.fromMercalli(4.0), 4.0));
        // 0 turns it off, however hard it shakes.
        assertFalse(FeltShaking.wakesSleepers(FeltShaking.fromMercalli(11.0), 0.0));
    }

    @Test
    void sleeplessOnlyWhileShakenWhereTheyStand() {
        // Shaken this tick or within the grace: still shaken; longer ago, walked out of it or the shaking has passed.
        assertTrue(FeltShaking.stillShaken(1000, 1000));
        assertTrue(FeltShaking.stillShaken(1000, 1000 + FeltShaking.SHAKEN_GRACE));
        assertFalse(FeltShaking.stillShaken(1000, 1001 + FeltShaking.SHAKEN_GRACE));
        // A last tick ahead of the clock does not count.
        assertFalse(FeltShaking.stillShaken(1000, 999));
    }
}
