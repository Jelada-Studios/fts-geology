// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CalderaCollapseTest {

    /** The world's foot over the bedrock, as rootOf has it for a world from -64. */
    private static final int DEEPEST = -59;

    private static int root(int root, int ground, int top, int k, int... marks) {
        return rootAbove(root, DEEPEST, ground, top, k, marks);
    }

    private static int rootAbove(int root, int deepest, int ground, int top, int k, int... marks) {
        return CalderaCollapse.rootFor(root, deepest, ground, top, k, marks, marks.length);
    }

    @Test
    void aColumnWithNoBuildInItGoesDownFromItsRoot() {
        assertEquals(22, root(22, 69, 70, 10));
        // Marks under the root's slab or over the top are not the column's to hold.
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
        assertEquals(22, root(22, 69, 70, 10, 32));
    }

    @Test
    void aMarkInTheLowestSlabHasTheSlabTakenFromUnderIt() {
        // A mark in the root's own slab: the slab is the k blocks under the lowest mark, the mine and all over it down.
        assertEquals(12, root(22, 69, 70, 10, 22));
        assertEquals(21, root(22, 69, 70, 10, 31));
        assertEquals(12, root(22, 69, 70, 10, 22, 26, 31, 45));
        // The live jolt's case: a mine's marks from 39 to 48 blocks under the top (70), the jolt's ten blocks.
        int[] mine = new int[10];
        for (int i = 0; i < 10; i++) mine[i] = 22 + i;
        assertEquals(12, root(22, 69, 70, 10, mine));
        // sinkWhole's thirty, marks from 19 to 48 under the top: the thirty blocks under the lowest.
        int[] deep = new int[30];
        for (int i = 0; i < 30; i++) deep[i] = 22 + i;
        assertEquals(-8, root(22, 69, 70, 30, deep));
    }

    @Test
    void aMarkUnderTheRootIsNotCutAwayEither() {
        // The k blocks under the lowest mark of the root's slab hold another mark (15), a mine's lower level: the slab
        // under that one, both levels going down whole.
        assertEquals(5, root(22, 69, 70, 10, 15, 25));
        assertEquals(5, root(22, 69, 70, 10, 15, 25, 40));
        // No room under it (the world's foot at 10): from between the marks over the window's lowest.
        assertEquals(26, rootAbove(22, 10, 69, 70, 10, 15, 25));
        assertEquals(CalderaCollapse.HELD, rootAbove(22, 10, 69, 70, 10, 15, 25, 30, 40, 50, 60, 68));
    }

    @Test
    void atTheWorldsFootTheSlabIsTakenFromBetweenOrOverTheMarks() {
        // No room under the lowest mark (the world's foot at 20): from the lowest gap of k or more between marks.
        assertEquals(23, rootAbove(22, 20, 69, 70, 10, 22));
        assertEquals(28, rootAbove(22, 20, 69, 70, 10, 22, 25, 27, 50));
        // Marks every few blocks to 40: from over the highest, the ground over it still going down the whole k.
        assertEquals(41, rootAbove(22, 20, 69, 70, 10, 22, 26, 30, 34, 38, 40));
        // Marks up to a few blocks under the ground: the surface goes down less, or the column is held where fewer than
        // k blocks stand over the highest mark up to the top.
        assertEquals(CalderaCollapse.HELD, rootAbove(22, 20, 69, 70, 10, 22, 26, 30, 34, 38, 42, 46, 50, 54, 58, 62));
        assertEquals(63, rootAbove(22, 20, 69, 75, 10, 22, 26, 30, 34, 38, 42, 46, 50, 54, 58, 62));
    }

    @Test
    void theSlabNeverHoldsAMarkAndTheSurfaceGoesDownWhole() {
        // Every placing of up to four marks under the ground: the slab chosen has no mark in it, and where the column's
        // foot leaves room, the slab lies wholly in the ground (so the surface goes down k) and not under the foot.
        java.util.Random rnd = new java.util.Random(260);
        for (int t = 0; t < 20000; t++) {
            int k = 1 + rnd.nextInt(30), n = 1 + rnd.nextInt(4);
            int[] marks = new int[n];
            for (int i = 0; i < n; i++) marks[i] = 12 + rnd.nextInt(58);
            int r = root(22, 69, 70, k, marks);
            assertNotEquals(CalderaCollapse.HELD, r, java.util.Arrays.toString(marks) + " k " + k);
            assertTrue(r >= DEEPEST && r + k <= 70, "r " + r);
            for (int y : marks) assertFalse(y >= r && y < r + k, java.util.Arrays.toString(marks) + " k " + k + " r " + r);
        }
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
    void aSlabsCornerOverADeeperSlabIsNotAPillarOnceTheSinkingIsAddedBack() {
        // Ground at 100 before; the column at 5,5 is the corner of a slab that sank 20, three of its neighbours on the
        // same slab, five on a slab that sank 40.
        int[] g = new int[18 * 18], back = new int[18 * 18];
        for (int i = 0; i < 18; i++) {
            for (int j = 0; j < 18; j++) {
                boolean high = i <= 5 && j <= 5;
                back[i * 18 + j] = high ? 20 : 40;
                g[i * 18 + j] = 100 - back[i * 18 + j];
            }
        }
        assertTrue(CalderaCollapse.pillarDrop(g, null, 18, 5, 5, 20) > 0);
        int[] read = new int[g.length];
        for (int k = 0; k < g.length; k++) read[k] = CalderaCollapse.before(g[k], back[k]);
        assertEquals(0, CalderaCollapse.pillarDrop(read, null, 18, 5, 5, 20));
        // A column the collapse left standing on the high slab still rises by its own sinking.
        read[3 * 18 + 3] = CalderaCollapse.before(100, 20);
        assertEquals(20, CalderaCollapse.pillarDrop(read, null, 18, 3, 3, 20));
        assertEquals(Integer.MIN_VALUE, CalderaCollapse.before(Integer.MIN_VALUE, 30));
    }

    @Test
    void aPillarStandsOverTheMedianOfItsNeighbours() {
        int[] g = flat(40);
        g[5 * 18 + 5] = 70;
        // Thirty blocks over a floor sunk thirty: one to let down, thirty blocks.
        assertEquals(30, CalderaCollapse.pillarDrop(g, null, 18, 5, 5, 30));
        // Its neighbours are not pillars.
        assertEquals(0, CalderaCollapse.pillarDrop(g, null, 18, 5, 6, 30));
        assertEquals(0, CalderaCollapse.pillarDrop(g, null, 18, 4, 4, 30));
        // Not enough over a floor sunk thirty (seven tenths is 21).
        g[5 * 18 + 5] = 60;
        assertEquals(0, CalderaCollapse.pillarDrop(g, null, 18, 5, 5, 30));
        g[5 * 18 + 5] = 61;
        assertEquals(21, CalderaCollapse.pillarDrop(g, null, 18, 5, 5, 30));
        // On the rim, where the floor sank little: three blocks is the least, and under four sunk none is looked for.
        g[5 * 18 + 5] = 42;
        assertEquals(0, CalderaCollapse.pillarDrop(g, null, 18, 5, 5, 4));
        g[5 * 18 + 5] = 43;
        assertEquals(3, CalderaCollapse.pillarDrop(g, null, 18, 5, 5, 4));
        assertEquals(0, CalderaCollapse.pillarDrop(g, null, 18, 5, 5, 3));
        // A spire far over the floor's depth is not one the collapse left.
        g[5 * 18 + 5] = 40 + CalderaCollapse.PILLAR_MOST + 1;
        assertEquals(0, CalderaCollapse.pillarDrop(g, null, 18, 5, 5, 30));
        // A neighbour's ground not known: left.
        g[5 * 18 + 5] = 70;
        g[4 * 18 + 4] = Integer.MIN_VALUE;
        assertEquals(0, CalderaCollapse.pillarDrop(g, null, 18, 5, 5, 30));
    }

    @Test
    void aPillarCappedByTheFloorIsStillOne() {
        // The older jar's pillars wear the floor's cover on their tops too: found, standing about as far as the floor sank.
        int[] g = flat(40);
        boolean[] laid = new boolean[18 * 18];
        java.util.Arrays.fill(laid, true);
        g[5 * 18 + 5] = 70;
        assertEquals(30, CalderaCollapse.pillarDrop(g, laid, 18, 5, 5, 30));
        g[5 * 18 + 5] = 40 + 30 + CalderaCollapse.PILLAR_SLACK;
        assertEquals(30 + CalderaCollapse.PILLAR_SLACK, CalderaCollapse.pillarDrop(g, laid, 18, 5, 5, 30));
        // Far over the floor's sinking with the floor's cover on it: a crag that went down with the rest.
        g[5 * 18 + 5] = 40 + 30 + CalderaCollapse.PILLAR_SLACK + 1;
        assertEquals(0, CalderaCollapse.pillarDrop(g, laid, 18, 5, 5, 30));
        // With a top of its own (grass, rock) it stood where it was: one, up to PILLAR_MOST.
        laid[5 * 18 + 5] = false;
        assertEquals(30 + CalderaCollapse.PILLAR_SLACK + 1, CalderaCollapse.pillarDrop(g, laid, 18, 5, 5, 30));
    }

    @Test
    void aPillarStandsOnTheFloorItself() {
        // Fewer than five of its neighbours floored: not on the sunken floor, left.
        int[] g = flat(40);
        boolean[] laid = new boolean[18 * 18];
        g[5 * 18 + 5] = 70;
        for (int j = 4; j <= 6; j++) laid[4 * 18 + j] = true;
        laid[5 * 18 + 4] = true;
        assertEquals(0, CalderaCollapse.pillarDrop(g, laid, 18, 5, 5, 30));
        laid[5 * 18 + 6] = true;
        assertEquals(30, CalderaCollapse.pillarDrop(g, laid, 18, 5, 5, 30));
    }

    @Test
    void twoPillarsSideBySideAreEachFound() {
        int[] g = flat(40);
        for (int i = 5; i <= 6; i++) {
            for (int j = 5; j <= 6; j++) g[i * 18 + j] = 70;
        }
        for (int i = 5; i <= 6; i++) {
            for (int j = 5; j <= 6; j++) assertEquals(30, CalderaCollapse.pillarDrop(g, null, 18, i, j, 30), i + "," + j);
        }
    }

    @Test
    void aCliffsStraightEdgeIsNotAPillar() {
        // High ground on the rows up to 8, low past it: the edge has five high neighbours of eight.
        int[] g = flat(40);
        for (int i = 0; i <= 8; i++) {
            for (int j = 0; j < 18; j++) g[i * 18 + j] = 70;
        }
        for (int j = 1; j < 17; j++) assertEquals(0, CalderaCollapse.pillarDrop(g, null, 18, 8, j, 30), "edge " + j);
        // Nor a valley floor between two such walls.
        assertEquals(0, CalderaCollapse.pillarDrop(g, null, 18, 9, 5, 30));
    }
}
