// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The pace and the shape of burnt land turning green ({@link GreenRule}). */
class GreenRuleTest {

    private static final int N = 400;
    private static final GreenRule.Land PLAIN = new GreenRule.Land(400, 0.4, 0, 0, 1);

    private static double[] map(long seed, GreenRule.Land l) {
        double[] t = new double[N * N];
        for (int i = 0; i < N * N; i++) t[i] = GreenRule.due(seed, 3000 + i / N, -2000 + i % N, l);
        return t;
    }

    private static double share(double[] t, double age) {
        int n = 0;
        for (double v : t) if (v <= age) n++;
        return n / (double) t.length;
    }

    @Test
    void halfAtOneNearlyAllAtThree() {
        for (long seed : new long[]{12345, 77, -9L}) {
            double[] t = map(seed, PLAIN);
            assertEquals(0, share(t, 0.1), 1e-9, "bare at first");
            assertTrue(share(t, 0.25) < 0.12, "few at a quarter: " + share(t, 0.25));
            assertEquals(0.5, share(t, 1), 0.12);
            assertTrue(share(t, 3) > 0.999);
        }
    }

    @Test
    void greenComesInPatches() {
        double[] t = map(12345, PLAIN);
        for (double age : new double[]{0.3, 0.6, 1, 1.6}) {
            int green = 0, alone = 0, holes = 0;
            for (int x = 1; x < N - 1; x++) {
                for (int z = 1; z < N - 1; z++) {
                    int near = 0;
                    for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) if ((a != 0 || b != 0) && t[(x + a) * N + z + b] <= age) near++;
                    boolean g = t[x * N + z] <= age;
                    if (g) green++;
                    if (g && near == 0) alone++;
                    if (!g && near == 8) holes++;
                }
            }
            assertTrue(alone < 0.03 * green, age + ": single green columns " + alone + " of " + green);
            assertTrue(holes < 0.03 * green, age + ": single holes " + holes + " of " + green);
        }
    }

    @Test
    void landAndCountryChangeThePace() {
        double plain = share(map(5, PLAIN), 1);
        assertTrue(share(map(5, new GreenRule.Land(5, 0.05, 0, 0, 1)), 1) > plain + 0.15, "living edge");
        assertTrue(share(map(5, new GreenRule.Land(400, 0.4, 1, 0, 1)), 1) > plain + 0.15, "wet hollow");
        assertTrue(share(map(5, new GreenRule.Land(400, 0.4, 0, 1, 1)), 1) < plain - 0.08, "steep");
        assertTrue(GreenRule.climate(0.8, 0.4, true) == 1);
        assertTrue(GreenRule.climate(0.0, 0.5, true) > 1.3);
        assertEquals(1.2, GreenRule.climate(2.0, 0.0, false), 1e-9, "dry country a little later");
        assertTrue(GreenRule.climate(-0.2, 0.0, false) < 2.1, "cold and dry");
        assertTrue(share(map(5, new GreenRule.Land(400, 1, 0, 1, 1)), GreenRule.LAST) > 0.999, "a mild country's last ground");
    }

    /** The day, at the default rate of a fifth of a layer a day, the ash is gone from half of the land. */
    private static double halfGone(GreenRule.Land l) {
        double[] t = new double[N * N];
        for (int i = 0; i < t.length; i++) t[i] = GreenRule.gone(9, i / N, i % N, l) / 0.2;
        java.util.Arrays.sort(t);
        return t[t.length / 2];
    }

    @Test
    void ashGoesInTimeForTheGrass() {
        assertEquals(14, halfGone(new GreenRule.Land(100, 0.1, 0, 0, 1)), 3, "the current's rim");
        assertEquals(25, halfGone(new GreenRule.Land(700, 0.65, 0, 0, 1)), 4, "near the vent");
        assertTrue(halfGone(new GreenRule.Land(700, 0.65, 0, 1, 1)) < 18, "a steep slope sheds it");
        double hollow = halfGone(new GreenRule.Land(700, 0.65, 1, 0, 1));
        assertTrue(hollow > 33 && hollow < 45, "a hollow keeps it: " + hollow);
    }

    @Test
    void ashThinsByTheTimeAloneAndIsGoneAtOnceWithTheHalfStepBesideIt() {
        for (int x = 0; x < 300; x++) {
            double gone = GreenRule.gone(3, x, 40, PLAIN), phase = GreenRule.phase(3, x, 40);
            assertTrue(Math.abs(phase) <= 0.5);
            int was = 8;
            for (double t = 0; t < gone; t += 0.1) {
                int now = GreenRule.left(gone, phase, t, 8);
                assertTrue(now >= 1 && now <= was && was - now <= 1, "a layer at a time");
                assertTrue(GreenRule.left(gone, phase, t, 4) >= 1, "the half step's with the block's");
                was = now;
            }
            assertEquals(0, GreenRule.left(gone, phase, gone, 8));
            assertEquals(0, GreenRule.left(gone, phase, gone, 4));
        }
    }

    @Test
    void fallenAshGoesThinAndFarFirst() {
        double pace = 1, day = 0.2;
        assertEquals(40, GreenRule.fallGone(8, pace) / day, 1e-9);
        assertEquals(5, GreenRule.fallGone(1, pace) / day, 1e-9);
        assertTrue(GreenRule.fallGone(0.1, pace) > 0);
        for (int x = 0; x < 300; x++) {
            double p = GreenRule.pace(5, x, 9, 0, 0);
            assertTrue(p > 0.45 && p < 1.55);
            assertTrue(GreenRule.pace(5, x, 9, 1, 0) > p && GreenRule.pace(5, x, 9, 0, 1) < p);
        }
    }

    @Test
    void ashOfUnknownDepthLosesTheSameInOneStretchAsInMany() {
        for (int x = 0; x < 300; x++) {
            double pace = GreenRule.pace(5, x, 9, 0.3, 0), phase = GreenRule.phase(5, x, 9);
            assertEquals(0, GreenRule.lost(pace, phase, 0), "none the moment it fell");
            int sum = 0;
            for (int i = 0; i < 200; i++) {
                int n = GreenRule.lost(pace, phase, (i + 1) * 0.05) - GreenRule.lost(pace, phase, i * 0.05);
                assertTrue(n == 0 || n == 1);
                sum += n;
            }
            assertEquals(GreenRule.lost(pace, phase, 200 * 0.05), sum);
        }
    }
}
