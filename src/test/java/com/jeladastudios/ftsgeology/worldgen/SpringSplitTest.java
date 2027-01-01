// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** A hot spring's ring after a quake (round 267): whole, moved as a block, or split by a fault. */
class SpringSplitTest {

    private static int[] ring(int lowN, int low, int highN, int high) {
        int[] r = new int[lowN + highN];
        Arrays.fill(r, 0, lowN, low);
        Arrays.fill(r, lowN, lowN + highN, high);
        Arrays.sort(r);
        return r;
    }

    @Test
    void wholeRingIsNotSplit() {
        assertNull(SpringForm.splitSides(new int[]{70, 70, 71, 71, 71, 72, 72, 72, 73, 73}));
    }

    @Test
    void aSmallStepIsNotAFault() {
        // One block between the two sides is ground, not a scarp.
        assertNull(SpringForm.splitSides(ring(10, 70, 10, 71)));
    }

    @Test
    void aFewHighReadingsAreNotASide() {
        // Under a fifth of the ring standing high is a rock or a bank, not the far side of a fault.
        assertNull(SpringForm.splitSides(ring(18, 70, 2, 76)));
    }

    @Test
    void theSideHoldingTheVentFirst() {
        // Seventy per cent of the ring stands high: the vent's side, tried first.
        assertArrayEquals(new int[]{76, 70}, SpringForm.splitSides(ring(6, 70, 14, 76)));
    }

    @Test
    void nearEvenTheLowSideFirst() {
        // The fault runs by the vent: water goes to the low side.
        assertArrayEquals(new int[]{70, 76}, SpringForm.splitSides(ring(10, 70, 10, 76)));
        assertArrayEquals(new int[]{70, 76}, SpringForm.splitSides(ring(14, 70, 6, 76)));
    }

    @Test
    void spreadIsTheMiddleHalf() {
        assertEquals(0, SpringForm.spread(ring(10, 64, 10, 64)));
        assertEquals(1, SpringForm.spread(new int[]{60, 63, 63, 63, 64, 64, 64, 64, 70}));
    }
}
