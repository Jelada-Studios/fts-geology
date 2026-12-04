package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WeatherHazeTest {

    @Test void onlyUnderPmWeatherForAGreatEruptionAfterTheLevel() {
        assertTrue(WeatherHaze.on(false, true, false, true, true));
    }

    @Test void withoutPmWeatherNothingChanges() {
        assertFalse(WeatherHaze.on(false, true, false, false, true));
        assertFalse(WeatherHaze.on(false, true, true, false, true));
    }

    @Test void notUnderAShaderPack() {
        assertFalse(WeatherHaze.on(false, true, true, true, true));
    }

    @Test void notForASmallVolcanosCloudNorInTheSkyPass() {
        assertFalse(WeatherHaze.on(true, true, false, true, true));
        assertFalse(WeatherHaze.on(false, false, false, true, true));
    }

    @Test void theSwitchTurnsItOff() {
        assertFalse(WeatherHaze.on(false, true, false, true, false));
    }

    @Test void aboutHalfTheAirAtTwelveHundredBlocks() {
        assertEquals(0.489, WeatherHaze.share(1_200, 0, 0), 0.002);
        assertEquals(0.067, WeatherHaze.share(100, 0, 0), 0.002);
        assertEquals(0.181, WeatherHaze.share(300, 0, 0), 0.002);
        assertEquals(0, WeatherHaze.share(0, 0, 0), 1e-12);
        // Never more than the most, however far.
        assertEquals(WeatherHaze.MOST, WeatherHaze.share(1.0e7, 0, 0), 1e-9);
    }

    @Test void noneFromInsideTheAsh() {
        assertEquals(0, WeatherHaze.share(1_200, 1, 0), 1e-12);
        assertEquals(WeatherHaze.share(1_200, 0, 0) / 2, WeatherHaze.share(1_200, 0.5, 0), 1e-12);
    }

    @Test void theFireKeepsThreeFifthsOfItsOwnColour() {
        assertEquals(WeatherHaze.share(1_200, 0, 0) * 0.4, WeatherHaze.share(1_200, 0, 1), 1e-12);
    }

    @Test void theShoulderLeavesTheMiddleAndSoftensTheCrowns() {
        assertEquals(0.5, WeatherHaze.shoulder(0.5), 1e-12);
        assertEquals(0.7, WeatherHaze.shoulder(0.7), 1e-12);
        assertEquals(1 / 1.18, WeatherHaze.shoulder(1.0), 1e-12);
        // Still rising: a brighter crown stays brighter.
        assertTrue(WeatherHaze.shoulder(1.0) > WeatherHaze.shoulder(0.9));
    }
}
