package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CalderaCollapseTest {

    private static int root(int root, int ground, int top, int k, int... marks) {
        return CalderaCollapse.rootFor(root, ground, top, k, marks, marks.length);
    }

    @Test
    void aColumnWithNoBuildInItGoesDownFromItsRoot() {
        assertEquals(22, root(22, 69, 70, 10));
        // Marks under the root or over the top are not the column's to hold.
        assertEquals(22, root(22, 69, 70, 10, 10, 21, 90));
    }

    @Test
    void aBuildOnTheGroundHoldsTheColumn() {
        // A house's wall on the ground at 69.
        assertEquals(CalderaCollapse.HELD, root(22, 69, 75, 10, 70, 71, 72));
        // A mine down below as well: the house still holds it.
        assertEquals(CalderaCollapse.HELD, root(22, 69, 75, 10, 40, 70));
    }

    @Test
    void aMineUnderTheGroundGoesDownWithTheLand() {
        // A torch thirty blocks under the ground (69): the column goes down whole from its root, the mine with it.
        assertEquals(22, root(22, 69, 70, 10, 40));
        assertEquals(22, root(22, 69, 70, 10, 40, 50, 55));
        // Just under the ground too (round 260: a torch ten under the surface left a pillar).
        assertEquals(22, root(22, 69, 70, 10, 60));
        // A mark in the lowest slab, the one taken out: held, the build is not cut away.
        assertEquals(CalderaCollapse.HELD, root(22, 69, 70, 10, 22));
        assertEquals(CalderaCollapse.HELD, root(22, 69, 70, 10, 31));
        assertEquals(22, root(22, 69, 70, 10, 32));
    }

    @Test
    void aHeldColumnIsPackedWithItsJolts() {
        for (int col = 0; col < 256; col++) {
            for (int had = 0; had < CalderaCollapse.JOLTS; had++) {
                int p = CalderaCollapse.pack(col, had);
                assertEquals(col, CalderaCollapse.colOf(p));
                assertEquals(had, CalderaCollapse.hadOf(p));
            }
        }
    }

    /** An 18 by 18 ground, flat at {@code h}. */
    private static int[] flat(int h) {
        int[] g = new int[18 * 18];
        java.util.Arrays.fill(g, h);
        return g;
    }

    @Test
    void aPillarStandsOverTheMedianOfItsNeighbours() {
        int[] g = flat(40);
        g[5 * 18 + 5] = 70;
        // Thirty blocks over a floor sunk thirty: one to let down, thirty blocks.
        assertEquals(30, CalderaCollapse.pillarDrop(g, 18, 5, 5, 30));
        // Its neighbours are not pillars.
        assertEquals(0, CalderaCollapse.pillarDrop(g, 18, 5, 6, 30));
        assertEquals(0, CalderaCollapse.pillarDrop(g, 18, 4, 4, 30));
        // Not enough over a floor sunk thirty (seven tenths is 21).
        g[5 * 18 + 5] = 60;
        assertEquals(0, CalderaCollapse.pillarDrop(g, 18, 5, 5, 30));
        g[5 * 18 + 5] = 61;
        assertEquals(21, CalderaCollapse.pillarDrop(g, 18, 5, 5, 30));
        // On the rim, where the floor sank little: three blocks is the least, and under four sunk none is looked for.
        g[5 * 18 + 5] = 42;
        assertEquals(0, CalderaCollapse.pillarDrop(g, 18, 5, 5, 4));
        g[5 * 18 + 5] = 43;
        assertEquals(3, CalderaCollapse.pillarDrop(g, 18, 5, 5, 4));
        assertEquals(0, CalderaCollapse.pillarDrop(g, 18, 5, 5, 3));
        // A spire far over the floor's depth is not one the collapse left.
        g[5 * 18 + 5] = 40 + CalderaCollapse.PILLAR_MOST + 1;
        assertEquals(0, CalderaCollapse.pillarDrop(g, 18, 5, 5, 30));
        // A neighbour's ground not known: left.
        g[5 * 18 + 5] = 70;
        g[4 * 18 + 4] = Integer.MIN_VALUE;
        assertEquals(0, CalderaCollapse.pillarDrop(g, 18, 5, 5, 30));
    }

    @Test
    void twoPillarsSideBySideAreEachFound() {
        int[] g = flat(40);
        for (int i = 5; i <= 6; i++) {
            for (int j = 5; j <= 6; j++) g[i * 18 + j] = 70;
        }
        for (int i = 5; i <= 6; i++) {
            for (int j = 5; j <= 6; j++) assertEquals(30, CalderaCollapse.pillarDrop(g, 18, i, j, 30), i + "," + j);
        }
    }

    @Test
    void aCliffsStraightEdgeIsNotAPillar() {
        // High ground on the rows up to 8, low past it: the edge has five high neighbours of eight.
        int[] g = flat(40);
        for (int i = 0; i <= 8; i++) {
            for (int j = 0; j < 18; j++) g[i * 18 + j] = 70;
        }
        for (int j = 1; j < 17; j++) assertEquals(0, CalderaCollapse.pillarDrop(g, 18, 8, j, 30), "edge " + j);
        // Nor a valley floor between two such walls.
        assertEquals(0, CalderaCollapse.pillarDrop(g, 18, 9, 5, 30));
    }
}
