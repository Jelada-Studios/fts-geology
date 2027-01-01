// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** How high the foot of a razed wall stands (round 238). */
class CalderaRuinsTest {

    @Test
    void wallsStandNoughtToThreeBlocksAQuarterGoneToTheGround() {
        int[] seen = new int[4];
        for (int x = -200; x < 200; x++) {
            for (int z = -200; z < 200; z++) {
                int h = CalderaFallout.ruinHeight(x, z);
                assertTrue(h >= 0 && h <= 3);
                seen[h]++;
            }
        }
        double n = 400 * 400;
        assertEquals(0.25, seen[0] / n, 0.02);
        assertEquals(0.30, seen[1] / n, 0.02);
        assertEquals(0.30, seen[2] / n, 0.02);
        assertEquals(0.15, seen[3] / n, 0.02);
        assertEquals(CalderaFallout.ruinHeight(17, -9), CalderaFallout.ruinHeight(17, -9));
    }
}
