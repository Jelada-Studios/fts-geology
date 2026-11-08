package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CalderaAftermathTest {

    @Test
    void eachPartReachesAsFarAsItDidLive() {
        int all = CalderaAftermath.SHOCK | CalderaAftermath.CURRENT | CalderaAftermath.COLLAPSE | CalderaAftermath.ASH
                | CalderaAftermath.BOIL;
        assertEquals(all, CalderaAftermath.parts(0, 0, 8, 8), "at the vent");
        // Two kilometres east: past the ring, inside the wave, the current and the ash.
        int east = CalderaAftermath.parts(125, 0, 8, 8);
        assertEquals(CalderaAftermath.SHOCK | CalderaAftermath.CURRENT | CalderaAftermath.ASH, east);
        // Four kilometres north: the current's ellipse is narrow that way, the wave is spent, the ash still falls.
        assertEquals(CalderaAftermath.ASH, CalderaAftermath.parts(0, -250, 8, 8));
        // Just outside the ring (900 blocks east): no collapse, but its water is boiled off.
        assertTrue((CalderaAftermath.parts(62, 0, 8, 8) & CalderaAftermath.BOIL) != 0);
        assertEquals(0, CalderaAftermath.parts(62, 0, 8, 8) & CalderaAftermath.COLLAPSE);
        // Six kilometres off: nothing.
        assertEquals(0, CalderaAftermath.parts(375, 0, 8, 8));
    }

    @Test
    void theCollapseReachesEveryChunkWithAColumnInTheRing() {
        // Turned and scaled as Yellowstone's: any chunk with a column under 1 (the outer step) is let in.
        double scale = 1.2, turn = 4.07;
        for (int cx = -90; cx <= 90; cx++) {
            for (int cz = -90; cz <= 90; cz++) {
                double least = Double.MAX_VALUE;
                for (int dx = 0; dx < 16; dx++) {
                    for (int dz = 0; dz < 16; dz++) {
                        least = Math.min(least, CalderaCollapse.inRing(cx * 16 + dx + 0.5, cz * 16 + dz + 0.5, scale, turn));
                    }
                }
                if (least < 1) {
                    assertTrue(CalderaCollapse.reaches(cx, cz, 0, 0, scale, turn), cx + "," + cz);
                    assertTrue((CalderaAftermath.parts(cx, cz, 0, 0, scale, turn) & CalderaAftermath.COLLAPSE) != 0, cx + "," + cz);
                }
                // And none far outside it.
                if (least > 1.1) assertFalse(CalderaCollapse.reaches(cx, cz, 0, 0, scale, turn), cx + "," + cz);
            }
        }
    }
}
