// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrustLookTest {

    @Test
    void stagesAtTheServersThresholds() {
        assertEquals(CrustLook.OPEN, CrustLook.stage(0));
        assertEquals(CrustLook.OPEN, CrustLook.stage(40));
        assertEquals(CrustLook.CRUSTED, CrustLook.stage(41));
        assertEquals(CrustLook.CRUSTED, CrustLook.stage(254));
        assertEquals(CrustLook.HOT, CrustLook.stage(255));
        // 0.04 m over 0.25 m, the server's crusted over its hot crust threshold, in the packet's 0..255.
        assertEquals(Math.round(0.04 / 0.25 * 255), CrustLook.CRUSTED_FROM);
    }

    @Test
    void aWallUnderABlockIsOneStrip() {
        float[] out = new float[CrustLook.STRIP * CrustLook.MOST_STRIPS];
        int n = CrustLook.strips(2f, 2.5f, 2f, 2.75f, out);
        assertEquals(1, n);
        assertEquals(2f, out[0], 1e-6);
        assertEquals(2.5f, out[1], 1e-6);
        assertEquals(2f, out[2], 1e-6);
        assertEquals(2.75f, out[3], 1e-6);
        assertEquals(0.5f, out[4], 1e-6);
        assertEquals(0.75f, out[5], 1e-6);
    }

    @Test
    void aTallWallIsCutABlockAtATimeFromTheTop() {
        float[] out = new float[CrustLook.STRIP * CrustLook.MOST_STRIPS];
        int n = CrustLook.strips(0f, 2.5f, 0f, 2.5f, out);
        assertEquals(3, n);
        // Whole strips reach the whole sprite; the lowest takes what is left. No strip is stretched past a block.
        float[] tops = {2.5f, 1.5f, 0.5f}, bottoms = {1.5f, 0.5f, 0f}, reach = {1f, 1f, 0.5f};
        for (int s = 0; s < n; s++) {
            int o = CrustLook.STRIP * s;
            assertEquals(bottoms[s], out[o], 1e-6);
            assertEquals(tops[s], out[o + 1], 1e-6);
            assertEquals(reach[s], out[o + 4], 1e-6);
            assertEquals(out[o + 1] - out[o], out[o + 4], 1e-6, "sprite as tall as the strip");
        }
    }

    @Test
    void unevenEndsRunOutOneAfterTheOther() {
        float[] out = new float[CrustLook.STRIP * CrustLook.MOST_STRIPS];
        int n = CrustLook.strips(0f, 0.5f, 0f, 2f, out);
        assertEquals(2, n);
        // The second strip has no height at a, a block at b.
        assertEquals(0f, out[CrustLook.STRIP], 1e-6);
        assertEquals(0f, out[CrustLook.STRIP + 1], 1e-6);
        assertEquals(0f, out[CrustLook.STRIP + 4], 1e-6);
        assertEquals(1f, out[CrustLook.STRIP + 5], 1e-6);
    }

    @Test
    void aWallWithNoHeightHasNoStrips() {
        float[] out = new float[CrustLook.STRIP * CrustLook.MOST_STRIPS];
        assertEquals(0, CrustLook.strips(1f, 1f, 1f, 1f, out));
    }

    @Test
    void theTallestWallIsCappedAndCoversItsHeight() {
        float[] out = new float[CrustLook.STRIP * CrustLook.MOST_STRIPS];
        int n = CrustLook.strips(0f, 40f, 0f, 40f, out);
        assertEquals(CrustLook.MOST_STRIPS, n);
        assertEquals(0f, out[CrustLook.STRIP * (n - 1)], 1e-6);
    }

    @Test
    void hotCrustIsDrawnDarkerThanCrusted() {
        assertEquals(1f, CrustLook.dim(CrustLook.CRUSTED), 1e-6);
        assertEquals(1f, CrustLook.dim(CrustLook.OPEN), 1e-6);
        assertTrue(CrustLook.dim(CrustLook.HOT) < CrustLook.dim(CrustLook.CRUSTED));
        assertTrue(CrustLook.dim(CrustLook.HOT) > 0f);
    }
}
