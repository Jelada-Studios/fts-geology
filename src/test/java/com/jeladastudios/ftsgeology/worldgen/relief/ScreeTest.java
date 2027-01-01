// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where the scree fans out from a cliff's foot (round 367). */
class ScreeTest {

    private static final int RING = Scree.REACH + 1, SIDE = 16 + 2 * RING;

    /** Ground at 70, and from block column {@code wall} (chunk x) on eastwards a cliff {@code rise} higher. */
    private static int[] wallAt(int wall, int rise) {
        int[] g = new int[SIDE * SIDE];
        for (int i = 0; i < SIDE; i++) {
            for (int j = 0; j < SIDE; j++) g[i * SIDE + j] = i - RING >= wall ? 70 + rise : 70;
        }
        return g;
    }

    @Test
    void theFootAndTwoColumnsOutAreScree() {
        int[] d = Scree.footDistance(wallAt(8, 4));
        assertEquals(0, d[7 * 16 + 5]);
        assertEquals(1, d[6 * 16 + 5]);
        assertEquals(2, d[5 * 16 + 5]);
        assertEquals(-1, d[4 * 16 + 5]);
        // On top of the cliff: the scree lies below it, not over its edge.
        assertEquals(-1, d[8 * 16 + 5]);
    }

    @Test
    void aLowStepIsNoCliff() {
        int[] d = Scree.footDistance(wallAt(8, Scree.CLIFF - 1));
        assertTrue(Arrays.stream(d).allMatch(v -> v == -1));
    }

    @Test
    void aCliffPastTheChunksEdgeReachesIn() {
        // The wall at chunk x 17: its foot at 16 is outside, one column in is a block away.
        int[] d = Scree.footDistance(wallAt(17, 5));
        assertEquals(1, d[15 * 16 + 3]);
        assertEquals(2, d[14 * 16 + 3]);
    }

    @Test
    void bouldersLieInGroupsInOneChunkInTwenty() {
        int chunks = 0, held = 0, stones = 0, beside = 0;
        for (int cx = -200; cx < 200; cx++) {
            for (int cz = -200; cz < 200; cz++) {
                Scree.Boulder[] b = Scree.boulders(12345L, cx, cz);
                chunks++;
                if (b.length == 0) continue;
                held++;
                stones += b.length;
                for (Scree.Boulder k : b) {
                    assertTrue(k.x() - k.reach() >= 0 && k.x() + k.reach() <= 15 && k.z() - k.reach() >= 0 && k.z() + k.reach() <= 15,
                            "over its chunk's edge at " + k);
                }
                boolean near = b.length > 1;
                for (int i = -1; i <= 1 && !near; i++) {
                    for (int j = -1; j <= 1 && !near; j++) near = (i != 0 || j != 0) && Scree.boulders(12345L, cx + i, cz + j).length > 0;
                }
                if (near) beside++;
            }
        }
        assertEquals(0.05, held / (double) chunks, 0.015);
        assertTrue(stones > held, stones + " in " + held + " chunks");
        assertTrue(beside > 0.9 * held, "alone: " + (held - beside) + " of " + held);
    }

    @Test
    void aBoulderSitsInItsSlope() {
        // On level ground its own height; on a slope less over the upper side and more over the lower, never under the ground.
        for (int i = 0; i < 200; i++) {
            int h = Scree.tall(12345L, i, 7, 0, 0, 1.8);
            assertEquals(h, Scree.stands(12345L, i, 7, 0, 0, 1.8, 250, 250));
            assertTrue(Scree.stands(12345L, i, 7, 0, 0, 1.8, 250, 252) < h);
            assertTrue(Scree.stands(12345L, i, 7, 0, 0, 1.8, 250, 248) > h);
            assertTrue(Scree.stands(12345L, i, 7, 1, 1, 1.8, 250, 253) >= 0);
            assertEquals(0, Scree.stands(12345L, i, 7, 3, 3, 1.8, 250, 245));
        }
    }

    @Test
    void theHashIsSteadyAndSpread() {
        assertEquals(Scree.hash(12345L, 10, -20, 1), Scree.hash(12345L, 10, -20, 1));
        int low = 0;
        for (int i = 0; i < 4000; i++) if (Scree.hash(12345L, i, i * 7, 3) < 0.2) low++;
        assertTrue(low > 650 && low < 950, "share under 0.2: " + low);
    }
}
