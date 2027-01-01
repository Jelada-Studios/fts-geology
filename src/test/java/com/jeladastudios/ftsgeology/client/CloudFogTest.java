// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CloudFogTest {

    private static final float IN = 200f, OUT = 408f;

    /** The game's clear fog at a render distance, as FogRenderer lays it: {start, end}. */
    private static float[] clear(float blocks) {
        return new float[]{blocks - Math.max(4f, Math.min(64f, blocks / 10f)), blocks};
    }

    private static float[] range(float gap, float chunks, float startShare, float endShare) {
        float blocks = chunks * 16f;
        float[] game = clear(blocks), out = new float[2];
        CloudFog.range(IN, OUT, gap, blocks * 4f, game[0] * startShare, game[1] * endShare, blocks, out);
        return out;
    }

    @Test void atTheCloudsLevelItIsTheStretchOfGroundItself() {
        float[] r = range(0f, 32f, 1f, 1f);
        assertEquals(IN, r[0], 1e-3);
        assertEquals(OUT, r[1], 1e-3);
    }

    @Test void theSameStretchOfGroundFromFarBelow() {
        // Clouds at 320 over an eye at 64: clear straight overhead, and to 200 blocks along the ground; gone at 408.
        float gap = 256f;
        float[] r = range(gap, 32f, 1f, 1f);
        assertTrue(r[0] > gap + 60f, "overhead is clear: " + r[0]);
        assertEquals(Math.hypot(IN, gap), r[0], 1e-2);
        assertEquals(Math.hypot(OUT, gap), r[1], 1e-2);
        for (float g : new float[]{0f, 60f, 128f, 256f, 400f}) {
            float[] at = range(g, 48f, 1f, 1f);
            assertEquals(Math.hypot(IN, g), at[0], 1e-2, "gap " + g);
            assertEquals(Math.hypot(OUT, g), at[1], 1e-2, "gap " + g);
        }
    }

    @Test void theRenderDistanceDoesNotSetItInClearAir() {
        // Twelve chunks: the game's fog ends 192 blocks out, nearer than clouds 256 blocks overhead.
        float[] twelve = range(256f, 12f, 1f, 1f), far = range(256f, 32f, 1f, 1f);
        assertEquals(far[0], twelve[0], 1e-3);
        assertEquals(far[1], twelve[1], 1e-3);
        // The game's fog pushed out of sight (Distant Horizons): as in clear air.
        float[] out = new float[2];
        CloudFog.range(IN, OUT, 256f, 768f, 4.0e8f, 8.0e8f, 192f, out);
        assertEquals(far[0], out[0], 1e-3);
        assertEquals(far[1], out[1], 1e-3);
    }

    @Test void whatClosesTheGamesFogClosesTheClouds() {
        float[] clear = range(256f, 12f, 1f, 1f);
        // A downpour: a third off both ends.
        float[] rain = range(256f, 12f, 0.65f, 0.65f);
        assertEquals(clear[0] * 0.65f, rain[0], 1e-2);
        assertEquals(clear[1] * 0.65f, rain[1], 1e-2);
        assertTrue(rain[1] > 256f, "the deck overhead is still seen in the rain: " + rain[1]);
        // The mist in a cloud: from the eye, some twenty blocks.
        float[] out = new float[2];
        CloudFog.range(IN, OUT, 2f, 768f, 0f, 20f, 192f, out);
        assertEquals(0f, out[0], 1e-6);
        assertTrue(out[1] > 20f && out[1] < 60f, "mist " + out[1]);
        // Never further than clear air, and the start never past the end's share.
        for (float s = 0f; s <= 1.2f; s += 0.05f) {
            float[] at = range(256f, 12f, s, s);
            assertTrue(at[1] <= clear[1] + 1e-3 && at[0] <= clear[0] + 1e-3, "share " + s);
            assertTrue(at[0] < at[1], "share " + s);
        }
    }

    @Test void neverPastTheFarPlaneAndAlwaysAStretchToFadeOver() {
        for (float chunks = 2f; chunks <= 48f; chunks += 1f) {
            for (float gap = 0f; gap <= 600f; gap += 40f) {
                float[] r = range(gap, chunks, 1f, 1f);
                float far = chunks * 64f;
                assertTrue(r[1] <= Math.max(1f, far - CloudFog.INSIDE) + 1e-3, chunks + " chunks, gap " + gap + ": " + r[1]);
                assertTrue(r[0] >= 0f && r[0] <= r[1] * 0.85f + 1e-3 && r[1] >= 1f, chunks + " chunks, gap " + gap);
            }
        }
        // Six chunks: the far plane is 384 blocks out, inside the fade's end from the lowlands.
        float[] six = range(256f, 6f, 1f, 1f);
        assertEquals(384f - CloudFog.INSIDE, six[1], 1e-3);
        assertTrue(six[0] > 256f, "overhead still clear at six chunks: " + six[0]);
    }

    @Test void withTheDepthClampedTheFarPlaneDoesNotShortenIt() {
        // Round 382: four chunks, the far plane 256 blocks out, clouds 250 blocks up; clamped, the whole stretch.
        float blocks = 64f;
        float[] game = clear(blocks), cut = new float[2], kept = new float[2];
        CloudFog.range(IN, OUT, 250f, blocks * 4f, game[0], game[1], blocks, cut);
        CloudFog.range(IN, OUT, 250f, Float.POSITIVE_INFINITY, game[0], game[1], blocks, kept);
        assertTrue(cut[1] <= blocks * 4f - CloudFog.INSIDE + 1e-3, "cut short: " + cut[1]);
        assertEquals(Math.hypot(IN, 250f), kept[0], 1e-2);
        assertEquals(Math.hypot(OUT, 250f), kept[1], 1e-2);
    }
}
