package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.client.WeatherHaze.Mode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WeatherHazeTest {

    @Test void underPmWeatherTheGreatEruptionTakesThePictureRoundIt() {
        assertEquals(Mode.SCENE, WeatherHaze.mode(false, true, false, true, 1.0));
    }

    @Test void underPmWeatherAndAShaderPackItTakesTheHazeColour() {
        assertEquals(Mode.PACK, WeatherHaze.mode(false, true, true, true, 1.0));
    }

    @Test void withoutPmWeatherNothingChangesWithOrWithoutAPack() {
        assertEquals(Mode.OFF, WeatherHaze.mode(false, true, false, false, 1.0));
        assertEquals(Mode.OFF, WeatherHaze.mode(false, true, true, false, 1.5));
    }

    @Test void notForASmallVolcanosCloudNorInTheSkyPass() {
        assertEquals(Mode.OFF, WeatherHaze.mode(true, true, false, true, 1.0));
        assertEquals(Mode.OFF, WeatherHaze.mode(true, true, true, true, 1.0));
        assertEquals(Mode.OFF, WeatherHaze.mode(false, false, false, true, 1.0));
    }

    @Test void strengthZeroTurnsBothOff() {
        assertEquals(Mode.OFF, WeatherHaze.mode(false, true, false, true, 0.0));
        assertEquals(Mode.OFF, WeatherHaze.mode(false, true, true, true, 0.0));
        assertEquals(Mode.OFF, WeatherHaze.mode(false, true, false, true, Double.NaN));
        assertEquals(Mode.SCENE, WeatherHaze.mode(false, true, false, true, 0.01));
    }

    @Test void theShaderIsToldWhichWay() {
        assertEquals(0f, Mode.OFF.code);
        assertEquals(1f, Mode.SCENE.code);
        assertEquals(2f, Mode.PACK.code);
        assertEquals(0, Mode.OFF.most);
        assertEquals(0.45, Mode.SCENE.most, 1e-12);
        assertEquals(0.5, Mode.PACK.most, 1e-12);
        assertArrayEquals(new float[]{1f, 0f, 0f}, WeatherHaze.tone(Mode.OFF));
        assertArrayEquals(new float[]{0.85f, 0f, 0f}, WeatherHaze.tone(Mode.SCENE));
        assertArrayEquals(new float[]{0.8f, 0.15f, 0.75f}, WeatherHaze.tone(Mode.PACK));
    }

    @Test void nearTheVentNothingChanges() {
        assertEquals(400, WeatherHaze.NEAR, 0);
        assertEquals(1_000, WeatherHaze.FAR, 0);
        assertEquals(0, WeatherHaze.gate(0, 0), 0);
        assertEquals(0, WeatherHaze.gate(170, 0), 0);
        assertEquals(0, WeatherHaze.gate(320, 0), 0);
        assertEquals(0, WeatherHaze.gate(400, 0), 0);
        assertEquals(0.5, WeatherHaze.gate(700, 0), 1e-12);
        assertEquals(1, WeatherHaze.gate(1_000, 0), 0);
        assertEquals(1, WeatherHaze.gate(5_000, 0), 0);
        assertTrue(WeatherHaze.gate(500, 0) > 0 && WeatherHaze.gate(500, 0) < WeatherHaze.gate(600, 0));
    }

    @Test void noneFromInsideTheAsh() {
        assertEquals(0, WeatherHaze.gate(1_200, 1), 0);
        assertEquals(0.5, WeatherHaze.gate(1_200, 0.5), 1e-12);
        assertEquals(0, WeatherHaze.share(Mode.SCENE, 1, 1_200, WeatherHaze.gate(1_200, 1), 0), 0);
    }

    @Test void aboutThreeTenthsOfThePictureAtTwelveHundredBlocks() {
        assertEquals(0.314, WeatherHaze.share(Mode.SCENE, 1, 1_200, 1, 0), 0.002);
        assertEquals(0, WeatherHaze.share(Mode.SCENE, 1, 0, 1, 0), 1e-12);
        // Never more than the most times the strength, however far.
        assertEquals(WeatherHaze.MOST, WeatherHaze.share(Mode.SCENE, 1, 1.0e7, 1, 0), 1e-9);
        assertEquals(WeatherHaze.MOST * 1.5, WeatherHaze.share(Mode.SCENE, 1.5, 1.0e7, 1, 0), 1e-9);
    }

    @Test void theStrengthScalesTheShare() {
        double one = WeatherHaze.share(Mode.SCENE, 1, 1_200, 1, 0);
        assertEquals(one * 0.6, WeatherHaze.share(Mode.SCENE, 0.6, 1_200, 1, 0), 1e-12);
        assertEquals(0, WeatherHaze.share(Mode.SCENE, 0, 1_200, 1, 0), 0);
    }

    @Test void underAPackAboutAThirdAtTwelveHundredBlocks() {
        assertEquals(0.349, WeatherHaze.share(Mode.PACK, 1, 1_200, 1, 0), 0.002);
        assertEquals(WeatherHaze.PACK_MOST, WeatherHaze.share(Mode.PACK, 1, 1.0e7, 1, 0), 1e-9);
    }

    @Test void offTakesNothing() {
        assertEquals(0, WeatherHaze.share(Mode.OFF, 1, 1_200, 1, 0), 1e-12);
    }

    @Test void theFireKeepsThreeFifthsOfItsOwnColour() {
        assertEquals(WeatherHaze.share(Mode.SCENE, 1, 1_200, 1, 0) * 0.4, WeatherHaze.share(Mode.SCENE, 1, 1_200, 1, 1),
                1e-12);
    }

    @Test void theShoulderLeavesTheMiddleAndSoftensTheCrowns() {
        assertEquals(0.5, WeatherHaze.shoulder(0.5, 1, 0), 1e-12);
        assertEquals(0.7, WeatherHaze.shoulder(0.7, 1, 0), 1e-12);
        assertEquals(1 / 1.18, WeatherHaze.shoulder(1.0, 1, 0), 1e-12);
        // Still rising: a brighter crown stays brighter.
        assertTrue(WeatherHaze.shoulder(1.0, 1, 0) > WeatherHaze.shoulder(0.9, 1, 0));
    }

    @Test void whereTheGateIsShutTheCrownsAreAsTheyWere() {
        assertEquals(1.0, WeatherHaze.shoulder(1.0, 0, 0), 0);
        assertEquals(1.0, WeatherHaze.shoulder(1.0, WeatherHaze.gate(300, 0), 0), 0);
        // Half open: half of the shoulder.
        assertEquals((1.0 + 1 / 1.18) / 2, WeatherHaze.shoulder(1.0, 0.5, 0), 1e-12);
    }

    @Test void theFireIsNotPutThroughTheShoulder() {
        assertEquals(2.6, WeatherHaze.shoulder(2.6, 1, 1), 1e-12);
    }
}
