// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How near a structure's piece a surface lava lake may lie. */
class LakesOffStructuresTest {

    @Test
    void sixteenBlocksOnEverySide() {
        // The lake's square is 100..115 both ways; a house of 7 by 5 beside it.
        assertTrue(LakesOffStructures.near(100, 100, 105, 104, 111, 108), "over it");
        assertTrue(LakesOffStructures.near(100, 100, 131, 104, 137, 108), "fifteen clear to the east");
        assertFalse(LakesOffStructures.near(100, 100, 132, 104, 138, 108), "sixteen clear to the east");
        assertTrue(LakesOffStructures.near(100, 100, 78, 104, 84, 108), "fifteen clear to the west");
        assertFalse(LakesOffStructures.near(100, 100, 77, 104, 83, 108), "sixteen clear to the west");
        assertTrue(LakesOffStructures.near(100, 100, 104, 131, 108, 137));
        assertFalse(LakesOffStructures.near(100, 100, 104, 132, 108, 138));
        assertTrue(LakesOffStructures.near(-20, -20, -45, -45, -36, -36));
        assertFalse(LakesOffStructures.near(-20, -20, -45, -45, -37, -36));
    }
}
