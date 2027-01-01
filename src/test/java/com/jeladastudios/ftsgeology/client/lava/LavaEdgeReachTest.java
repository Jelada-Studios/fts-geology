// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The edge reaching the face of a margin block, and risers coated inside the flow (round 385). */
class LavaEdgeReachTest {

    private static final double N = LavaContour.NEVER;

    @Test
    void aMarginBlockIsCutToItsFace() {
        // Lava came from the west a block at 40 ticks; nothing east, north or south of it.
        double[] a = {N, N, N, 100, 140, N, N, N, N};
        LavaContour.reach(a);
        assertEquals(180, a[5], 1e-9);
        assertEquals(140 + 40 * Math.sqrt(2), a[8], 1e-9);
        // The far side's pixel is reached half a pace after the centre, as the server writes the block.
        double far = LavaContour.arriveAt(a, 15, 8);
        assertTrue(far > 140 && far <= 160 + 1e-9, "far " + far);
        // Every pixel is cut in the end, with the lobes' delay.
        float[] noise = new float[256];
        java.util.Arrays.fill(noise, 0.9f);
        long[] latch = new long[4];
        LavaContour.cut(a, 140 + 40 * Math.sqrt(2) + 10, 10, noise, latch);
        assertTrue(LavaContour.full(latch));
    }

    @Test
    void withoutAMeasuredPaceTheFirstIsTaken() {
        double[] a = {N, N, N, N, 50, N, N, N, N};
        LavaContour.reach(a);
        assertEquals(50 + LavaContour.FIRST_PACE, a[1], 1e-9);
        assertEquals(50 + LavaContour.FIRST_PACE, a[7], 1e-9);
    }

    @Test
    void aBlockWithNoLavaIsLeftAlone() {
        double[] a = {N, 10, N, N, N, N, N, 20, N};
        double[] b = a.clone();
        LavaContour.reach(a);
        assertArrayEquals(b, a, 0);
    }

    @Test
    void knownArrivalsAreKept() {
        double[] a = {90, 100, 110, 100, 120, 140, 130, 150, N};
        LavaContour.reach(a);
        assertEquals(140, a[5], 0);
        assertEquals(150, a[7], 0);
        assertTrue(a[8] > 120 && a[8] < N);
    }

    @Test
    void risersInsideTheFlowAreCoatedButNotOverADrop() {
        // A tread a block over the next one, lava on both: coated.
        assertTrue(LavaSheet.coats(9.3, 9.3, 10.0));
        // A real drop: the lip's bare face.
        assertFalse(LavaSheet.coats(7.9, 7.9, 10.0));
        assertFalse(LavaSheet.coats(9.3, 7.9, 10.0));
    }
}
