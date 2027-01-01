// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** CREEK_MOUTHS: how deep a creek lies at a fall's foot and on its way into a lake, and what it does to the lake's floor. */
class CreekMouthTest {
    private static final RiverPieces.Creek CREEK = new RiverPieces.Creek(null);

    @Test
    void aWiderRiverKeepsItsDepth() {
        assertEquals(2.4, RiverPieces.creekDepth(null, true, 2.4), 0.0);
        assertEquals(2.4, RiverPieces.creekDepth(null, false, 2.4), 0.0);
    }

    @Test
    void aCreekIsShallowOnlyWhereItIsHeld() {
        assertEquals(RiverPieces.CREEK_DEEP, RiverPieces.creekDepth(CREEK, true, 2.4), 0.0);
        assertEquals(2.4, RiverPieces.creekDepth(CREEK, false, 2.4), 0.0);
        assertEquals(1.2, RiverPieces.creekDepth(CREEK, true, 1.2), 0.0);
    }

    /** The bed's top block is laid at the drawn floor rounded, less one (RiverWater): two blocks of water over it. */
    @Test
    void aCreeksPoolHoldsTwoBlocksOfWaterWhereverItsWaterStands() {
        for (int k = 0; k < 100; k++) {
            double water = 267.0 + k / 100.0;
            long bed = Math.round(water - RiverPieces.creekDepth(CREEK, true, 3.0)) - 1;
            assertEquals(2, (long) Math.floor(water) - bed, "water " + water);
        }
    }

    @Test
    void theLakesShelfStaysUnderACreekButNeverOverItsBed() {
        assertEquals(266.0, RiverNetwork.creekShelf(266.0, Double.POSITIVE_INFINITY), 0.0);
        assertEquals(265.0, RiverNetwork.creekShelf(266.0, 265.53), 0.0);
        assertEquals(261.0, RiverNetwork.creekShelf(261.0, 265.53), 0.0);
        assertTrue(Double.isNaN(RiverNetwork.creekShelf(Double.NaN, 265.53)));
    }

    @Test
    void theLakesWaterHoldsABankOnlyWhereThereIsWater() {
        assertEquals(268.03, RiverPieces.heldBy(252.0, 14.0, 267.03), 1e-9);
        assertEquals(252.0, RiverPieces.heldBy(252.0, 0.0, 267.03), 0.0);
        assertEquals(271.0, RiverPieces.heldBy(271.0, 1.0, 267.03), 0.0);
    }

    @Test
    void aWiderRiverIntoALakeKeepsItsDepth() {
        assertEquals(4.0, RiverPieces.creekDepth(new RiverPieces.Creek(null, true), true, 4.0), 0.0);
    }

    /** WIDE_MOUTHS: the bed is the river's own at the shore, no pool, and only ever comes up from there. */
    @Test
    void aRiversBedComesUpToTheLakesFloor() {
        assertEquals(RiverPieces.MOUTH_DEEP, RiverPieces.mouthDepth(9.0, 0.0, 0.0), 0.0);
        assertEquals(3.0, RiverPieces.mouthDepth(3.0, 0.0, 0.0), 0.0);
        double last = RiverPieces.mouthDepth(4.0, 0.0, 0.5);
        assertTrue(last > 3.5);
        for (double shore = 1.0; shore < 40.0; shore += 0.5) {
            double d = RiverPieces.mouthDepth(4.0, 0.0, shore);
            assertTrue(d < last && last - d < 0.5, "shore " + shore);
            last = d;
        }
        assertTrue(RiverPieces.mouthDepth(4.0, 0.0, LakeShelf.REACH) <= 1.0);
    }

    @Test
    void aRiversBedIsShallowAtItsEdges() {
        assertEquals(1.0, RiverPieces.mouthDepth(4.0, 1.0, 0.0), 1e-9);
        assertTrue(RiverPieces.mouthDepth(4.0, 0.5, 0.0) > 3.0);
        // Water that stands over the lake's still gives no bed over it.
        assertEquals(-2.0, RiverPieces.mouthDepth(-2.0, 0.5, 0.0), 0.0);
    }
}
