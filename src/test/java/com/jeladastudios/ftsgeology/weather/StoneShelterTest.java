// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.weather;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The stone house's look round on a made-up grid of cells, and its small sums. */
class StoneShelterTest {

    /** A grid of cells relative to the feet; unset cells are open. Counts its reads. */
    private static final class Grid implements StoneShelter.Cells {
        final Map<Long, Integer> cells = new HashMap<>();
        int reads;

        static long key(int x, int y, int z) {
            return ((long) (x + 1000) << 40) | ((long) (y + 1000) << 20) | (z + 1000);
        }

        void set(int x, int y, int z, int c) {
            if (c == StoneShelter.OPEN) cells.remove(key(x, y, z));
            else cells.put(key(x, y, z), c);
        }

        /** A hollow box from (x0,y0,z0) to (x1,y1,z1), its walls and floor of one kind and its roof (y1) of another. */
        void box(int x0, int y0, int z0, int x1, int y1, int z1, int walls, int roof) {
            for (int x = x0; x <= x1; x++)
                for (int y = y0; y <= y1; y++)
                    for (int z = z0; z <= z1; z++) {
                        boolean shell = x == x0 || x == x1 || y == y0 || y == y1 || z == z0 || z == z1;
                        if (shell) set(x, y, z, y == y1 ? roof : walls);
                    }
        }

        @Override
        public int at(int dx, int dy, int dz) {
            reads++;
            return cells.getOrDefault(key(dx, dy, dz), StoneShelter.OPEN);
        }
    }

    /** A room 5 by 5 by 3 inside with the player's feet in the middle of its floor, as /fill ... hollow makes it. */
    private static Grid room(int walls, int roof) {
        Grid g = new Grid();
        g.box(-3, -1, -3, 3, 3, 3, walls, roof);
        return g;
    }

    @Test
    void stepsTowardNeutral() {
        assertEquals(1, StoneShelter.towardNeutral(0));
        assertEquals(2, StoneShelter.towardNeutral(1));
        assertEquals(2, StoneShelter.towardNeutral(2));
        assertEquals(2, StoneShelter.towardNeutral(3));
        assertEquals(3, StoneShelter.towardNeutral(4));
    }

    @Test
    void hysteresisKeepsOneGraceLook() {
        assertEquals(1, StoneShelter.next(0, true));
        assertEquals(2, StoneShelter.next(1, false));
        assertEquals(0, StoneShelter.next(2, false));
        assertEquals(1, StoneShelter.next(2, true));
        assertEquals(0, StoneShelter.next(0, false));
    }

    @Test
    void levelNamesMustMatch() {
        assertTrue(StoneShelter.levelsAsExpected(new String[]{"ICY", "COLD", "NEUTRAL", "WARM", "HOT"}));
        assertFalse(StoneShelter.levelsAsExpected(new String[]{"COLD", "ICY", "NEUTRAL", "WARM", "HOT"}));
        assertFalse(StoneShelter.levelsAsExpected(new String[]{"ICY", "COLD", "NEUTRAL", "WARM"}));
        assertFalse(StoneShelter.levelsAsExpected(null));
    }

    @Test
    void colderStopsAtIcy() {
        assertEquals(1, StoneShelter.colder(2, 1));
        assertEquals(0, StoneShelter.colder(2, 2));
        assertEquals(0, StoneShelter.colder(1, 2));
        assertEquals(0, StoneShelter.colder(0, 1));
        assertEquals(2, StoneShelter.colder(4, 2));
        assertEquals(3, StoneShelter.colder(3, 0));
        assertEquals(3, StoneShelter.colder(3, -1));
    }

    @Test
    void winterStepsPerSevenDegreesTwoAtMost() {
        assertEquals(0, StoneShelter.winterSteps(0, 7));
        assertEquals(0, StoneShelter.winterSteps(6.99, 7));
        assertEquals(1, StoneShelter.winterSteps(7, 7));
        assertEquals(1, StoneShelter.winterSteps(13.9, 7));
        assertEquals(2, StoneShelter.winterSteps(14, 7));
        assertEquals(2, StoneShelter.winterSteps(40, 7));
        assertEquals(0, StoneShelter.winterSteps(Double.NaN, 7));
        assertEquals(0, StoneShelter.winterSteps(-5, 7));
        assertEquals(0, StoneShelter.winterSteps(10, 0));
        assertEquals(0, StoneShelter.winterSteps(10, Double.NaN));
        assertEquals(2, StoneShelter.winterSteps(Double.POSITIVE_INFINITY, 7));
    }

    @Test
    void winterStepsAtTheDefaultWinter() {
        // 18 C at the caldera, 2.5 C far off, falling off over 16000 blocks (WinterClimate.cooling).
        java.util.function.DoubleUnaryOperator cold = d -> 2.5 + 15.5 * Math.exp(-d / 16000);
        assertEquals(2, StoneShelter.winterSteps(cold.applyAsDouble(0), 7));
        assertEquals(2, StoneShelter.winterSteps(cold.applyAsDouble(4700), 7));
        assertEquals(1, StoneShelter.winterSteps(cold.applyAsDouble(4900), 7));
        assertEquals(1, StoneShelter.winterSteps(cold.applyAsDouble(19700), 7));
        assertEquals(0, StoneShelter.winterSteps(cold.applyAsDouble(19900), 7));
        assertEquals(0, StoneShelter.winterSteps(cold.applyAsDouble(100000), 7));
    }

    @Test
    void deepGroundIsBelowTheAltitudeAndUnderTheSurface() {
        assertTrue(StoneShelter.deep(30, 50, 70));
        assertTrue(StoneShelter.deep(50, 50, 70));
        assertFalse(StoneShelter.deep(51, 50, 70));
        // On the ground below the altitude: the surface is the block above the ground, so feet at surface - 1 is open.
        assertFalse(StoneShelter.deep(40, 50, 41));
        assertFalse(StoneShelter.deep(40, 50, 40));
        assertTrue(StoneShelter.deep(40, 50, 42));
    }

    @Test
    void diagonalReach() {
        assertEquals(6, StoneShelter.diagonalReach(8));
        assertEquals(3, StoneShelter.diagonalReach(4));
        assertEquals(11, StoneShelter.diagonalReach(16));
    }

    @Test
    void allStoneRoomEases() {
        StoneShelter.Tally t = StoneShelter.look(room(StoneShelter.STONE, StoneShelter.STONE), 8, true);
        assertTrue(t.enclosed());
        assertEquals(5, t.roofRays());
        assertEquals(16, t.wallRays());
        assertEquals(21, t.closed());
        assertEquals(1.0, t.share(), 1e-9);
        assertTrue(t.eases(0.6));
    }

    @Test
    void stoneWallsPlankRoofEases() {
        StoneShelter.Tally t = StoneShelter.look(room(StoneShelter.STONE, StoneShelter.WALL), 8, true);
        assertEquals(16, t.stone());
        assertEquals(21, t.closed());
        assertTrue(t.eases(0.6));
    }

    @Test
    void plankWallsStoneRoofDoesNot() {
        StoneShelter.Tally t = StoneShelter.look(room(StoneShelter.WALL, StoneShelter.STONE), 8, true);
        assertTrue(t.enclosed());
        assertEquals(5, t.stone());
        assertFalse(t.eases(0.6));
    }

    @Test
    void oneDoorwayStaysClosedAWindowMoreDoesNot() {
        Grid g = room(StoneShelter.STONE, StoneShelter.STONE);
        g.set(0, 0, -3, StoneShelter.OPEN);
        g.set(0, 1, -3, StoneShelter.OPEN);
        StoneShelter.Tally t = StoneShelter.look(g, 8, true);
        assertEquals(14, t.wallClosed());
        assertTrue(t.enclosed());
        assertTrue(t.eases(0.6));
        g.set(-3, 1, 0, StoneShelter.OPEN);
        assertFalse(StoneShelter.look(g, 8, true).enclosed());
        // A shut wooden door in the doorway is wall, not stone.
        g.set(-3, 1, 0, StoneShelter.STONE);
        g.set(0, 0, -3, StoneShelter.WALL);
        g.set(0, 1, -3, StoneShelter.WALL);
        t = StoneShelter.look(g, 8, true);
        assertEquals(19, t.stone());
        assertEquals(21, t.closed());
    }

    @Test
    void noRoofIsNotClosed() {
        Grid g = room(StoneShelter.STONE, StoneShelter.OPEN);
        StoneShelter.Tally t = StoneShelter.look(g, 8, true);
        assertFalse(t.centreRoof());
        assertFalse(t.enclosed());
    }

    @Test
    void wallsBeyondTheReachAreGaps() {
        Grid g = new Grid();
        g.box(-10, -1, -10, 10, 3, 10, StoneShelter.STONE, StoneShelter.STONE);
        StoneShelter.Tally t = StoneShelter.look(g, 8, true);
        assertTrue(t.centreRoof());
        assertFalse(t.enclosed());
    }

    @Test
    void diagonalStopsAtACornerOfTwoBlocks() {
        Grid g = new Grid();
        g.set(1, 0, 0, StoneShelter.STONE);
        g.set(0, 0, 1, StoneShelter.STONE);
        StoneShelter.Tally both = StoneShelter.look(g, 8, true);
        // The north-east ray at the feet stops at the corner; straight east and south hit too: three hits, all stone.
        assertEquals(3, both.wallClosed());
        assertEquals(3, both.stone());
        g.set(0, 0, 1, StoneShelter.OPEN);
        StoneShelter.Tally one = StoneShelter.look(g, 8, true);
        // Now only the straight east ray hits; the diagonal goes on through (1,1).
        assertEquals(1, one.wallClosed());
    }

    @Test
    void cappedShaftCountsOneRoofRay() {
        Grid g = new Grid();
        for (int y = -1; y <= 2; y++)
            for (int x = -1; x <= 1; x++)
                for (int z = -1; z <= 1; z++)
                    if (x != 0 || z != 0 || y == -1 || y == 2) g.set(x, y, z, StoneShelter.STONE);
        StoneShelter.Tally t = StoneShelter.look(g, 8, true);
        assertEquals(1, t.roofRays());
        assertEquals(16, t.wallRays());
        assertTrue(t.enclosed());
        assertEquals(1.0, t.share(), 1e-9);
    }

    @Test
    void openSkyStopsAfterOneRay() {
        Grid g = new Grid();
        StoneShelter.Tally t = StoneShelter.look(g, 8, false);
        assertFalse(t.enclosed());
        assertEquals(9, g.reads);
        Grid full = new Grid();
        StoneShelter.look(full, 8, true);
        // 5 roof rays of 9, 8 straight walls of 8, 8 diagonals of 6 steps at 3 reads each.
        assertEquals(5 * 9 + 8 * 8 + 8 * 6 * 3, full.reads);
    }

    @Test
    void earlyStopAfterThreeWallGaps() {
        Grid g = room(StoneShelter.STONE, StoneShelter.STONE);
        for (int y = 0; y <= 1; y++) {
            g.set(3, y, 0, StoneShelter.OPEN);
            g.set(-3, y, 0, StoneShelter.OPEN);
        }
        StoneShelter.Tally t = StoneShelter.look(g, 8, false);
        assertFalse(t.enclosed());
        assertTrue(t.wallRays() < 16);
    }

    @Test
    void crawlSpaceRoofIsTheHeadCell() {
        Grid g = room(StoneShelter.STONE, StoneShelter.STONE);
        g.set(0, 1, 0, StoneShelter.STONE);
        StoneShelter.Tally t = StoneShelter.look(g, 8, true);
        assertTrue(t.centreRoof());
        assertEquals(5, t.roofRays());
        assertEquals(5, t.roofClosed());
        assertTrue(t.eases(0.6));
    }
}
