// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.worldgen.lithology.Lithology;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which chunks of the relief world keep the game's own pods of rock. */
class LoosePodsTest {

    @Test
    void aboutOneChunkInFourAndNeverFarToTheNext() {
        for (long seed : new long[]{12345L, 987654L, -3L}) {
            int n = 0, worst = 0;
            for (int x = -100; x < 100; x++) {
                for (int z = -100; z < 100; z++) {
                    if (LoosePods.chosen(seed, x, z)) n++;
                    int r = 0;
                    while (!anyWithin(seed, x, z, r)) r++;
                    worst = Math.max(worst, r);
                }
            }
            assertTrue(n > 9_400 && n < 10_600, n + " of 40000");
            assertTrue(worst <= 7, "a chunk " + worst + " chunks from the next with pods");
        }
    }

    private static boolean anyWithin(long seed, int x, int z, int r) {
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) if (LoosePods.chosen(seed, x + dx, z + dz)) return true;
        }
        return false;
    }

    @Test
    void noneWhereTheRockIsOfOneMagma() {
        int none = 0;
        for (Lithology.Setting s : Lithology.Setting.values()) if (LoosePods.oneMagma(s)) none++;
        assertEquals(3, none);
        assertTrue(LoosePods.oneMagma(Lithology.Setting.RIFT));
    }
}
