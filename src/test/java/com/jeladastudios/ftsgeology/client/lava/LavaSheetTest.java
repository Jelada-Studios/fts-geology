// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The geometry of the lava sheet over stepped ground (round 306): corners by level, step walls and edge faces. */
class LavaSheetTest {

    private static final double NAN = Double.NaN;

    @Test
    void onFlatGroundACornerIsTheMeanOfAll() {
        assertEquals(10.25, LavaSheet.corner(10.0, 10.0, 10.5, 10.25, 10.25, LavaSheet.STEP), 1e-12);
        // Columns out of the flow are left out.
        assertEquals(10.25, LavaSheet.corner(10.0, 10.0, 10.5, NAN, NAN, LavaSheet.STEP), 1e-12);
    }

    @Test
    void aCornerNeverAveragesAcrossAStep() {
        // A thin sheet on a staircase: two columns a block below the other two.
        double lowA = 9.2, lowB = 9.25, highA = 10.2, highB = 10.3;
        assertEquals((lowA + lowB) / 2, LavaSheet.corner(lowA, lowA, lowB, highA, highB, LavaSheet.STEP), 1e-12);
        assertEquals((highA + highB) / 2, LavaSheet.corner(highA, lowA, lowB, highA, highB, LavaSheet.STEP), 1e-12);
        // Alone on its level: its own height, a flat top.
        assertEquals(12.0, LavaSheet.corner(12.0, 12.0, 11.0, 10.0, NAN, LavaSheet.STEP), 1e-12);
    }

    @Test
    void aSheetWithinTheStepStaysSmooth() {
        // Thick lava over a step: the surfaces differ by under half a block, so the slope is kept.
        assertEquals(10.2, LavaSheet.corner(10.0, 10.0, 10.4, 10.0, 10.4, LavaSheet.STEP), 1e-12);
    }

    private static boolean[] grid(int n, String rows) {
        // rows: (n+2) lines of (n+2) characters, ring included, '#' set.
        String[] r = rows.trim().split("\\s+");
        boolean[] g = new boolean[(n + 2) * (n + 2)];
        for (int z = -1; z <= n; z++) for (int x = -1; x <= n; x++) g[LavaSheet.at(n, x, z)] = r[z + 1].charAt(x + 1) == '#';
        return g;
    }

    @Test
    void aBlockAloneHasFourOpenSides() {
        int[] out = new int[5 * LavaSheet.most(1)];
        int n = LavaSheet.faces(grid(1, "... .#. ..."), 1, out);
        assertEquals(4, n);
        for (int f = 0; f < n; f++) {
            assertEquals(LavaSheet.OPEN, out[5 * f + 4]);
            assertEquals(0, out[5 * f + 2]);
            assertEquals(1, out[5 * f + 3]);
        }
        // West at x 0, east at x 1, north at z 0, south at z 1.
        assertArrayEquals(new int[] {LavaSheet.WEST, 0, 0, 1, 0}, java.util.Arrays.copyOfRange(out, 0, 5));
        assertArrayEquals(new int[] {LavaSheet.EAST, 1, 0, 1, 0}, java.util.Arrays.copyOfRange(out, 5, 10));
        assertArrayEquals(new int[] {LavaSheet.NORTH, 0, 0, 1, 0}, java.util.Arrays.copyOfRange(out, 10, 15));
        assertArrayEquals(new int[] {LavaSheet.SOUTH, 1, 0, 1, 0}, java.util.Arrays.copyOfRange(out, 15, 20));
    }

    @Test
    void aBlockAmongLavaHasFourSharedSides() {
        int[] out = new int[5 * LavaSheet.most(1)];
        int n = LavaSheet.faces(grid(1, ".#. ### .#."), 1, out);
        assertEquals(4, n);
        for (int f = 0; f < n; f++) assertEquals(LavaSheet.SHARED, out[5 * f + 4]);
    }

    @Test
    void anEdgeAcrossABlockIsOneRunOfFaces() {
        // The west half of a 4-cell block is set, lava to the west, air elsewhere: the cut runs north to south as one
        // open face at x 2; the west border is one shared face; north and south sides are open, a run of two cells.
        String g = """
                ......
                ###...
                ###...
                ###...
                ###...
                ......
                """;
        int[] out = new int[5 * LavaSheet.most(4)];
        int n = LavaSheet.faces(grid(4, g), 4, out);
        int open = 0, shared = 0;
        for (int f = 0; f < n; f++) {
            int o = 5 * f;
            if (out[o + 4] == LavaSheet.SHARED) {
                shared++;
                assertArrayEquals(new int[] {LavaSheet.WEST, 0, 0, 4}, java.util.Arrays.copyOfRange(out, o, o + 4));
            } else {
                open++;
                if (out[o] == LavaSheet.EAST) assertArrayEquals(new int[] {LavaSheet.EAST, 2, 0, 4}, java.util.Arrays.copyOfRange(out, o, o + 4));
                if (out[o] == LavaSheet.NORTH) assertArrayEquals(new int[] {LavaSheet.NORTH, 0, 0, 2}, java.util.Arrays.copyOfRange(out, o, o + 4));
                if (out[o] == LavaSheet.SOUTH) assertArrayEquals(new int[] {LavaSheet.SOUTH, 4, 0, 2}, java.util.Arrays.copyOfRange(out, o, o + 4));
                assertNotEquals(LavaSheet.WEST, out[o]);
            }
        }
        assertEquals(1, shared);
        assertEquals(3, open);
    }

    @Test
    void aRaggedEdgeGivesAFaceOnEveryStepOfIt() {
        // A staircase cut: every row one cell longer. Each row's end is an open face of one cell.
        String g = """
                ......
                .#....
                .##...
                .###..
                .####.
                ......
                """;
        int[] out = new int[5 * LavaSheet.most(4)];
        int n = LavaSheet.faces(grid(4, g), 4, out);
        int east = 0, cells = 0;
        for (int f = 0; f < n; f++) {
            int o = 5 * f;
            assertEquals(LavaSheet.OPEN, out[o + 4]);
            cells += out[o + 3] - out[o + 2];
            if (out[o] == LavaSheet.EAST) east++;
        }
        assertEquals(4, east);
        // The perimeter of the staircase, in cell sides: 4 west, 4 south, and 4 + 4 on the stepped side.
        assertEquals(16, cells);
    }

    @Test
    void theHigherSheetDrawsTheStepWallOnce() {
        assertTrue(LavaSheet.ownsWall(10.2, 10.2, 9.2, 9.2, false));
        assertFalse(LavaSheet.ownsWall(9.2, 9.2, 10.2, 10.2, true));
        // Level: no wall.
        assertFalse(LavaSheet.ownsWall(10, 10, 10, 10, true));
        // Crossing along the edge, even on the whole: the side given the tie, and only it.
        assertTrue(LavaSheet.ownsWall(10.5, 10.0, 10.0, 10.5, true));
        assertFalse(LavaSheet.ownsWall(10.0, 10.5, 10.5, 10.0, false));
    }

    @Test
    void aStepWallStopsAtTheHigherSheetsOwnGround() {
        // A thin sheet on a tread at 10 over a sheet at the foot of a three-block step: only its own lava is wall.
        assertEquals(10.0, LavaSheet.wallFoot(7.3, 10.0), 1e-12);
        // Lava at the foot standing over the tread: the wall is lava on lava, from the lower surface.
        assertEquals(10.4, LavaSheet.wallFoot(10.4, 10.0), 1e-12);
        // Round 378: a sliver of riser under the sheet's ground (a lake's shore) is coated down to the lower sheet.
        assertEquals(9.7, LavaSheet.wallFoot(9.7, 10.0), 1e-12);
        assertEquals(9.5, LavaSheet.wallFoot(9.5, 10.0), 1e-12);
        // Between half a block and a block the wall comes part of the way down, so the strip fades, not pops.
        assertEquals(10.0 - 0.8 * 0.6, LavaSheet.wallFoot(9.4, 10.0), 1e-12);
        assertEquals(10.0 - 0.5 * 0.75, LavaSheet.wallFoot(9.25, 10.0), 1e-12);
        assertEquals(10.0, LavaSheet.wallFoot(9.0, 10.0), 1e-12);
        assertTrue(LavaSheet.wallFoot(9.49, 10.0) - LavaSheet.wallFoot(9.51, 10.0) < 0.05);
    }

    @Test
    void aSideOverADropIsALip() {
        assertTrue(LavaSheet.overDrop(7.3, 8.0, 10.0));
        // A one-block step is a stair, not a drop; one end short of the drop is no lip.
        assertFalse(LavaSheet.overDrop(9.0, 9.0, 10.0));
        assertFalse(LavaSheet.overDrop(7.0, 8.5, 10.0));
        // Nothing known beyond: no lip.
        assertFalse(LavaSheet.overDrop(NAN, NAN, 10.0));
    }

    @Test
    void lavaPoursOnlyOverTheSidesItRunsTowards() {
        int fast = 8;
        // Running east (0): over the east side only.
        assertTrue(LavaSheet.pours(0 << 4 | fast, LavaSheet.EAST));
        assertFalse(LavaSheet.pours(0 << 4 | fast, LavaSheet.WEST));
        assertFalse(LavaSheet.pours(0 << 4 | fast, LavaSheet.NORTH));
        assertFalse(LavaSheet.pours(0 << 4 | fast, LavaSheet.SOUTH));
        // Running south-east (2): over both sides it faces.
        assertTrue(LavaSheet.pours(2 << 4 | fast, LavaSheet.EAST));
        assertTrue(LavaSheet.pours(2 << 4 | fast, LavaSheet.SOUTH));
        assertFalse(LavaSheet.pours(2 << 4 | fast, LavaSheet.NORTH));
        // Running north (12).
        assertTrue(LavaSheet.pours(12 << 4 | fast, LavaSheet.NORTH));
        // Still lava pours nowhere.
        assertFalse(LavaSheet.pours(0, LavaSheet.EAST));
    }

    @Test
    void aFallNeedsTheSurfaceBeyondUnderTheGround() {
        assertTrue(LavaSheet.fallDrop(9.25, 9.25, 10.0));
        assertTrue(LavaSheet.fallDrop(10.0, 9.5, 10.0));
        assertFalse(LavaSheet.fallDrop(9.8, 9.9, 10.0));
        assertFalse(LavaSheet.fallDrop(NAN, NAN, 10.0));
    }

    @Test
    void wallsAreShadedAsTheGamesBlockSides() {
        assertEquals(0.6f, LavaSheet.shade(true), 1e-6);
        assertEquals(0.8f, LavaSheet.shade(false), 1e-6);
        // Every wall darker than the top, so that a coated staircase shows its steps.
        assertTrue(LavaSheet.shade(true) < 1f && LavaSheet.shade(false) < 1f);
        assertEquals(0x996633, LavaSheet.shaded(0xFFAA55, 0.6f));
        assertEquals(0xCC8844, LavaSheet.shaded(0xFFAA55, 0.8f));
        assertEquals(0xFFAA55, LavaSheet.shaded(0xFFAA55, 1f));
        assertEquals(0, LavaSheet.shaded(0x000000, 0.6f));
    }
}
