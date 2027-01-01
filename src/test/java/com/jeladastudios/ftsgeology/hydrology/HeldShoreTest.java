// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.util.ColumnCache;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A lake stands no higher than its own rim, and the land outside its shore falls gently (HELD_SHORES). */
class HeldShoreTest {

    /** A row of five points at the lake's level 10, from 0 to 4, with nothing known past its ends. */
    private static Long2FloatOpenHashMap row() {
        Long2FloatOpenHashMap best = new Long2FloatOpenHashMap();
        for (int i = 0; i < 5; i++) best.put(ColumnCache.key(i, 0), 10f);
        return best;
    }

    private static Long2IntOpenHashMap parts() {
        Long2IntOpenHashMap part = new Long2IntOpenHashMap();
        part.defaultReturnValue(-1);
        return part;
    }

    @Test
    void aRimHighAllRoundHoldsTheLevel() {
        assertTrue(RiverPieces.rim(row(), parts(), 14.0, (i, k) -> 20f) >= 14.0);
    }

    @Test
    void theLowestPlaceInTheRimIsTheWayOut() {
        assertEquals(12.0, RiverPieces.rim(row(), parts(), 16.0, (i, k) -> i == 2 && k == 1 ? 12f : 20f), 1e-6);
    }

    @Test
    void aLowPlaceBehindHighGroundIsReachedOverThatGround() {
        Long2FloatOpenHashMap best = row();
        best.put(ColumnCache.key(5, 0), 13f);
        assertEquals(13.0, RiverPieces.rim(best, parts(), 16.0, (i, k) -> i == 6 ? 5f : 20f), 1e-6);
    }

    @Test
    void anotherPartOfTheLakeIsNoRim() {
        Long2IntOpenHashMap part = parts();
        part.put(ColumnCache.key(5, 0), 1);
        assertTrue(RiverPieces.rim(row(), part, 16.0, (i, k) -> i == 5 ? 5f : 20f) >= 16.0);
    }

    @Test
    void theBankIsLevelAtTheShoreAndNeverAWall() {
        assertEquals(0.0, RiverNetwork.shoreFall(0.0), 1e-9);
        assertEquals(0.0, RiverNetwork.shoreFall(2.0), 1e-9);
        assertTrue(RiverNetwork.shoreFall(4.0) < 1.0);
        for (double d = 0.0; d < 40.0; d += 0.25) {
            double step = RiverNetwork.shoreFall(d + 1.0) - RiverNetwork.shoreFall(d);
            assertTrue(step >= 0.0 && step <= 0.5 + 1e-9, "at " + d);
        }
    }

    /** The shore's distance goes on past the edge of the lake's grid without a jump, in every direction. */
    @Test
    void theDistanceGoesOnPastTheGrid() {
        int n = 7, grid = 10, w = n + 2;
        float[] depth = new float[n * n];
        for (int k = 0; k < n; k++) for (int i = 0; i < n; i++) depth[i + n * k] = (float) (31.0 - Math.hypot(i - 3, k - 3) * grid);
        float[] shore = LakeShelf.distances(depth, null, n, n, grid);
        for (int x = -40; x <= 120; x++) {
            for (int z = -40; z <= 120; z++) {
                double here = LakeShelf.outside(shore, w, w, x / 10.0, z / 10.0, grid);
                assertTrue(Math.abs(LakeShelf.outside(shore, w, w, (x + 1) / 10.0, z / 10.0, grid) - here) <= 1.5, x + " " + z);
                assertTrue(Math.abs(LakeShelf.outside(shore, w, w, x / 10.0, (z + 1) / 10.0, grid) - here) <= 1.5, x + " " + z);
            }
        }
        // Straight out from the middle of a side: the lake's radius is 31, its middle at 40.
        assertEquals(29.0, LakeShelf.outside(shore, w, w, 10.0, 4.0, grid), 1.5);
        assertEquals(29.0, LakeShelf.outside(shore, w, w, 4.0, -2.0, grid), 1.5);
    }

    /** Over a deep hollow the bank thins out to nothing where it ends, and near the shore it stands by the water. */
    @Test
    void theBankThinsOutAtItsEnd() {
        assertEquals(100.99, RiverNetwork.bankTop(100, 1.0, 90.0), 1e-9);
        for (double g : new double[]{60.0, 80.0, 95.0}) {
            double last = RiverNetwork.bankTop(100, 0.0, g);
            for (double d = 1.0; d < 60.0; d += 1.0) {
                double top = Math.max(g, RiverNetwork.bankTop(100, d, g));
                assertTrue(last - top <= 1.0 + 1e-9, g + " at " + d);
                last = top;
            }
            assertEquals(g, last, 1e-9);
        }
    }

    @Test
    void aHigherLakesBankIsLevelBesideALowerLake() {
        assertEquals(80.99, RiverNetwork.bankCap(80, 0.5), 1e-9);
        assertTrue(RiverNetwork.bankCap(80, 6.0) < 100.0);
        assertTrue(RiverNetwork.bankCap(80, 30.0) > 100.0);
    }
}
