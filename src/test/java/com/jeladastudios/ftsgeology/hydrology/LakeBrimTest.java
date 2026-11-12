package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** LAKE_BRIMS: the dam across the valley a lake's river leaves by, and the bed's easing toward designed water (BED_EASE). */
class LakeBrimTest {

    private static final int GRID = 10;
    private static final double WATER = 100.0;

    /** A lake of five by five grid points from the origin, wet but for its east column, with marks as given. */
    private static RiverPieces.LakeMask lake(byte[] marks, int dams, int outDams) {
        float[] depth = new float[25];
        for (int i = 0; i < 25; i++) depth[i] = i % 5 == 4 ? -1f : 3f;
        RiverPieces.LakeMask m = new RiverPieces.LakeMask(1L, WATER, WATER - 4, GRID, 0, 0, 5, 5, depth);
        m.marks(marks, dams);
        m.outDams(outDams);
        return m;
    }

    private static double out(RiverPieces.LakeMask m, double x, double z) {
        double core = RiverPieces.OUT_DAM_CORE * m.grid;
        return m.outDamTop(x, z, core, RiverPieces.OUT_DAM_SLOPE, core + RiverPieces.OUT_DAM_DEEPEST / RiverPieces.OUT_DAM_SLOPE);
    }

    @Test
    void theDamStandsABlockOverTheWaterAcrossItsTopAndFallsAwayBeyond() {
        byte[] marks = new byte[25];
        marks[4 + 5 * 2] = RiverPieces.LakeMask.OUT_DAM;
        RiverPieces.LakeMask m = lake(marks, 0, 1);
        assertTrue(m.hasOutDams());
        assertFalse(m.hasDams());
        double core = RiverPieces.OUT_DAM_CORE * GRID;
        // Level across its top, the river's length of it.
        assertEquals(WATER + 1, out(m, 40, 20), 1e-9);
        assertEquals(WATER + 1, out(m, 40 + core - 0.5, 20), 1e-9);
        assertEquals(WATER + 1, out(m, 40, 20 - core + 0.5), 1e-9);
        // Then down a block for every two out, never rising away from it.
        double last = WATER + 1;
        for (double d = core; d <= core + RiverPieces.OUT_DAM_DEEPEST / RiverPieces.OUT_DAM_SLOPE; d += 1) {
            double top = out(m, 40 + d, 20);
            assertEquals(WATER + 1 - RiverPieces.OUT_DAM_SLOPE * (d - core), top, 1e-6);
            assertTrue(top <= last);
            last = top;
        }
        assertEquals(WATER + 1 - RiverPieces.OUT_DAM_DEEPEST, last, 1e-6);
        assertTrue(Double.isNaN(out(m, 40 + core + RiverPieces.OUT_DAM_DEEPEST / RiverPieces.OUT_DAM_SLOPE + 2, 20)));
    }

    @Test
    void itsFootIsNoFurtherOutThanADamIsLookedFor() {
        // RiverNetwork.damAt asks the next square only within 64 blocks of its edge.
        assertTrue(RiverPieces.OUT_DAM_CORE * GRID + RiverPieces.OUT_DAM_DEEPEST / RiverPieces.OUT_DAM_SLOPE <= 64.0);
    }

    @Test
    void theTwoKindsOfDamAreToldApart() {
        byte[] marks = new byte[25];
        marks[4 + 5 * 1] = RiverPieces.LakeMask.DAM;
        marks[4 + 5 * 3] = RiverPieces.LakeMask.OUT_DAM;
        RiverPieces.LakeMask m = lake(marks, 1, 1);
        double core = 0.75 * GRID;
        // At the rim's dam the river's dam is a slope's distance away, and the other way round.
        assertEquals(WATER + 1, m.damTop(40, 10, core, 0.5, core + 48), 1e-9);
        assertTrue(m.damTop(40, 30, core, 0.5, core + 48) < WATER + 1);
        assertEquals(WATER + 1, out(m, 40, 30), 1e-9);
        // A lake with none has none.
        RiverPieces.LakeMask bare = lake(new byte[25], 0, 0);
        assertTrue(Double.isNaN(out(bare, 40, 20)));
        assertTrue(Double.isNaN(bare.damTop(40, 20, core, 0.5, core + 48)));
    }

    @Test
    void theShapedBedEasesToFlatTowardDesignedWater() {
        assertEquals(0.0, BedProfile.designEase(1), 1e-9);
        double last = 0;
        for (int k = 2; k <= BedProfile.DESIGN_STEPS; k++) {
            double e = BedProfile.designEase(k);
            assertTrue(e > last && e < 1.0, "step " + k + ": " + e);
            // No step of the bed over a quarter of its shaping between two columns three blocks apart.
            assertTrue(e - last <= 0.25);
            last = e;
        }
    }
}
