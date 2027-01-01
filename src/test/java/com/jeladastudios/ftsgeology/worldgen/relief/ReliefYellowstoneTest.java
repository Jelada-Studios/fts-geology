// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ReliefYellowstoneTest {

    @Test
    void ringIsOneAtTheWall() {
        for (int k = 0; k < 64; k++) {
            double a = Math.PI * 2 * k / 64;
            double u = Math.cos(a) * ReliefYellowstone.HALF_LONG, v = Math.sin(a) * ReliefYellowstone.HALF_ACROSS;
            double e = ReliefYellowstone.ring(u, v);
            assertTrue(e > 0.93 && e < 1.07, "ring " + e + " at " + k);
            assertTrue(ReliefYellowstone.ring(u * 0.5, v * 0.5) < 0.55);
        }
    }

    @Test
    void wallIsHighNorthEastAndLowSouthWest() {
        double ne = ReliefYellowstone.wall(Math.toRadians(-55)), sw = ReliefYellowstone.wall(Math.toRadians(125));
        assertTrue(ne > 400 && sw < 160, ne + " " + sw);
        for (int k = 0; k < 360; k++) assertTrue(ReliefYellowstone.wall(Math.toRadians(k)) > 60);
    }

    @Test
    void theRiverReachesTheWallsFootPastTheLake() {
        double along = ReliefYellowstone.wallAlong();
        assertTrue(along > 600 && along < 1_400, "wall at " + along);
        assertTrue(ReliefYellowstone.lake(290, 500) < 0.1);
        assertTrue(ReliefYellowstone.outline(290, 170) > -3 && ReliefYellowstone.outline(290, 170) < 3, "outlet on the shore");
        assertTrue(ReliefYellowstone.lake(0, 0) > 1.5);
    }

    @Test
    void namedPlacesStandWhereTheyAreDrawn() {
        assertEquals(7, ReliefYellowstone.PLACES.length);
        assertEquals("upper_falls", ReliefYellowstone.PLACES[ReliefYellowstone.FIRST_RIVER_PLACE]);
        double end = 4_000;
        // The three spots are the spots themselves: the two springs on the caldera's floor, Mammoth out past its ring.
        for (int which = ReliefYellowstone.OLD_FAITHFUL; which <= ReliefYellowstone.MAMMOTH; which++) {
            double[] p = ReliefYellowstone.placeLocal(which, end);
            assertTrue(Double.isNaN(p[2]));
            double e = ReliefYellowstone.ring(p[0], p[1]);
            assertTrue(which == ReliefYellowstone.MAMMOTH ? e > 1.0 : e < 0.9, "spot " + which + " ring " + e);
        }
        // The lake's middle lies well inside its shore, and off its islands.
        double[] lake = ReliefYellowstone.placeLocal(3, end);
        assertTrue(ReliefYellowstone.outline(lake[0], lake[1]) < -100, "lake middle " + ReliefYellowstone.outline(lake[0], lake[1]));
    }

    @Test
    void theFallsPlacesAreTheirLips() {
        double end = 4_000;
        double[] upper = ReliefYellowstone.placeLocal(ReliefYellowstone.FIRST_RIVER_PLACE, end);
        double[] lower = ReliefYellowstone.placeLocal(ReliefYellowstone.FIRST_RIVER_PLACE + 1, end);
        double[] canyon = ReliefYellowstone.placeLocal(ReliefYellowstone.FIRST_RIVER_PLACE + 2, end);
        assertTrue(upper[2] < lower[2] && lower[2] < canyon[2]);
        // Both lips past the wall's foot.
        assertTrue(ReliefYellowstone.ring(upper[0], upper[1]) >= 0.95, "upper lip ring " + ReliefYellowstone.ring(upper[0], upper[1]));
        // The river's level drops by the fall's height just past each lip, and hardly at all just before it.
        double dropUpper = ReliefYellowstone.designedOverFloor(upper[2] - 1) - ReliefYellowstone.designedOverFloor(upper[2] + 1);
        double dropLower = ReliefYellowstone.designedOverFloor(lower[2] - 1) - ReliefYellowstone.designedOverFloor(lower[2] + 1);
        assertEquals(50, dropUpper, 1);
        assertEquals(120, dropLower, 1);
        double before = ReliefYellowstone.designedOverFloor(upper[2] - 5) - ReliefYellowstone.designedOverFloor(upper[2] - 1);
        assertTrue(before < 1, "before the lip " + before);
    }

    @Test
    void theCanyonPlaceIsBelowTheFallsAndShortOfTheMouth() {
        double lip = ReliefYellowstone.fallLip(false);
        assertEquals(lip + ReliefYellowstone.CANYON_PLACE, ReliefYellowstone.canyonAlong(lip + 5_000), 1e-9);
        assertEquals(lip + 200, ReliefYellowstone.canyonAlong(lip + 400), 1e-9);
        assertEquals(lip, ReliefYellowstone.canyonAlong(lip - 100), 1e-9);
        double[] line = {1, 2, 3, 4, Double.NaN, Double.NaN};
        assertEquals(3 * 32, ReliefYellowstone.canyonEnd(line), 1e-9);
    }
}
