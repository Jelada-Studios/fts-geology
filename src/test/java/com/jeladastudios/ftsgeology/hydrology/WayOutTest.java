// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A lake's second way out, laid as a river's join (round 310, RIVER_JOINS): its banks read the lake's own water where
 * they fall in it, so it is not let down under the lake before the river it joins holds it up again. The site is the
 * seated lake at -3773,9168 (seed 12345): lake 145.46, the channel it joins 146.14.
 */
class WayOutTest {

    private static final double EPS = 1e-9;
    private static final double LAKE = 145.46, CHANNEL = 146.14;

    @Test
    void aWayOutOfALakeIsHeldByItsWater() {
        // A sample in the lake's water, read as its bed at 142.72: a block over the lake.
        assertEquals(146.46, RiverPieces.heldBy(142.72, 2.7, LAKE), EPS);
        // Ground already over that stays.
        assertEquals(147.0, RiverPieces.heldBy(147.0, 2.7, LAKE), EPS);
        // A dry sample is the ground.
        assertEquals(142.72, RiverPieces.heldBy(142.72, 0.0, LAKE), 0.0);
    }

    @Test
    void onlyFromALakeAndOnlySince() {
        assertTrue(RiverPieces.wayOutOf(true, true));
        assertFalse(RiverPieces.wayOutOf(true, false));
        assertFalse(RiverPieces.wayOutOf(false, true));
        assertFalse(RiverPieces.wayOutOf(false, false));
    }

    /** The way's points laid as lay() lays a join out of the lake: the floor, the start and the target the lake's level. */
    private static double[] laid(double[] rims) {
        int n = rims.length - 1;
        double[] qw = new double[n + 1];
        double w = LAKE;
        for (int q = 0; q <= n; q++) {
            w = RiverPieces.stepWater(w, LAKE, LAKE, rims[q]);
            qw[q] = w;
        }
        // The backwater from the channel it joins, as lay() runs it: least (the channel) is not the water it came in at.
        if (CHANNEL > qw[n] + 0.5) RiverPieces.holdBack(qw, rims, n, CHANNEL);
        return qw;
    }

    @Test
    void theWayUnderTheSeatedLakeNoLongerDips() {
        // Rev 94: the first two points' banks read the lake's bed; the way fell to 143.72 and the backwater stopped there.
        double[] before = laid(new double[]{142.72, 143.9, 147, 147, 147});
        assertArrayEquals(new double[]{143.72, 143.72, CHANNEL, CHANNEL, CHANNEL}, before, EPS);
        // The lake's samples held at its water: the way stands at the channel's water end to end.
        double[] after = laid(new double[]{146.0, 146.46, 147, 147, 147});
        for (double w : after) {
            assertEquals(CHANNEL, w, EPS);
            assertTrue(w >= LAKE - EPS, "under the lake: " + w);
        }
    }

    @Test
    void theStepIsTheOldRule() {
        // stepWater is lay()'s own line, moved out: a few values worked by hand.
        assertEquals(143.72, RiverPieces.stepWater(145.46, 145.46, 145.46, 142.72), EPS);
        assertEquals(145.46, RiverPieces.stepWater(145.46, 145.46, 145.46, 147.0), EPS);
        assertEquals(143.0, RiverPieces.stepWater(150.0, 140.0, 146.0, 144.0), EPS);
        assertEquals(141.0, RiverPieces.stepWater(141.0, 145.0, 146.0, 150.0), EPS);
    }

    @Test
    void aWayOutStandsAtMostABlockOverItsLake() {
        // The river it joins at or under a block over the lake: held as it was (the -3773,9168 way at 146.14).
        assertEquals(CHANNEL, RiverPieces.wayOutHeld(CHANNEL, LAKE), 0.0);
        // A river standing higher (a lower lake backed up over the lip, 147.3): the backwater alone held the way at 147.3
        // beside the lake's top block 145, two blocks of water over it; now a block over the lake at most.
        double[] rims = {146.46, 146.46, 147.0, 147.0, 147.0};
        double[] qw = {LAKE, LAKE, LAKE, LAKE, LAKE};
        RiverPieces.holdBack(qw, rims, 4, 147.3);
        assertEquals(147, (int) Math.floor(qw[0]));
        double held = RiverPieces.wayOutHeld(147.3, LAKE);
        assertEquals(LAKE + 1.0, held, EPS);
        double[] capped = {LAKE, LAKE, LAKE, LAKE, LAKE};
        RiverPieces.holdBack(capped, rims, 4, held);
        for (double w : capped) {
            assertEquals(LAKE + 1.0, w, EPS);
            assertTrue((int) Math.floor(w) - (int) Math.floor(LAKE) <= 1, "over the lake: " + w);
        }
    }

    @Test
    void noFinePointsForAWayOut() {
        // The donor lake is not the way's holds: it is laid on the points it was.
        assertEquals(1, RiverPieces.fineFor(null, null, false));
    }
}
