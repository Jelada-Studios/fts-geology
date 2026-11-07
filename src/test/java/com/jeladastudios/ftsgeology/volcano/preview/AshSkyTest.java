package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AshSkyTest {

    private static final long THICK = 4L * AshSky.DAY, THIN = 25L * AshSky.DAY;
    private static final int SCENE_END = CalderaTimeline.DURATION - CalderaTimeline.IGNITION_TICK;

    @Test
    void theUmbrellaShadesWhereTheServerLaysItsAsh() {
        double r = 7_000;
        assertTrue(AshSky.umbrellaShade(0, r) > 0.95);
        assertTrue(AshSky.umbrellaShade(3_000, r) < AshSky.umbrellaShade(500, r));
        assertTrue(AshSky.umbrellaShade(5_000, r) >= 0.75);
        // Lightening smoothly over the last fifth to nothing at the rim, where the ash stops too.
        assertTrue(AshSky.umbrellaShade(6_300, r) < AshSky.umbrellaShade(5_700, r));
        assertTrue(AshSky.umbrellaShade(6_990, r) < 0.01);
        assertEquals(0, AshSky.umbrellaShade(7_000, r));
        assertEquals(0, CalderaFallout.ashRate(7_000, r));
        assertTrue(CalderaFallout.ashRate(6_990, r) > 0);
        assertEquals(0, AshSky.umbrellaShade(10, 0));
        // A young umbrella is thin still.
        assertTrue(AshSky.umbrellaShade(0, 300) < 0.5);
    }

    @Test
    void theUmbrellaMiddleDriftsAsTheServerDriftsIt() {
        double[] m = AshSky.umbrellaMiddle(100, 200, 0.5, -0.25, 10_000);
        assertEquals(100 + 0.5 * 4_000 * 0.55, m[0], 1e-9);
        assertEquals(200 - 0.25 * 4_000 * 0.55, m[1], 1e-9);
        double[] early = AshSky.umbrellaMiddle(0, 0, 1, 0, 1_000);
        assertEquals(550, early[0], 1e-9);
    }

    @Test
    void theUmbrellaIsOverheadOnlyInTheScene() {
        double mid = CalderaTimeline.IGNITION_TICK + 8_000;
        assertTrue(AshSky.umbrellaAt(0, 0, mid, 0, 0) > 0.9);
        assertEquals(0, AshSky.umbrellaAt(0, 0, 100, 0, 0));
        assertEquals(0, AshSky.umbrellaAt(0, 0, CalderaTimeline.DURATION, 0, 0));
        assertEquals(0, AshSky.umbrellaAt(20_000, 0, mid, 0, 0));
        // Carried downwind: a place upwind of the vent comes out from under it first.
        assertTrue(AshSky.umbrellaAt(4_000, 0, mid, 0.6, 0) > AshSky.umbrellaAt(-4_000, 0, mid, 0.6, 0));
    }

    @Test
    void theVeilBuildsOverTheSceneThenIsThickThenThinThenGone() {
        assertEquals(0, AshSky.veil(-10, 0, THICK, THIN));
        assertTrue(AshSky.veil(600, 0, THICK, THIN) < 0.01);
        assertTrue(AshSky.veil(SCENE_END, 0, THICK, THIN) > 0.99);
        assertTrue(AshSky.veil(2.0 * AshSky.DAY, 0, THICK, THIN) > 0.99);
        double thin = AshSky.veil(10.0 * AshSky.DAY, 0, THICK, THIN);
        assertEquals(AshSky.THIN, thin, 1e-9);
        assertTrue(AshSky.veil(THICK + 0.5 * AshSky.DAY, 0, THICK, THIN) < 0.99);
        assertTrue(AshSky.veil(THICK + 0.5 * AshSky.DAY, 0, THICK, THIN) > thin);
        assertTrue(AshSky.veil(THICK + THIN - 1_000, 0, THICK, THIN) < 0.01);
        assertEquals(0, AshSky.veil(THICK + THIN, 0, THICK, THIN));
        assertEquals(0, AshSky.veil(SCENE_END, 0, 0, 0));
    }

    @Test
    void theVeilNeverStepsInTime() {
        double last = 0;
        for (long t = 0; t < THICK + THIN; t += 20) {
            double v = AshSky.veil(t, 2_000, THICK, THIN);
            assertTrue(Math.abs(v - last) < 0.002, "step at " + t);
            last = v;
        }
    }

    @Test
    void theVeilSpreadsOutOverTheFirstDay() {
        double hour = AshSky.DAY / 24.0;
        // Its edge has not yet come 20 km out an hour in, and has by half a day.
        assertEquals(0, AshSky.veil(hour, 20_000, THICK, THIN));
        assertTrue(AshSky.veil(0.6 * AshSky.DAY, 20_000, THICK, THIN) > 0.05);
        // Still building then: past the umbrella's reach the sky is only hazed while the scene runs.
        assertTrue(AshSky.veil(0.6 * AshSky.DAY, 20_000, THICK, THIN) < 0.2);
        // By the end of the first day it is over the whole of a large world, thinner far off but never gone.
        double far = AshSky.veil(1.5 * AshSky.DAY, 50_000, THICK, THIN);
        assertTrue(far > 0.55 && far < AshSky.veil(1.5 * AshSky.DAY, 0, THICK, THIN));
        assertTrue(AshSky.veil(1.5 * AshSky.DAY, 5_000, THICK, THIN) > AshSky.veil(1.5 * AshSky.DAY, 30_000, THICK, THIN));
    }

    @Test
    void theVeilTakesOverFromTheUmbrellaWithoutAJump() {
        // Over the vent as the scene ends: the umbrella fades out over its last minute while the veil is already full.
        double before = Math.max(AshSky.umbrellaAt(0, 0, CalderaTimeline.DURATION - 1_300, 0, 0),
                AshSky.veil(CalderaTimeline.DURATION - 1_300 - CalderaTimeline.IGNITION_TICK, 0, THICK, THIN));
        double after = AshSky.veil(CalderaTimeline.DURATION + 20 - CalderaTimeline.IGNITION_TICK, 0, THICK, THIN);
        assertTrue(Math.abs(before - after) < 0.1, before + " then " + after);
        assertTrue(after > 0.95);
    }

    @Test
    void onlyThickOrOnlyThin() {
        assertEquals(AshSky.THIN, AshSky.veil(10.0 * AshSky.DAY, 0, 0, THIN), 1e-9);
        assertEquals(1, AshSky.veil(2.0 * AshSky.DAY, 0, THICK, 0), 1e-9);
        assertTrue(AshSky.veil(THICK - 100, 0, THICK, 0) < 0.01);
    }

    @Test
    void aVolcanicWinterOfAFewDegrees() {
        assertEquals(0, AshSky.cooling(0));
        assertEquals(AshSky.COOLING, AshSky.cooling(1));
        assertEquals(AshSky.COOLING, AshSky.cooling(3));
        assertTrue(AshSky.COOLING >= 2 && AshSky.COOLING <= 5);
    }
}
