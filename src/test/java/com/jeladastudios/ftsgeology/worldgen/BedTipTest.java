// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The tips of a river floor's humps and hollows a single block wide (RiverWater.tipped). */
class BedTipTest {
    private static final int DRY = Integer.MIN_VALUE;

    @Test
    void aTipGoesWithItsNeighbours() {
        assertEquals(80, RiverWater.tipped(81.55, 81, 80, 80, 80, 81), "just into the next block");
        assertEquals(81, RiverWater.tipped(81.45, 80, 81, 81, 81, 80), "just short of it");
        assertEquals(81, RiverWater.tipped(81.45, 80, 81, 81, 82, 81), "one of them higher still");
    }

    @Test
    void whatIsMoreThanATipStays() {
        assertEquals(81, RiverWater.tipped(82.2, 81, 80, 80, 80, 80), "a stone well into its block");
        assertEquals(80, RiverWater.tipped(80.7, 80, 81, 81, 81, 81), "a hollow well under it");
        assertEquals(83, RiverWater.tipped(83.6, 83, 80, 80, 80, 80), "a tall stone");
        assertEquals(81, RiverWater.tipped(81.55, 81, 80, 80, 81, 81), "the edge of a step");
        assertEquals(81, RiverWater.tipped(81.55, 81, 80, 80, DRY, DRY), "beside the bank");
        assertEquals(80, RiverWater.tipped(81.0, 80, 80, 80, 80, 80), "a level floor");
    }
}
