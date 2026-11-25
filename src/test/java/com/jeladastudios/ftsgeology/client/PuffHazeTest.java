package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PuffHazeTest {

    @Test void nearSmokeIsUnhazedAndFarSmokeIsHazedButStillThere() {
        assertTrue(PuffHaze.share(50, 0, 0, false) < 0.01f);
        float one = PuffHaze.share(1000, 0, 0, false), three = PuffHaze.share(3000, 0, 0, false);
        assertTrue(one > 0.15f && one < 0.35f, "at 1 km " + one);
        assertTrue(three > one + 0.1f && three <= PuffHaze.MOST, "at 3 km " + three);
        assertEquals(PuffHaze.MOST, PuffHaze.share(60_000, 0, 0, false), 1e-6);
        assertTrue(PuffHaze.alpha(20_000, false) >= 1 - PuffHaze.FAINT - 1e-6);
        assertEquals(1f, PuffHaze.alpha(50, false), 1e-6);
    }

    @Test void theHazeOnlyGrowsWithDistance() {
        float last = 0, lastAlpha = 1, lastShade = 0;
        for (int d = 0; d <= 20_000; d += 50) {
            float h = PuffHaze.share(d, 0, 0, false), a = PuffHaze.alpha(d, false), s = PuffHaze.shade(d);
            assertTrue(h >= last - 1e-6 && a <= lastAlpha + 1e-6 && s >= lastShade - 1e-6, "at " + d);
            last = h;
            lastAlpha = a;
            lastShade = s;
        }
        assertEquals(1 - PuffHaze.NEAR_DARK, PuffHaze.shade(0), 1e-6);
        assertEquals(1f, PuffHaze.shade(500), 1e-6);
    }

    @Test void glowingHeadsHighSmokeAndPacksTakeLess() {
        float plain = PuffHaze.share(3000, 0, 0, false);
        assertTrue(PuffHaze.share(3000, 0, 1, false) <= 0.41f * plain);
        assertTrue(PuffHaze.share(3000, 0, 0, true) < plain);
        assertTrue(PuffHaze.share(3000, 5000, 0, false) < plain);
        assertTrue(PuffHaze.alpha(3000, true) > PuffHaze.alpha(3000, false));
    }
}
