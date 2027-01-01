// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How far the waves cut a young island (round 409). */
class IslandWavesTest {

    private static final IslandShape.Plan P = IslandShape.plan(5, 0, 0, 24, 75);

    /** The mean over the bearings. */
    private static double mean(double years, boolean hard) {
        double sum = 0;
        for (int i = 0; i < 360; i++) sum += IslandWaves.back(P, Math.toRadians(i), 78, 14, hard ? 1 : 0, years, 1, IslandWaves.MOST);
        return sum / 360;
    }

    @Test
    void theVentIsALowConeWithAPit() {
        double most = 0, pit = IslandWaves.cone(P, P.x(), P.z(), 0);
        for (int x = -14; x <= 14; x++) {
            for (int z = -14; z <= 14; z++) {
                double d = Math.hypot(x, z), h = IslandWaves.cone(P, P.x() + x, P.z() + z, d);
                if (d > IslandWaves.CONE) assertTrue(h > 50);
                else most = Math.max(most, h);
            }
        }
        assertTrue(most > 4 && most < 7, "rim " + most);
        assertTrue(pit < most - 2, "pit " + pit);
    }

    @Test
    void aPostInTheCraterComesDown() {
        // As found: a block wide, 23 high in lava at 14; and beside another one like it.
        assertEquals(14, IslandWaves.post(23, new double[]{14, 14, 14, 14, 14, 14, 14, 14}), 1e-9);
        assertEquals(13.5, IslandWaves.post(22, new double[]{23, 14, 13, 13.5, 13, 14, 22, 13.5}), 0.51);
        // A step, the edge of a wall and a low knob stay.
        assertEquals(17, IslandWaves.post(17, new double[]{17, 17, 17, 17, 17, 13, 13, 13}), 1e-9);
        assertEquals(17, IslandWaves.post(17, new double[]{17, 17, 17, 17, 13, 13, 13, 13}), 1e-9);
        assertEquals(16, IslandWaves.post(16, new double[]{14, 14, 14, 14, 14, 14, 14, 14}), 1e-9);
    }

    @Test
    void anIsletIsGoneWithinTwoYears() {
        for (int i = 0; i < 360; i++) {
            assertTrue(IslandWaves.back(P, Math.toRadians(i), 42, 5, 0, 2, 1, IslandWaves.ALL) > 42);
        }
    }

    @Test
    void cutsGoAsTheRootOfTheYears() {
        assertEquals(2.0, mean(2, false) / mean(0.5, false), 0.05);
        assertTrue(mean(1, false) > 10 && mean(1, false) < 30, "first year " + mean(1, false));
    }

    @Test
    void lavaHolds() {
        assertTrue(mean(2, true) < 0.4 * mean(2, false));
    }

    @Test
    void theWeatherSideLosesMost() {
        double front = 0, lee = 0;
        for (int i = -20; i <= 20; i++) {
            front += IslandWaves.back(P, P.notch() + i * 0.02, 78, 14, 0, 1, 1, IslandWaves.MOST);
            lee += IslandWaves.back(P, P.notch() + Math.PI + i * 0.02, 78, 14, 0, 1, 1, IslandWaves.MOST);
        }
        assertTrue(front > 2 * lee);
    }

    @Test
    void neverAllOfItAndNeverBackwards() {
        for (int i = 0; i < 360; i += 5) {
            double was = 0;
            for (double y = 0; y < 60; y += 0.5) {
                double d = IslandWaves.back(P, Math.toRadians(i), 78, 14, 0, y, 1, IslandWaves.MOST);
                assertTrue(d >= was - 1e-9 && d < 78 * 0.75);
                was = d;
            }
        }
    }

    @Test
    void theShelfGoesDownFromTheBeach() {
        double was = 9;
        for (double out = 0; out < 40; out += 0.5) {
            double s = IslandWaves.shelf(out);
            assertTrue(s <= was + 1e-9, "at " + out);
            was = s;
        }
        assertTrue(IslandWaves.shelf(30) < -4);
    }

    @Test
    void bearingsGoRoundWithoutAStep() {
        float[] by = new float[IslandWaves.WAYS];
        for (int i = 0; i < by.length; i++) by[i] = 50 + (float) (10 * Math.sin(i * 2 * Math.PI / by.length));
        assertEquals(IslandWaves.along(by, Math.PI - 1e-9), IslandWaves.along(by, -Math.PI + 1e-9), 0.01);
        assertEquals(IslandWaves.along(by, -1e-9), IslandWaves.along(by, 1e-9), 0.01);
    }

    @Test
    void theSpitLiesInTheLee() {
        double lee = P.notch() + Math.PI + 0.25 * Math.sin(P.ph()[1]);
        int dry = 0;
        for (int a = 70; a < 110; a++) if (IslandWaves.spit(P, Math.cos(lee) * a, Math.sin(lee) * a, 78, 40) >= 1) dry++;
        assertTrue(dry > 8, dry + " dry");
        assertTrue(IslandWaves.spit(P, -Math.cos(lee) * 90, -Math.sin(lee) * 90, 78, 40) < -20);
    }
}
