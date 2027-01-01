// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.panel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The live panel's quake sums, checked by hand. */
class PanelMathTest {

    private static final double E = 1e-9;

    @Test
    void momentOfAMagnitudeSevenIsAboutFourTimesTenToTheNineteen() {
        // 10^(1.5 x 13.07) = 10^19.605
        assertEquals(Math.pow(10.0, 19.605), PanelMath.momentNm(7.0), 1e10);
        assertEquals(4.03e19, PanelMath.momentNm(7.0), 0.01e19);
        // One magnitude more is 10^1.5, about 31.6 times the moment.
        assertEquals(Math.pow(10.0, 1.5), PanelMath.momentNm(8.0) / PanelMath.momentNm(7.0), 1e-9);
    }

    @Test
    void kilometresFromBlocksAtTheWorldScale() {
        assertEquals(20.0, PanelMath.km(2000, 10.0), E);
        assertEquals(50.0, PanelMath.km(2000, 25.0), E);
        assertEquals(0.0, PanelMath.km(-5, 10.0), E);
    }

    @Test
    void sourceDistanceIsTheHypotenuseOfAcrossAndDown() {
        // 3000 blocks at 10 m = 30 km across, 40 km down: 50 km.
        assertEquals(50.0, PanelMath.hypocentralKm(3000, 40_000, 10.0), E);
        // Right over the rupture the source is the depth away.
        assertEquals(10.0, PanelMath.hypocentralKm(0, 10_000, 10.0), E);
    }

    @Test
    void travelTimeIsDistanceOverSpeed() {
        assertEquals(10.0, PanelMath.travelSeconds(60.0, 6.0), E);
        assertEquals(60.0 / 3.5, PanelMath.travelSeconds(60.0, 3.5), E);
        assertEquals(0.0, PanelMath.travelSeconds(60.0, 0.0), E);
    }

    @Test
    void gapBetweenTheWavesGrowsWithDistance() {
        // r (1/3.5 - 1/6) = r x 0.119...: 50 km gives 5.95 s.
        assertEquals(50.0 * (1 / 3.5 - 1 / 6.0), PanelMath.gapSeconds(50.0, 6.0, 3.5), E);
        assertEquals(5.952, PanelMath.gapSeconds(50.0, 6.0, 3.5), 0.001);
        assertTrue(PanelMath.gapSeconds(100.0, 6.0, 3.5) > PanelMath.gapSeconds(50.0, 6.0, 3.5));
    }

    @Test
    void shakingLengthFollowsTheModAndIsHeldInItsBounds() {
        // Mw 7 at 20 km: 10^(2.24 - 1.1) + 1 = 13.80 + 1.
        assertEquals(Math.pow(10.0, 1.14) + 1.0, PanelMath.shakingSeconds(7.0, 20.0), E);
        assertEquals(2.0, PanelMath.shakingSeconds(3.0, 0.0), E);
        assertEquals(90.0, PanelMath.shakingSeconds(9.5, 1000.0), E);
    }

    @Test
    void statusByTheWavesArrivals() {
        long p = 100, s = 160, lasts = 200;
        assertEquals(PanelMath.Status.WAITING, PanelMath.status(99, p, s, lasts));
        assertEquals(PanelMath.Status.P_WAVE, PanelMath.status(100, p, s, lasts));
        assertEquals(PanelMath.Status.P_WAVE, PanelMath.status(159, p, s, lasts));
        assertEquals(PanelMath.Status.SHAKING, PanelMath.status(160, p, s, lasts));
        assertEquals(PanelMath.Status.SHAKING, PanelMath.status(360, p, s, lasts));
        assertEquals(PanelMath.Status.OVER, PanelMath.status(361, p, s, lasts));
    }

    @Test
    void aQuakeHasNotPassedUntilItsShakingEnds() {
        long p = 100, s = 160, lasts = 200;
        assertTrue(PanelMath.notYetPassed(0, p, s, lasts));
        assertTrue(PanelMath.notYetPassed(130, p, s, lasts));
        assertTrue(PanelMath.notYetPassed(360, p, s, lasts));
        assertFalse(PanelMath.notYetPassed(361, p, s, lasts));
        assertFalse(PanelMath.notYetPassed(5000, p, s, lasts));
    }

    @Test
    void shakenTimeCountsFromThePWaveAndStopsAtTheEnd() {
        long p = 100, s = 160, lasts = 200;
        assertEquals(0.0, PanelMath.shakenSeconds(50, p, s, lasts), E);
        assertEquals(0.0, PanelMath.shakenSeconds(100, p, s, lasts), E);
        assertEquals(3.0, PanelMath.shakenSeconds(160, p, s, lasts), E);
        assertEquals(13.0, PanelMath.shakenSeconds(360, p, s, lasts), E);
        assertEquals(13.0, PanelMath.shakenSeconds(5000, p, s, lasts), E);
    }

    @Test
    void romanNumeralsHeldOnTheScale() {
        assertEquals("I", PanelMath.roman(0));
        assertEquals("VII", PanelMath.roman(7));
        assertEquals("VIII", PanelMath.roman(8));
        assertEquals("XII", PanelMath.roman(13));
    }
}
