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
}
