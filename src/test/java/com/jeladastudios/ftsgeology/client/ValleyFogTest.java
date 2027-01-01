// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The morning fog: at what hours and in what weather it lies, and that it lies in the low ground and not on the ridges. */
class ValleyFogTest {

    private static final int N = 48;

    @Test void itGathersAtNightAndBurnsOffAfterSunrise() {
        assertEquals(0f, ValleyFog.hour(6_000));
        assertEquals(0f, ValleyFog.hour(12_000));
        assertEquals(0f, ValleyFog.hour(15_999));
        assertTrue(ValleyFog.hour(18_000) > 0.1f && ValleyFog.hour(18_000) < 0.5f);
        assertEquals(1f, ValleyFog.hour(22_500));
        assertEquals(1f, ValleyFog.hour(24_000));
        assertEquals(1f, ValleyFog.hour(24_000 * 7L + 300));
        assertTrue(ValleyFog.hour(1_200) > 0.3f && ValleyFog.hour(1_200) < 0.7f);
        assertEquals(0f, ValleyFog.hour(2_000));
        float last = 1f;
        for (int t = 0; t <= 2_000; t += 50) {
            assertTrue(ValleyFog.hour(t) <= last);
            last = ValleyFog.hour(t);
        }
    }

    @Test void dryAirWindCloudAndRainLeaveNone() {
        assertEquals(0f, ValleyFog.damp(0.35));
        assertTrue(ValleyFog.damp(0.43) > 0.4f);
        assertEquals(1f, ValleyFog.damp(1.0));
        assertEquals(1f, ValleyFog.calm(1f, 1f, 0f));
        assertTrue(ValleyFog.calm(0f, 5f, 80f) > ValleyFog.calm(0f, 5f, 0f) + 0.3f, "a valley's floor lies stiller");
        assertEquals(0f, ValleyFog.calm(7f, 7f, 0f));
        assertTrue(ValleyFog.calm(7.2f, 7.2f, 200f) == 0f, "a strong wind reaches the deepest valley");
        assertEquals(0f, ValleyFog.byWater(0f, 1f), "a desert's lake");
        assertTrue(ValleyFog.byWater(0.3f, 1f) > 0.6f && ValleyFog.byWater(0.3f, 0f) == 0.3f);
        assertEquals(1f, ValleyFog.clear(0.22f, 0f));
        assertTrue(ValleyFog.clear(1f, 0f) < 0.2f);
        assertEquals(0f, ValleyFog.clear(0.22f, 0.3f));
    }

    /** A valley along z, its floor at 70 and twelve chunks wide from rim to rim, its rims at 130; loaded in the middle. */
    private static short[] valley() {
        short[] h = new short[N * N];
        ValleyFog.clear(h);
        for (int z = 12; z < 36; z++) {
            for (int x = 12; x < 36; x++) h[z * N + x] = (short) Math.min(130, 70 + Math.max(0, Math.abs(x - 24) - 1) * 12);
        }
        return h;
    }

    @Test void itFillsTheValleyAndLeavesTheRidgesOut() {
        ValleyFog.Layer layer = new ValleyFog.Layer(N);
        assertTrue(ValleyFog.lay(valley(), new byte[N * N], layer));
        int floor = 24 * N + 24, rim = 24 * N + 31;
        assertTrue(layer.top[floor] > 78 && layer.top[floor] < 110, "over the floor " + layer.top[floor]);
        assertTrue(layer.density[floor] > 0.6f, "thick on the floor " + layer.density[floor]);
        assertTrue(layer.top[rim] < 125, "under the rim " + layer.top[rim]);
    }

    @Test void levelGroundHasAThinMistAndDesertsNone() {
        short[] flat = new short[N * N];
        java.util.Arrays.fill(flat, (short) 70);
        byte[] kind = new byte[N * N];
        ValleyFog.Layer layer = new ValleyFog.Layer(N);
        assertTrue(ValleyFog.lay(flat, kind, layer));
        assertTrue(layer.top[1200] < 76 && layer.density[1200] < 0.15f);
        java.util.Arrays.fill(kind, ValleyFog.WATER);
        assertTrue(ValleyFog.lay(flat, kind, layer));
        assertTrue(layer.density[1200] > 0.30f, "over a lake " + layer.density[1200]);
        java.util.Arrays.fill(kind, ValleyFog.DRY);
        assertTrue(ValleyFog.lay(flat, kind, layer));
        assertEquals(0f, layer.density[1200]);
    }

    @Test void theUnreadTakesTheNearestLandsAndNothingReadIsNothing() {
        ValleyFog.Layer layer = new ValleyFog.Layer(N);
        assertTrue(ValleyFog.lay(valley(), new byte[N * N], layer));
        assertEquals(0f, layer.left[0], "far past the ground read");
        assertEquals(1f, layer.left[24 * N + 24], "on it");
        assertTrue(layer.left[24 * N + 38] > 0f && layer.left[24 * N + 38] < 1f, "just past it");
        for (int i = 0; i < N * N; i++) {
            assertTrue(layer.top[i] >= 70 && layer.top[i] <= 160, "place " + i + ": " + layer.top[i]);
            assertTrue(layer.density[i] >= 0f && layer.density[i] <= 1f);
        }
        short[] none = new short[N * N];
        ValleyFog.clear(none);
        assertFalse(ValleyFog.lay(none, new byte[N * N], layer));
    }

    @Test void withoutWeatherOneNightInFiveHasIt() {
        int nights = 0;
        for (long night = 0; night < 1_000; night++) {
            boolean still = ValleyFog.still(night * 24_000L + 13_000L);
            assertEquals(still, ValleyFog.still(night * 24_000L + 24_500L), "the same past midnight and at sunrise");
            if (still) nights++;
        }
        assertTrue(nights > 150 && nights < 250, "nights " + nights);
    }

    @Test void theEdgeGivesOutBankByBank() {
        for (float bank = 0f; bank <= 1f; bank += 0.1f) {
            assertEquals(0f, ValleyFog.edge(0f, bank));
            assertEquals(1f, ValleyFog.edge(1f, 1f));
            float last = 0f;
            for (float left = 0f; left <= 1f; left += 0.05f) {
                float now = ValleyFog.edge(left, bank);
                assertTrue(now >= last && now - last < 0.2f, "no step at " + left);
                last = now;
            }
        }
        assertTrue(ValleyFog.edge(0.5f, 0.9f) > ValleyFog.edge(0.5f, 0.2f) + 0.3f);
        assertTrue(ValleyFog.soft(26f) > 2f * ValleyFog.soft(5f));
    }

    @Test void deeperValleysHoldMore() {
        float depth = 0f, dense = 0f;
        for (int relief = 0; relief <= 80; relief += 4) {
            assertTrue(ValleyFog.depth(relief, 0f) >= depth && ValleyFog.density(relief, 0f) >= dense);
            depth = ValleyFog.depth(relief, 0f);
            dense = ValleyFog.density(relief, 0f);
        }
        for (int i = 0; i < 400; i++) {
            float bank = ValleyFog.bank(i * 7 - 900, i * 13 - 2_000);
            assertTrue(bank >= 0f && bank <= 1f);
        }
    }
}
