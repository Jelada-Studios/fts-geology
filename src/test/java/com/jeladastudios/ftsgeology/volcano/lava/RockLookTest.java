// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** A set flow's look (round 385): one rock palette, blackstone in patches, hollows filled. */
class RockLookTest {

    @Test
    void aFlowHasOnePalette() {
        assertEquals(RockPalette.SMOOTH, RockPalette.of(LavaType.BASALT));
        assertEquals(RockPalette.SMOOTH, RockPalette.of(LavaType.FLUID_BASALT));
        assertEquals(RockPalette.ROUGH, RockPalette.of(LavaType.BASALTIC_ANDESITE));
    }

    @Test
    void blackstoneLiesInPatches() {
        long seed = 12345L;
        int black = 0, changes = 0, n = 0;
        for (int z = 0; z < 64; z++) {
            boolean was = RockPalette.blackstone(seed, 0, z);
            for (int x = 0; x < 64; x++) {
                boolean b = RockPalette.blackstone(seed, x, z);
                if (b) black++;
                if (b != was) changes++;
                was = b;
                n++;
            }
        }
        // Some of the top, not most of it, and in fields: far fewer changes along a row than a speckle would give.
        assertTrue(black > n / 20 && black < n * 6 / 10, "black " + black);
        assertTrue(changes < n / 6, "changes " + changes);
        for (int x = -20; x < 20; x++) {
            double p = RockPalette.patch(seed, x, 7);
            assertTrue(p >= 0 && p < 1);
        }
    }

    @Test
    void aPitIsAHollowAndAStaircaseIsNot() {
        int w = 5, h = 5;
        int[] g = new int[w * h];
        boolean[] known = new boolean[w * h];
        java.util.Arrays.fill(known, true);
        java.util.Arrays.fill(g, 80);
        g[2 * w + 2] = 72;                       // a pit a block deep
        assertTrue(CoolGround.hollowAt(g, known, w, h, 2, 2));
        for (int z = 0; z < h; z++) for (int x = 0; x < w; x++) g[z * w + x] = 80 - 8 * x;   // a staircase down x
        for (int x = 0; x < w; x++) assertFalse(CoolGround.hollowAt(g, known, w, h, x, 2));
        // A trough two columns wide across the stairs' run is a hollow.
        java.util.Arrays.fill(g, 80);
        for (int z = 0; z < h; z++) { g[z * w + 1] = 72; g[z * w + 2] = 72; }
        assertTrue(CoolGround.hollowAt(g, known, w, h, 1, 2));
        assertTrue(CoolGround.hollowAt(g, known, w, h, 2, 2));
        // A gorge deeper than two blocks is the model's to fill, not the evening-out's.
        java.util.Arrays.fill(g, 80);
        g[2 * w + 2] = 40;
        assertFalse(CoolGround.hollowAt(g, known, w, h, 2, 2));
    }

    @Test
    void aSetSheetFillsAPitAndKeepsItsRock() {
        int w = 5, h = 5;
        CoolGround c = new CoolGround(w, h);
        int total = 0;
        for (int z = 0; z < h; z++) {
            for (int x = 0; x < w; x++) {
                int g = x == 2 && z == 2 ? 72 : 80;
                c.set(x, z, CoolGround.IN, g, 3);
                total += 3;
            }
        }
        assertTrue(c.step(Long.MAX_VALUE));
        int sum = 0;
        for (int z = 0; z < h; z++) for (int x = 0; x < w; x++) sum += c.rock(x, z);
        assertEquals(total, sum, "rock is moved, not made");
        int pit = 72 + c.rock(2, 2), side = 80 + c.rock(2, 1);
        // The pit's surface stands within an eighth of its neighbour's: buried, not a dimple a block deep.
        assertTrue(side - pit <= 1, "pit " + pit + " side " + side);
        assertTrue(c.hollows >= 1);
    }

    @Test
    void aSheetOnAStaircaseKeepsItsThickness() {
        int w = 6, h = 3;
        CoolGround c = new CoolGround(w, h);
        for (int z = 0; z < h; z++) for (int x = 0; x < w; x++) c.set(x, z, CoolGround.IN, 80 - 8 * x, 3);
        assertTrue(c.step(Long.MAX_VALUE));
        for (int x = 0; x < w; x++) assertEquals(3, c.rock(x, 1));
    }
}
