// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BurstWaveTest {

    @Test
    void theWaveComesAsLateAsTheGameHoldsTheBang() {
        assertEquals(0, BurstWave.delay(0));
        assertEquals(200, BurstWave.delay(400));
        assertEquals(300, BurstWave.delay(600));
        assertEquals(0, BurstWave.delay(-5));
    }

    @Test
    void aCannonShotCarriesFurtherThanABurst() {
        assertTrue(BurstWave.heard(true) > BurstWave.heard(false));
        assertTrue(BurstWave.felt(true) > BurstWave.felt(false));
        assertTrue(BurstWave.felt(true) <= BurstWave.heard(true));
        assertTrue(BurstWave.rattle(250, true, 1.5) > 0);
        assertEquals(0.0f, BurstWave.rattle(250, false, 1.5));
    }

    @Test
    void nothingPastItsReachAndFainterTheFurther() {
        assertEquals(0.0f, BurstWave.loud(900, true, 2));
        assertEquals(0.0f, BurstWave.rattle(600, true, 2));
        float last = Float.MAX_VALUE;
        for (int d = 0; d < 900; d += 50) {
            float l = BurstWave.loud(d, true, 2);
            assertTrue(l <= last && l > 0 && l <= 1.0f, "at " + d);
            last = l;
        }
        last = Float.MAX_VALUE;
        for (int d = 0; d < 600; d += 50) {
            float r = BurstWave.rattle(d, true, 2);
            assertTrue(r < last && r > 0, "at " + d);
            last = r;
        }
    }

    @Test
    void theRattleIsLight() {
        // The biggest cannon shot, at the crater: still under one degree and a quarter.
        assertTrue(BurstWave.rattle(0, true, 2.52) <= 1.3f);
        assertTrue(BurstWave.rattle(300, true, 2.0) <= 0.55f);
    }
}
