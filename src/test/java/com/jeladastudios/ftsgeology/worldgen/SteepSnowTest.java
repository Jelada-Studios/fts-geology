// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which ground holds no snow (round 184): a cliff's edge never does, level ground and gentle slopes always do, and
 * between thirty-five and fifty-two degrees a face lets its snow go in a share of its columns that grows with the slope.
 */
class SteepSnowTest {

    @Test
    void cliffEdgesAreBare() {
        // Two blocks over any one neighbour, whatever the others do.
        assertTrue(SteepSnow.faceBare(100, 98, 100, 100, 100, 0, 0));
        assertTrue(SteepSnow.faceBare(100, 100, 100, 100, 90, 5, 7));
        // One block down is a step, not a cliff.
        assertFalse(SteepSnow.faceBare(100, 99, 100, 100, 100, 0, 0));
    }

    @Test
    void levelAndGentleGroundKeepsItsSnow() {
        for (int x = -200; x < 200; x += 7) {
            for (int z = -200; z < 200; z += 7) {
                assertFalse(SteepSnow.faceBare(100, 100, 100, 100, 100, x, z));
                // A rise of one block over two: about 27 degrees.
                assertFalse(SteepSnow.faceBare(100, 101, 100, 100, 100, x, z));
            }
        }
    }

    @Test
    void steepFacesAreBareInAGrowingShare() {
        int bare = 0, n = 0;
        for (int x = 0; x < 400; x++) {
            for (int z = 0; z < 400; z += 3) {
                n++;
                // Slope 1.0 (45 degrees): east one up, west one down, south one up, north one down.
                if (SteepSnow.faceBare(100, 101, 99, 101, 99, x, z)) bare++;
            }
        }
        double share = bare / (double) n;
        // Slope hypot(1, 1) = 1.41 is over the full line: every column bare.
        assertEquals(1.0, share, 1e-9);
        int half = 0;
        for (int x = 0; x < 400; x++) {
            for (int z = 0; z < 400; z += 3) {
                // Slope 1.0 along x only: half way between 0.7 and 1.3.
                if (SteepSnow.faceBare(100, 101, 99, 100, 100, x, z)) half++;
            }
        }
        double mid = half / (double) n;
        assertTrue(mid > 0.3 && mid < 0.7, "share at 45 degrees " + mid);
    }
}
