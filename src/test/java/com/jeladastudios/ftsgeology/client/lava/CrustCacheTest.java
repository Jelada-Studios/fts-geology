// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which way a lava tile is built, and the crust's kept shape (round 306). */
class CrustCacheTest {

    @Test
    void anythingThatChangesTheSheetIsAFullBuild() {
        for (boolean crust : new boolean[]{false, true}) {
            for (boolean cached : new boolean[]{false, true}) {
                assertEquals(CrustCache.FULL, CrustCache.path(true, false, crust, cached));
                assertEquals(CrustCache.FULL, CrustCache.path(false, true, crust, cached));
                assertEquals(CrustCache.FULL, CrustCache.path(true, true, crust, cached));
            }
        }
    }

    @Test
    void onlyTheCrustSteppedIsACrustOnlyBuild() {
        assertEquals(CrustCache.CRUST, CrustCache.path(false, false, true, true));
        // Without the last full build's shape the crust cannot be laid alone.
        assertEquals(CrustCache.FULL, CrustCache.path(false, false, true, false));
    }

    @Test
    void nothingChangedIsNoBuild() {
        assertEquals(CrustCache.NONE, CrustCache.path(false, false, false, true));
        assertEquals(CrustCache.NONE, CrustCache.path(false, false, false, false));
    }

    @Test
    void aCrustOnlyBuildMarkedDirtyMeanwhileIsMadeFull() {
        assertEquals(CrustCache.FULL, CrustCache.atTurn(CrustCache.CRUST, true));
        assertEquals(CrustCache.CRUST, CrustCache.atTurn(CrustCache.CRUST, false));
        // Never the other way round.
        assertEquals(CrustCache.FULL, CrustCache.atTurn(CrustCache.FULL, false));
        assertEquals(CrustCache.FULL, CrustCache.atTurn(CrustCache.FULL, true));
    }

    @Test
    void theShapeKeptIsTheShapeGiven() {
        CrustCache g = new CrustCache();
        g.begin();
        assertFalse(g.valid);
        g.column(3, new float[]{0.5f, 0.625f, 0.75f, 0.875f}, 70);
        g.rect(3, 0, 0, 16, 16);
        g.wall(3, 1.0f, 2.0f, 0.1f, 0.9f, 1.0f, 3.0f, 0.2f, 0.8f, 0, 16);
        g.column(9, new float[]{1f, 1f, 1f, 1f}, 71);
        g.rect(9, 2, 4, 6, 8);
        g.rect(9, 6, 4, 16, 5);
        g.end();
        assertTrue(g.valid);
        assertTrue(g.drawn[3]);
        assertTrue(g.drawn[9]);
        assertFalse(g.drawn[4]);
        float[] c = new float[4];
        g.corners(3, c);
        assertEquals(0.625f, c[1]);
        assertEquals(0.875f, c[3]);
        assertEquals(70, g.lightY[3]);
        assertEquals(1, g.rectTo[3] - g.rectFrom[3]);
        assertEquals(1, g.wallTo[3] - g.wallFrom[3]);
        assertEquals(2, g.rectTo[9] - g.rectFrom[9]);
        assertEquals(0, g.wallTo[9] - g.wallFrom[9]);
        int r = g.rectFrom[9] + 1;
        assertEquals(6, g.rectAt(r, 0));
        assertEquals(4, g.rectAt(r, 1));
        assertEquals(16, g.rectAt(r, 2));
        assertEquals(5, g.rectAt(r, 3));
        int w = g.wallFrom[3];
        assertEquals(3.0f, g.wallAt(w, 5));
        assertEquals(16, (int) g.wallAt(w, 9));
        // A column not drawn holds nothing.
        assertEquals(g.rectFrom[4], g.rectTo[4]);
        assertEquals(g.wallFrom[4], g.wallTo[4]);
    }

    @Test
    void aNewBuildForgetsTheOldShape() {
        CrustCache g = new CrustCache();
        g.begin();
        g.column(5, new float[4], 64);
        g.rect(5, 0, 0, 16, 16);
        g.end();
        g.begin();
        assertFalse(g.valid);
        assertFalse(g.drawn[5]);
        assertEquals(0, g.rectTo[5] - g.rectFrom[5]);
        assertEquals(0, g.rectCount);
    }

    @Test
    void manyRectanglesAndWallsGrowTheStore() {
        CrustCache g = new CrustCache();
        g.begin();
        for (int i = 0; i < 256; i++) {
            g.column(i, new float[]{i, i, i, i}, i);
            for (int k = 0; k < 8; k++) g.rect(i, k, k, k + 1, 16);
            for (int k = 0; k < 4; k++) g.wall(i, i, k, 0, 1, i, k + 1, 0, 1, k, k + 1);
        }
        g.end();
        assertEquals(256 * 8, g.rectCount);
        assertEquals(256 * 4, g.wallCount);
        assertEquals(7, g.rectAt(g.rectFrom[200] + 7, 0));
        assertEquals(200f, g.wallAt(g.wallFrom[200] + 3, 0));
        assertEquals(4, (int) g.wallAt(g.wallFrom[200] + 3, 9));
    }
}
