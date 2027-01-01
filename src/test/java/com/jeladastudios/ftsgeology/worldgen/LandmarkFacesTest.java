// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The ragged lower edge of a named mountain's own rock (FACE_EDGES), and the ruled one of the worlds before it. */
class LandmarkFacesTest {

    @AfterEach
    void back() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    @Test
    void wellUnderTheEdgeNothingWellOverItEverything() {
        Random r = new Random(184);
        double reach = LandmarkFaces.EDGE_WANDER + LandmarkFaces.EDGE_FADE / 2;
        for (int i = 0; i < 2000; i++) {
            double a = r.nextDouble(), b = r.nextDouble(), c = r.nextDouble(), d = r.nextDouble();
            assertFalse(LandmarkFaces.shows(-reach - 1e-9, a, b, c, d));
            assertTrue(LandmarkFaces.shows(reach + 1e-9, a, b, c, d));
        }
    }

    @Test
    void acrossTheEdgeTheRockThinsOutAndTheEdgeItselfMoves() {
        int n = 20000;
        double last = -1;
        // The share of faces that show the rock grows with the height, from none to all, and is a half at the middle.
        for (double over = -0.10; over <= 0.101; over += 0.02) {
            int shown = 0;
            Random q = new Random(7);
            for (int i = 0; i < n; i++) if (LandmarkFaces.shows(over, q.nextDouble(), q.nextDouble(), q.nextDouble(), q.nextDouble())) shown++;
            double part = shown / (double) n;
            assertTrue(part >= last - 1e-9, "share shown falls at " + over);
            last = part;
            if (Math.abs(over) < 1e-9) assertEquals(0.5, part, 0.03);
        }
        assertEquals(1.0, last, 1e-9);
        // The edge stands higher where the waves are high: the same face shows its rock under a low wave and not under a high one.
        assertTrue(LandmarkFaces.shows(0.0, 0.0, 0.0, 0.5, 0.5));
        assertFalse(LandmarkFaces.shows(0.0, 1.0, 1.0, 0.5, 0.5));
    }

    @Test
    void aWorldMadeBeforeKeepsTheRuledEdge() {
        WorldgenRevision.setForTests(WorldgenRevision.FACE_EDGES - 1);
        // Everest's share is 0.45: under it nothing, at it and over it everything, wherever the column is.
        Random r = new Random(41);
        for (int i = 0; i < 500; i++) {
            int x = r.nextInt(100000) - 50000, z = r.nextInt(100000) - 50000;
            assertFalse(LandmarkFaces.shows(0, 0.4499, x, z));
            assertTrue(LandmarkFaces.shows(0, 0.45, x, z));
            assertTrue(LandmarkFaces.shows(0, 0.99, x, z));
            // A share that is no number was never held back.
            assertTrue(LandmarkFaces.shows(0, Double.NaN, x, z));
        }
    }

    @Test
    void aNewWorldHasTheRevisionAndAnOlderWorldLacksIt() {
        assertTrue(WorldgenRevision.CURRENT >= WorldgenRevision.FACE_EDGES);
        WorldgenRevision.setForTests(WorldgenRevision.FACE_EDGES - 1);
        assertFalse(WorldgenRevision.has(WorldgenRevision.FACE_EDGES));
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.FACE_EDGES));
    }
}
