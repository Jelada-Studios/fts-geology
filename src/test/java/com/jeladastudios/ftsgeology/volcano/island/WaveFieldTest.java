// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** On which day the sea takes each column of an island (round 434). */
class WaveFieldTest {

    private static final IslandShape.Plan P = IslandShape.plan(2543, 6912, -3840, 19, 75);
    private static final int HALF = 100, N = 2 * HALF + 1;

    /** A round island of ash, a lobe of lava on its one side; {@code age}: how long its coast has been there, days. */
    private static WaveField.Coast island(double r, boolean lava, float age) {
        short[] top = new short[N * N];
        byte[] rock = new byte[N * N];
        float[] old = new float[N * N];
        Arrays.fill(old, age);
        Arrays.fill(top, (short) -99);
        for (int i = 0; i < top.length; i++) {
            int x = i / N - HALF, z = i % N - HALF;
            double d = Math.hypot(x, z);
            boolean lobe = lava && Math.abs(z) < 22 && x > 0 && x < r + 14;
            if (d < r) top[i] = (short) (8 * Math.min(20, 1 + 0.6 * (r - d)));
            if (lobe) {
                top[i] = 16;
                rock[i] = WaveField.LAVA;
            }
        }
        return new WaveField.Coast(HALF, top, rock, old);
    }

    private static WaveField solve(WaveField.Coast c, double day, double strength) {
        return WaveField.solve(P, c, day, strength, false, 0);
    }

    /** Blocks the coast has gone back by a day, over all of it. */
    private static double back(WaveField f, double r, double day) {
        return r - r * Math.sqrt(f.stands(day) / (double) f.land);
    }

    @Test
    void slowlyAndSlowerAndSlower() {
        WaveField f = solve(island(60, false, 0), 0, 1);
        assertTrue(back(f, 60, 1) < 0.4, "a day " + back(f, 60, 1));
        assertTrue(back(f, 60, 10) > 0.3 && back(f, 60, 10) < 2, "ten days " + back(f, 60, 10));
        assertTrue(back(f, 60, 100) > 2.5 && back(f, 60, 100) < 6.5, "a hundred " + back(f, 60, 100));
        double a = back(f, 60, 1000) - back(f, 60, 100);
        assertTrue(a < 9 && a > 1, "nine hundred more " + a);
    }

    @Test
    void theOpenSeaKnowsHowFarTheLandIs() {
        WaveField.Coast c = island(60, false, 0);
        // A lake in the middle is none of the sea's.
        for (int i = 0; i < c.top().length; i++) if (Math.hypot(i / N - HALF, i % N - HALF) < 8) c.top()[i] = -16;
        WaveField f = solve(c, 0, 1);
        float[] off = f.off(f.gone(0));
        assertEquals(WaveField.DRY, off[HALF * N + HALF], "the lake");
        assertEquals(WaveField.DRY, off[(HALF + 30) * N + HALF], "the land");
        assertEquals(21, off[(HALF + 80) * N + HALF], 1.5);
        assertEquals(21, off[(HALF + 57) * N + HALF + 57], 2.5);
        float[] later = f.off(f.gone(1000));
        assertTrue(later[(HALF + 80) * N + HALF] > off[(HALF + 80) * N + HALF] + 3, "the land goes back");
    }

    @Test
    void aSquareRoundWhatWasBuilt() {
        int n = 40, r = 12;
        for (int[] c : new int[][]{{20, 17}, {0, 0}, {39, 5}, {3, 39}}) {
            boolean[] set = new boolean[n * n];
            set[c[0] * n + c[1]] = true;
            boolean[] out = WaveField.about(set, n, r);
            for (int a = 0; a < n; a++) {
                for (int b = 0; b < n; b++) {
                    assertEquals(Math.abs(a - c[0]) <= r && Math.abs(b - c[1]) <= r, out[a * n + b], c[0] + " " + c[1] + ": " + a + " " + b);
                }
            }
        }
        for (boolean q : WaveField.about(new boolean[n * n], n, r)) assertTrue(!q);
    }

    @Test
    void beyondTheShelfTheFloorGoesDown() {
        double young = 0, old = 0, steep = 0;
        int n = 0;
        for (int x = 0; x < 4000; x += 37) {
            assertEquals(99, IslandWaves.deep(P, x, -x, 0.5, 5000), "the beach is left to the waves");
            double shelf = IslandWaves.deep(P, x, -x, 9, 5000);
            assertTrue(shelf > -7 && shelf < -2, "the shelf stays " + shelf);
            double near = IslandWaves.deep(P, x, -x, 20, 5000), far = IslandWaves.deep(P, x, -x, 40, 5000);
            assertTrue(near < -IslandWaves.BRINK && far > -40, near + " " + far);
            assertTrue(IslandWaves.deep(P, x, -x, 40, 100) >= far, "deeper with the time");
            young += IslandWaves.deep(P, x, -x, 40, 100);
            old += far;
            steep += (near - far) / 20;
            n++;
        }
        assertTrue(steep / n > 1 / 3.0 && steep / n < 0.5, "slope " + steep / n);
        assertTrue(young / n > old / n + 3, young / n + " " + old / n);
    }

    @Test
    void neverUnderHalfHoweverStrong() {
        for (double s : new double[]{0.5, 1, 10}) {
            WaveField f = solve(island(60, true, 0), 0, s);
            assertTrue(f.stands(1e6) >= 0.5 * f.land, "at " + s + " " + f.stands(1e6) + " of " + f.land);
        }
        assertTrue(solve(island(60, true, 0), 0, 3).stands(100) < solve(island(60, true, 0), 0, 1).stands(100));
    }

    @Test
    void anIsletOfAshGoesInWeeks() {
        WaveField f = WaveField.solve(P, island(40, false, 0), 0, 1, true, 0);
        assertTrue(f.stands(10) > 0.85 * f.land, "ten days " + f.stands(10));
        assertTrue(f.stands(35) > 0.2 * f.land);
        assertEquals(0, f.stands(100));
    }

    @Test
    void aLittleEachDay() {
        WaveField f = solve(island(60, true, 0), 0, 1);
        for (int d = 1; d < 400; d++) {
            int went = f.stands(d - 1) - f.stands(d);
            assertTrue(went <= 0.02 * f.land, went + " columns on day " + d);
        }
    }

    @Test
    void theSameEachTimeAndAfterASave() {
        WaveField a = solve(island(60, true, 0), 3, 1), b = solve(island(60, true, 0), 3, 1), c = WaveField.unpack(HALF, 3, 1, a.pack());
        assertArrayEquals(a.falls, b.falls);
        assertArrayEquals(a.falls, c.falls);
        assertEquals(a.land, c.land);
    }

    @Test
    void anOldCoastGoesOnAtItsOwnPace() {
        WaveField fresh = solve(island(60, false, 0), 1000, 1), old = solve(island(60, false, 900), 1000, 1);
        assertEquals(old.land, old.stands(1000));
        assertTrue(old.land - old.stands(1100) < 0.4 * (fresh.land - fresh.stands(1100)));
    }

    /** Lava a few blocks wide with the sea on both sides is gone within weeks, and so is what a slope leaves of it. */
    @Test
    void noStripStands() {
        WaveField.Coast c = island(50, true, 0);
        for (int x = 0; x < 45; x++) {
            for (int z = 60; z < 64; z++) {
                int i = (x + HALF) * N + z + HALF;
                c.top()[i] = 24;
                c.rock()[i] = WaveField.LAVA;
            }
        }
        WaveField f = solve(c, 0, 1);
        for (int day : new int[]{70, 1000, 5000}) {
            int g = f.gone(day), left = 0, single = 0;
            for (int x = -HALF + 1; x < HALF; x++) {
                for (int z = -HALF + 1; z < HALF; z++) {
                    if (f.at(x, z) <= g) continue;
                    if (z >= 60) left++;
                    int by = 0;
                    if (f.at(x + 1, z) > g) by++;
                    if (f.at(x - 1, z) > g) by++;
                    if (f.at(x, z + 1) > g) by++;
                    if (f.at(x, z - 1) > g) by++;
                    if (by < 2) single++;
                }
            }
            assertEquals(0, left, "strip on day " + day);
            assertTrue(single <= 3, single + " teeth on day " + day);
        }
    }

    /** The sea works in from the sea: no pool opens in the island. */
    @Test
    void noPoolOpens() {
        WaveField f = solve(island(60, true, 0), 0, 1);
        for (int day : new int[]{10, 100, 1000}) {
            int g = f.gone(day), pool = 0;
            boolean[] seen = new boolean[N * N];
            int[] stack = new int[N * N];
            int s = 1;
            seen[0] = true;
            while (s > 0) {
                int i = stack[--s];
                for (int k = 0; k < 9; k++) {
                    int x = i / N + k % 3 - 1, z = i % N + k / 3 - 1;
                    if (x < 0 || z < 0 || x >= N || z >= N || seen[x * N + z] || f.falls[x * N + z] > g) continue;
                    seen[x * N + z] = true;
                    stack[s++] = x * N + z;
                }
            }
            for (int i = 0; i < seen.length; i++) if (!seen[i] && f.falls[i] <= g) pool++;
            assertTrue(pool <= 2, pool + " columns of pool on day " + day);
        }
    }

    /** Ground flush with the sea before the coast sinks when the coast leaves it: no ring is left where the shore was. */
    @Test
    void noRingWhereTheShoreWas() {
        WaveField.Coast c = island(60, false, 0);
        int ring = 0;
        for (int i = 0; i < c.top().length; i++) if (Math.abs(Math.hypot(i / N - HALF, i % N - HALF) - 61.2) < 1.2 && c.top()[i] < 0) c.top()[i] = 0;
        WaveField f = solve(c, 0, 1);
        assertEquals(solve(island(60, false, 0), 0, 1).land, f.land);
        for (int i = 0; i < c.top().length; i++) {
            if (c.top()[i] != 0) continue;
            assertTrue((f.falls[i] & 1) == 1);
            if (IslandWaves.shelf(f.workedSince(f.falls[i], 1000)) > -0.5) ring++;
        }
        assertEquals(0, ring);
    }

    @Test
    void theSlopeComesDownOverDays() {
        WaveField f = solve(island(60, false, 0), 0, 1);
        float[] now = f.near(40), then = f.near(60);
        for (int i = 0; i < now.length; i++) assertTrue(then[i] <= now[i] + 1e-4);
        assertTrue(WaveField.bluff(P, 6950, -3800, 1, false) < 2.2 && WaveField.bluff(P, 6950, -3800, 10, false) > 8);
        assertTrue(WaveField.bluff(P, 6950, -3800, 4, true) > WaveField.bluff(P, 6950, -3800, 4, false));
    }

    @Test
    void groundFallsAwayFromABuildAsASlope() {
        int n = 41;
        float[] h = new float[n * n];
        java.util.Arrays.fill(h, WaveField.NO_HOLD);
        h[20 * n + 20] = 10;
        WaveField.slopes(h, n);
        assertTrue(h[20 * n + 20] >= 10 && h[23 * n + 20] >= 9.99 && h[20 * n + 17] >= 9.99);
        for (int d = 1; d <= 20; d++) {
            for (int i : new int[]{(20 + d) * n + 20, (20 - d) * n + 20, 20 * n + 20 + d, 20 * n + 20 - d}) assertEquals(12.4 - 0.8 * d, h[i], 0.01);
        }
        float[] none = new float[n * n];
        java.util.Arrays.fill(none, WaveField.NO_HOLD);
        WaveField.slopes(none, n);
        for (float v : none) assertTrue(v < -900);
    }
}
