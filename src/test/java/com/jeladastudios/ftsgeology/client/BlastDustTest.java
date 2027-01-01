// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BlastDustTest {

    @Test
    void theFrontsArcRoundTheViewer() {
        assertEquals(0, WaveFrontDust.halfAngle(1_000, 1_800, 700), 0);
        assertEquals(Math.PI, WaveFrontDust.halfAngle(200, 300, 700), 0);
        // Both ends of it as far from the viewer as it is drawn.
        double half = WaveFrontDust.halfAngle(1_200, 900, 700);
        assertEquals(700, Math.hypot(1_200 * Math.cos(half) - 900, 1_200 * Math.sin(half)), 1e-6);
    }

    @Test
    void theBandIsBrokenAndWithoutSteps() {
        int gaps = 0, thick = 0;
        double was = WaveFrontDust.thick(-2_000, 7);
        for (double at = -2_000; at < 2_000; at += 1) {
            double v = WaveFrontDust.thick(at, 7);
            assertTrue(v >= 0 && v <= 1 && Math.abs(v - was) < 0.08);
            if (v == 0) gaps++;
            if (v > 0.5) thick++;
            was = v;
        }
        assertTrue(gaps > 400 && thick > 1_000, gaps + " " + thick);
    }

    @Test
    void aStrikeIsSofterAndLowerWithDistanceAndSize() {
        for (double size : new double[]{0, 0.3, 1}) {
            float was = 1.01f;
            for (int d = 0; d <= 600; d += 20) {
                float loud = StrikeDust.loudness(size, d);
                assertTrue(loud >= 0 && loud <= was);
                was = loud;
                assertTrue(StrikeDust.pitch(size, d) >= 0.55f && StrikeDust.pitch(size, d) <= 1.2f);
            }
            assertEquals(0, was, 0);
        }
        assertTrue(StrikeDust.loudness(1, 200) > StrikeDust.loudness(0.1, 200));
        assertTrue(StrikeDust.pitch(1, 200) < StrikeDust.pitch(0.1, 200));
        assertTrue(StrikeDust.reach(1) > 3 * StrikeDust.reach(0.05));
    }

    @Test
    void aSkirtIsUnevenButNeverBare() {
        RandomSource rng = RandomSource.create(4);
        for (int k = 0; k < 50; k++) {
            StrikeDust.Lobes lobes = StrikeDust.Lobes.of(rng);
            double least = 1, most = 0;
            for (double a = 0; a < Math.PI * 2; a += 0.05) {
                least = Math.min(least, lobes.at(a));
                most = Math.max(most, lobes.at(a));
            }
            assertTrue(least >= 0.19 && most <= 1.01 && most - least > 0.4);
        }
    }
}
