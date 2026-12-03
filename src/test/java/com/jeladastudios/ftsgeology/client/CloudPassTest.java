package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CloudPassTest {

    @Test void distantHorizonsWithItsDepthTakesTheClouds() {
        assertTrue(CloudPass.own(true, false, true, false, false, false, true));
    }

    @Test void withoutDistantHorizonsTheGameKeepsThem() {
        assertFalse(CloudPass.own(true, false, false, false, false, false, true));
        assertFalse(CloudPass.own(true, false, false, false, false, false, false));
    }

    @Test void aShaderPackOrFabulousKeepsTheGamesCall() {
        assertFalse(CloudPass.own(true, false, true, true, false, false, true));
        assertFalse(CloudPass.own(true, false, true, false, true, false, true));
    }

    @Test void distantHorizonsOwnCloudsAreLeftAlone() {
        assertFalse(CloudPass.own(true, false, true, false, false, true, true));
    }

    @Test void noDepthNoOwnPass() {
        assertFalse(CloudPass.own(true, false, true, false, false, false, false));
    }

    @Test void pmWeatherKeepsTheSkyToItself() {
        assertFalse(CloudPass.own(true, true, true, false, false, false, true));
    }

    @Test void notWhereTheCloudsAreNotWanted() {
        assertFalse(CloudPass.own(false, false, true, false, false, false, true));
    }
}
