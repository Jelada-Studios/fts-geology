// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CloudNoiseTest {

    @Test
    void repeatsOnEveryFace() {
        for (int k = 0; k < 50; k++) {
            double u = k * 0.0137 % 1, v = k * 0.071 % 1, w = k * 0.0419 % 1;
            double[] a = CloudNoise.texel(7, u, v, w);
            double[] bx = CloudNoise.texel(7, u + 1, v, w);
            double[] by = CloudNoise.texel(7, u, v - 1, w);
            double[] bz = CloudNoise.texel(7, u, v, w + 2);
            for (int c = 0; c < 4; c++) {
                assertEquals(a[c], bx[c], 1e-9);
                assertEquals(a[c], by[c], 1e-9);
                assertEquals(a[c], bz[c], 1e-9);
            }
        }
    }

    @Test
    void cellularNoisePeaksOnItsPointsAndSpreads() {
        double low = 1, high = 0, sum = 0;
        int n = 0;
        for (int x = 0; x < 40; x++) {
            for (int y = 0; y < 40; y++) {
                double v = CloudNoise.worley(3, x / 40.0, y / 40.0, 0.31, 4);
                low = Math.min(low, v);
                high = Math.max(high, v);
                sum += v;
                n++;
            }
        }
        assertTrue(high > 0.85, "a hump over a point: " + high);
        assertTrue(low < 0.35, "a crease between cells: " + low);
        assertTrue(sum / n > 0.3 && sum / n < 0.8);
    }

    @Test
    void cubeHasItsSizeAndUsesTheRange() {
        byte[] cube = CloudNoise.build(5);
        assertEquals(CloudNoise.SIZE * CloudNoise.SIZE * CloudNoise.SIZE * 4, cube.length);
        int[] low = {255, 255, 255, 255}, high = {0, 0, 0, 0};
        for (int i = 0; i < cube.length; i++) {
            int v = cube[i] & 0xFF, c = i & 3;
            low[c] = Math.min(low[c], v);
            high[c] = Math.max(high[c], v);
        }
        for (int c = 0; c < 4; c++) assertTrue(high[c] - low[c] > 120, "channel " + c + ": " + low[c] + ".." + high[c]);
    }

    /** The cube's tables give the very values the hashing noises give, so the 128-texel cube keeps the 64's shapes. */
    @Test
    void tablesGiveTheHashedValues() {
        for (int k = 0; k < 200; k++) {
            double u = k * 0.01371 % 1, v = k * 0.0713 % 1, w = k * 0.04193 % 1;
            double[] a = CloudNoise.texel(9, u, v, w);
            double billows = 0.45 * CloudNoise.perlinFbm(20, u, v, w, 4, 3) + 0.55 * (0.625 * CloudNoise.worley(9, u, v, w, 4)
                    + 0.25 * CloudNoise.worley(10, u, v, w, 8) + 0.125 * CloudNoise.worley(11, u, v, w, 16));
            double puffs = 0.625 * CloudNoise.worley(12, u, v, w, 8) + 0.25 * CloudNoise.worley(13, u, v, w, 16)
                    + 0.125 * CloudNoise.worley(14, u, v, w, 32);
            assertEquals(billows, a[0], 1e-12);
            assertEquals(puffs, a[1], 1e-12);
            assertEquals(CloudNoise.worley(9, u, v, w, 4), a[2], 1e-12);
            assertEquals(CloudNoise.perlinFbm(32, u, v, w, 8, 2), a[3], 1e-12);
        }
    }

    @Test
    void detailCubeRepeatsAndUsesTheRange() {
        byte[] cube = CloudNoise.buildDetail(5);
        int n = CloudNoise.DETAIL_SIZE;
        assertEquals(n * n * n, cube.length);
        int low = 255, high = 0;
        for (byte b : cube) {
            low = Math.min(low, b & 0xFF);
            high = Math.max(high, b & 0xFF);
        }
        assertTrue(high - low > 150, low + ".." + high);
        for (int k = 0; k < 30; k++) {
            double u = k * 0.0137 % 1, v = k * 0.071 % 1, w = k * 0.0419 % 1;
            assertEquals(CloudNoise.detail(5, u, v, w), CloudNoise.detail(5, u + 1, v - 1, w + 2), 1e-9);
        }
    }

    /** Made a few slices at a time, the cube is the one made whole: the cloud keeps its shapes. */
    @Test
    void slicesMakeTheSameCube() {
        byte[] whole = CloudNoise.build(5, 32);
        CloudNoise.Slices slices = new CloudNoise.Slices(5, 32);
        int calls = 0;
        while (!slices.next(5)) calls++;
        assertEquals(6, calls);
        assertArrayEquals(whole, slices.cube());
    }

    /** Each smaller level is the rounded mean of the eight texels under it, down to one texel. */
    @Test
    void mipsAreBoxMeans() {
        int n = 8, channels = 2;
        byte[] cube = new byte[n * n * n * channels];
        java.util.Random rng = new java.util.Random(4);
        for (int i = 0; i < cube.length; i++) cube[i] = (byte) rng.nextInt(256);
        byte[][] mips = CloudNoise.mips(cube, n, channels);
        assertEquals(3, mips.length);
        assertEquals(4 * 4 * 4 * channels, mips[0].length);
        assertEquals(channels, mips[2].length);
        // Texel (1, 2, 3) of level 1, channel 1.
        int sum = 0;
        for (int dz = 0; dz < 2; dz++) {
            for (int dy = 0; dy < 2; dy++) {
                for (int dx = 0; dx < 2; dx++) {
                    sum += cube[(((6 + dz) * n + 4 + dy) * n + 2 + dx) * channels + 1] & 0xFF;
                }
            }
        }
        assertEquals((sum + 4) / 8, mips[0][((3 * 4 + 2) * 4 + 1) * channels + 1] & 0xFF);
        // The last level near the mean of the whole, each level rounding a little.
        long all = 0;
        for (int i = 0; i < cube.length; i += channels) all += cube[i] & 0xFF;
        assertEquals(all / (double) (n * n * n), mips[2][0] & 0xFF, 2.0);
    }
}
