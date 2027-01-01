// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.tree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The far view's kept lattice says of a half step in the litter what the chunks' own rule says. */
class StepGrassTest {
    @Test
    void theKeptLatticeGivesTheChunksAnswer() {
        long seed = 12345L;
        var far = new ForestFloor.StepGrass(seed);
        int grass = 0, n = 0;
        for (int x = -400; x < 400; x += 3) {
            for (int z = -400; z < 400; z++) {
                boolean chunk = ForestFloor.grassStep(seed, x, z);
                assertEquals(chunk, far.at(x, z), "at " + x + "," + z);
                if (chunk) grass++;
                n++;
            }
        }
        assertTrue(grass > 0.45 * n && grass < 0.65 * n, "grass on " + grass + " of " + n);
    }
}
