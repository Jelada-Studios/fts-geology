// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The bursts and rests an island's birth comes in (round 423). */
class IslandPulseTest {

    private static final long[] SEEDS = {3, 5, 7, 11, 12345, 424242, -9};

    @Test
    void aRoundOfBurstsBringsWhatAnEvenGrowthBrings() {
        for (long seed : SEEDS) {
            for (int r = 0; r < 4; r++) {
                double sum = 0, most = 0;
                int rests = 0, n = IslandPulse.ROUND * IslandPulse.SLOT;
                for (int t = 0; t < n; t++) {
                    double s = IslandPulse.strength(seed, r * (double) n + t);
                    sum += s;
                    most = Math.max(most, s);
                    if (s < 0.1) rests++;
                }
                assertEquals(1, sum / n, 0.06);
                assertTrue(most > 1.8 && most < 4.6, "most " + most);
                assertTrue(rests > 0.25 * n && rests < 0.65 * n, "rests " + rests / (double) n);
            }
        }
    }

    @Test
    void burstsDifferInSizeAndSomeAreGreat() {
        int great = 0, small = 0;
        for (long seed : SEEDS) {
            for (int n = 0; n < 24; n++) {
                IslandPulse.Burst b = IslandPulse.burst(seed, n);
                assertEquals(b, IslandPulse.burst(seed, n));
                assertTrue(b.from() >= 0 && b.from() + b.length() <= 1);
                if (b.great()) great++;
                if (b.brings() < 0.7) small++;
            }
        }
        assertTrue(great > 24 && great < 80, "great " + great);
        assertTrue(small > 40, "small " + small);
    }

    @Test
    void aGreatBurstBlowsOnceWhateverThePace() {
        for (double pace : new double[]{1, 7.3, 20}) {
            int blown = 0, great = 0;
            for (double t = pace; t < 24 * IslandPulse.SLOT; t += pace) if (IslandPulse.blows(5, t, pace) >= 0) blown++;
            for (int n = 0; n < 24; n++) if (IslandPulse.burst(5, n).great()) great++;
            assertEquals(great, blown);
        }
    }

    @Test
    void theBirthTakesAsLongAndEndsTheSame() {
        IslandShape.Plan p = IslandShape.plan(5, 0, 0, 24, 75);
        IslandBudget.Bed bed = IslandBudget.Bed.empty(p);
        for (int i = 0; i < bed.size(); i++) for (int j = 0; j < bed.size(); j++) bed.set(i, j, -24);
        IslandBudget b = new IslandBudget(p, bed);
        long[] took = new long[2];
        for (int k = 0; k < 2; k++) {
            IslandClock.State s = new IslandClock.State();
            IslandClock.Facts f = new IslandClock.Facts(true, false, 4, false, IslandClock.Fate.ISLE, k == 1);
            while (s.stage != IslandClock.Stage.CLOSING) {
                IslandClock.tick(s, p, b, 2, 1, f);
                took[k]++;
            }
            assertEquals(p.end(), s.crest, 0.01);
        }
        assertEquals(1, took[1] / (double) took[0], 0.08, took[0] + " and " + took[1]);
    }

    @Test
    void aBlownOutPitLiesLowerAndTheOuterSlopeStays() {
        IslandShape.Plan p = IslandShape.plan(5, 0, 0, 24, 75);
        double rc = IslandShape.crater(p, 14);
        int lower = 0, all = 0;
        for (int x = -90; x <= 90; x += 3) {
            for (int z = -90; z <= 90; z += 3) {
                double was = IslandShape.top(p, -24, x, z, 14, 1), now = IslandShape.blown(p, -24, x, z, 14, 1, 3.2);
                assertTrue(now <= was + 1e-6);
                assertTrue(was - now < 6);
                double d = Math.hypot(x, z);
                if (d > 1.7 * rc + 6) assertEquals(was, now, 1e-6);
                if (d < 0.6 * rc) {
                    all++;
                    if (was - now > 1.5) lower++;
                }
            }
        }
        assertTrue(lower > 0.35 * all, lower + " of " + all);
    }

    @Test
    void blastsAreFewBetweenBursts() {
        int rest = 0, burst = 0;
        for (long s = 0; s < 2000; s++) {
            if (IslandPulse.fires(77, s, IslandPulse.REST)) rest++;
            if (IslandPulse.fires(77, s, 2)) burst++;
        }
        assertTrue(rest > 150 && rest < 450, "rest " + rest);
        assertEquals(2000, burst);
    }
}
