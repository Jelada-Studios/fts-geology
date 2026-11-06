package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CalderaTimelineTest {
    @Test
    void frontGrowsOutwardsAndStopsAtTheTargetEllipse() {
        var before = CalderaTimeline.at(0);
        var middle = CalderaTimeline.at(800);
        var settled = CalderaTimeline.at(CalderaTimeline.IGNITION_TICK + 4_100);
        assertEquals(0, before.front());
        assertTrue(middle.front() > before.front());
        assertTrue(middle.front() < settled.front());
        assertEquals(8_000, settled.front() * CalderaTimeline.FRONT_X * 2);
        assertEquals(4_000, settled.front() * CalderaTimeline.FRONT_Z * 2);
    }

    @Test
    void pressureFrontUsesTheReliefScale() {
        assertEquals(343, CalderaTimeline.WAVE_BLOCKS_PER_SECOND * 10, 0.00001);
        assertEquals(145.77, 5_000 / CalderaTimeline.WAVE_BLOCKS_PER_SECOND, 0.01);
        assertTrue(CalderaTimeline.DURATION / 20.0 > 10_000 / CalderaTimeline.WAVE_BLOCKS_PER_SECOND);
    }

    @Test
    void smokePrecedesTheRapidFlashAndTheFlashDecays() {
        var smoke = CalderaTimeline.at(CalderaTimeline.IGNITION_TICK - 1);
        var peak = CalderaTimeline.at(CalderaTimeline.IGNITION_TICK + 4);
        var cooling = CalderaTimeline.at(CalderaTimeline.IGNITION_TICK + 60);
        assertTrue(smoke.prelude() > 0);
        assertEquals(0, smoke.flash());
        assertEquals(0, smoke.rise());
        assertEquals(1, peak.flash());
        assertTrue(cooling.flash() < 0.10);
        assertTrue(cooling.rise() > peak.rise());
    }

    @Test
    void terrainGlowOutlastsTheFlashAndThenFades() {
        int ignition = CalderaTimeline.IGNITION_TICK;
        assertEquals(0, CalderaTimeline.at(ignition - 1).terrainGlow());
        var warm = CalderaTimeline.at(ignition + 400);
        assertTrue(warm.terrainGlow() > 0.50);
        assertTrue(warm.flash() < 0.001);
        assertTrue(CalderaTimeline.at(ignition + 900).terrainGlow() < warm.terrainGlow());
        assertEquals(0, CalderaTimeline.at(ignition + 1_800).terrainGlow());
    }

    @Test
    void columnStartsBeforeTheUmbrellaAndTheSceneExpires() {
        var rising = CalderaTimeline.at(200);
        var full = CalderaTimeline.at(CalderaTimeline.IGNITION_TICK + 4_700);
        assertTrue(rising.rise() > 0);
        assertEquals(0, rising.umbrella());
        var developing = CalderaTimeline.at(CalderaTimeline.IGNITION_TICK + 1_300);
        assertTrue(developing.rise() < 0.75);
        assertTrue(developing.front() < 0.30);
        assertEquals(1, CalderaTimeline.at(CalderaTimeline.IGNITION_TICK + 2_100).rise());
        assertEquals(4_000, full.rise() * CalderaTimeline.COLUMN_HEIGHT);
        assertEquals(1, full.umbrella());
        assertEquals(0, CalderaTimeline.at(-1).opacity());
        assertEquals(0, CalderaTimeline.at(CalderaTimeline.DURATION).opacity());
    }
}
