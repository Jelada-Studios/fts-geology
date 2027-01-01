// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The plain arithmetic of the smooth lava edge and surface (round 306, client-smooth design step 1). */
class LavaContourTest {

    @Test
    void theToeRisesAsTheSquareRootAndThenStandsFull() {
        assertEquals(0, LavaContour.toe(-1, 2, 5), 1e-12);
        assertEquals(0, LavaContour.toe(0, 2, 5), 1e-12);
        assertEquals(2 * Math.sqrt(0.25), LavaContour.toe(1.25, 2, 5), 1e-12);
        assertEquals(2, LavaContour.toe(5, 2, 5), 1e-12);
        assertEquals(2, LavaContour.toe(50, 2, 5), 1e-12);
        // A wall where the toe has no length.
        assertEquals(2, LavaContour.toe(0.01, 2, 0), 1e-12);
        // Rising all the way, never falling.
        double last = 0;
        for (double d = 0; d < 6; d += 0.1) {
            double h = LavaContour.toe(d, 2, 5);
            assertTrue(h >= last);
            last = h;
        }
    }

    @Test
    void theToeLengthIsHulmes() {
        // H = 2 m, 2600 kg/m^3, 1e3 Pa: about 50 m (five blocks); ten times the strength, a tenth of it.
        assertEquals(51.0, LavaContour.toeLength(2, 2600, 1e3), 0.1);
        assertEquals(5.1, LavaContour.toeLength(2, 2600, 1e4), 0.01);
    }

    @Test
    void bilinearMeetsTheCornersAndTheMiddle() {
        assertEquals(1, LavaContour.bilinear(1, 2, 3, 4, 0, 0), 1e-12);
        assertEquals(2, LavaContour.bilinear(1, 2, 3, 4, 1, 0), 1e-12);
        assertEquals(3, LavaContour.bilinear(1, 2, 3, 4, 0, 1), 1e-12);
        assertEquals(4, LavaContour.bilinear(1, 2, 3, 4, 1, 1), 1e-12);
        assertEquals(2.5, LavaContour.bilinear(1, 2, 3, 4, 0.5, 0.5), 1e-12);
    }

    @Test
    void arrivalBetweenColumnCentres() {
        // Arrival rising by 10 ticks a block eastward: a pixel's arrival is its own place's, from the block centre.
        double[] a = new double[9];
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) a[(dz + 1) * 3 + dx + 1] = 100 + 10 * dx;
        for (int i = 0; i < 16; i++) {
            double u = (i + 0.5) / 16 - 0.5;
            assertEquals(100 + 10 * u, LavaContour.arriveAt(a, i, 7), 1e-9);
        }
        // Continuous across the middle of the block.
        assertEquals(LavaContour.arriveAt(a, 8, 8) - LavaContour.arriveAt(a, 7, 8), 10 / 16.0, 1e-9);
    }

    private static double[] eastward(double at, double perBlock) {
        double[] a = new double[9];
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) a[(dz + 1) * 3 + dx + 1] = at + perBlock * dx;
        return a;
    }

    private static int count(long[] latch) {
        return Long.bitCount(latch[0]) + Long.bitCount(latch[1]) + Long.bitCount(latch[2]) + Long.bitCount(latch[3]);
    }

    @Test
    void theEdgeMovesAPixelAtATimeAndTheLatchHolds() {
        // A front going east at a pixel a tick: 16 ticks a block. No noise.
        double[] a = eastward(100, 16);
        float[] noise = new float[256];
        long[] latch = new long[4];
        int was = 0;
        for (int now = 90; now <= 110; now++) {
            LavaContour.cut(a, now, 0, noise, latch);
            int n = count(latch);
            // Each tick at most one more column of pixels (16) comes in.
            assertTrue(n - was <= 16, "tick " + now + " added " + (n - was));
            assertEquals(0, n % 16, "whole pixel columns on a straight front");
            was = n;
        }
        assertTrue(LavaContour.full(latch));
        // The arrivals revised to much later: nothing drawn goes back.
        double[] later = eastward(1000, 16);
        LavaContour.cut(later, 120, 0, noise, latch);
        assertTrue(LavaContour.full(latch));
    }

    @Test
    void aPixelOnceInsideStaysInsideWhenTheFrontStops() {
        double[] a = eastward(100, 16);
        float[] noise = new float[256];
        long[] latch = new long[4];
        LavaContour.cut(a, 100, 0, noise, latch);
        int n = count(latch);
        assertTrue(n > 0 && n < 256);
        double[] stopped = new double[9];
        java.util.Arrays.fill(stopped, LavaContour.NEVER);
        for (int now = 100; now < 200; now++) LavaContour.cut(stopped, now, 0, noise, latch);
        assertEquals(n, count(latch));
    }

    @Test
    void classifyBracketsTheCut() {
        double[] a = eastward(100, 16);
        assertEquals(LavaContour.OUTSIDE, LavaContour.classify(a, 83, 4));
        assertEquals(LavaContour.CROSSING, LavaContour.classify(a, 100, 4));
        assertEquals(LavaContour.INSIDE, LavaContour.classify(a, 120, 4));
        // Wherever classify says outside or inside, the pixels agree.
        float[] noise = new float[256];
        LavaContour.fillNoise(5, -7, noise);
        for (int now = 70; now < 130; now++) {
            long[] latch = new long[4];
            LavaContour.cut(a, now, 4, noise, latch);
            int c = LavaContour.classify(a, now, 4);
            if (c == LavaContour.OUTSIDE) assertEquals(0, count(latch));
            if (c == LavaContour.INSIDE) assertEquals(256, count(latch));
        }
    }

    @Test
    void theNoiseIsFixedAndInRange() {
        float[] one = new float[256], two = new float[256];
        LavaContour.fillNoise(-3, 12, one);
        LavaContour.fillNoise(-3, 12, two);
        assertArrayEquals(one, two);
        double sum = 0;
        for (int x = -200; x < 200; x++) {
            for (int z = -50; z < 50; z++) {
                float n = LavaContour.noise(x, z);
                assertTrue(n >= 0 && n < 1);
                assertEquals(n, LavaContour.noise(x, z));
                sum += n;
            }
        }
        double mean = sum / (400 * 100);
        assertTrue(mean > 0.35 && mean < 0.65, "mean " + mean);
        // Smooth enough for lobes: neighbouring pixels are mostly near each other.
        int near = 0, all = 0;
        for (int x = 0; x < 300; x++) {
            all++;
            if (Math.abs(LavaContour.noise(x, 7) - LavaContour.noise(x + 1, 7)) < 0.15) near++;
        }
        assertTrue(near > all * 0.8, near + " of " + all);
    }

    @Test
    void noiseMakesTheEdgeLobed() {
        // Same straight front, with noise: rows of the block come in at different ticks.
        double[] a = eastward(100, 16);
        float[] noise = new float[256];
        LavaContour.fillNoise(40, 40, noise);
        long[] latch = new long[4];
        LavaContour.cut(a, 104, 24, noise, latch);
        int min = 16, max = 0;
        for (int j = 0; j < 16; j++) {
            int row = 0;
            for (int i = 0; i < 16; i++) if (LavaContour.set(latch, i, j)) row++;
            min = Math.min(min, row);
            max = Math.max(max, row);
        }
        assertTrue(max > min, "rows " + min + ".." + max);
    }

    @Test
    void rowsCoverExactlyTheSetPixels() {
        java.util.Random r = new java.util.Random(306);
        int[] out = new int[4 * 128];
        for (int trial = 0; trial < 200; trial++) {
            long[] latch = {r.nextLong() & r.nextLong(), r.nextLong(), r.nextLong() | r.nextLong(), trial % 3 == 0 ? -1L : r.nextLong()};
            int n = LavaContour.rects(latch, 1, out);
            int[] cover = new int[256];
            for (int k = 0; k < n; k++) {
                for (int j = out[4 * k + 1]; j < out[4 * k + 3]; j++) {
                    for (int i = out[4 * k]; i < out[4 * k + 2]; i++) cover[j * 16 + i]++;
                }
            }
            for (int j = 0; j < 16; j++) {
                for (int i = 0; i < 16; i++) {
                    assertEquals(LavaContour.set(latch, i, j) ? 1 : 0, cover[j * 16 + i], "trial " + trial + " pixel " + i + "," + j);
                }
            }
        }
    }

    @Test
    void aFullBlockIsOneQuadAndRowsMerge() {
        int[] out = new int[4 * 128];
        assertEquals(1, LavaContour.rects(new long[]{-1L, -1L, -1L, -1L}, 1, out));
        assertArrayEquals(new int[]{0, 0, 16, 16}, java.util.Arrays.copyOf(out, 4));
        // The left half set: one rectangle.
        long half = 0;
        for (int j = 0; j < 4; j++) half |= 0xFFL << (j * 16);
        assertEquals(1, LavaContour.rects(new long[]{half, half, half, half}, 1, out));
        assertArrayEquals(new int[]{0, 0, 8, 16}, java.util.Arrays.copyOf(out, 4));
        // In quarter blocks the same.
        assertEquals(1, LavaContour.rects(new long[]{half, half, half, half}, 4, out));
        assertArrayEquals(new int[]{0, 0, 8, 16}, java.util.Arrays.copyOf(out, 4));
        assertEquals(0, LavaContour.rects(new long[4], 1, out));
    }

    @Test
    void cornersAreTheMeanOfTheFlowsColumns() {
        assertEquals(2.5, LavaContour.corner(1, true, 2, true, 3, true, 4, true), 1e-12);
        assertEquals(2, LavaContour.corner(1, true, 3, true, 99, false, 99, false), 1e-12);
        assertTrue(Double.isNaN(LavaContour.corner(1, false, 2, false, 3, false, 4, false)));
    }

    @Test
    void flowUvMatchesVanillaAtTheCorners() {
        for (int k = 0; k < 16; k++) {
            double angle = LavaContour.angle16(k);
            // As vanilla's LiquidBlockRenderer: atan2 of the flow less a quarter turn.
            float turn = (float) Math.atan2(Math.sin(angle), Math.cos(angle)) - (float) (Math.PI / 2);
            double s = Math.sin(turn) * 0.25, c = Math.cos(turn) * 0.25;
            double[][] want = {
                    {8 + (-c - s) * 16, 8 + (-c + s) * 16},
                    {8 + (-c + s) * 16, 8 + (c + s) * 16},
                    {8 + (c + s) * 16, 8 + (c - s) * 16},
                    {8 + (c - s) * 16, 8 + (-c - s) * 16}};
            double[][] at = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
            double[] uv = new double[2];
            for (int q = 0; q < 4; q++) {
                LavaContour.flowUv(angle, at[q][0], at[q][1], uv);
                assertEquals(want[q][0], uv[0], 1e-5, "dir " + k + " corner " + q);
                assertEquals(want[q][1], uv[1], 1e-5, "dir " + k + " corner " + q);
                assertTrue(uv[0] >= 0 && uv[0] <= 16 && uv[1] >= 0 && uv[1] <= 16);
            }
        }
    }

    @Test
    void directionsRoundTrip() {
        for (int k = 0; k < 16; k++) {
            double a = LavaContour.angle16(k);
            assertEquals(k, LavaContour.dir16(Math.cos(a), Math.sin(a)));
        }
        assertEquals(0, LavaContour.dir16(1, 0));
        assertEquals(4, LavaContour.dir16(0, 1));
        assertEquals(8, LavaContour.dir16(-1, 0));
    }

    @Test
    void smoothstepEnds() {
        assertEquals(0, LavaContour.smooth(-1), 0);
        assertEquals(0.5, LavaContour.smooth(0.5), 1e-12);
        assertEquals(1, LavaContour.smooth(2), 0);
    }
}
