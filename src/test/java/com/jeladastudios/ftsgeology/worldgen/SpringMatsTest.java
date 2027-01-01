// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A dried spring's colours: what is kept of each mat, and the turn in which they go and come back. */
class SpringMatsTest {

    @Test
    void aMatIsKeptWhole() {
        for (int dx : new int[]{-127, -54, -1, 0, 3, 98, 127}) {
            for (int dz : new int[]{-127, -98, 0, 1, 54, 127}) {
                for (int dy : new int[]{-60, -8, -1, 0, 4}) {
                    for (int c = 0; c < 4; c++) {
                        int m = SpringMats.pack(dx, dy, dz, c, c % 2 == 0);
                        assertEquals(dx, SpringMats.dx(m));
                        assertEquals(dy, SpringMats.dy(m));
                        assertEquals(dz, SpringMats.dz(m));
                        assertEquals(c, SpringMats.colour(m));
                        assertEquals(c % 2 == 0, SpringMats.half(m));
                    }
                }
            }
        }
    }

    @Test
    void allThereAtFirstAndNoneAtTheLast() {
        for (int dx = -50; dx <= 50; dx++) {
            double t = SpringMats.turn(SpringMats.pack(dx, 0, 7, 1, false), 54);
            assertTrue(t >= 0.0 && t <= 1.0);
            assertFalse(SpringMats.bare(t, 0));
            assertTrue(SpringMats.bare(t, SpringMats.STEPS));
            boolean gone = false;
            for (int f = 0; f <= SpringMats.STEPS; f++) {
                boolean bare = SpringMats.bare(t, f);
                assertTrue(bare || !gone, "a mat gone comes back while the spring is dry");
                gone = bare;
            }
        }
    }

    @Test
    void theFurthestGoFirst() {
        double near = 0, far = 0;
        for (int i = -20; i <= 20; i++) {
            near += SpringMats.turn(SpringMats.pack(12, 0, i, 0, false), 54);
            far += SpringMats.turn(SpringMats.pack(48, 0, i, 0, false), 54);
        }
        assertTrue(far < near);
    }

    @Test
    void aLongAbsenceIsMadeUpInOneGo() {
        assertEquals(0, SpringMats.steps(5999, 6000));
        assertEquals(1, SpringMats.steps(6000, 6000));
        assertEquals(SpringMats.STEPS, SpringMats.steps(9_000_000L, 6000));
        assertEquals(0, SpringMats.steps(-5, 6000));
    }

    @Test
    void aBareLipAWorldKeptIsNoMat() {
        int mat = SpringMats.pack(127, 63, 127, 3, true), lip = SpringMats.pack(-3, -1, 2, 0, false) | 1 << 26 | 1 << 27;
        assertArrayEquals(new int[]{mat, mat | 1 << 26}, SpringMats.kept(new int[]{mat, lip, mat | 1 << 26}));
    }
}
