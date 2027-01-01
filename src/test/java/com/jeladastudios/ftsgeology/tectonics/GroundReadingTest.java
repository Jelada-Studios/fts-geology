// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.tectonics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which line the fault's clocks go by, against the boundary the compass names. */
class GroundReadingTest {

    private static PlateSample sample(long plate, long neighbour, double convergence, double shear) {
        return new PlateSample(plate, PlateKind.CONTINENTAL, 0, 0, neighbour, PlateKind.CONTINENTAL, FaultType.DIVERGENT,
                100, convergence, shear, 1, 0, 0.5, 0, 0);
    }

    private static boolean same(PlateSample here, PlateSample boundary) {
        return new GroundReading(here, boundary, GroundReading.Setting.RIFT).clocksOnBoundary();
    }

    @Test
    void oneLineFromEitherSide() {
        assertTrue(same(sample(1, 2, -0.5, 0), sample(1, 2, -0.5, 0)));
        assertTrue(same(sample(2, 1, -0.5, 0), sample(1, 2, -0.5, 0)));
    }

    @Test
    void anotherPairIsAnotherLine() {
        assertFalse(same(sample(1, 3, -0.5, 0), sample(1, 2, -0.5, 0)));
        assertFalse(same(sample(4, 5, -0.5, 0), sample(1, 2, -0.5, 0)));
    }

    @Test
    void aMountainsFaultBorrowsTheIdsButIsNoRift() {
        assertFalse(same(sample(1, 2, 0.3, 0.05), sample(1, 2, -0.5, 0)));
    }

    @Test
    void theColumnsOwnReadingIsItsOwnLine() {
        PlateSample s = sample(1, 2, 0.3, 0);
        assertTrue(same(s, s));
    }
}
