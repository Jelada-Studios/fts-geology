// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LakeShelfTest {

    @Test
    void theShelfDeepensByStepsThenFallsAway() {
        assertEquals(1, LakeShelf.depth(-3.0));
        assertEquals(1, LakeShelf.depth(0.0));
        assertEquals(1, LakeShelf.depth(0.5));
        assertEquals(1, LakeShelf.depth(4.0));
        assertEquals(2, LakeShelf.depth(4.1));
        assertEquals(2, LakeShelf.depth(8.0));
        assertEquals(3, LakeShelf.depth(10.0));
        assertEquals(3, LakeShelf.depth(12.0));
        assertEquals(4, LakeShelf.depth(13.0));
        // Thirty blocks across: no deeper than five in the middle.
        assertEquals(5, LakeShelf.depth(15.0));
        assertEquals(7, LakeShelf.depth(20.0));
    }

    @Test
    void depthNeverGoesBackTowardsTheMiddle() {
        int last = 0;
        for (double d = -2.0; d < 80.0; d += 0.25) {
            int now = LakeShelf.depth(d);
            assertTrue(now >= last, "at " + d);
            assertTrue(now - last <= 1, "a step of more than a block at " + d);
            last = now;
        }
    }

    /** A round lake of radius {@code r} blocks on a grid, its depth falling off to nothing at the shore. */
    private static float[] round(int wi, int wk, int grid, double r) {
        float[] depth = new float[wi * wk];
        double cx = (wi - 1) * grid / 2.0, cz = (wk - 1) * grid / 2.0;
        for (int b = 0; b < wk; b++) {
            for (int a = 0; a < wi; a++) {
                depth[a + wi * b] = (float) ((r - Math.hypot(a * grid - cx, b * grid - cz)) * 0.3);
            }
        }
        return depth;
    }

    @Test
    void distanceInARoundLakeIsItsRadiusLessTheWayOut() {
        int wi = 31, wk = 31, grid = 4;
        double r = 40.0;
        float[] shore = LakeShelf.distances(round(wi, wk, grid, r), null, wi, wk, grid);
        int w = wi + 2, h = wk + 2;
        double cx = (wi - 1) / 2.0 + 1, cz = (wk - 1) / 2.0 + 1;      // the middle, in grid steps from the ring's first point
        // In the middle, and part of the way out along the grid and across it: within a tenth of the true distance.
        assertEquals(r, LakeShelf.read(shore, w, h, cx, cz, -1), r * 0.1);
        assertEquals(r - 20.0, LakeShelf.read(shore, w, h, cx + 5, cz, -1), 3.0);
        assertEquals(r - Math.hypot(12.0, 12.0), LakeShelf.read(shore, w, h, cx + 3, cz + 3, -1), 3.0);
        // By the shore it is near nothing, and outside the water it is under it.
        assertEquals(0.0, LakeShelf.read(shore, w, h, cx + 10, cz, -1), 1.0);
        assertTrue(LakeShelf.read(shore, w, h, cx + 13, cz, -1) < 0);
        // Off the grid: the answer given for nowhere.
        assertEquals(-7.0, LakeShelf.read(shore, w, h, -2.0, cz, -7.0), 1e-9);
    }

    @Test
    void whereARaisedPartMeetsTheLakeIsAShore() {
        int wi = 21, wk = 9, grid = 4;
        float[] depth = new float[wi * wk];
        java.util.Arrays.fill(depth, 5f);
        float[] lift = new float[wi * wk];
        for (int b = 0; b < wk; b++) for (int a = 11; a < wi; a++) lift[a + wi * b] = 3f;
        float[] flat = LakeShelf.distances(depth, null, wi, wk, grid);
        float[] stepped = LakeShelf.distances(depth, lift, wi, wk, grid);
        int w = wi + 2, h = wk + 2;
        // Beside the step, in the middle of the water's width: far from the bank, near the step.
        double with = LakeShelf.read(stepped, w, h, 11.0, 5.0, -1), without = LakeShelf.read(flat, w, h, 11.0, 5.0, -1);
        assertTrue(with < 4.0, "beside the step " + with);
        assertTrue(without > 12.0, "without it " + without);
    }

    @Test
    void aGridWithNoWaterIsDryEverywhere() {
        int wi = 4, wk = 4, grid = 4;
        float[] depth = new float[wi * wk];
        java.util.Arrays.fill(depth, Float.NaN);
        for (float d : LakeShelf.distances(depth, null, wi, wk, grid)) assertTrue(d < 0);
    }
}
