// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** The cooled ground evened out (round 355): the rule, the rock kept, no holes, the edge thin. */
class CoolGroundTest {

    /** Every pair of columns side by side, and every edge against the ground beyond, keeps the rule. */
    private static void assertKeepsRule(CoolGround g, int[][] ground, byte[][] kind) {
        for (int z = 0; z < g.height(); z++) {
            for (int x = 0; x < g.width(); x++) {
                if (kind[z][x] != CoolGround.IN) continue;
                int s = ground[z][x] + g.rock(x, z);
                int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
                for (int[] d : sides) {
                    int bx = x + d[0], bz = z + d[1];
                    if (bx < 0 || bz < 0 || bx >= g.width() || bz >= g.height() || kind[bz][bx] == CoolGround.FREE) continue;
                    int bs = ground[bz][bx] + (kind[bz][bx] == CoolGround.IN ? g.rock(bx, bz) : 0);
                    assertTrue(CoolGround.fits(s, ground[z][x], bs, ground[bz][bx]),
                            "rule broken at " + x + "," + z + " against " + bx + "," + bz);
                }
            }
        }
    }

    private static int total(CoolGround g, byte[][] kind) {
        int n = 0;
        for (int z = 0; z < g.height(); z++) for (int x = 0; x < g.width(); x++) if (kind[z][x] == CoolGround.IN) n += g.rock(x, z);
        return n;
    }

    private static CoolGround make(int[][] ground, byte[][] kind, int[][] rock) {
        CoolGround g = new CoolGround(ground[0].length, ground.length);
        for (int z = 0; z < ground.length; z++) {
            for (int x = 0; x < ground[0].length; x++) g.set(x, z, kind[z][x], ground[z][x], rock[z][x]);
        }
        return g;
    }

    @Test
    void theRule() {
        // Level ground: an eighth apart at most.
        assertTrue(CoolGround.fits(9, 0, 8, 0));
        assertFalse(CoolGround.fits(10, 0, 8, 0));
        // Down a block: an even sheet steps down with the ground, an eighth thicker above at most.
        assertTrue(CoolGround.fits(8 + 3, 8, 0 + 3, 0));
        assertTrue(CoolGround.fits(8 + 4, 8, 0 + 3, 0));
        assertFalse(CoolGround.fits(8 + 5, 8, 0 + 3, 0));
        // Thicker below the step: up to an eighth over the column above, no more (a pond's surface is flat).
        assertTrue(CoolGround.fits(0 + 9, 0, 8 + 0, 8));
        assertFalse(CoolGround.fits(0 + 10, 0, 8 + 0, 8));
    }

    @Test
    void aThickLobeOnLevelGroundBecomesARampThatThinsAtItsEdge() {
        int w = 12;
        int[][] ground = new int[1][w];
        byte[][] kind = new byte[1][w];
        int[][] rock = new int[1][w];
        for (int x = 0; x < w; x++) kind[0][x] = x == 0 || x == w - 1 ? CoolGround.OUT : CoolGround.IN;
        for (int x = 1; x < w - 1; x++) rock[0][x] = x < 6 ? 1 : 6;
        CoolGround g = make(ground, kind, rock);
        assertTrue(g.step(Long.MAX_VALUE));
        assertKeepsRule(g, ground, kind);
        assertEquals(1, g.rock(w - 2, 0), "the edge is an eighth");
        for (int x = 1; x < w - 1; x++) assertTrue(g.rock(x, 0) >= 1, "no hole at " + x);
        assertEquals(5 + 5 * 6 - g.cut, total(g, kind), "rock moved, only cut at the edge");
    }

    @Test
    void anEvenSheetDownStepsIsLeftAsItIs() {
        // A staircase a block a column, three eighths of rock down it, thinning to one at the edge: snow layers on a
        // slope.
        int w = 10;
        int[][] ground = new int[1][w];
        byte[][] kind = new byte[1][w];
        int[][] rock = new int[1][w];
        for (int x = 0; x < w; x++) {
            ground[0][x] = (w - x) * 8;
            kind[0][x] = x == w - 1 ? CoolGround.OUT : CoolGround.IN;
            rock[0][x] = x == w - 2 ? 1 : x == w - 3 ? 2 : 3;
        }
        CoolGround g = make(ground, kind, rock);
        g.step(Long.MAX_VALUE);
        assertEquals(0, g.moved + g.cut);
        assertKeepsRule(g, ground, kind);
    }

    @Test
    void aPondInAHollowKeepsItsFlatSurface() {
        // A crater: floor two blocks under the rim, lava standing flat an eighth under the rim's ground.
        int w = 9;
        int[][] ground = new int[1][w];
        byte[][] kind = new byte[1][w];
        int[][] rock = new int[1][w];
        for (int x = 0; x < w; x++) {
            boolean rim = x == 0 || x == w - 1;
            ground[0][x] = rim ? 16 : 0;
            kind[0][x] = rim ? CoolGround.OUT : CoolGround.IN;
            rock[0][x] = rim ? 0 : 15;
        }
        CoolGround g = make(ground, kind, rock);
        g.step(Long.MAX_VALUE);
        assertEquals(0, g.moved + g.cut);
    }

    @Test
    void aFilmBetweenThickColumnsIsFilledNotLeftAHole() {
        int[][] ground = new int[3][3];
        byte[][] kind = new byte[3][3];
        int[][] rock = new int[3][3];
        for (int z = 0; z < 3; z++) {
            for (int x = 0; x < 3; x++) {
                kind[z][x] = CoolGround.IN;
                rock[z][x] = 4;
            }
        }
        rock[1][1] = 0;
        CoolGround g = make(ground, kind, rock);
        g.step(Long.MAX_VALUE);
        assertKeepsRule(g, ground, kind);
        assertTrue(g.rock(1, 1) >= 3);
        assertEquals(32, total(g, kind));
        assertEquals(0, g.cut);
    }

    @Test
    void randomFieldsEndKeepingTheRuleWithNoHolesAndNoRockMade() {
        Random r = new Random(355);
        for (int run = 0; run < 40; run++) {
            int w = 4 + r.nextInt(20), h = 4 + r.nextInt(20);
            int[][] ground = new int[h][w];
            byte[][] kind = new byte[h][w];
            int[][] rock = new int[h][w];
            int before = 0;
            for (int z = 0; z < h; z++) {
                for (int x = 0; x < w; x++) {
                    ground[z][x] = (x + z) * 4 + r.nextInt(24);
                    int k = r.nextInt(10);
                    kind[z][x] = k < 7 ? CoolGround.IN : k < 9 ? CoolGround.OUT : CoolGround.FREE;
                    rock[z][x] = kind[z][x] == CoolGround.IN ? (r.nextInt(4) == 0 ? r.nextInt(30) : 1 + r.nextInt(3)) : 0;
                    before += rock[z][x];
                }
            }
            CoolGround g = make(ground, kind, rock);
            assertTrue(g.step(Long.MAX_VALUE));
            assertKeepsRule(g, ground, kind);
            for (int z = 0; z < h; z++) {
                for (int x = 0; x < w; x++) {
                    if (kind[z][x] == CoolGround.IN && rock[z][x] >= 1) assertTrue(g.rock(x, z) >= 1, "a hole opened");
                }
            }
            assertEquals(before - g.cut, total(g, kind));
        }
    }

    @Test
    void aColumnThatSetBeforeItShowedLavaIsPartOfTheFlow() {
        assertEquals(CoolGround.IN, CoolGround.kindOf(true, true, 3));
        assertEquals(CoolGround.IN, CoolGround.kindOf(true, true, 0)); // shown, set into nothing: filled later
        assertEquals(CoolGround.IN, CoolGround.kindOf(false, true, 2)); // froze before its first lava was shown
        assertEquals(CoolGround.OUT, CoolGround.kindOf(false, true, 0));
        assertEquals(CoolGround.OUT, CoolGround.kindOf(false, false, 0));
        assertEquals(CoolGround.FREE, CoolGround.kindOf(true, false, 3)); // still molten
    }

    @Test
    void aColumnThatSetBeforeItShowedLavaCutsNoRockRoundIt() {
        // A level sheet three eighths thick, one column of it set before its lava was shown.
        int w = 7, h = 7;
        int[][] ground = new int[h][w];
        int[][] rock = new int[h][w];
        byte[][] kind = new byte[h][w];
        for (int z = 0; z < h; z++) {
            for (int x = 0; x < w; x++) {
                boolean edge = x == 0 || z == 0 || x == w - 1 || z == h - 1;
                kind[z][x] = edge ? CoolGround.OUT : CoolGround.IN;
                rock[z][x] = edge ? 0 : 3;
            }
        }
        kind[3][3] = CoolGround.kindOf(false, true, 3);
        CoolGround g = make(ground, kind, rock);
        assertTrue(g.step(Long.MAX_VALUE));
        assertKeepsRule(g, ground, kind);
        // Nothing cut at the column: its rock and that of the columns beside it stay a ramp from the true edge.
        assertEquals(3, g.rock(3, 3));
        assertEquals(2, g.rock(2, 3));
        // Taken for the ground beyond instead, it would be a false edge and cut its neighbours down.
        kind[3][3] = CoolGround.OUT;
        rock[3][3] = 0;
        CoolGround wrong = make(ground, kind, rock);
        assertTrue(wrong.step(Long.MAX_VALUE));
        assertTrue(wrong.rock(2, 3) <= 1 && wrong.rock(4, 3) <= 1 && wrong.rock(3, 2) <= 1);
        assertTrue(total(wrong, kind) < total(g, kind));
    }

    @Test
    void theThicknessScaleThickensSheetsButNotPonds() {
        assertEquals(4.0, CoolGround.shownDepth(2.0, 2.0), 1e-9);
        assertEquals(1.0, CoolGround.shownDepth(0.5, 2.0), 1e-9);
        // A crater pond 70 m deep shows 72 m: two metres over its true surface, a fifth of a block at 10 m a block.
        assertEquals(72.0, CoolGround.shownDepth(70.0, 2.0), 1e-9);
        assertEquals(70.0, CoolGround.shownDepth(70.0, 1.0), 1e-9);
    }
}
