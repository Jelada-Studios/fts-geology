// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The face of a crater's lava lake (round 375): upwelling, plates and cracks, a ragged rim, drifting plates. */
class LakeLookTest {

    @Test
    void theVentWellsOpenAndTheShoreIsCrust() {
        assertEquals(LakeLook.OPEN, LakeLook.look(0, 0, 0, 0, 0, 1, 0, 9, 7L));
        assertEquals(LakeLook.OPEN, LakeLook.look(2, 0, 0, 0, 0, 1, 0, 9, 7L));
        for (int x = -20; x <= 20; x++) assertEquals(LakeLook.HOT, LakeLook.look(x, 15, 0, 0, 0, 1, 0, 1, 7L));
    }

    @Test
    void theLakeIsMostlyOpenWithFewPlates() {
        int open = 0, crusted = 0;
        for (int z = -30; z <= 30; z++) {
            for (int x = -30; x <= 30; x++) {
                if (x * x + z * z < 16) continue;
                int k = LakeLook.look(x, z, 0, 0, 0, 1, 0, 9, 11L);
                if (k == LakeLook.OPEN) open++;
                else if (k == LakeLook.CRUSTED) crusted++;
            }
        }
        double share = crusted / (double) (open + crusted);
        assertTrue(share > 0.08 && share < 0.4, "plates are a part of the lake, the rest open (round 399): " + share);
    }

    @Test
    void theRimIsRaggedAndThePlatesDrift() {
        int w1 = 0, w3 = 0;
        for (int x = 0; x < 400; x++) {
            int w = LakeLook.rimWidth(x, 3, 5L);
            assertTrue(w >= 1 && w <= LakeLook.SHORE_MOST);
            if (w == 1) w1++;
            if (w >= LakeLook.SHORE_MOST - 1) w3++;
        }
        assertTrue(w1 > 20 && w3 > 20, "both narrow and wide stretches");
        int changed = 0;
        for (int x = 5; x < 45; x++) {
            if (LakeLook.look(x, 7, 0, 0, 0, 1, 0, 9, 3L) != LakeLook.look(x, 7, 0, 0, 100, 1, 0, 9, 3L)) changed++;
        }
        assertTrue(changed > 0, "a hundred seconds moves the plates on");
    }

    @Test
    void aboutOneCraterInFiveKeepsItsLake() {
        int kept = 0;
        for (int i = 0; i < 2000; i++) if (LakeLook.permanent(i * 37, i * 91, 12345L)) kept++;
        assertTrue(kept > 300 && kept < 500, "kept " + kept);
    }
}
