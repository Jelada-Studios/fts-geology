// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class ThunderModelTest {

    /** The design's table: distance, a strong stroke's loudness, one of strength 0.6, the pitch, the delay in seconds. */
    private static final double[][] TABLE = {
            {50, 0.99, 0.59, 1.04, 0.1},
            {150, 0.95, 0.57, 1.02, 0.4},
            {300, 0.88, 0.53, 0.98, 0.9},
            {600, 0.75, 0.45, 0.91, 1.7},
            {1000, 0.59, 0.36, 0.84, 2.9},
            {2000, 0.37, 0.22, 0.73, 5.8},
            {3000, 0.26, 0.16, 0.67, 8.7},
            {5000, 0.16, 0.09, 0.60, 14.6},
            {8000, 0.08, 0.05, 0.57, 23.3},
            {12000, 0.0, 0.0, 0.54, 35.0},
    };

    @Test void theTableOfTheDesignHolds() {
        for (double[] row : TABLE) {
            double d = row[0];
            assertEquals(row[1], ThunderModel.volume(d, 1f), 0.011, "strong at " + d);
            assertEquals(row[2], ThunderModel.volume(d, 0.6f), 0.011, "faint at " + d);
            assertEquals(row[3], ThunderModel.pitch(d), 0.011, "pitch at " + d);
            assertEquals(row[4], ThunderModel.delay(d) / 20.0, 0.06, "delay at " + d);
        }
    }

    @Test void loudnessAndPitchOnlyFallWithDistance() {
        float lastV = 2, lastFaint = 2, lastP = 2;
        int lastDelay = -1;
        for (int d = 0; d <= 12_000; d += 25) {
            float v = ThunderModel.volume(d, 1f), f = ThunderModel.volume(d, 0.55f), p = ThunderModel.pitch(d);
            int delay = ThunderModel.delay(d);
            assertTrue(v < lastV || v == 0f, "volume at " + d);
            assertTrue(f < lastFaint || f == 0f, "faint volume at " + d);
            assertTrue(p < lastP, "pitch at " + d);
            assertTrue(delay >= lastDelay, "delay at " + d);
            assertTrue(v >= 0f && v <= 1f && f <= v && p >= 0.5f && p <= 1.06f, "range at " + d);
            lastV = v;
            lastFaint = f;
            lastP = p;
            lastDelay = delay;
        }
        // The change the old thunder lacked: from half a kilometre to five the pitch falls by a quarter and more,
        // the loudness to a fifth.
        assertTrue(ThunderModel.pitch(500) - ThunderModel.pitch(5000) > 0.3f);
        assertTrue(ThunderModel.volume(5000, 1f) < 0.25f * ThunderModel.volume(500, 1f));
    }

    @Test void nothingIsHeardPastTheReach() {
        assertEquals(0f, ThunderModel.volume(12_000, 1f));
        assertEquals(0f, ThunderModel.volume(20_000, 1f));
        assertEquals(0f, ThunderModel.volume(1_100, 1f, 1_100));
        assertEquals(0f, ThunderModel.volume(500, 1f, 0));
        assertTrue(ThunderModel.volume(1_000, 1f, 1_100) > 0.05f);
        assertTrue(ThunderModel.volume(1_000, 1f, 1_100) < ThunderModel.volume(1_000, 1f));
        assertTrue(ThunderModel.layers(12_000, 1f, ThunderModel.REACH, new Random(1)).isEmpty());
        assertTrue(ThunderModel.layers(1_700, 1f, 1_600, new Random(1)).isEmpty());
    }

    @Test void theDelayIsSoundsTravelAndCapped() {
        assertEquals(0, ThunderModel.delay(0));
        assertEquals(20, ThunderModel.delay(343));
        assertEquals(146, ThunderModel.delay(2_500));
        assertEquals(ThunderModel.LATEST, ThunderModel.delay(13_720));
        assertEquals(ThunderModel.LATEST, ThunderModel.delay(1_000_000));
        assertEquals(0, ThunderModel.delay(-5));
    }

    @Test void theBandsMeetAtTheirEnds() {
        assertEquals(ThunderModel.Band.CRACK, ThunderModel.band(0));
        assertEquals(ThunderModel.Band.CRACK, ThunderModel.band(199.9));
        assertEquals(ThunderModel.Band.NEAR, ThunderModel.band(200));
        assertEquals(ThunderModel.Band.NEAR, ThunderModel.band(599.9));
        assertEquals(ThunderModel.Band.MID, ThunderModel.band(600));
        assertEquals(ThunderModel.Band.MID, ThunderModel.band(1999.9));
        assertEquals(ThunderModel.Band.FAR, ThunderModel.band(2000));
        assertEquals(ThunderModel.Band.FAR, ThunderModel.band(4999.9));
        assertEquals(ThunderModel.Band.VERY_FAR, ThunderModel.band(5000));
        assertEquals(ThunderModel.Band.VERY_FAR, ThunderModel.band(11_999));
    }

    @Test void aStrokesStrengthFollowsItsLight() {
        assertEquals(0.55f, ThunderModel.strength(0.75f), 1e-6);
        assertEquals(0.775f, ThunderModel.strength(0.875f), 1e-6);
        assertEquals(1f, ThunderModel.strength(1f), 1e-6);
        assertEquals(1f, ThunderModel.strength(1.3f), 1e-6);
        assertEquals(0.55f, ThunderModel.strength(0.2f), 1e-6);
    }

    @Test void faintFarStrokesAreThinnedAndStrongOnesNever() {
        for (int d = 0; d <= 12_000; d += 100) assertEquals(1f, ThunderModel.hearChance(d, true), "strong at " + d);
        assertEquals(1f, ThunderModel.hearChance(500, false));
        assertEquals(1f, ThunderModel.hearChance(2_000, false));
        assertEquals(0.75f, ThunderModel.hearChance(3_000, false), 1e-6);
        assertEquals(0.5f, ThunderModel.hearChance(4_000, false), 1e-6);
        assertEquals(0.3f, ThunderModel.hearChance(5_000, false), 1e-6);
        assertEquals(0.3f, ThunderModel.hearChance(11_000, false), 1e-6);
        float last = 1;
        for (int d = 0; d <= 12_000; d += 100) {
            float c = ThunderModel.hearChance(d, false);
            assertTrue(c <= last, "at " + d);
            last = c;
        }
    }

    @Test void eachBandHasItsOwnLayers() {
        Random rnd = new Random(318);
        int nearCracks = 0, midSeconds = 0, veryFarThirds = 0;
        int rounds = 2_000;
        for (int i = 0; i < rounds; i++) {
            // Beside the stroke: the crack at once, low, and the peal a few ticks behind it.
            List<ThunderModel.Layer> crack = ThunderModel.layers(80, 1f, ThunderModel.REACH, rnd);
            assertEquals(2, crack.size());
            assertEquals(ThunderModel.Voice.CRACK, crack.get(0).voice());
            assertEquals(0, crack.get(0).delay());
            assertEquals(1.0 - 0.4 * 80 / 200, crack.get(0).volume(), 1e-5);
            assertTrue(crack.get(0).pitch() >= 0.5f && crack.get(0).pitch() <= 0.7f);
            assertEquals(ThunderModel.Voice.NEAR, crack.get(1).voice());
            assertTrue(crack.get(1).delay() >= 2 && crack.get(1).delay() <= 6);
            assertEquals(ThunderModel.volume(80, 1f), crack.get(1).volume(), 1e-6);
            assertEquals(ThunderModel.pitch(80), crack.get(1).pitch(), 0.0501);

            List<ThunderModel.Layer> near = ThunderModel.layers(400, 0.8f, ThunderModel.REACH, rnd);
            assertEquals(ThunderModel.Voice.NEAR, near.get(0).voice());
            assertEquals(0, near.get(0).delay());
            assertEquals(ThunderModel.volume(400, 0.8f), near.get(0).volume(), 1e-6);
            assertEquals(ThunderModel.pitch(400), near.get(0).pitch(), 0.0501);
            if (near.size() > 1) {
                nearCracks++;
                assertEquals(2, near.size());
                assertEquals(ThunderModel.Voice.CRACK, near.get(1).voice());
                assertEquals(0.3f * 0.8f, near.get(1).volume(), 1e-6);
                assertEquals(0.5f, near.get(1).pitch(), 1e-6);
            }

            List<ThunderModel.Layer> mid = ThunderModel.layers(1_000, 1f, ThunderModel.REACH, rnd);
            assertEquals(ThunderModel.Voice.ROLL, mid.get(0).voice());
            assertEquals(ThunderModel.pitch(1_000), mid.get(0).pitch(), 0.0501);
            if (mid.size() > 1) {
                midSeconds++;
                assertEquals(2, mid.size());
                assertEquals(ThunderModel.Voice.ROLL, mid.get(1).voice());
                assertTrue(mid.get(1).delay() >= 10 && mid.get(1).delay() <= 25);
                assertEquals(0.5f * mid.get(0).volume(), mid.get(1).volume(), 1e-6);
                assertEquals(ThunderModel.pitch(1_000) - 0.08f, mid.get(1).pitch(), 1e-6);
            }

            List<ThunderModel.Layer> far = ThunderModel.layers(3_000, 1f, ThunderModel.REACH, rnd);
            assertEquals(2, far.size());
            assertEquals(ThunderModel.pitch(3_000), far.get(0).pitch(), 0.0401);
            assertTrue(far.get(1).delay() >= 12 && far.get(1).delay() <= 30);
            assertEquals(0.7f * far.get(0).volume(), far.get(1).volume(), 1e-6);
            assertTrue(far.get(1).pitch() >= 0.5f && far.get(1).pitch() <= 0.58f);

            List<ThunderModel.Layer> veryFar = ThunderModel.layers(7_000, 1f, ThunderModel.REACH, rnd);
            assertTrue(veryFar.size() == 2 || veryFar.size() == 3);
            assertEquals(0, veryFar.get(0).delay());
            assertTrue(veryFar.get(1).delay() >= 15 && veryFar.get(1).delay() <= 40);
            assertEquals(0.8f * veryFar.get(0).volume(), veryFar.get(1).volume(), 1e-6);
            if (veryFar.size() == 3) {
                veryFarThirds++;
                assertTrue(veryFar.get(2).delay() >= 30 && veryFar.get(2).delay() <= 60);
                assertEquals(0.6f * veryFar.get(0).volume(), veryFar.get(2).volume(), 1e-6);
            }
            for (ThunderModel.Layer l : veryFar) {
                assertEquals(ThunderModel.Voice.ROLL, l.voice());
                assertTrue(l.pitch() >= 0.5f && l.pitch() <= 0.58f);
            }
        }
        assertEquals(0.3, nearCracks / (double) rounds, 0.04);
        assertEquals(0.4, midSeconds / (double) rounds, 0.04);
        assertEquals(0.5, veryFarThirds / (double) rounds, 0.04);
    }

    @Test void everyLayerIsWithinWhatTheGamePlays() {
        Random rnd = new Random(7);
        for (int d = 0; d < 12_000; d += 37) {
            for (float s : new float[]{0.55f, 0.8f, 1f}) {
                List<ThunderModel.Layer> layers = ThunderModel.layers(d, s, ThunderModel.REACH, rnd);
                assertFalse(layers.isEmpty(), "at " + d);
                assertEquals(0, layers.get(0).delay(), "the first at once, at " + d);
                for (ThunderModel.Layer l : layers) {
                    assertTrue(l.volume() > 0f && l.volume() <= 1f, "volume at " + d);
                    assertTrue(l.pitch() >= 0.5f && l.pitch() <= 1.11f, "pitch at " + d);
                    assertTrue(l.delay() >= 0 && l.delay() <= 60, "delay at " + d);
                }
            }
        }
    }
}
