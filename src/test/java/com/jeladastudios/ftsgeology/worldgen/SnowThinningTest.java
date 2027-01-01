// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SnowThinningTest {

    private static final int N = 70, X = 3920, Z = 870;

    /** A smooth slope of snow four blocks deep, warm crust laid flat on its whole blocks inside a circle. */
    private static final class Land {
        final byte[] kind = new byte[N * N];
        final int[] top = new int[N * N], block = new int[N * N], base = new int[N * N];

        Land(double fallX, double fallZ, double r) {
            for (int i = 0; i < N; i++) {
                for (int j = 0; j < N; j++) {
                    int c = i * N + j;
                    int s = (int) Math.floor(8 * (90.9 + fallX * i + fallZ * j));
                    boolean warm = Math.hypot(i - N / 2.0, j - N / 2.0) < r;
                    kind[c] = warm ? SnowThinning.WARM : SnowThinning.SNOW;
                    base[c] = Math.floorDiv(s, 8) * 8 - 24;
                    top[c] = warm ? base[c] + 24 : s;
                    block[c] = base[c] + 24;
                }
            }
        }

        int[] plan() {
            return SnowThinning.plan(X, Z, N, N, kind, top, block, base);
        }
    }

    @Test
    void noStepIsLeftThatTheLandHasNot() {
        for (double[] fall : new double[][] {{0, 0}, {0.05, 0}, {-0.08, 0.06}, {0.12, 0.12}}) {
            Land land = new Land(fall[0], fall[1], 13);
            int[] was = land.top.clone(), now = land.plan();
            for (int i = 0; i < N - 1; i++) {
                for (int j = 0; j < N - 1; j++) {
                    for (int o : new int[] {N, 1}) {
                        int a = i * N + j, b = a + o;
                        int land0 = Math.abs(was[a] - was[b]), step = Math.abs(now[a] - now[b]);
                        boolean snow = land.kind[a] == SnowThinning.SNOW, snow2 = land.kind[b] == SnowThinning.SNOW;
                        if (snow && snow2) assertTrue(step <= land0 + 2, "snow " + step + " at " + i + "," + j);
                        // Where the crust itself lies level, the snow beside it is a layer or two over it.
                        if (snow != snow2 && fall[0] == 0 && fall[1] == 0) assertTrue(step <= 2, "edge " + step);
                    }
                }
            }
        }
    }

    @Test
    void theSnowIsWholeAgainPastTheBeltAndNeverHigher() {
        Land land = new Land(0.03, -0.02, 12);
        int[] was = land.top.clone(), now = land.plan();
        int bare = 0, thin = 0;
        for (int i = 0; i < N; i++) {
            for (int j = 0; j < N; j++) {
                int c = i * N + j;
                double d = Math.hypot(i - N / 2.0, j - N / 2.0) - 12;
                assertTrue(now[c] <= was[c] && now[c] >= land.base[c]);
                if (d > SnowThinning.REACH + SnowThinning.FRINGE + 1) assertEquals(was[c], now[c]);
                if (land.kind[c] == SnowThinning.BARE) {
                    bare++;
                    assertTrue(d <= SnowThinning.FRINGE + 1);
                } else if (land.kind[c] == SnowThinning.SNOW && now[c] < was[c]) thin++;
            }
        }
        assertTrue(bare > 20 && bare < 260, "bare " + bare);
        assertTrue(thin > 300, "thinned " + thin);
    }

    @Test
    void aFullBlockOfLayersInTheFringeIsTakenToo() {
        Land land = new Land(0, 0, 12);
        for (int c = 0; c < land.top.length; c++) if (land.kind[c] == SnowThinning.SNOW) land.top[c] = land.block[c] + 8;
        int[] now = land.plan();
        for (int c = 0; c < now.length; c++) if (land.kind[c] == SnowThinning.BARE) assertEquals(land.block[c], now[c]);
    }

    @Test
    void theSnowBesideAHigherPieceOfCrustIsNotTakenUnderIt() {
        Land land = new Land(0.1, 0.03, 13);
        int[] now = land.plan();
        for (int i = 0; i < N - 1; i++) {
            for (int j = 0; j < N; j++) {
                int a = i * N + j, b = a + N;
                boolean s1 = land.kind[a] == SnowThinning.SNOW, s2 = land.kind[b] == SnowThinning.SNOW;
                if (s1 == s2) continue;
                int crust = s1 ? b : a, snow = s1 ? a : b;
                assertTrue(now[snow] >= Math.min(land.top[snow], now[crust] - 2));
            }
        }
    }

    @Test
    void aBeltLookedAtAgainStays() {
        Land land = new Land(0, 0, 12);
        int[] once = land.plan();
        for (int c = 0; c < once.length; c++) {
            land.top[c] = once[c];
            land.block[c] = Math.floorDiv(once[c], 8) * 8;
            if (land.kind[c] == SnowThinning.BARE) land.kind[c] = SnowThinning.OTHER;
        }
        assertArrayEquals(once, land.plan());
    }

    @Test
    void groundUnderAThinCoverIsNotDug() {
        Land land = new Land(0, 0, 10);
        for (int c = 0; c < land.base.length; c++) if (land.kind[c] == SnowThinning.SNOW) land.base[c] = land.block[c] = land.top[c] - 1;
        int[] was = land.top.clone(), now = land.plan();
        for (int c = 0; c < now.length; c++) assertTrue(was[c] - now[c] <= 1);
    }

    @Test
    void fallingSnowFillsTheBeltAsItWasLaid() {
        for (int x = 0; x < 200; x += 7) {
            assertEquals(0, SnowThinning.most(x, 5, 0.0));
            int last = 0;
            for (double d = 0; d < 16; d += 0.5) {
                int most = SnowThinning.most(x, 5, d);
                assertTrue(most >= last && most <= 8);
                last = most;
            }
            assertEquals(8, last);
        }
    }
}
