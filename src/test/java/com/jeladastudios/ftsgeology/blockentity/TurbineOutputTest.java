// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.blockentity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a geothermal turbine makes off a well, a spring's chamber or a capped geyser (round 276). */
class TurbineOutputTest {

    private static final double BOIL = 100, HOTTEST = 450;

    /** A capped chamber's pressure at a heat: its water and the steam it flashes, over its room. */
    private static double capped(double t, double water, double room) {
        return t * (water + Math.min(water, t / BOIL)) / room;
    }

    @Test
    void sizeRunsFromOneWellToTheLargestFactor() {
        assertEquals(1.0, TurbineOutput.sizeFactor(5, 5, 20, 3.0), 1e-9);
        assertEquals(3.0, TurbineOutput.sizeFactor(20, 5, 20, 3.0), 1e-9);
        assertEquals(1.6667, TurbineOutput.sizeFactor(10, 5, 20, 3.0), 1e-4);
        double last = 0;
        for (int m = 5; m <= 20; m++) {
            double f = TurbineOutput.sizeFactor(m, 5, 20, 3.0);
            assertTrue(f > last, "magnitude " + m);
            last = f;
        }
        assertEquals(1.0, TurbineOutput.sizeFactor(4, 5, 20, 3.0), 1e-9);
        assertEquals(3.0, TurbineOutput.sizeFactor(25, 5, 20, 3.0), 1e-9);
        for (int m = 5; m <= 20; m++) assertEquals(1.0, TurbineOutput.sizeFactor(m, 5, 20, 1.0), 1e-9);
        assertEquals(3.0, TurbineOutput.sizeFactor(9, 5, 5, 3.0), 1e-9);
    }

    @Test
    void steamFollowsThePressureFromTheBoilToTheHottest() {
        assertEquals(0.0, TurbineOutput.steamShare(1000, 99, 36, 9, BOIL, HOTTEST), 1e-9);
        assertEquals(0.0, TurbineOutput.steamShare(1000, 300, 0.5, 9, BOIL, HOTTEST), 1e-9);
        assertEquals(0.0, TurbineOutput.steamShare(1000, 300, 36, 0, BOIL, HOTTEST), 1e-9);
        assertEquals(2025.0, capped(450, 36, 9), 1e-9);
        assertEquals(1.0, TurbineOutput.steamShare(capped(450, 36, 9), 450, 36, 9, BOIL, HOTTEST), 1e-9);
        assertEquals(0.2030, TurbineOutput.steamShare(capped(100, 36, 9), 100, 36, 9, BOIL, HOTTEST), 1e-3);
        assertEquals(0.2074, TurbineOutput.steamShare(capped(100, 48, 10), 100, 48, 10, BOIL, HOTTEST), 1e-3);
        assertEquals(1.0, TurbineOutput.steamShare(10 * capped(450, 36, 9), 450, 36, 9, BOIL, HOTTEST), 1e-9);
        // At rest (COOLING) the chamber holds no flashed steam: water alone.
        assertEquals(0.8889, TurbineOutput.steamShare(450 * 36 / 9.0, 450, 36, 9, BOIL, HOTTEST), 1e-4);
        assertEquals(1.0, TurbineOutput.steamShare(50, 100, 36, 9, 100, 100), 1e-9);
        // The room divides both, so the share does not depend on it.
        assertEquals(TurbineOutput.steamShare(capped(275, 36, 4), 275, 36, 4, BOIL, HOTTEST),
                TurbineOutput.steamShare(capped(275, 36, 10), 275, 36, 10, BOIL, HOTTEST), 1e-9);
    }

    @Test
    void steamRisesWithTheHeat() {
        double last = 0;
        for (int t = 100; t <= 450; t += 25) {
            double s = TurbineOutput.steamShare(capped(t, 36, 9), t, 36, 9, BOIL, HOTTEST);
            assertTrue(s > last, "T " + t);
            last = s;
        }
    }

    @Test
    void aSpringGivesAsMuchAsItHasGrown() {
        assertEquals(0.2, TurbineOutput.springShare(0, 4), 1e-9);
        assertEquals(0.6, TurbineOutput.springShare(2, 4), 1e-9);
        assertEquals(1.0, TurbineOutput.springShare(4, 4), 1e-9);
        assertEquals(1.0, TurbineOutput.springShare(3, 3), 1e-9);
        assertEquals(1.0, TurbineOutput.springShare(5, 5), 1e-9);
        assertEquals(1.0, TurbineOutput.springShare(6, 4), 1e-9);
        assertEquals(0.2, TurbineOutput.springShare(-1, 4), 1e-9);
        assertEquals(0.5, TurbineOutput.springShare(0, 0), 1e-9);
    }

    @Test
    void aWellRunsFromTheLeastToTheMost() {
        assertEquals(0, TurbineOutput.wellFe(0, 80, 480, 8), 1e-9);
        assertEquals(480, TurbineOutput.wellFe(8, 80, 480, 8), 1e-9);
        assertEquals(280, TurbineOutput.wellFe(4, 80, 480, 8), 1e-9);
        assertEquals(480, TurbineOutput.wellFe(100, 80, 480, 8), 1e-9);
        assertEquals(480, TurbineOutput.wellFe(8, 600, 480, 8), 1e-9);
    }

    @Test
    void sharingRoundsThenDivides() {
        assertEquals(720, TurbineOutput.shared(1440.0, 2));
        assertEquals(480, TurbineOutput.shared(479.6, 1));
        assertEquals(100, TurbineOutput.shared(100, 0));
        assertEquals(0, TurbineOutput.shared(-5, 1));
    }

    @Test
    void whatLeavesInACallKeepsUpWithWhatItMakes() {
        assertEquals(2000, TurbineOutput.pushLimit(0));
        assertEquals(2000, TurbineOutput.pushLimit(1440));
        assertEquals(2000, TurbineOutput.pushLimit(1001));
        assertEquals(4320, TurbineOutput.pushLimit(4320));
        assertEquals(2000, TurbineOutput.pushLimit(-5));
    }

    @Test
    void anOldFaithfulAtFullSteamIsThreeWells() {
        for (int m = 5; m <= 20; m++) {
            for (double s : new double[]{0.2, 0.6, 1.0}) {
                long fe = Math.round(480 * TurbineOutput.sizeFactor(m, 5, 20, 3.0) * s);
                assertTrue(fe <= 1440, "m " + m + " s " + s);
            }
        }
        assertEquals(1440, Math.round(480 * TurbineOutput.sizeFactor(20, 5, 20, 3.0) * 1.0));
        assertEquals(480, Math.round(480 * TurbineOutput.sizeFactor(5, 5, 20, 3.0) * 1.0));
    }

    @Test
    void aShaftThatNeverDrewIsNotCoupled() {
        // The game time less the never-drawn mark must not overflow into a "just drew" (critique T-2).
        for (long now : new long[]{0L, 1L, 2L, 998L, 24_000L, Long.MAX_VALUE / 2}) {
            assertFalse(TurbineOutput.shaftCoupled(now, TurbineOutput.SHAFT_NEVER, 2), "now " + now);
        }
    }

    @Test
    void aShaftCountsForItsGraceAndNoLonger() {
        assertTrue(TurbineOutput.shaftCoupled(100, 100, 2));
        assertTrue(TurbineOutput.shaftCoupled(102, 100, 2));
        assertFalse(TurbineOutput.shaftCoupled(103, 100, 2));
        // A draw stamped after now (a clock set back) is not a shaft.
        assertFalse(TurbineOutput.shaftCoupled(99, 100, 2));
    }

    @Test
    void theShaftIsHeldBackOnlyWhileCoupled() {
        assertEquals(300, TurbineOutput.reserve(true, 300, 50_000));
        assertEquals(0, TurbineOutput.reserve(false, 300, 50_000));
        assertEquals(50_000, TurbineOutput.reserve(true, 90_000, 50_000));
        assertEquals(0, TurbineOutput.reserve(true, -4, 50_000));
    }

    @Test
    void onlyWhatIsOverTheShaftsShareIsSpare() {
        assertEquals(700, TurbineOutput.spare(1000, 300));
        assertEquals(0, TurbineOutput.spare(200, 300));
        assertEquals(1000, TurbineOutput.spare(1000, 0));
        assertEquals(1000, TurbineOutput.spare(1000, -5));
        // Shaft and FE together never take more than the store holds.
        for (int stored = 0; stored <= 2000; stored += 250) {
            for (int ask = 0; ask <= 2000; ask += 250) {
                int shaft = Math.min(ask, stored);
                int fe = TurbineOutput.spare(stored - shaft, TurbineOutput.reserve(true, ask, 50_000));
                assertTrue(shaft + fe <= stored, stored + " " + ask);
            }
        }
    }

    @Test
    void naturalGeyserNeverUnderOneWell() {
        assertEquals(1.0, TurbineOutput.geyserShare(3.0, 0.0, true, false), 1e-9);
        assertEquals(1.0, TurbineOutput.geyserShare(3.0, 0.2, true, false), 1e-9);
        assertEquals(3.0, TurbineOutput.geyserShare(3.0, 1.0, true, false), 1e-9);
        assertEquals(1.0, TurbineOutput.geyserShare(1.0, 0.5, true, false), 1e-9);
        // A player's rig follows its steam alone; a dead geyser gives nothing.
        assertEquals(0.0, TurbineOutput.geyserShare(1.0, 0.0, false, false), 1e-9);
        assertEquals(0.5, TurbineOutput.geyserShare(1.0, 0.5, false, false), 1e-9);
        assertEquals(0.0, TurbineOutput.geyserShare(3.0, 1.0, true, true), 1e-9);
    }
}
