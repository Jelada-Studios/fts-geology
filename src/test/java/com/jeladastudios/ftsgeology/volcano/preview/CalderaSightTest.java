// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The line-of-sight test that hides the caldera's bomb smoke behind hills, and the coarse ground it reads. */
class CalderaSightTest {

    /** Flat ground at 70 with a ridge along z, its top at 200 at x 1050, its flanks 250 blocks wide. */
    private static final CalderaSight.Ground RIDGE = (x, z) -> 70 + 130 * Math.max(0, 1 - Math.abs(x - 1_050) / 250);

    @Test
    void theCloudHidesWhatIsBehindItsColumnAndOverItsUmbrella() {
        // The eye 3 km south at the ground; a full column 4 km high, an umbrella 5 km across.
        double top = 4_000, umbrella = 5_000;
        // Behind the column, low: hidden.
        assertTrue(CalderaSight.throughCloud(0, 0, 3_000, 0, 800, -1_500, top, 1, umbrella, 0, 0, 1) < 0.1f);
        // In front of the column, between it and the eye: seen.
        assertEquals(1f, CalderaSight.throughCloud(0, 0, 3_000, 0, 400, 1_200, top, 1, umbrella, 0, 0, 1), 1e-6);
        // Off to the side: seen.
        assertEquals(1f, CalderaSight.throughCloud(0, 0, 3_000, 2_000, 600, -500, top, 1, umbrella, 0, 0, 1), 1e-6);
        // Over the umbrella, seen from under it: hidden.
        assertTrue(CalderaSight.throughCloud(0, 0, 3_000, 500, 3_600, 0, top, 1, umbrella, 0, 0, 1) < 0.1f);
        // No cloud yet, or none left: everything in sight.
        assertEquals(1f, CalderaSight.throughCloud(0, 0, 3_000, 0, 800, -1_500, top, 1, umbrella, 0, 0, 0), 1e-6);
        assertEquals(1f, CalderaSight.throughCloud(0, 0, 3_000, 0, 800, -1_500, 0, 1, 0, 0, 0, 1), 1e-6);
    }

    @Test
    void aPointBehindTheCloudIsToldFromOneInFrontOfIt() {
        double top = 4_000, umbrella = 5_000;
        CalderaSight.Column c = CalderaSight.Column.CALDERA;
        // Behind the column and in the middle of it: behind. In front of it, beside it, or with no cloud: not.
        assertEquals(1f, CalderaSight.behindCloud(0, 0, 3_000, 0, 800, -1_500, top, 1, 0, 0, 0, 1, null, 1_000, c), 1e-6);
        assertEquals(1f, CalderaSight.behindCloud(0, 0, 3_000, 0, 800, 0, top, 1, 0, 0, 0, 1, null, 1_000, c), 1e-6);
        assertEquals(0f, CalderaSight.behindCloud(0, 0, 3_000, 0, 400, 1_200, top, 1, 0, 0, 0, 1, null, 1_000, c), 1e-6);
        assertEquals(0f, CalderaSight.behindCloud(0, 0, 3_000, 2_000, 600, -500, top, 1, 0, 0, 0, 1, null, 1_000, c), 1e-6);
        assertEquals(0f, CalderaSight.behindCloud(0, 0, 3_000, 0, 800, -1_500, 0, 1, 0, 0, 0, 1, null, 1_000, c), 1e-6);
        // Over the umbrella, seen from under it.
        assertEquals(1f, CalderaSight.behindCloud(0, 0, 3_000, 500, 3_600, 0, top, 1, umbrella, 0, 0, 1, null, 1_000, c), 1e-6);
        // Behind the ground current's front, low; high over it on this side of the vent, not.
        CalderaSight.Current run = new CalderaSight.Current(1_000, 800, 1, 1, 0, (x, z) -> 0);
        assertEquals(1f, CalderaSight.behindCloud(0, 50, 3_000, 900, 60, 0, 0, 1, 0, 0, 0, 1, run, 1_000, c), 1e-6);
        assertEquals(0f, CalderaSight.behindCloud(0, 50, 3_000, 0, 1_500, 600, 0, 1, 0, 0, 0, 1, run, 1_000, c), 1e-6);
        // It never lets through what the coarser test says is hidden behind the middle of the column.
        for (double y = 0; y < 3_000; y += 100) {
            float through = CalderaSight.throughCloud(0, 0, 3_000, 0, y, -1_500, top, 1, umbrella, 0, 0, 1);
            float behind = CalderaSight.behindCloud(0, 0, 3_000, 0, y, -1_500, top, 1, umbrella, 0, 0, 1, null, 1_000, c);
            assertTrue(1 - behind <= through + 1e-6f, "at " + y);
        }
    }

    @Test
    void theEyeIsInTheCloudToFiveBlocksOutsideItsSmoothShape() {
        // A full column 4 km high and an umbrella 5 km across, no wind: 500 blocks up the column is 375 in radius.
        double top = 4_000, umbrella = 5_000;
        CalderaSight.Column c = CalderaSight.Column.CALDERA;
        assertEquals(1f, CalderaSight.inCloud(0, 500, 0, top, 1, umbrella, 0, 0, 1, null, 1_000, c), 1e-6f);
        // Five blocks outside it, still wholly in; fifteen out, partly; twenty-five out, not at all (its lobes, which
        // the bombs' sight reads out to, not counted).
        assertEquals(1f, CalderaSight.inCloud(380, 500, 0, top, 1, umbrella, 0, 0, 1, null, 1_000, c), 1e-6f);
        float partly = CalderaSight.inCloud(390, 500, 0, top, 1, umbrella, 0, 0, 1, null, 1_000, c);
        assertTrue(partly > 0.1f && partly < 0.5f, "partly " + partly);
        assertEquals(0f, CalderaSight.inCloud(400, 500, 0, top, 1, umbrella, 0, 0, 1, null, 1_000, c), 1e-6f);
        // In the umbrella, a kilometre out from the column.
        assertEquals(1f, CalderaSight.inCloud(1_000, 2_820, 0, top, 1, umbrella, 0, 0, 1, null, 1_000, c), 1e-6f);
        // As thin as the cloud is; none when there is none.
        assertEquals(0.5f, CalderaSight.inCloud(0, 500, 0, top, 1, umbrella, 0, 0, 0.5, null, 1_000, c), 1e-6f);
        assertEquals(0f, CalderaSight.inCloud(0, 500, 0, top, 1, umbrella, 0, 0, 0, null, 1_000, c), 1e-6f);
        assertEquals(0f, CalderaSight.inCloud(0, 500, 0, 0, 0, 0, 0, 0, 1, null, 1_000, c), 1e-6f);
    }

    @Test
    void theAshHidesWholly() {
        // Behind a full column: nothing left in sight, not a twentieth of a glowing head.
        assertEquals(0f, CalderaSight.throughCloud(0, 0, 3_000, 0, 800, -1_500, 4_000, 1, 5_000, 0, 0, 1), 1e-6);
        // Behind a summit's narrow jet, seen from a kilometre and a half: the line does not step over it. The jet is
        // 35 to 56 blocks in radius (unit 350, base 0.10, jet to half a unit up).
        CalderaSight.Column jet = new CalderaSight.Column(0.10, 0.5, 0);
        assertEquals(0f, CalderaSight.throughCloud(0, 60, 1_500, 0, 80, -120, 700, 1, 0, 0, 0, 1, null, 350, jet),
                1e-6);
        // A bomb beside the jet, clear of it and of its lobes: in sight.
        assertEquals(1f, CalderaSight.throughCloud(0, 60, 1_500, 200, 80, -120, 700, 1, 0, 0, 0, 1, null, 350, jet),
                1e-6);
    }

    @Test
    void theColumnHidesOutToItsLobesAndItsHead() {
        // A caldera's column at 500 blocks up is 375 blocks in radius, smooth; its lobes stand out some 80 more.
        // Just behind where a lobe would be, passing the smooth shape 400 blocks from the axis: hidden.
        assertTrue(CalderaSight.throughCloud(400, 500, 3_000, 400, 500, -600, 4_000, 1, 5_000, 0, 0, 1) < 0.1f);
        // Well clear of them: in sight.
        assertEquals(1f, CalderaSight.throughCloud(600, 500, 3_000, 600, 500, -600, 4_000, 1, 5_000, 0, 0, 1), 1e-6);
        // While it climbs with no umbrella yet, its top is half as wide again: 900 blocks at 4000 up without a head,
        // 1350 with it. A line passing 1100 from the axis there is hidden, and in sight once the umbrella has spread.
        assertTrue(CalderaSight.throughCloud(1_100, 3_900, 3_000, 1_100, 3_900, -900, 4_000, 1, 0, 0, 0, 1) < 0.1f);
        assertTrue(CalderaSight.column(1.1, 3.9, 0, 4.0, 1, 0, 0, CalderaSight.Column.CALDERA, 5.0) < 0);
    }

    @Test
    void theGroundCurrentHidesWhatIsInOrBehindIt() {
        // A full current 5500 by 3000 lying east-west over flat ground at the vent's height; no column or umbrella.
        CalderaSight.Current current = new CalderaSight.Current(5_500, 3_000, 1, 1, 0, (x, z) -> 0);
        // The eye inside it, low, 1.5 km out: a bomb low 600 blocks off, through the ash, is hidden.
        assertTrue(CalderaSight.throughCloud(1_500, 20, 0, 2_100, 60, 0, 0, 1, 0, 0, 0, 1, current) < 0.1f);
        // Far outside, high over the land beyond its edge, looking at a bomb high outside it: seen.
        assertEquals(1f, CalderaSight.throughCloud(0, 900, 4_000, 1_000, 900, 3_800, 0, 1, 0, 0, 0, 1, current), 1e-6);
        // No current: the same low bomb in sight.
        assertEquals(1f, CalderaSight.throughCloud(1_500, 20, 0, 2_100, 60, 0, 0, 1, 0, 0, 0, 1, null), 1e-6);
        // A current that is gone: in sight.
        CalderaSight.Current gone = new CalderaSight.Current(5_500, 3_000, 0, 1, 0, (x, z) -> 0);
        assertEquals(1f, CalderaSight.throughCloud(1_500, 20, 0, 2_100, 60, 0, 0, 1, 0, 0, 0, 1, gone), 1e-6);
    }

    @Test
    void theCurrentSlopesDownToItsRimAndEndsThere() {
        // A Plinian current 275 by 150 blocks (unit 350) over flat ground at the vent's height. Across it, nine tenths
        // of the way out (135 blocks), its top is some thirty blocks up: a point ten blocks up is in it, one eighty
        // blocks up is not. As it was, a wall stood round it there to seventy blocks and more.
        CalderaSight.Current current = new CalderaSight.Current(275, 150, 1, 1, 0, (x, z) -> 0, -200, false);
        assertTrue(CalderaSight.inCurrent(0, 10, 135, current, 350) > 0);
        assertTrue(CalderaSight.inCurrent(0, 80, 135, current, 350) < 0);
        // Ninety-nine hundredths out its top is under a block: a point a block up is out of it; past the rim, nothing.
        assertTrue(CalderaSight.inCurrent(0, 1, 148.5, current, 350) < 0);
        assertTrue(CalderaSight.inCurrent(0, -5, 151, current, 350) < 0);
        // Halfway out it is still the full current.
        assertTrue(CalderaSight.inCurrent(0, 40, 75, current, 350) > 0);
        // No current, nothing.
        assertTrue(CalderaSight.inCurrent(0, 10, 135, null, 350) < 0);
        // The old shape (AshDebug 4096): the wall at nine tenths, eighty blocks up.
        CalderaSight.oldCurrentShape = true;
        try {
            assertTrue(CalderaSight.inCurrent(0, 80, 135, current, 350) > 0);
        } finally {
            CalderaSight.oldCurrentShape = false;
        }
    }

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
        // The far square: as far out as a trail is still drawn.
        int far = CalderaGround.column(0, CalderaGround.FAR_CELLS - 1, CalderaGround.FAR_CELLS, CalderaGround.FAR_CELL);
        assertEquals(-far, CalderaGround.column(0, 0, CalderaGround.FAR_CELLS, CalderaGround.FAR_CELL));
        assertTrue(far > 8_800, "far square reaches " + far);
        assertTrue(CalderaGround.FAR_CELLS <= com.jeladastudios.ftsgeology.network.CalderaGroundPacket.MOST_CELLS);
    }

    @Test
    void ringOrderGoesOutwardOverEveryHeight() {
        int cells = 9;
        int[] order = CalderaGround.ringOrder(cells);
        assertEquals(cells * cells, order.length);
        boolean[] seen = new boolean[order.length];
        double before = -1;
        for (int k : order) {
            assertFalse(seen[k]);
            seen[k] = true;
            double d = Math.hypot(k % cells - 4, k / cells - 4);
            assertTrue(d >= before - 1e-9, "out of order at " + k);
            before = d;
        }
        assertEquals(4 * cells + 4, order[0]);
    }

    @Test
    void unknownHeightsReadAsNothing() {
        int cells = 3;
        short[] h = {70, 70, 70, 70, 80, CalderaGround.UNKNOWN, 70, 70, 70};
        CalderaSight.Grid grid = new CalderaSight.Grid(0, 0, cells, 64, h);
        assertEquals(80, grid.highest());
        // Between known heights, read; next to the unknown one, nothing.
        assertEquals(75, grid.at(-32, 0), 1e-9);
        assertTrue(Double.isNaN(grid.at(32, 0)));
        short[] none = new short[4];
        java.util.Arrays.fill(none, CalderaGround.UNKNOWN);
        assertEquals(Integer.MIN_VALUE, new CalderaSight.Grid(0, 0, 2, 64, none).highest());
    }

    @Test
    void aBigPuffShowsOverTheRidgeItsMiddleIsUnder() {
        // A flat-topped ridge at 200 from x 900 to 1,200; a level line six blocks under its top: a point at the end is
        // hidden, a puff sixty blocks across partly not.
        CalderaSight.Ground mesa = (x, z) -> x >= 900 && x <= 1_200 ? 200 : 70;
        float point = CalderaSight.visibility(mesa, 260, 0, 194, 0, 2_100, 194, 0, 16);
        float puff = CalderaSight.visibility(mesa, 260, 0, 194, 0, 2_100, 194, 0, 16, 60);
        assertTrue(point < 0.05f, "point " + point);
        assertTrue(puff > point + 0.1f && puff < 1f, "puff " + puff);
        // A small one is as a point.
        assertEquals(point, CalderaSight.visibility(mesa, 260, 0, 194, 0, 2_100, 194, 0, 16, 2), 1e-6f);
    }
}
