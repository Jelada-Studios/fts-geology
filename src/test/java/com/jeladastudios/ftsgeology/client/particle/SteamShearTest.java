package com.jeladastudios.ftsgeology.client.particle;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SteamShearTest {
    @Test
    void driftingShareStartsAboveTheLowerThirdAndKeepsAnUprightCore() {
        assertEquals(0, SteamShear.shareAt(-1));
        assertEquals(0, SteamShear.shareAt(1.0 / 3));
        assertEquals(0.1015625, SteamShear.shareAt(0.5), 1e-12);
        assertEquals(0.4443359375, SteamShear.shareAt(0.75), 1e-12);
        assertEquals(0.65, SteamShear.shareAt(1), 1e-12);
        assertEquals(0.65, SteamShear.shareAt(2), 1e-12);
    }

    @Test
    void uniformlyDrawnPeelHeightsGiveTheRequiredShareAtEveryHeight() {
        int samples = 100_000;
        double[] heights = {0.0, 1.0 / 3, 0.5, 0.75, 0.9, 1.0};
        int[] peeled = new int[heights.length];
        int core = 0;
        for (int i = 0; i < samples; i++) {
            float peel = SteamShear.peelHeight((i + 0.5) / samples);
            assertTrue(peel >= 1.0 / 3);
            if (Float.isInfinite(peel)) core++;
            else assertTrue(peel <= 1);
            for (int j = 0; j < heights.length; j++) {
                if (peel < heights[j]) peeled[j]++;
            }
        }
        assertEquals(35_000, core);
        for (int j = 0; j < heights.length; j++) {
            assertEquals(SteamShear.shareAt(heights[j]), peeled[j] / (double) samples, 2.0 / samples);
        }
    }

    @Test
    void theInverseDistributionIsOrderedAndSelectsTheCoreAtItsBoundary() {
        assertEquals(1.0 / 3, SteamShear.peelHeight(0), 1e-7);
        assertEquals(Float.POSITIVE_INFINITY, SteamShear.peelHeight(SteamShear.TOP_SHARE));
        assertEquals(Float.POSITIVE_INFINITY, SteamShear.peelHeight(1));
        float last = 0;
        for (int i = 0; i < 6_500; i++) {
            double roll = i / 10_000.0;
            float peel = SteamShear.peelHeight(roll);
            assertTrue(peel >= last);
            assertEquals(roll, SteamShear.shareAt(peel), 1e-7);
            last = peel;
        }
    }

    @Test
    void leanStartsContinuouslyAtEachPeelHeightAndLeavesTheCoreUpright() {
        for (float peel : new float[]{1.0f / 3, 0.5f, 0.75f, 0.95f}) {
            assertEquals(0, SteamShear.leanAt(peel - 0.01, peel));
            assertEquals(0, SteamShear.leanAt(peel, peel));
            assertEquals(2.25e-12, SteamShear.leanAt(peel + 1e-6, peel), 1e-16);
            double last = 0;
            for (int i = 0; i <= 100; i++) {
                double lean = SteamShear.leanAt(i / 100.0, peel);
                assertTrue(lean >= last && lean <= 1);
                last = lean;
            }
        }
        assertEquals(1, SteamShear.leanAt(1, 1.0 / 3), 1e-12);
        assertEquals(0.5625, SteamShear.leanAt(1, 0.5), 1e-12);
        assertEquals(0.25, SteamShear.leanAt(1, 2.0 / 3), 1e-12);
        for (double rise : new double[]{0, 1.0 / 3, 0.5, 0.75, 1}) {
            assertEquals(0, SteamShear.leanAt(rise, Float.POSITIVE_INFINITY));
        }
    }

    @Test
    void onlyPeeledPuffsSwellAndSwellingProgressIsBounded() {
        assertEquals(0, SteamShear.peelProgress(0.4, 0.5));
        assertEquals(0, SteamShear.peelProgress(0.5, 0.5));
        assertEquals(0.5, SteamShear.peelProgress(0.75, 0.5), 1e-12);
        assertEquals(1, SteamShear.peelProgress(1, 0.5));
        assertEquals(1, SteamShear.peelProgress(2, 0.5));
        assertEquals(0, SteamShear.peelProgress(1, Float.POSITIVE_INFINITY));
        assertEquals(0, SteamShear.peelProgress(1, -1));
    }

    @Test
    void windOffsetRespectsBothTheColumnHeightAndTheWindSetting() {
        assertEquals(4, SteamShear.windOffset(10, 100, 1));
        assertEquals(8, SteamShear.windOffset(50, 100, 1));
        assertEquals(1.36, SteamShear.windOffset(50, 2, 1), 1e-12);
        assertEquals(2.72, SteamShear.windOffset(50, 2, 2), 1e-12);
        for (double height : new double[]{0, 1, 8, 15, 50}) {
            for (double wind : new double[]{0, 0.05, 1, 10, 100}) {
                for (double drift : new double[]{0, 0.5, 1, 2}) {
                    double lean = SteamShear.windOffset(height, wind, drift);
                    assertTrue(lean >= 0 && lean <= 8 && lean <= 0.4 * height);
                    assertTrue(lean <= wind * 0.68 * drift);
                }
            }
        }
    }
}
