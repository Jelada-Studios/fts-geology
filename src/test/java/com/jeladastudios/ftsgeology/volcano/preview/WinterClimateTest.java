// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The numbers of a volcanic winter (round 244). */
class WinterClimateTest {

    @org.junit.jupiter.api.Test
    void aColderSettingIsColderRoundTheCalderaOnly() {
        // The far cold stops at 2.5 degrees; under 7 at the caldera it is the old share of it.
        org.junit.jupiter.api.Assertions.assertEquals(2.5, WinterClimate.farOf(18.0, 18.0), 1e-9);
        org.junit.jupiter.api.Assertions.assertEquals(2.5, WinterClimate.farOf(7.0, 7.0), 1e-9);
        org.junit.jupiter.api.Assertions.assertEquals(1.25, WinterClimate.farOf(3.5, 7.0), 1e-9);
        // Half built, or a lesser winter (a Plinian eruption's, 0.3 of it): the far cold as it was at 7.
        org.junit.jupiter.api.Assertions.assertEquals(1.25, WinterClimate.farOf(9.0, 18.0), 1e-9);
        org.junit.jupiter.api.Assertions.assertEquals(0.75, WinterClimate.farOf(0.3 * 18.0, 18.0), 1e-9);
        org.junit.jupiter.api.Assertions.assertEquals(0.75, WinterClimate.farOf(0.3 * 7.0, 7.0), 1e-9);
        // At 18 degrees: snow on the plains (temperature 0.8, snow under 0.15) two kilometres out, in forest (0.7) five.
        double plains = (0.8 - 0.15) / WinterClimate.TEMPERATURE_PER_DEGREE, forest = (0.7 - 0.15) / WinterClimate.TEMPERATURE_PER_DEGREE;
        org.junit.jupiter.api.Assertions.assertTrue(WinterClimate.cooling(1_500, 18.0, 2.5) > plains);
        org.junit.jupiter.api.Assertions.assertTrue(WinterClimate.cooling(4_000, 18.0, 2.5) < plains);
        org.junit.jupiter.api.Assertions.assertTrue(WinterClimate.cooling(5_000, 18.0, 2.5) > forest);
        org.junit.jupiter.api.Assertions.assertTrue(WinterClimate.cooling(12_000, 18.0, 2.5) < forest);
    }

    @org.junit.jupiter.api.Test
    void cropsKeepTheOldMeasure() {
        for (double d : new double[]{0, 2_000, 10_000, 40_000}) {
            double old = WinterClimate.cooling(d, 7.0, 2.5);
            // Set to 18 and at its worst: as the 7-degree winter. Set to 7: itself. Half built: half of it.
            org.junit.jupiter.api.Assertions.assertEquals(old, WinterClimate.cropCooling(d, 18.0, 18.0), 1e-9);
            org.junit.jupiter.api.Assertions.assertEquals(old, WinterClimate.cropCooling(d, 7.0, 7.0), 1e-9);
            org.junit.jupiter.api.Assertions.assertEquals(WinterClimate.cooling(d, 3.5, 1.25), WinterClimate.cropCooling(d, 9.0, 18.0), 1e-9);
        }
        // A winter set milder than 7 slows crops by its own cold.
        org.junit.jupiter.api.Assertions.assertEquals(WinterClimate.cooling(0, 4.0, WinterClimate.farOf(4.0, 4.0)),
                WinterClimate.cropCooling(0, 4.0, 4.0), 1e-9);
    }

    private static final double YEAR = 96.0 * AshSky.DAY, LENGTH = 3 * YEAR;

    @Test
    void coldestAtTheCalderaAndAThirdOfItFarOff() {
        double far = WinterClimate.farOf(7.0, 7.0);
        assertEquals(2.5, far, 1e-9);
        assertEquals(7.0, WinterClimate.cooling(0, 7.0, far), 1e-9);
        assertEquals(2.5, WinterClimate.cooling(1e7, 7.0, far), 1e-6);
        double last = 7.0;
        for (double d = 1000; d <= 60_000; d += 1000) {
            double c = WinterClimate.cooling(d, 7.0, far);
            assertTrue(c < last && c > 2.5);
            last = c;
        }
        assertEquals(0, WinterClimate.cooling(100, 0, 0), 0);
    }

    @Test
    void buildsInDaysHoldsAThirdAndFades() {
        assertEquals(0, WinterClimate.timeFactor(-600, LENGTH), 0);
        assertEquals(0, WinterClimate.timeFactor(0, LENGTH), 0);
        assertEquals(0, WinterClimate.timeFactor(LENGTH, LENGTH), 0);
        assertTrue(WinterClimate.timeFactor(AshSky.DAY, LENGTH) < 0.2);
        assertEquals(1.0, WinterClimate.timeFactor(5.0 * AshSky.DAY, LENGTH), 1e-9);
        assertEquals(1.0, WinterClimate.timeFactor(LENGTH / 3, LENGTH), 1e-9);
        assertEquals(0.5, WinterClimate.timeFactor(2 * LENGTH / 3, LENGTH), 1e-9);
        assertTrue(WinterClimate.timeFactor(2.5 * YEAR, LENGTH) < 0.2);
        // A short one builds over a twelfth of its length.
        double shortOne = 12.0 * AshSky.DAY;
        assertEquals(1.0, WinterClimate.timeFactor(AshSky.DAY, shortOne), 1e-9);
        assertEquals(0, WinterClimate.timeFactor(10, 0), 0);
    }

    @Test
    void whatTheColdDoes() {
        assertEquals(0.28f, WinterClimate.biomeOffset(7.0), 1e-6f);
        assertEquals(0f, WinterClimate.biomeOffset(-1), 0f);
        assertEquals(0.37, WinterClimate.cropPace(7.0, 0.09), 1e-9);
        assertEquals(0.775, WinterClimate.cropPace(2.5, 0.09), 1e-9);
        assertEquals(0.3, WinterClimate.cropPace(15.0, 0.09), 1e-9);
        assertEquals(1.0, WinterClimate.cropPace(7.0, 0), 0);
        assertEquals(1.0, WinterClimate.cropPace(0, 0.09), 0);
        assertEquals(0.12, WinterClimate.haze(7.0), 1e-9);
        assertEquals(0.15, WinterClimate.haze(15.0), 1e-9);
        assertEquals(0, WinterClimate.haze(-2), 0);
    }

    @Test
    void theWinterAgesWithTheGameAndWithNightsSleptThrough() {
        assertEquals(20, WinterClimate.ageStep(20, 20));
        // The day held still (doDaylightCycle off): the game's own ticks.
        assertEquals(20, WinterClimate.ageStep(20, 0));
        // A night slept through, time added: the day's, a day at the most.
        assertEquals(11_000, WinterClimate.ageStep(20, 11_000));
        assertEquals(AshSky.DAY, WinterClimate.ageStep(20, 500_000));
        // The day set back: the game's ticks.
        assertEquals(20, WinterClimate.ageStep(20, -18_000));
        assertEquals(0, WinterClimate.ageStep(-5, -5));
    }
}
