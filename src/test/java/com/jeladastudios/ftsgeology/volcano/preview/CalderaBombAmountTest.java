// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The caldera's number of bombs set by calderaBombAmount (round 236). */
class CalderaBombAmountTest {

    private static final double IGNITION = 30.0;

    @Test
    void anAmountOfOneIsTheEruptionsOwn() {
        assertEquals(CalderaScene.bombs(42L, IGNITION, 1, 0), CalderaScene.bombs(42L, IGNITION, 1, 0, 1));
        assertEquals(CalderaScene.shower(42L, IGNITION, 1, 0), CalderaScene.shower(42L, IGNITION, 1, 0, 1));
        assertEquals(7, CalderaScene.times(7, 1, 123L));
    }

    @Test
    void twiceAsManyAtTwo() {
        for (long seed : new long[]{1L, 42L, -7L, 123456789L}) {
            double real = CalderaScene.bombs(seed, IGNITION, 1, 0, 2).size()
                    / (double) CalderaScene.bombs(seed, IGNITION, 1, 0, 1).size();
            double shower = CalderaScene.shower(seed, IGNITION, 1, 0, 2).size()
                    / (double) CalderaScene.shower(seed, IGNITION, 1, 0, 1).size();
            assertTrue(real > 1.8 && real < 2.2, "real " + real);
            assertTrue(shower > 1.8 && shower < 2.2, "shower " + shower);
        }
        assertTrue(CalderaScene.bombs(42L, IGNITION, 1, 0, 0).isEmpty());
    }

    @Test
    void aFractionRoundsBothWaysToTheRightMeanOverMany() {
        long sum = 0;
        for (int i = 0; i < 4000; i++) sum += CalderaScene.times(3, 1.5, i * 7919L);
        double mean = sum / 4000.0;
        assertEquals(4.5, mean, 0.1);
    }
}
