// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.tectonics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShownBoundaryTest {

    private static final double E = 1e-9;

    /** A straight line x = 100 seen from x = 40: the distance falls one block a block towards it. */
    @Test
    void anUnbentLineGivesItsOwnWayAndDistance() {
        double h = 24;
        double[] n = ShownBoundary.fromSlope(60 - h, 60 + h, 60, 60, h, 60, 0, 1);
        assertEquals(-1.0, n[0], E, "away from the line is west");
        assertEquals(0.0, n[1], E);
        assertEquals(60.0, n[2], E);
    }

    /** Bent coordinates that stretch the distance twofold and turn it: the slope gives the line where it lies. */
    @Test
    void aBentLineGivesTheWayItTrulyLies() {
        double h = 24;
        // A distance that grows 1.2 a block east and 1.6 a block south: the line runs square to (0.6, 0.8), 2 blocks
        // of distance to the block, so a reading of 100 is 50 blocks off.
        double d = 100;
        double[] n = ShownBoundary.fromSlope(d + 1.2 * h, d - 1.2 * h, d + 1.6 * h, d - 1.6 * h, h, d, 1, 0);
        assertEquals(0.6, n[0], E);
        assertEquals(0.8, n[1], E);
        assertEquals(50.0, n[2], E);
    }

    /** Readings that do not make one line's slope keep the model's own way and distance. */
    @Test
    void anUnreadableSlopeFallsBack() {
        double[] flat = ShownBoundary.fromSlope(50, 50, 50, 50, 24, 50, 0, -2);
        assertArrayEquals(new double[]{0.0, -1.0, 50.0}, flat, E);
        double[] steep = ShownBoundary.fromSlope(500, -500, 0, 0, 24, 50, 3, 4);
        assertArrayEquals(new double[]{0.6, 0.8, 50.0}, steep, E);
        double[] none = ShownBoundary.fromSlope(Double.NaN, 0, 0, 0, 24, 50, 0, 0);
        assertArrayEquals(new double[]{1.0, 0.0, 50.0}, none, E);
    }

    /** Across the line the distance counts below zero, so the slope runs on through it. */
    @Test
    void theSlopeRunsThroughTheLine() {
        double h = 24;
        double[] n = ShownBoundary.fromSlope(h, -h, 0, 0, h, 0, 0, 1);
        assertEquals(1.0, n[0], E);
        assertEquals(0.0, n[2], E);
    }
}
