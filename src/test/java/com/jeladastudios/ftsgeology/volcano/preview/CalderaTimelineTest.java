package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CalderaTimelineTest {
    @Test
    void frontGrowsOutwardsAndStopsAtTheTargetEllipse() {
        var before = CalderaTimeline.at(0);
        var middle = CalderaTimeline.at(800);
        var settled = CalderaTimeline.at(2_000);
        assertEquals(0, before.front());
        assertTrue(middle.front() > before.front());
        assertTrue(middle.front() < settled.front());
        assertEquals(8_000, settled.front() * CalderaTimeline.FRONT_X * 2);
        assertEquals(4_000, settled.front() * CalderaTimeline.FRONT_Z * 2);
    }

    @Test
    void columnStartsBeforeTheUmbrellaAndTheSceneExpires() {
        var rising = CalderaTimeline.at(200);
        var full = CalderaTimeline.at(2_000);
        assertTrue(rising.rise() > 0);
        assertEquals(0, rising.umbrella());
        assertEquals(4_000, full.rise() * CalderaTimeline.COLUMN_HEIGHT);
        assertEquals(1, full.umbrella());
        assertEquals(0, CalderaTimeline.at(-1).opacity());
        assertEquals(0, CalderaTimeline.at(CalderaTimeline.DURATION).opacity());
    }
}
