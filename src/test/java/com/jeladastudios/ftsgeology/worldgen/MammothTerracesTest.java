// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MammothTerracesTest {

    @Test
    void theDepositThinsToNothingAtItsRaggedEdge() {
        long seed = 12345L;
        int inside = 0, outside = 0;
        for (int dx = -100; dx <= 100; dx += 4) {
            for (int dz = -100; dz <= 100; dz += 4) {
                double w = MammothTerraces.weight(seed, dx, dz, 0, 0);
                assertTrue(w >= 0 && w <= 1);
                double r = Math.hypot(dx, dz);
                if (r < 30) assertEquals(1.0, w, 1e-9);
                if (r > MammothTerraces.REACH * 1.15) assertEquals(0.0, w, 1e-9);
                if (w > 0) inside++; else outside++;
            }
        }
        assertTrue(inside > 200 && outside > 200);
    }

    @Test
    void lobesBulgeTowardsTheirCrowns() {
        long seed = 99L;
        double most = 0;
        for (int x = 0; x < 64; x++) {
            for (int z = 0; z < 64; z++) {
                double l = MammothTerraces.lobe(seed, x, z);
                assertTrue(l >= 0 && l <= 1);
                most = Math.max(most, l);
                // The same column, the same answer: a chunk and its neighbour agree.
                assertEquals(l, MammothTerraces.lobe(seed, x, z), 0);
            }
        }
        assertTrue(most > 0.8);
    }
}
