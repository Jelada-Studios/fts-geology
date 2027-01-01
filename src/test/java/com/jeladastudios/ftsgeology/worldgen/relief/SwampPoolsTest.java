// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The swamps' pools (SwampPools): held by the ground on every side, and a share of the swamp, not all of it. */
class SwampPoolsTest {

    @AfterEach
    void current() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    @Test
    void noPoolHasALowerSide() {
        WorldgenRevision.setForTests(WorldgenRevision.LOOSE_BORDERS);
        // Gently rolling ground in whole blocks: beside each pool there is ground as high as its water or its own water.
        int pools = 0;
        for (int x = 0; x < 600; x++) {
            for (int z = 0; z < 600; z++) {
                if (!lies(x, z)) continue;
                pools++;
                int own = height(x, z);
                int[][] beside = {{x + 1, z}, {x - 1, z}, {x, z + 1}, {x, z - 1}};
                for (int[] b : beside) {
                    assertTrue(height(b[0], b[1]) >= own);
                    if (lies(b[0], b[1])) assertTrue(height(b[0], b[1]) == own, x + ", " + z);
                }
            }
        }
        assertTrue(pools > 0.08 * 360000 && pools < 0.3 * 360000, "pools " + pools);
    }

    @Test
    void noneInWorldsMadeBefore() {
        WorldgenRevision.setForTests(WorldgenRevision.LOOSE_BORDERS - 1);
        for (int x = 0; x < 300; x++) assertFalse(lies(x, 40));
    }

    private static int height(int x, int z) {
        return (int) Math.floor(66 + 1.5 * Math.sin(x / 40.0) + 1.5 * Math.cos(z / 55.0 + x / 90.0));
    }

    private static boolean lies(int x, int z) {
        return SwampPools.lies(7L, x, z, height(x, z), height(x, z - 1), height(x + 1, z), height(x, z + 1), height(x - 1, z));
    }
}
