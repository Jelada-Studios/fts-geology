// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.eruption;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class GeyserTimingTest {
    @Test
    void firstWaitAndPreplayRespectEveryClassAndVaryByPosition() {
        int[] firstMin = {120, 300, 300}, firstMax = {600, 1200, 900};
        int[] warningMin = {30, 60, 120}, warningMax = {60, 120, 300};
        for (int magnitude = 5; magnitude <= 20; magnitude++) {
            Set<Integer> waits = new HashSet<>();
            Set<Integer> warnings = new HashSet<>();
            int cls = GeyserClass.of(magnitude);
            for (long key = -500; key <= 500; key++) {
                int wait = GeyserTiming.firstWaitSeconds(key, magnitude);
                int warning = GeyserTiming.preplaySeconds(key, magnitude);
                assertTrue(wait >= firstMin[cls] && wait <= firstMax[cls]);
                assertTrue(warning >= warningMin[cls] && warning <= warningMax[cls]);
                waits.add(wait);
                warnings.add(warning);
                assertEquals(wait, GeyserTiming.firstWaitSeconds(key, magnitude));
                assertEquals(warning, GeyserTiming.preplaySeconds(key, magnitude));
            }
            assertTrue(waits.size() > 20);
            assertTrue(warnings.size() > 20);
        }
    }

    @Test
    void intervalsFollowTheClassAndThePreviousLargeEruption() {
        for (long key : new long[]{Long.MIN_VALUE, -9, 0, 1, 14_243, Long.MAX_VALUE}) {
            for (int eruption = 1; eruption <= 20; eruption++) {
                int small = GeyserTiming.intervalSeconds(key, 6, eruption, 400, 1);
                int medium = GeyserTiming.intervalSeconds(key, 10, eruption, 900, 1);
                int shortLarge = GeyserTiming.intervalSeconds(key, 16, eruption, 2_999, 1);
                int longLarge = GeyserTiming.intervalSeconds(key, 16, eruption, 3_000, 1);
                assertTrue(small >= 1_200 && small <= 2_700);
                assertTrue(medium >= 2_400 && medium <= 4_800);
                assertTrue(shortLarge >= 2_340 && shortLarge <= 4_290);
                assertTrue(longLarge >= 5_100 && longLarge <= 6_600);
                assertTrue(shortLarge < longLarge);
                assertEquals(Math.round(small * 0.25),
                        GeyserTiming.intervalSeconds(key, 6, eruption, 400, 0.25));
            }
        }
        Set<Integer> intervals = new HashSet<>();
        for (int eruption = 1; eruption <= 30; eruption++) {
            intervals.add(GeyserTiming.intervalSeconds(14_243, 10, eruption, 900, 1));
        }
        assertTrue(intervals.size() > 20);
    }

    @Test
    void onsetIntervalIncludesThePreviousPlayRechargeAndNextWarning() {
        int interval = GeyserTiming.intervalSeconds(1, 10, 1, 900, 1);
        int warning = GeyserTiming.preplaySeconds(1, 10);
        int quiet = GeyserTiming.quietSeconds(interval, 900, 301, warning);
        assertEquals(interval, 45 + 301 + quiet + 1 + warning);
        assertEquals(1, GeyserTiming.quietSeconds(1, 900, 301, warning));
        assertEquals(1, GeyserTiming.quietSeconds(1, Integer.MAX_VALUE, Integer.MAX_VALUE, warning));
        assertEquals(1, GeyserTiming.intervalSeconds(0, 20, 1, 0, 0));
        assertEquals(600 - 46 - 100 - warning - 1, GeyserTiming.quietSeconds(600, 901, 100, warning));
    }

    @Test
    void preplayStrengthClampsAndBuildsSmoothly() {
        assertEquals(0, GeyserTiming.preplayStrength(-1, 1_200));
        assertEquals(0, GeyserTiming.preplayStrength(0, 1_200));
        assertEquals(0.5, GeyserTiming.preplayStrength(600, 1_200), 1e-12);
        assertEquals(1, GeyserTiming.preplayStrength(1_200, 1_200));
        assertEquals(1, GeyserTiming.preplayStrength(2_000, 1_200));
        double last = 0;
        for (int age = 0; age <= 1_200; age++) {
            double strength = GeyserTiming.preplayStrength(age, 1_200);
            assertTrue(strength >= last);
            last = strength;
        }
    }

    @Test
    void aNewlySeenLipWaitsOutEveryActiveStageOnTheSharedClock() {
        long time = 1_000_000;
        for (long key : new long[]{Long.MIN_VALUE, -100, 0, 18, Long.MAX_VALUE}) {
            for (int cls = GeyserClass.SMALL; cls <= GeyserClass.MEDIUM; cls++) {
                int period = GeyserClock.period(key, cls);
                for (int dt = 0; dt < period; dt++) {
                    long now = time + dt;
                    int[] stage = GeyserClock.at(key, cls, now);
                    int wait = GeyserClock.ticksUntilQuiet(key, cls, now);
                    assertEquals(stage[0] == GeyserClock.QUIET, wait == 0);
                    if (wait > 0) {
                        assertTrue(wait <= period);
                        assertEquals(GeyserClock.STEAM, GeyserClock.at(key, cls, now + wait - 1)[0]);
                        assertEquals(GeyserClock.QUIET, GeyserClock.at(key, cls, now + wait)[0]);
                        assertEquals(0, GeyserClock.at(key, cls, now + wait)[1]);
                    }
                    assertArrayEquals(stage, GeyserClock.at(key, cls, now + period));
                }
            }
        }
    }

    @Test
    void largeEruptionsComeShortAndLongAndTheirWaitsFollow() {
        int shortOnes = 0, longOnes = 0;
        for (int n = 1; n <= 200; n++) {
            double share = GeyserTiming.eruptionShare(77_123L, n);
            assertTrue(share >= 0.55 && share <= 1.0, "share " + share);
            int full = 2_400, water = (int) Math.round(full * share);
            int wait = GeyserTiming.intervalSeconds(77_123L, 20, n, water, full, 1);
            if (water < GeyserTiming.SHORT_SHARE * full) {
                shortOnes++;
                assertTrue(wait <= 4_290, "short " + wait);
            } else {
                longOnes++;
                assertTrue(wait >= 5_100 && wait <= 6_600, "long " + wait);
            }
        }
        assertTrue(shortOnes > 20 && longOnes > 20, shortOnes + " short, " + longOnes + " long");
    }
}
