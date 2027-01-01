// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The plan of a geyser's sinter (CONE_SHAPES). */
class GeyserShapeTest {

    @Test
    void reachesFurthestDownhillAndClosesRoundTheMouth() {
        for (int k = 0; k < 16; k++) {
            double downhill = k * Math.PI / 8;
            GeyserShape s = GeyserShape.of(downhill, 0.7 * k, 1.3 * k);
            // The four beside the mouth always fall inside the rim's distance, so a cone's rim closes round its throat.
            for (int[] o : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) assertTrue(s.distance(o[0], o[1]) <= 1.5);
            // Five blocks downhill reads nearer than five blocks uphill.
            double down = s.distance(5 * Math.cos(downhill), 5 * Math.sin(downhill));
            double up = s.distance(-5 * Math.cos(downhill), -5 * Math.sin(downhill));
            assertTrue(down < up, "downhill " + down + " uphill " + up);
            // Nowhere further out than most() times a circle.
            for (int a = 0; a < 64; a++) {
                double t = a * Math.PI / 32;
                assertTrue(s.distance(10 * Math.cos(t), 10 * Math.sin(t)) >= 10 / GeyserShape.most() - 1e-9);
            }
        }
        assertEquals(0.0, GeyserShape.of(0, 0, 0).distance(0, 0), 1e-12);
    }
}
