// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lahar;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The published laws a lahar goes by (round 409), against the figures they were published with. */
class LaharLawTest {

    @Test
    void theCrossSectionIsLaharzs() {
        // Iverson and others 1998: a million cubic metres fill 500 m2.
        assertEquals(500.0, LaharLaw.crossSection(1e6), 0.5);
        assertEquals(30.0 * 1e4, LaharLaw.planArea(1e6), 1.0);
    }

    @Test
    void theDischargeAndTheSpeedAreRickenmanns() {
        // Merapi: 30 000 m3 at about 29 m3/s; that discharge on a slope of one in ten at about 3 m/s.
        assertEquals(29.0, LaharLaw.peakDischarge(30_000), 1.0);
        assertEquals(2.1 * Math.pow(29, 0.33) * Math.pow(0.1, 0.33), LaharLaw.speed(29, 0.1), 1e-9);
        assertTrue(LaharLaw.speed(29, 0.1) > 2.0 && LaharLaw.speed(29, 0.1) < 4.0);
    }

    @Test
    void itStopsThickOnLevelGroundAndThinOnASteepSlope() {
        assertEquals(0.3, LaharLaw.stopThickness(0.1), 0.02);
        assertTrue(LaharLaw.stopThickness(0.5) < 0.1);
        assertEquals(Double.POSITIVE_INFINITY, LaharLaw.stopThickness(0.0));
    }

    @Test
    void olderAshNeedsMoreRainAndGivesLess() {
        double last = 0.0;
        for (int y = 0; y < 5; y++) {
            assertTrue(LaharLaw.rainNeeded(y + 0.5) > last);
            last = LaharLaw.rainNeeded(y + 0.5);
            assertTrue(y == 0 || LaharLaw.ashTaken(y) < LaharLaw.ashTaken(y - 1));
        }
        assertEquals(Double.POSITIVE_INFINITY, LaharLaw.rainNeeded(5.0));
        assertEquals(0.0, LaharLaw.ashTaken(5.0));
    }

    @Test
    void onlyADownpourSetsFreshAshOff() {
        // The rain of the last half hour under a rain that goes on: half its rate an hour.
        double light = 0, heavy = 0, storm = 0;
        for (int i = 0; i < 40; i++) {
            light = LaharLaw.gauge(light, LaharLaw.burst(0.4), 0.2);
            heavy = LaharLaw.gauge(heavy, LaharLaw.burst(0.75), 0.2);
            storm = LaharLaw.gauge(storm, LaharLaw.burst(1.0), 0.2);
        }
        assertTrue(light < LaharLaw.rainNeeded(0));
        assertTrue(heavy > LaharLaw.rainNeeded(0) && heavy < LaharLaw.rainNeeded(2));
        assertTrue(storm > LaharLaw.rainNeeded(2) && storm < LaharLaw.rainNeeded(4));
        assertEquals(30.0, storm, 0.1);
        // It forgets: four hours later nothing of it counts.
        assertTrue(LaharLaw.gauge(storm, 0.0, 4.0) < 0.1);
    }

    @Test
    void aVolumeIsHeldBetweenTheLeastAndTheMost() {
        assertEquals(0.0, LaharLaw.sized(400, 1.0, 60_000));
        assertEquals(800.0, LaharLaw.sized(400, 2.0, 60_000));
        assertEquals(60_000.0, LaharLaw.sized(1e6, 1.0, 60_000));
        assertEquals(LaharLaw.VOLUME_MOST, LaharLaw.sized(1e9, 1.0, 1e9));
    }

    @Test
    void itRunsForMinutesNotHours() {
        assertEquals(15.0, LaharLaw.sourceSeconds(500), 15.0);
        assertTrue(LaharLaw.sourceSeconds(LaharLaw.VOLUME_MOST) < 240.0);
    }

    @Test
    void deepFastMudTakesGlassAndWoodAndLeavesStone() {
        double usual = LaharLaw.push(2.0, 5.0), slow = LaharLaw.push(0.6, 1.0);
        assertTrue(LaharLaw.breaks(6, usual));
        assertTrue(LaharLaw.breaks(48, usual));
        assertFalse(LaharLaw.breaks(160, usual));
        assertTrue(LaharLaw.breaks(6, slow));
        assertFalse(LaharLaw.breaks(48, slow));
        assertFalse(LaharLaw.breaks(800, LaharLaw.push(10.0, 13.0)));
    }
}
