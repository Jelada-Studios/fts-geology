// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The rough answer a player gets: the point of the compass and the rounded distance. */
class RoughBearingTest {

    @Test
    void theFourCardinalPointsFollowTheGame() {
        // North is negative Z, east positive X.
        assertEquals("north", RoughBearing.pointName(0, -100));
        assertEquals("east", RoughBearing.pointName(100, 0));
        assertEquals("south", RoughBearing.pointName(0, 100));
        assertEquals("west", RoughBearing.pointName(-100, 0));
    }

    @Test
    void theDiagonals() {
        assertEquals("north_east", RoughBearing.pointName(100, -100));
        assertEquals("south_east", RoughBearing.pointName(100, 100));
        assertEquals("south_west", RoughBearing.pointName(-100, 100));
        assertEquals("north_west", RoughBearing.pointName(-100, -100));
    }

    @Test
    void aPointCoversFortyFiveDegrees() {
        // 20 degrees east of north is still north; 25 degrees is north-east.
        assertEquals("north", RoughBearing.pointName((int) Math.round(1000 * Math.sin(Math.toRadians(20))),
                (int) -Math.round(1000 * Math.cos(Math.toRadians(20)))));
        assertEquals("north_east", RoughBearing.pointName((int) Math.round(1000 * Math.sin(Math.toRadians(25))),
                (int) -Math.round(1000 * Math.cos(Math.toRadians(25)))));
        // 340 degrees is north, 335 north-west.
        assertEquals("north", RoughBearing.pointName((int) Math.round(1000 * Math.sin(Math.toRadians(340))),
                (int) -Math.round(1000 * Math.cos(Math.toRadians(340)))));
        assertEquals("north_west", RoughBearing.pointName((int) Math.round(1000 * Math.sin(Math.toRadians(335))),
                (int) -Math.round(1000 * Math.cos(Math.toRadians(335)))));
    }

    @Test
    void everyBearingHasOnePoint() {
        for (int deg = 0; deg < 360; deg++) {
            int p = RoughBearing.point((int) Math.round(10000 * Math.sin(Math.toRadians(deg))),
                    (int) -Math.round(10000 * Math.cos(Math.toRadians(deg))));
            assertTrue(p >= 0 && p < 8, "degree " + deg);
            assertEquals(Math.floorMod((int) Math.floor((deg + 22.5) / 45.0), 8), p, "degree " + deg);
        }
        assertEquals(0, RoughBearing.point(0, 0));
    }

    @Test
    void distancesAreRoundedAsSpoken() {
        assertEquals(3200, RoughBearing.rounded(3187));
        assertEquals(3200, RoughBearing.rounded(3150));
        assertEquals(450, RoughBearing.rounded(437));
        assertEquals(1000, RoughBearing.rounded(999));
        assertEquals(12500, RoughBearing.rounded(12345));
        assertEquals(21000, RoughBearing.rounded(20800));
        assertEquals(50, RoughBearing.rounded(60));
        assertEquals(50, RoughBearing.rounded(10));
        assertEquals(3200, RoughBearing.rounded(-3187));
    }

    @Test
    void closeByHasNoDirection() {
        assertTrue(RoughBearing.near(0));
        assertTrue(RoughBearing.near(49));
        assertFalse(RoughBearing.near(50));
    }

    @Test
    void sixteenPointsForAFarPlace() {
        assertEquals("north", RoughBearing.fineName(0, 0));
        assertEquals("north", RoughBearing.fineName(0, -100));
        assertEquals("north_north_east", RoughBearing.fineName(38, -92));
        assertEquals("east", RoughBearing.fineName(100, 0));
        assertEquals("south", RoughBearing.fineName(0, 100));
        assertEquals("south", RoughBearing.fineName(-1, 100));
        assertEquals("west", RoughBearing.fineName(-100, 0));
        assertEquals("west_north_west", RoughBearing.fineName(-92, -38));
        assertEquals("north_north_west", RoughBearing.fineName(-38, -92));
        assertEquals("north", RoughBearing.fineName(-1, -100));
    }
}
