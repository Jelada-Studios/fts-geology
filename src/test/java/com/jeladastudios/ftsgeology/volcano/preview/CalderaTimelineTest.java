// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CalderaTimelineTest {
    private static final int IGNITION = CalderaTimeline.IGNITION_TICK;

    @Test
    void theOpeningColumnComesBeforeTheBlast() {
        var vents = CalderaTimeline.at(IGNITION - 1);
        assertTrue(vents.rise() > 0.05 && vents.rise() < 0.1, "rise " + vents.rise());
        assertEquals(0, vents.flash());
        assertEquals(0, vents.fire());
        assertTrue(vents.opacity() > 0.99);
        assertTrue(vents.blastSeconds() < 0);
    }

    @Test
    void theFlashIsShortAndBright() {
        assertEquals(1, CalderaTimeline.at(IGNITION + 3).flash(), 1e-9);
        assertTrue(CalderaTimeline.at(IGNITION + 60).flash() < 0.10);
        assertTrue(CalderaTimeline.at(IGNITION + 200).flash() < 0.001);
    }

    @Test
    void columnThenUmbrellaThenCurrent() {
        var climbing = CalderaTimeline.at(IGNITION + 600);
        assertTrue(climbing.rise() > 0.2 && climbing.rise() < 0.8);
        assertEquals(0, climbing.umbrella());
        // Only the low surge round the vent so far.
        assertEquals(0.1, climbing.front(), 1e-9);
        assertEquals(1, CalderaTimeline.at(IGNITION + 2_000).rise(), 1e-9);
        var spreading = CalderaTimeline.at(IGNITION + 2_500);
        assertTrue(spreading.umbrella() > 0);
        assertTrue(spreading.front() > 0);
        var full = CalderaTimeline.at(IGNITION + 7_000);
        assertEquals(11_000, full.front() * CalderaTimeline.FRONT_X * 2, 1e-6);
        assertEquals(6_000, full.front() * CalderaTimeline.FRONT_Z * 2, 1e-6);
        assertTrue(full.umbrella() > 0.99);
    }

    @Test
    void theAshLingersAfterTheEruptionWanes() {
        var late = CalderaTimeline.at(IGNITION + 24_000);
        assertTrue(late.umbrella() > 1.3, "umbrella still spreading: " + late.umbrella());
        assertTrue(late.columnLeft() < 0.4 && late.columnLeft() > 0.3);
        assertEquals(0, late.currentLeft(), 1e-9);
        assertTrue(late.opacity() > 0.99);
        assertTrue(CalderaTimeline.DURATION / 20 >= 1_800);
    }

    @Test
    void pressureFrontUsesTheReliefScale() {
        assertEquals(343, CalderaTimeline.WAVE_BLOCKS_PER_SECOND * 10, 0.00001);
        assertEquals(145.77, 5_000 / CalderaTimeline.WAVE_BLOCKS_PER_SECOND, 0.01);
    }

    @Test
    void pressureFrontSlowsFromItsStart() {
        assertEquals(0, CalderaTimeline.waveFront(-3), 1e-9);
        assertEquals(1168.9, CalderaTimeline.waveFront(10), 0.1);
        assertEquals(1978.2, CalderaTimeline.waveFront(20), 0.1);
        // Faster than sound at the scale throughout, and slowing.
        double before = 0, step = Double.MAX_VALUE;
        for (int s = 1; s <= 120; s++) {
            double now = CalderaTimeline.waveFront(s);
            assertTrue(now - before > CalderaTimeline.WAVE_BLOCKS_PER_SECOND);
            assertTrue(now - before <= step + 1e-9);
            step = now - before;
            before = now;
        }
        for (double d : new double[]{1, 900, 2_500, 12_000}) {
            assertEquals(d, CalderaTimeline.waveFront(CalderaTimeline.waveReaches(d)), 0.01);
        }
    }

    @Test
    void fireAndGlowLastButWeaken() {
        var early = CalderaTimeline.at(IGNITION + 100);
        var late = CalderaTimeline.at(IGNITION + 7_000);
        assertTrue(early.fire() > 0.99);
        assertTrue(late.fire() < early.fire() && late.fire() > 0.3);
        assertTrue(late.terrainGlow() < early.terrainGlow());
    }

    @Test
    void sceneFadesInAndExpires() {
        assertEquals(0, CalderaTimeline.at(0).opacity());
        assertEquals(0, CalderaTimeline.at(CalderaTimeline.DURATION).opacity());
        assertTrue(CalderaTimeline.DURATION / 20.0 > 10_000 / CalderaTimeline.WAVE_BLOCKS_PER_SECOND);
    }
}
