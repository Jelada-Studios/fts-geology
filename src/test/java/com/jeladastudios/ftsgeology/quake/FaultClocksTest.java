// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FaultClocksTest {

    private static final double MEAN = 100_000;

    /** The renewal itself, unchanged where a stretch is watched. */
    @Test
    void chanceFollowsRayleighUpToTheCap() {
        for (double held : new double[]{0, MEAN / 2, MEAN, 2 * MEAN}) {
            double a = Math.PI / 4 / (MEAN * MEAN);
            double want = 1 - Math.exp(-a * (2 * held * 1200 + 1200.0 * 1200));
            assertEquals(want, FaultClocks.breakChance(held, MEAN, 1200), 1e-12);
        }
    }

    @Test
    void anAbsenceOfYearsIsNoMoreDueThanTheCap() {
        double capped = FaultClocks.breakChance(2.5 * MEAN, MEAN, 1200);
        assertEquals(capped, FaultClocks.breakChance(1000 * MEAN, MEAN, 1200), 1e-12);
        assertEquals(FaultClocks.breakChance(0, MEAN, 1200), FaultClocks.breakChance(-5000, MEAN, 1200), 1e-12);
    }

    /** A stretch watched through its cycles breaks as often as it did: the mean of the chance as given. */
    @Test
    void theCycleKeepsItsLength() {
        int ticks = 200;
        double alive = 1, mean = 0;
        for (double t = 0; t < 20 * MEAN; t += ticks) {
            mean += alive * ticks;
            alive *= 1 - FaultClocks.breakChance(t, MEAN, ticks);
        }
        assertTrue(Math.abs(mean - MEAN) < 0.005 * MEAN, "mean " + mean);
    }

    /** The risk panel's chance in game days is the clocks' own chance in ticks: the same renewal, any unit. */
    @Test
    void chanceInDaysIsTheClocksOwn() {
        double meanDays = MEAN / 24000.0;
        for (double heldDays : new double[]{0, meanDays / 2, meanDays, 3 * meanDays}) {
            double ticks = FaultClocks.breakChance(heldDays * 24000.0, MEAN, 24000);
            assertEquals(ticks, FaultClocks.chanceWithinDays(heldDays, meanDays, 1), 1e-12, "held " + heldDays);
        }
    }
}
