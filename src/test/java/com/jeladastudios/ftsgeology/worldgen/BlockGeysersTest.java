// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The small block geysers' places (round 218, BLOCK_GEYSERS): never closer than sixteen blocks. */
class BlockGeysersTest {

    @Test
    void placesAreSixteenApart() {
        for (long seed : new long[]{12345L, 424242L, 8377306132866180213L}) {
            List<int[]> all = new ArrayList<>();
            for (int cx = -40; cx < 40; cx++) {
                for (int cz = -40; cz < 40; cz++) {
                    int[] p = BlockGeysers.place(seed, cx, cz);
                    if (p != null) all.add(p);
                }
            }
            int medium = 0;
            double nearest = Double.MAX_VALUE;
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i)[2] == 1) medium++;
                for (int j = i + 1; j < all.size(); j++) {
                    int dx = all.get(i)[0] - all.get(j)[0], dz = all.get(i)[1] - all.get(j)[1];
                    if (Math.abs(dx) > 40 || Math.abs(dz) > 40) continue;
                    nearest = Math.min(nearest, Math.hypot(dx, dz));
                }
            }
            assertTrue(nearest >= 16.0, "nearest two " + nearest);
            double share = all.size() / 6400.0;
            assertTrue(share > 0.35 && share < 0.45, "places " + share);
            assertTrue(medium > all.size() * 0.2 && medium < all.size() * 0.4, "middling " + medium + " of " + all.size());
        }
    }
}
