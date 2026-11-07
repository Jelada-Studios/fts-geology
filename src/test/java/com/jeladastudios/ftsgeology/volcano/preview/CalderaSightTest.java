package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The line-of-sight test that hides the caldera's bomb smoke behind hills, and the coarse ground it reads. */
class CalderaSightTest {

    /** Flat ground at 70 with a ridge along z, its top at 200 at x 1050, its flanks 250 blocks wide. */
    private static final CalderaSight.Ground RIDGE = (x, z) -> 70 + 130 * Math.max(0, 1 - Math.abs(x - 1_050) / 250);

    @Test
    void ridgeHidesWhatIsLowBehindIt() {
        // The eye on the ground at 0; a puff low over the ground beyond the ridge, and one high over it.
        assertEquals(0f, CalderaSight.visibility(RIDGE, 260, 0, 72, 0, 2_500, 100, 0, 16));
        assertEquals(1f, CalderaSight.visibility(RIDGE, 260, 0, 72, 0, 2_500, 900, 0, 16), 0.01f);
        // Before the ridge, in sight.
        assertEquals(1f, CalderaSight.visibility(RIDGE, 260, 0, 72, 0, 700, 95, 0, 16), 0.01f);
        // Over flat ground a couple of kilometres off, some way up.
        CalderaSight.Ground flat = (x, z) -> 70;
        assertEquals(1f, CalderaSight.visibility(flat, 80, 0, 72, 0, 0, 95, 2_000, 16), 0.01f);
    }

    @Test
    void grazingTheRidgeFadesPartly() {
        // A line just under the ridge's top: neither wholly in sight nor wholly hidden; a little higher, more.
        double touch = 72 + (200 - 72) * 2_100 / 1_050.0;
        float lower = CalderaSight.visibility(RIDGE, 260, 0, 72, 0, 2_100, touch - 6, 0, 16);
        assertTrue(lower > 0 && lower < 1, "grazing " + lower);
        float v = CalderaSight.visibility(RIDGE, 260, 0, 72, 0, 2_100, touch + 6, 0, 16);
        assertTrue(lower < v, lower + " should be less than " + v);
        assertEquals(0f, CalderaSight.visibility(RIDGE, 260, 0, 72, 0, 2_100, touch - 60, 0, 16));
    }

    @Test
    void unknownGroundHidesNothing() {
        CalderaSight.Ground none = (x, z) -> Double.NaN;
        assertEquals(1f, CalderaSight.visibility(none, 1_000, 0, 72, 0, 3_000, 0, 0, 16), 0.0f);
    }

    @Test
    void groundUnderThePointDoesNotHideIt() {
        // A strike on a slope rising away from the viewer: the slope at the point is not in the way.
        CalderaSight.Ground slope = (x, z) -> 70 + Math.max(0, x - 500) * 0.1;
        assertTrue(CalderaSight.visibility(slope, 400, 0, 72, 0, 1_500, 180, 0, 16) > 0.9f);
    }

    @Test
    void gridReadsItsHeightsAndBlendsBetween() {
        int cells = 4, cell = 64;
        short[] h = new short[cells * cells];
        for (int j = 0; j < cells; j++) for (int i = 0; i < cells; i++) h[j * cells + i] = (short) (100 + 10 * i + j);
        CalderaSight.Grid grid = new CalderaSight.Grid(1_000, -500, cells, cell, h);
        assertEquals(133, grid.highest());
        for (int j = 0; j < cells; j++) {
            for (int i = 0; i < cells; i++) {
                int x = CalderaGround.column(1_000, i, cells, cell), z = CalderaGround.column(-500, j, cells, cell);
                assertEquals(100 + 10 * i + j, grid.at(x, z), 1e-9, "at " + i + ", " + j);
            }
        }
        // Halfway between the first two columns of the first row, and the middle of the square.
        int x0 = CalderaGround.column(1_000, 0, cells, cell), z0 = CalderaGround.column(-500, 0, cells, cell);
        assertEquals(105, grid.at(x0 + 32, z0), 1e-9);
        assertEquals(100 + 15 + 1.5, grid.at(1_000, -500), 1e-9);
        assertTrue(Double.isNaN(grid.at(x0 - 1, z0)));
        assertTrue(Double.isNaN(grid.at(1_000, -500 + 200)));
    }

    @Test
    void groundSquareCentresOnTheVent() {
        int cells = CalderaGround.CELLS, cell = CalderaGround.CELL;
        int first = CalderaGround.column(0, 0, cells, cell), last = CalderaGround.column(0, cells - 1, cells, cell);
        assertEquals(-first, last);
        assertEquals((cells - 1) * cell, last - first);
        // Wide enough for the farthest bombs and their viewers a few kilometres out.
        assertTrue(last > 2_900);
    }
}
