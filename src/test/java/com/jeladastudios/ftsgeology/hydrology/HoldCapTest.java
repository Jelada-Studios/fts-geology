// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** How far a river is held up from its end where it runs into a hollow no lake is drawn in (round 308, RIVER_HOLDS). */
class HoldCapTest {

    @Test
    void intoOpenGroundTheCapIsTheFloor() {
        assertEquals(76.1, RiverPieces.holdCap(76.1, Double.NaN, false), 1e-9);
        // The hollow's fill is not read where the node is not in one.
        assertEquals(76.1, RiverPieces.holdCap(76.1, 90.0, false), 1e-9);
    }

    @Test
    void intoAHollowTheCapIsABlockUnderItsWater() {
        // A node at 77.1 in a hollow the lattice fills to 80.4: held up to 79.4, not to 76.1.
        assertEquals(79.4, RiverPieces.holdCap(77.1 - 1.0, 80.4, true), 1e-9);
        // The lake below holds the river at 79.2: under the cap, so it is the hold that counts.
        assertEquals(79.2, Math.min(79.2, RiverPieces.holdCap(76.1, 80.4, true)), 1e-9);
    }

    @Test
    void neverUnderTheFloor() {
        // A hollow filled under a block over its floor gives no less than the floor.
        assertEquals(76.1, RiverPieces.holdCap(76.1, 77.0, true), 1e-9);
        assertEquals(76.1, RiverPieces.holdCap(76.1, 77.1, true), 1e-9);
    }

    @Test
    void aHoldWithNothingBelowStaysNone() {
        double none = Double.NEGATIVE_INFINITY;
        assertEquals(none, Math.min(none, RiverPieces.holdCap(76.1, 80.4, true)));
    }

    @Test
    void outOfASeatedLakeNeverOverItsWater() {
        // A seated lake at 82 (its lattice fill 86); the hollow below filled to 85, its ground at 81. Held up to the
        // hollow's water the outflow stood at 82.8 from the lake below, over the lake it leaves; it stops at 82.
        double cap = RiverPieces.holdCap(80.0, 85.0, true, true, 82.0);
        assertEquals(82.0, cap, 1e-9);
        assertEquals(82.0, Math.min(82.8, cap), 1e-9);
        // The lake seated at 85 over a hollow node at 86 filled to 89: the floor, 85, and not 88.
        assertEquals(85.0, RiverPieces.holdCap(85.0, 89.0, true, true, 85.0), 1e-9);
        // Not a lake's outflow: the hollow's water, as before.
        assertEquals(84.0, RiverPieces.holdCap(80.0, 85.0, true, false, 82.0), 1e-9);
    }

    @Test
    void outOfALakeUnseatedTheHollowStillHolds() {
        // A lake at its lattice fill, 90: a hollow below is filled no higher than that, so the cap is the hollow's.
        assertEquals(88.0, RiverPieces.holdCap(85.0, 89.0, true, true, 90.0), 1e-9);
    }

    @Test
    void outOfALakeNeverUnderTheFloor() {
        // Where the floor stands over the water coming in, the floor holds, as before RIVER_HOLDS.
        assertEquals(83.0, RiverPieces.holdCap(83.0, 86.0, true, true, 82.0), 1e-9);
        assertEquals(83.0, RiverPieces.holdCap(83.0, Double.NaN, false, true, 82.0), 1e-9);
    }

    @Test
    void onlyAFloodedRiverNodeIsAHollow() {
        assertTrue(RiverPieces.intoHollow(true, true, true));
        // Under a drawn lake (no river of its own), or on dry ground: no hollow.
        assertFalse(RiverPieces.intoHollow(true, false, true));
        assertFalse(RiverPieces.intoHollow(true, true, false));
        // Before RIVER_HOLDS, none.
        assertFalse(RiverPieces.intoHollow(false, true, true));
    }

    @Test
    void beforeRiverHoldsTheCapIsTheFloor() {
        // Rev 93: no node is a hollow, so the cap is least wherever the river runs, out of a lake or not.
        boolean hollow = RiverPieces.intoHollow(false, true, true);
        assertEquals(76.1, RiverPieces.holdCap(76.1, hollow ? 80.4 : Double.NaN, hollow, false, 78.0), 1e-9);
        assertEquals(76.1, RiverPieces.holdCap(76.1, hollow ? 80.4 : Double.NaN, hollow, true, 78.0), 1e-9);
    }

    private static RiverPieces.LakeMask lake(boolean seated) {
        RiverPieces.LakeMask m = new RiverPieces.LakeMask(1L, 80.0, 77.0, 4, 0, 0, 0, 0, new float[0]);
        m.seated = seated;
        return m;
    }

    @Test
    void aWayIntoALakeIsHeldByItButNotLaidFinely() {
        RiverPieces.LakeMask seated = lake(true);
        // Into the lake's water since RIVER_HOLDS: held by it, on the points it always had.
        RiverPieces.LakeMask holds = RiverPieces.wayHolds(false, true, true, seated);
        assertSame(seated, holds);
        assertEquals(1, RiverPieces.fineFor(null, holds, false));
        // Over its dry cells: held by it and laid finely, as before.
        assertSame(seated, RiverPieces.wayHolds(true, true, false, seated));
        assertEquals(RiverPieces.SEAT_FINE, RiverPieces.fineFor(null, seated, true));
        assertSame(seated, RiverPieces.wayHolds(true, false, false, seated));
        // Before RIVER_HOLDS, or not onto the water, or no lake: not held.
        assertNull(RiverPieces.wayHolds(false, false, true, seated));
        assertNull(RiverPieces.wayHolds(false, true, false, seated));
        assertNull(RiverPieces.wayHolds(false, true, true, null));
    }

    @Test
    void fineOnlyOutOfOrOverASeatedLake() {
        assertEquals(RiverPieces.SEAT_FINE, RiverPieces.fineFor(lake(true), null, true));
        assertEquals(1, RiverPieces.fineFor(lake(false), null, true));
        assertEquals(1, RiverPieces.fineFor(null, lake(false), true));
        assertEquals(1, RiverPieces.fineFor(null, null, true));
    }

    @Test
    void theBackwaterTakesTheCapAndNotTheFloor() {
        double[] rims = {85, 85, 85, 85, 85};
        // Rev 93: held at most the floor, 76.1, under the end's water: nothing raised.
        double held93 = Math.min(79.2, RiverPieces.holdCap(76.1, 80.4, RiverPieces.intoHollow(false, true, true)));
        assertEquals(76.1, held93, 1e-9);
        assertFalse(held93 > 77.0 + 0.5);
        // Rev 94: held at the lake below's 79.2, under the cap 79.4: every point raised.
        double held94 = Math.min(79.2, RiverPieces.holdCap(76.1, 80.4, RiverPieces.intoHollow(true, true, true)));
        double[] qw = {79.0, 78.5, 78.0, 77.5, 77.0};
        assertEquals(5, RiverPieces.holdBack(qw, rims, 4, held94));
        for (double w : qw) assertEquals(79.2, w, 1e-9);
    }

    @Test
    void theBackwaterStopsAtBanksAndAtHigherWater() {
        double[] qw = {79.0, 78.5, 78.0, 77.5, 77.0};
        // Banks at 78 at the middle point hold no more than 79: raised from the end up to there.
        double[] rims = {85, 85, 78, 85, 85};
        assertEquals(2, RiverPieces.holdBack(qw, rims, 4, 79.2));
        assertArrayEquals(new double[]{79.0, 78.5, 78.0, 79.2, 79.2}, qw, 1e-9);
        // Water already at the hold: stops there.
        double[] qw2 = {80.0, 79.5, 78.0, 77.5, 77.0};
        assertEquals(3, RiverPieces.holdBack(qw2, new double[]{85, 85, 85, 85, 85}, 4, 79.2));
        assertEquals(79.5, qw2[1], 1e-9);
    }

    @Test
    void aSeatedOutflowIsNotRaisedOverItsLake() {
        // The outflow of a lake seated at 82, coming down to 81.5; banks beside the lake read as 83 and the lip at 82.25.
        double[] qw = {82.0, 81.9, 81.8, 81.6, 81.5};
        double[] rims = {83.0, 82.25, 83.0, 83.0, 83.0};
        double held = Math.min(82.8, RiverPieces.holdCap(80.0, 85.0, true, true, 82.0));
        if (held > qw[4] + 0.5) RiverPieces.holdBack(qw, rims, 4, held);
        for (double w : qw) assertTrue(w <= 82.0 + 1e-9, "water " + w + " over the lake at 82");
    }
}
