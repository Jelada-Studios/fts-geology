package com.jeladastudios.ftsgeology.compat.pmweather;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The sums behind the readings taken from PMWeather: units, humidity, a storm's straight path and the wind scales. */
class PmWeatherMathTest {

    @Test
    void milesAnHourBecomeMetresASecondAndKnots() {
        assertEquals(0, PmWeatherMath.mphToMps(0), 0);
        assertEquals(44.704, PmWeatherMath.mphToMps(100), 1e-9);
        // A hundred miles an hour is 86.9 knots.
        assertEquals(86.9, PmWeatherMath.mphToKnots(100), 0.05);
        // A knot is 1.15078 miles an hour.
        assertEquals(1.0, PmWeatherMath.mphToKnots(1.15078), 1e-4);
    }

    @Test
    void humidityFromTemperatureAndDewPoint() {
        assertEquals(1.0, PmWeatherMath.relativeHumidity(18, 18), 1e-12);
        // Twenty degrees with a dew point of ten is about 52 %, thirty with ten about 29 %.
        assertEquals(0.52, PmWeatherMath.relativeHumidity(20, 10), 0.01);
        assertEquals(0.29, PmWeatherMath.relativeHumidity(30, 10), 0.01);
        // Below freezing as well, and drier the further the dew point lies under the air.
        assertEquals(0.67, PmWeatherMath.relativeHumidity(-5, -10), 0.02);
        assertTrue(PmWeatherMath.relativeHumidity(25, 5) < PmWeatherMath.relativeHumidity(25, 15));
        // A dew point over the temperature is saturated air, never more.
        assertEquals(1.0, PmWeatherMath.relativeHumidity(10, 14), 0);
        assertTrue(Double.isNaN(PmWeatherMath.relativeHumidity(Double.NaN, 5)));
    }

    @Test
    void bearingIsWhereTheWindComesFrom() {
        // Blowing south (+z) it comes from the north; blowing west (-x) from the east.
        assertEquals(0, PmWeatherMath.bearingFrom(0, 5), 1e-9);
        assertEquals(90, PmWeatherMath.bearingFrom(-5, 0), 1e-9);
        assertEquals(180, PmWeatherMath.bearingFrom(0, -5), 1e-9);
        assertEquals(270, PmWeatherMath.bearingFrom(5, 0), 1e-9);
        assertEquals(315, PmWeatherMath.bearingFrom(3, 3), 1e-9);
        double b = PmWeatherMath.bearingFrom(-0.001, 7);
        assertTrue(b >= 0 && b < 360);
    }

    @Test
    void closestApproachOfAStraightPath() {
        // West of the place by 1000, 300 to its south, moving east two blocks a tick: abeam after 500 ticks, 300 away.
        assertEquals(500, PmWeatherMath.closestApproachTicks(-1000, 300, 2, 0, 0, 0), 1e-9);
        assertEquals(300, PmWeatherMath.closestApproachDistance(-1000, 300, 2, 0, 0, 0), 1e-9);
        // Moving away: nearest now.
        assertEquals(0, PmWeatherMath.closestApproachTicks(-1000, 300, -2, 0, 0, 0), 0);
        assertEquals(Math.hypot(1000, 300), PmWeatherMath.closestApproachDistance(-1000, 300, -2, 0, 0, 0), 1e-9);
        // Standing still: where it is.
        assertEquals(0, PmWeatherMath.closestApproachTicks(40, 30, 0, 0, 0, 0), 0);
        assertEquals(50, PmWeatherMath.closestApproachDistance(40, 30, 0, 0, 0, 0), 1e-9);
        // Straight at a place that is not the origin.
        assertEquals(0, PmWeatherMath.closestApproachDistance(100, 100, 1, 1, 400, 400), 1e-9);
        assertEquals(300, PmWeatherMath.closestApproachTicks(100, 100, 1, 1, 400, 400), 1e-9);
    }

    @Test
    void arrivalWithinReach() {
        // Head on from 1000 away at two a tick, reach 200: 800 to go, 400 ticks.
        assertEquals(400, PmWeatherMath.arrivalTicks(-1000, 0, 2, 0, 0, 0, 200), 1e-9);
        // Passing 300 to the side with reach 500: the chord's half is 400, so 600 to go.
        assertEquals(300, PmWeatherMath.arrivalTicks(-1000, 300, 2, 0, 0, 0, 500), 1e-9);
        // Already inside.
        assertEquals(0, PmWeatherMath.arrivalTicks(30, 40, 2, 0, 0, 0, 50), 0);
        assertEquals(0, PmWeatherMath.arrivalTicks(30, 40, 0, 0, 0, 0, 60), 0);
        // Passing wide, moving away, standing still outside: never.
        assertTrue(Double.isNaN(PmWeatherMath.arrivalTicks(-1000, 300, 2, 0, 0, 0, 200)));
        assertTrue(Double.isNaN(PmWeatherMath.arrivalTicks(-1000, 0, -2, 0, 0, 0, 200)));
        assertTrue(Double.isNaN(PmWeatherMath.arrivalTicks(-1000, 0, 0, 0, 0, 0, 200)));
    }

    @Test
    void enhancedFujitaScale() {
        int[] mph = {0, 64, 65, 85, 86, 110, 111, 135, 136, 165, 166, 200, 201, 320};
        int[] ef = {-1, -1, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5};
        for (int i = 0; i < mph.length; i++) assertEquals(ef[i], PmWeatherMath.efScale(mph[i]), mph[i] + " mph");
        assertEquals(-1, PmWeatherMath.efScale(Double.NaN));
    }

    @Test
    void hurricaneCategories() {
        int[] mph = {0, 73, 74, 95, 96, 110, 111, 129, 130, 156, 157, 200};
        int[] category = {0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5};
        for (int i = 0; i < mph.length; i++) assertEquals(category[i], PmWeatherMath.hurricaneCategory(mph[i]), mph[i] + " mph");
        assertEquals(0, PmWeatherMath.hurricaneCategory(Double.NaN));
    }

    @Test
    void stormsCountLessFurtherAhead() {
        assertEquals(1, PmWeatherMath.stormWeight(0), 0);
        assertEquals(0.5, PmWeatherMath.stormWeight(3000), 1e-12);
        assertEquals(0, PmWeatherMath.stormWeight(6000), 0);
        assertEquals(0, PmWeatherMath.stormWeight(20000), 0);
    }

    @Test
    void rainAndThunderChances() {
        assertEquals(0, PmWeatherMath.wetChance(0, 0.05), 0);
        assertEquals(0, PmWeatherMath.wetChance(0.02, 0.05), 0);
        assertEquals(0.5, PmWeatherMath.wetChance(0.05, 0.05), 1e-9);
        assertEquals(1, PmWeatherMath.wetChance(0.3, 0.05), 0);
        assertEquals(0, PmWeatherMath.thunderChance(0), 0);
        assertEquals(0.25, PmWeatherMath.thunderChance(0.1), 1e-9);
        assertEquals(0.95, PmWeatherMath.thunderChance(1), 0);
        assertEquals(0.75, PmWeatherMath.either(0.5, 0.5), 1e-12);
        assertEquals(0.3, PmWeatherMath.either(0.3, 0), 1e-12);
    }

    @Test
    void thunderRecordingByDistanceAndKind() {
        assertEquals("negative_next", PmWeatherMath.thunderSound(10, false));
        assertEquals("negative_near", PmWeatherMath.thunderSound(60, false));
        assertEquals("negative_far", PmWeatherMath.thunderSound(600, false));
        assertEquals("positive_next", PmWeatherMath.thunderSound(59.9, true));
        assertEquals("positive_near", PmWeatherMath.thunderSound(599, true));
        assertEquals("positive_far", PmWeatherMath.thunderSound(9000, true));
    }

    @Test
    void thunderCountedByKind() {
        assertEquals(18, PmWeatherMath.thunderSeconds("positive_far"), 0);
        assertEquals(18, PmWeatherMath.thunderSeconds("positive_next"), 0);
        assertEquals(14, PmWeatherMath.thunderSeconds("negative_far"), 0);
        assertEquals(14, PmWeatherMath.thunderSeconds("negative_near"), 0);
        assertEquals(9, PmWeatherMath.thunderSeconds("negative_next"), 0);
    }

    @Test
    void thunderOfPmWeatherKnownByItsPath() {
        assertTrue(PmWeatherMath.thunderPath("positive_far"));
        assertTrue(PmWeatherMath.thunderPath("negative_next"));
        assertTrue(PmWeatherMath.thunderPath("thunder_near"));
        assertFalse(PmWeatherMath.thunderPath("tornado_roar"));
        assertEquals(1f, PmWeatherMath.thunderHeard("negative_next"), 0);
        assertEquals(0.7f, PmWeatherMath.thunderHeard("positive_near"), 0);
        assertEquals(0.4f, PmWeatherMath.thunderHeard("negative_far"), 0);
        assertEquals(0, PmWeatherMath.gameSoundDelay(10));
        assertEquals(200, PmWeatherMath.gameSoundDelay(400));
    }

    @Test
    void ownRollsMakeUpWhatPmWeatherLeavesOut() {
        // Next to the player PMWeather's loop asks about a fifteenth as often as the game's.
        double game = PmWeatherMath.gameCalls(0, 0, 0), theirs = PmWeatherMath.pmWeatherCalls(0, 0, 0);
        assertTrue(game / theirs > 12 && game / theirs < 18, "ratio " + game / theirs);
        // With this mod's rolls added, one of its blocks is asked much as often as without PMWeather, near and at the
        // edge of the game's own reach; never more than a quarter over.
        int[][] at = {{0, 0, 0}, {8, 0, 0}, {4, 2, 6}, {15, 0, 0}, {24, 0, 0}, {20, 4, 10}};
        for (int[] d : at) {
            double want = PmWeatherMath.gameCalls(d[0], d[1], d[2]);
            double have = PmWeatherMath.ownCalls(d[0], d[1], d[2]) + PmWeatherMath.pmWeatherCalls(d[0], d[1], d[2]);
            assertTrue(have > want * 0.9 && have < want * 1.25, d[0] + "," + d[1] + "," + d[2] + ": " + have + " for " + want);
        }
        // Beyond the game's reach nothing is added.
        assertEquals(0, PmWeatherMath.ownCalls(40, 0, 0), 0);
    }

    @Test
    void keptReadingsGoStale() {
        assertTrue(PmWeatherMath.stale(12345, Long.MIN_VALUE, 20));
        assertTrue(PmWeatherMath.stale(0, Long.MIN_VALUE, 20));
        assertFalse(PmWeatherMath.stale(1019, 1000, 20));
        assertTrue(PmWeatherMath.stale(1020, 1000, 20));
        assertTrue(PmWeatherMath.stale(999, 1000, 20));
    }
}
