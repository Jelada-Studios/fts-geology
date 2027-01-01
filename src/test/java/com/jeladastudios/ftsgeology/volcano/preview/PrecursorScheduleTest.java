// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrecursorScheduleTest {

    private static final long SEED = 0x5EED_1234_ABCDL;

    @Test
    void theStagesComeInTheirOrder() {
        assertEquals(PrecursorSchedule.Stage.QUIET, PrecursorSchedule.stage(-0.1));
        assertEquals(PrecursorSchedule.Stage.QUIET, PrecursorSchedule.stage(0.40));
        assertEquals(PrecursorSchedule.Stage.STEAM, PrecursorSchedule.stage(0.50));
        assertEquals(PrecursorSchedule.Stage.STEAM, PrecursorSchedule.stage(0.75));
        assertEquals(PrecursorSchedule.Stage.BURSTS, PrecursorSchedule.stage(0.80));
        assertEquals(PrecursorSchedule.Stage.BURSTS, PrecursorSchedule.stage(0.90));
        assertEquals(PrecursorSchedule.Stage.CLEARING, PrecursorSchedule.stage(0.95));
        assertEquals(PrecursorSchedule.Stage.CLEARING, PrecursorSchedule.stage(0.995));
        assertEquals(PrecursorSchedule.Stage.OVER, PrecursorSchedule.stage(1.0));
    }

    @Test
    void eachBurstIsLaterAndHigherThanTheOneBefore() {
        for (long seed : new long[]{SEED, 1, -7, 48_000}) {
            double last = PrecursorSchedule.BURSTS, lastHigh = 0;
            for (int k = 0; k < PrecursorSchedule.BURSTS_COUNT; k++) {
                double at = PrecursorSchedule.burstAt(seed, k), high = PrecursorSchedule.burstHeight(k);
                assertTrue(at > last, "burst " + k + " at " + at);
                assertTrue(at < PrecursorSchedule.CLEARING);
                if (k > 0) assertTrue(high >= 1.15 * lastHigh, "burst " + k + " only " + high / lastHigh);
                last = at;
                lastHigh = high;
            }
            assertEquals(1.0, lastHigh, 1e-12);
        }
    }

    @Test
    void burstsComeSome45To80SecondsApartInTheUsualUnrest() {
        double window = 48_000;
        for (int k = 1; k < PrecursorSchedule.BURSTS_COUNT; k++) {
            double gap = (PrecursorSchedule.burstAt(SEED, k) - PrecursorSchedule.burstAt(SEED, k - 1)) * window / 20;
            assertTrue(gap >= 40 && gap <= 80, "gap " + gap + " s");
        }
    }

    @Test
    void everyClientWorksOutTheSameTimetable() {
        for (int k = 0; k < PrecursorSchedule.BURSTS_COUNT; k++) {
            assertEquals(PrecursorSchedule.burstAt(SEED, k), PrecursorSchedule.burstAt(SEED, k));
        }
        for (double p = 0.5; p < 1.0; p += 0.001) {
            for (int j = 0; j < PrecursorSchedule.STEAM_PLUMES; j++) {
                assertEquals(PrecursorSchedule.steamOn(SEED, j, p, 48_000), PrecursorSchedule.steamOn(SEED, j, p, 48_000));
            }
        }
        assertTrue(PrecursorSchedule.burstAt(SEED, 0) != PrecursorSchedule.burstAt(SEED + 1, 0));
    }

    @Test
    void oneSteamPlumeAlwaysRisesAndAtMostThree() {
        for (double length : new double[]{48_000, 7_200}) {
            int most = 0;
            boolean secondSeen = false;
            for (double p = 0.0; p < 1.05; p += 0.0005) {
                int on = 0;
                for (int j = 0; j < PrecursorSchedule.STEAM_PLUMES; j++) {
                    if (PrecursorSchedule.steamOn(SEED, j, p, length)) on++;
                }
                if (p < PrecursorSchedule.STEAM || p >= PrecursorSchedule.END) assertEquals(0, on, "at " + p);
                else assertTrue(on >= 1, "none at " + p);
                if (PrecursorSchedule.steamOn(SEED, 1, p, length)) secondSeen = true;
                most = Math.max(most, on);
            }
            assertTrue(most <= 3);
            assertTrue(secondSeen, "the second plume never rose in a window of " + length);
        }
    }

    @Test
    void steamAndColumnGrow() {
        assertEquals(1.0 / 3.0, PrecursorSchedule.steamHeight(0.5), 1e-9);
        assertEquals(1.0, PrecursorSchedule.steamHeight(0.8), 1e-9);
        assertTrue(PrecursorSchedule.steamHeight(0.6) < PrecursorSchedule.steamHeight(0.7));
        assertEquals(0.0, PrecursorSchedule.columnGrowth(0.95), 1e-9);
        assertEquals(1.0, PrecursorSchedule.columnGrowth(1.0), 1e-9);
        double last = -1;
        for (double p : PrecursorSchedule.PULSES) {
            assertEquals(PrecursorSchedule.Stage.CLEARING, PrecursorSchedule.stage(p));
            assertTrue(p > last);
            last = p;
        }
    }

    @Test
    void aVolcanosWakingFollowsTheSameStages() {
        assertEquals(PrecursorSchedule.Stage.QUIET, PrecursorSchedule.stage(PrecursorSchedule.strato(3, 0.3, 0)));
        assertEquals(PrecursorSchedule.Stage.STEAM, PrecursorSchedule.stage(PrecursorSchedule.strato(3, 0.6, 0)));
        assertEquals(PrecursorSchedule.Stage.BURSTS, PrecursorSchedule.stage(PrecursorSchedule.strato(3, 0.9, 0)));
        assertEquals(PrecursorSchedule.Stage.BURSTS, PrecursorSchedule.stage(PrecursorSchedule.strato(3, 1.0, 0)));
        assertEquals(PrecursorSchedule.Stage.CLEARING, PrecursorSchedule.stage(PrecursorSchedule.strato(1, 1, 0)));
        assertEquals(PrecursorSchedule.Stage.CLEARING, PrecursorSchedule.stage(PrecursorSchedule.strato(1, 1, 0.75)));
        assertEquals(PrecursorSchedule.Stage.CLEARING, PrecursorSchedule.stage(PrecursorSchedule.strato(1, 1, 5)));
        assertEquals(-1, PrecursorSchedule.strato(2, 0.5, 0));
        assertEquals(-1, PrecursorSchedule.strato(0, 0.5, 0));
        // All of its bursts fall within its restless share.
        assertTrue(PrecursorSchedule.burstAt(SEED, PrecursorSchedule.BURSTS_COUNT - 1) < PrecursorSchedule.strato(3, 1.0, 0) + 1e-3);
        assertFalse(PrecursorSchedule.strato(3, 0.95, 0) >= PrecursorSchedule.CLEARING);
    }

    @Test
    void theCloudNoiseIsWantedOnlyRoundTheUnrest() {
        long from = 1_000_000, end = from + 48_000;
        assertFalse(PrecursorSchedule.noiseWanted(from - 24_001, from, end));
        assertTrue(PrecursorSchedule.noiseWanted(from - 24_000, from, end));
        assertTrue(PrecursorSchedule.noiseWanted(from + 10, from, end));
        assertTrue(PrecursorSchedule.noiseWanted(end, from, end));
        // Up to where the unrest is hidden, two hundredths past the eruption.
        assertTrue(PrecursorSchedule.noiseWanted(end + 959, from, end));
        assertFalse(PrecursorSchedule.noiseWanted(end + 960, from, end));
        // A week after the eruption, and a window with no length.
        assertFalse(PrecursorSchedule.noiseWanted(end + 7 * 24_000, from, end));
        assertFalse(PrecursorSchedule.noiseWanted(from, from, from));
    }
}
