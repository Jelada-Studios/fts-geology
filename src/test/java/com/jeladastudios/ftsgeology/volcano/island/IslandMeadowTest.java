// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where and when an island greens, and where its coast is a cliff (round 436). */
class IslandMeadowTest {

    private static final int HALF = 110, N = 2 * HALF + 1;
    private static final long[] SEEDS = {2543, 7, 99, 31337, -6544366995906482556L};

    private static IslandShape.Plan plan(long seed) {
        return IslandShape.plan(seed, 6912, -3840, 19, 75);
    }

    /** A round island: a ring of ash round a crater of lava. */
    private static IslandMeadow.Ground ground(boolean lava) {
        short[] top = new short[N * N];
        byte[] rock = new byte[N * N];
        float[] laid = new float[N * N];
        Arrays.fill(top, (short) -99);
        Arrays.fill(laid, -1);
        for (int i = 0; i < top.length; i++) {
            double d = Math.hypot(i / N - HALF, i % N - HALF);
            if (d < 85) top[i] = (short) (8 * (d < 40 ? 8 : Math.min(21, 1 + 0.5 * (85 - d))));
            if (d < 40 || lava) rock[i] = WaveField.LAVA;
        }
        return new IslandMeadow.Ground(HALF, top, rock, laid);
    }

    private static IslandMeadow solve(long seed, boolean lava) {
        return IslandMeadow.solve(plan(seed), ground(lava), null, null, -1);
    }

    private static boolean[] green(IslandMeadow m, double year, boolean meadowOnly) {
        boolean[] g = new boolean[N * N];
        for (int i = 0; i < g.length; i++) g[i] = m.year(i / N - HALF, i % N - HALF) <= year && !(meadowOnly && m.tuft(i / N - HALF, i % N - HALF));
        return g;
    }

    private static int count(boolean[] g) {
        int n = 0;
        for (boolean b : g) if (b) n++;
        return n;
    }

    /** The sizes of the groups of one kind that hang together, corners too. */
    private static int[] groups(boolean[] g) {
        boolean[] seen = new boolean[g.length];
        int[] stack = new int[g.length], sizes = new int[g.length];
        int k = 0;
        for (int i = 0; i < g.length; i++) {
            if (!g[i] || seen[i]) continue;
            int s = 0;
            stack[s++] = i;
            seen[i] = true;
            while (s > 0) {
                int c = stack[--s];
                sizes[k]++;
                for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
                    int x = c / N + a, z = c % N + b, j = x * N + z;
                    if (x < 0 || z < 0 || x >= N || z >= N || !g[j] || seen[j]) continue;
                    seen[j] = true;
                    stack[s++] = j;
                }
            }
            k++;
        }
        return Arrays.copyOf(sizes, k);
    }

    @Test
    void aMeadowIsClosedInside() {
        for (long seed : SEEDS) {
            IslandMeadow m = solve(seed, false);
            assertTrue(m.colonies.length >= 1 && m.colonies.length <= IslandMeadow.COLONIES, "colonies " + m.colonies.length);
            boolean[] g = green(m, 40, false);
            int in = 0, holes = 0, lone = 0;
            for (int i = 0; i < g.length; i++) {
                int x = i / N, z = i % N;
                if (x < 4 || z < 4 || x >= N - 4 || z >= N - 4) continue;
                int round = 0, beside = 0;
                for (int a = -4; a <= 4; a++) for (int b = -4; b <= 4; b++) if (g[(x + a) * N + z + b]) {
                    round++;
                    if (Math.max(Math.abs(a), Math.abs(b)) == 1) beside++;
                }
                // Within the meadow: nearly all round it is green.
                if (round < 65) continue;
                in++;
                if (g[i]) continue;
                holes++;
                if (beside == 8) lone++;
            }
            assertTrue(in > 800, "seed " + seed + " inside " + in);
            assertTrue(holes < 0.05 * in, "seed " + seed + " holes " + holes + " of " + in);
            assertTrue(lone <= 3, "seed " + seed + " holes of one block " + lone);
        }
    }

    @Test
    void outsideItSmallTufts() {
        for (long seed : SEEDS) {
            IslandMeadow m = solve(seed, false);
            int tufts = 0, large = 0, all = 0;
            for (int s : groups(green(m, 40, false))) {
                if (s > 60) continue;
                all++;
                if (s >= 2 && s <= 14) tufts++;
                else if (s > 14) large++;
            }
            assertTrue(tufts >= 5, "seed " + seed + " tufts " + tufts);
            assertTrue(large <= 0.3 * all, "seed " + seed + " large " + large + " of " + all);
            assertTrue(groups(green(m, 40, false)).length < 110, "seed " + seed + " groups");
        }
    }

    @Test
    void itGrowsYearByYear() {
        for (long seed : SEEDS) {
            IslandMeadow m = solve(seed, false);
            int was = 0;
            for (double y : new double[]{1, 5, 10, 20, 50}) {
                int now = count(green(m, y, false));
                assertTrue(now > was || y == 1 && now == was, "seed " + seed + " year " + y + ": " + now + " after " + was);
                was = now;
            }
            // Single plants the first year, a meadow after ten, not all of it after fifty.
            assertTrue(count(green(m, 1.05, false)) < 40);
            assertTrue(count(green(m, 10.4, true)) > 300, "ten years " + count(green(m, 10.4, true)));
            assertTrue(was < 0.62 * Math.PI * (85 * 85 - 40 * 40), "fifty years " + was);
        }
    }

    @Test
    void bareWhereNothingHolds() {
        for (long seed : SEEDS) {
            IslandMeadow m = solve(seed, false);
            for (int i = 0; i < N * N; i++) {
                double d = Math.hypot(i / N - HALF, i % N - HALF);
                if (d < 32 || d > 82) assertEquals(Double.POSITIVE_INFINITY, m.year(i / N - HALF, i % N - HALF), "at " + d);
            }
            IslandMeadow l = solve(seed, true);
            assertEquals(0, count(green(l, 4.5, false)), "young lava");
            assertTrue(count(green(l, 20, false)) < count(green(m, 20, false)), "lava greens less");
        }
    }

    @Test
    void theSameEveryTime() {
        IslandMeadow a = solve(2543, false), b = solve(2543, false);
        assertArrayEquals(a.pack(), b.pack());
        // Its colonies kept, it comes out the same after a restart.
        assertArrayEquals(a.pack(), IslandMeadow.solve(plan(2543), ground(false), null, a.colonies, -1).pack());
    }

    @Test
    void anOlderIslandFillsInSlowly() {
        IslandMeadow m = IslandMeadow.solve(plan(2543), ground(false), null, null, 30);
        int full = count(green(solve(2543, false), 31, false));
        assertEquals(0, count(green(m, 29.9, false)), "before it was taken over");
        assertTrue(count(green(m, 31.2, false)) < 0.6 * full, "a year on");
        assertTrue(count(green(m, 36, false)) > 0.9 * full, "six years on");
    }

    @Test
    void grassComesBackFromTheMeadowThatIsLeft() {
        IslandShape.Plan p = plan(2543);
        IslandMeadow m = solve(2543, false);
        IslandMeadow.Ground g = ground(false);
        IslandMeadow.Colony c = m.colonies[0];
        // A heap over the outer half of the meadow in the twentieth year.
        for (int i = 0; i < N * N; i++) {
            int dx = i / N - HALF, dz = i % N - HALF;
            if ((dx - c.dx()) * (double) c.dz() - (dz - c.dz()) * (double) c.dx() > 0) g.laid()[i] = 20;
        }
        IslandMeadow n = IslandMeadow.solve(p, g, null, m.colonies, -1);
        int left = 0, was = count(green(m, 20, true));
        for (int i = 0; i < N * N; i++) if (g.laid()[i] < 0 && m.year(i / N - HALF, i % N - HALF) <= 20 && !m.tuft(i / N - HALF, i % N - HALF)) left++;
        int soon = count(green(n, 21.5, true)), later = count(green(n, 24, true)), late = count(green(n, 40, true));
        assertTrue(left < 0.8 * was, "buried " + (was - left));
        assertTrue(soon < was && soon < later && later <= late, "soon " + soon + " later " + later + " late " + late);
        assertTrue(late >= 0.95 * was, "late " + late + " of " + was);
    }

    @Test
    void aHeapBuriesOnlyWhatItCovers() {
        AgainRule.Cone c = new AgainRule.Cone(0, 0, 8, 20, false, 4321, Double.NaN);
        int over = 0, under = 0;
        for (int x = -60; x <= 60; x++) {
            for (int z = -60; z <= 60; z++) {
                double t = AgainRule.top(c, x, z);
                // The ground as the eruption leaves it: the old, eight blocks high, or the heap over it.
                boolean laid = t > 8;
                boolean buried = AgainRule.buries(c, x, z, Math.max(8, t));
                if (laid) assertTrue(buried, "laid at " + x + " " + z);
                if (t < 7.25) assertTrue(!buried, "untouched at " + x + " " + z + ", the heap's slope at " + t);
                if (laid) over++;
                else if (t > -1 && t < 7.25) under++;
            }
        }
        assertTrue(over > 100 && under > 300, "over " + over + " under " + under);
    }

    @Test
    void anIslandPastItsHundredthYearStillGreens() {
        IslandMeadow never = new IslandMeadow(0, new IslandMeadow.Colony[0], -1, new byte[]{IslandMeadow.code(1e6, false)});
        assertEquals(Double.POSITIVE_INFINITY, never.year(0, 0));
        for (double y : new double[]{0, 1, 98, 99.5, 130, 300, 5000}) {
            IslandMeadow m = new IslandMeadow(0, new IslandMeadow.Colony[0], -1, new byte[]{IslandMeadow.code(y, true)});
            assertTrue(m.year(0, 0) < 1e4 && m.tuft(0, 0), "year " + y);
            if (y <= 300) assertTrue(m.year(0, 0) >= y - 1e-6 && m.year(0, 0) < 1.05 * y + 0.2, "year " + y + " comes out as " + m.year(0, 0));
        }
        // Taken over at 130: nothing at once, all of it within some years.
        IslandMeadow m = IslandMeadow.solve(plan(2543), ground(false), null, null, 130);
        int full = count(green(solve(2543, false), 130, false));
        assertEquals(0, count(green(m, 129.9, false)));
        assertTrue(count(green(m, 160, false)) > 0.9 * full, "after thirty years " + count(green(m, 160, false)) + " of " + full);
        // Buried in the year 120: green again some years later.
        IslandMeadow.Ground g = ground(false);
        IslandMeadow old = solve(2543, false);
        IslandMeadow.Colony c = old.colonies[0];
        for (int i = 0; i < N * N; i++) if (Math.hypot(i / N - HALF - c.dx(), i % N - HALF - c.dz()) < 9) g.laid()[i] = 120;
        IslandMeadow n = IslandMeadow.solve(plan(2543), g, null, old.colonies, -1);
        assertTrue(n.year(c.dx(), c.dz()) > 120.9 && n.year(c.dx(), c.dz()) < 140, "comes back in " + n.year(c.dx(), c.dz()));
    }

    @Test
    void anIslandWithoutColoniesLooksForThemAgain() {
        IslandMeadow.Ground bare = ground(false);
        Arrays.fill(bare.top(), (short) 8);
        IslandMeadow none = IslandMeadow.solve(plan(2543), bare, null, null, -1);
        assertEquals(0, none.colonies.length);
        IslandMeadow m = IslandMeadow.solve(plan(2543), ground(false), null, none.colonies, -1);
        assertArrayEquals(solve(2543, false).pack(), m.pack());
        assertTrue(m.colonies.length > 0);
    }

    @Test
    void itRemembersWhereGrassHasStood() {
        IslandMeadow m = solve(2543, false);
        m.stood(3, -4, true);
        m.stood(5, 6, true);
        m.stood(5, 6, false);
        IslandMeadow n = new IslandMeadow(m.half, m.colonies, -1, m.pack());
        n.loadStood(m.packStood());
        assertTrue(n.stood(3, -4) && !n.stood(5, 6) && !n.stood(HALF + 1, 0));
    }

    // ------------------------------------------------------------------ cliffs

    @Test
    void cliffsOnAHeadlandOrTwoOfTheWeatherSide() {
        float[] coast = new float[IslandWaves.WAYS], tall = new float[IslandWaves.WAYS];
        Arrays.fill(coast, 85);
        Arrays.fill(tall, 14);
        for (long seed : SEEDS) {
            IslandShape.Plan p = plan(seed);
            float[] h = SeaCliff.heads(p, coast, tall);
            assertArrayEquals(h, SeaCliff.heads(p, coast, tall));
            int full = 0, heads = 0;
            for (int i = 0; i < h.length; i++) {
                if (h[i] > 0.5) {
                    full++;
                    assertTrue(WaveField.swell(p, i * 2 * Math.PI / h.length) > 0.6, "in the lee");
                    if (h[Math.floorMod(i - 1, h.length)] <= 0.5) heads++;
                }
            }
            assertTrue(heads >= 1 && heads <= 2, "heads " + heads);
            assertTrue(full >= 0.1 * h.length && full <= 0.2 * h.length, "share " + full);
        }
        Arrays.fill(tall, 4);
        for (float v : SeaCliff.heads(plan(2543), coast, tall)) assertEquals(0, v, "low land has no cliff");
    }

    @Test
    void aCliffStandsAndTheRestIsSoft() {
        IslandShape.Plan p = plan(2543);
        for (int x = 0; x < 50; x++) {
            double soft = WaveField.bluff(p, x, 3, 1, false);
            assertEquals(soft, SeaCliff.top(p, x, 3, 1, soft, 0));
            double high = SeaCliff.top(p, x, 3, 1, soft, 1);
            assertTrue(high > 9 && high < 13, "cliff " + high);
            // Rubble in no corner leaves water behind it, and none lies away from the land.
            assertTrue(SeaCliff.rubble(p, x, 3, 2, 3, 1) >= 0);
            assertTrue(SeaCliff.rubble(p, x, 3, 0, 0, 1) < -50 && SeaCliff.rubble(p, x, 3, 1, 2, 0.2) < -50);
        }
    }
}
