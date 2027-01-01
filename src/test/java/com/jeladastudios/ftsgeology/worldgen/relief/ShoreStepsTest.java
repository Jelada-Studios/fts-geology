// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import org.junit.jupiter.api.Test;

import java.util.function.IntBinaryOperator;

import static org.junit.jupiter.api.Assertions.*;

/** The way out of still water: the first land half a block over it, and no whole step behind. */
class ShoreStepsTest {

    private static final int W = 80;
    /** A lake west of x 5. */
    private static final IntBinaryOperator LAKE = (x, z) -> x < 5 ? W : ShoreSteps.DRY;

    private static byte[] plan(IntBinaryOperator ground, IntBinaryOperator water) {
        return ShoreSteps.plan(0, 0, ground, water);
    }

    private static byte at(byte[] p, int x) {
        return p[x * 16 + 7];
    }

    @Test
    void levelShoreTakesASlabWhereTheBankRises() {
        byte[] p = plan((x, z) -> x < 5 ? W - 2 : x == 5 ? W : W + 1, LAKE);
        assertEquals(ShoreSteps.ON, at(p, 5));
        assertEquals(ShoreSteps.WHOLE, at(p, 6));
        assertEquals(ShoreSteps.NONE, at(p, 7));
        assertEquals(ShoreSteps.NONE, at(p, 4));
    }

    @Test
    void theSecondColumnTakesTheSlabWhereTheRiseBeginsThere() {
        byte[] p = plan((x, z) -> x < 5 ? W - 2 : x <= 6 ? W : W + 1, LAKE);
        assertEquals(ShoreSteps.NONE, at(p, 5));
        assertEquals(ShoreSteps.ON, at(p, 6));
    }

    @Test
    void aShoreABlockOverTheWaterIsCutByHalf() {
        byte[] p = plan((x, z) -> x < 5 ? W - 2 : W + 1, LAKE);
        assertEquals(ShoreSteps.CUT, at(p, 5));
        assertEquals(ShoreSteps.WHOLE, at(p, 6));
    }

    @Test
    void steepAndHighBanksAreLeft() {
        byte[] p = plan((x, z) -> x < 5 ? W - 2 : W + 1 + (x - 5), LAKE);
        for (int x = 0; x < 16; x++) assertEquals(ShoreSteps.NONE, at(p, x));
        p = plan((x, z) -> x < 5 ? W - 2 : W + 4, LAKE);
        for (int x = 0; x < 16; x++) assertEquals(ShoreSteps.NONE, at(p, x));
    }

    @Test
    void waterAtTwoLevelsNearIsNoShore() {
        byte[] p = plan((x, z) -> x < 5 ? W - 2 : W + 1, (x, z) -> x >= 5 ? ShoreSteps.DRY : z < 9 ? W : W - 1);
        assertEquals(ShoreSteps.NONE, p[5 * 16 + 7]);
        assertEquals(ShoreSteps.NONE, p[5 * 16 + 12]);
    }

    @Test
    void aChunkWithNoWaterNearIsNotLookedAt() {
        assertNull(plan((x, z) -> W, (x, z) -> ShoreSteps.DRY));
    }

    @Test
    void theNextChunkAgreesAcrossTheEdge() {
        IntBinaryOperator lake = (x, z) -> x < 15 ? W : ShoreSteps.DRY, ground = (x, z) -> x < 15 ? W - 2 : W + 1;
        assertEquals(ShoreSteps.CUT, ShoreSteps.plan(0, 0, ground, lake)[15 * 16 + 7]);
        assertEquals(ShoreSteps.WHOLE, ShoreSteps.plan(16, 0, ground, lake)[7]);
    }
}
