// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rock kept between a lake's or a pool's bed and the hollows under it (WHOLE_WATERS). */
class WaterFloorTest {

    private static final int FREE = Integer.MAX_VALUE;

    @Test
    void theRockUnderABedIsWhole() {
        // The bed's top block is 59: six blocks of rock, 53 to 58, and the hollow no higher than 52.
        assertEquals(52, WaterFloor.under(60.0));
        assertEquals(52, WaterFloor.under(60.9));
        assertEquals(-9, WaterFloor.under(-0.5));
    }

    @Test
    void aTubeFarFromWaterKeepsItsCourse() {
        double[] y = {50, 50.3, 50.1, 49.8};
        double[] was = y.clone();
        int[] most = {FREE, FREE, 60, FREE};
        WaterFloor.sink(y, most, 0.3);
        assertArrayEquals(was, y, 1e-9);
    }

    @Test
    void aTubeGoesDownBeforeTheLakeAndComesUpBehindIt() {
        double[] y = new double[120];
        int[] most = new int[120];
        Arrays.fill(y, 50);
        Arrays.fill(most, FREE);
        for (int t = 50; t < 60; t++) most[t] = 44;
        WaterFloor.sink(y, most, 0.3);
        for (int t = 0; t < 120; t++) {
            assertTrue(y[t] <= 50 && y[t] >= 44, "step " + t);
            if (most[t] != FREE) assertTrue(y[t] <= most[t]);
            if (t > 0) assertTrue(Math.abs(y[t] - y[t - 1]) <= 0.3 + 1e-9, "step " + t);
        }
        assertEquals(50, y[0], 1e-9);
        assertEquals(50, y[119], 1e-9);
    }

    @Test
    void aTubeThatStartsUnderWaterStartsLow() {
        double[] y = {50, 50, 50};
        WaterFloor.sink(y, new int[] {40, FREE, FREE}, 0.3);
        assertEquals(40, y[0], 1e-9);
        assertEquals(40.6, y[2], 1e-9);
    }

    @Test
    void theCarversKnowEveryPoolAndTheColumnBesideIt() {
        int pools = 0;
        for (long seed : new long[] {12345L, 987654L}) {
            for (int x = -200; x < 200; x += 3) {
                for (int z = -200; z < 200; z += 3) {
                    double e = SwampPools.away(SwampPools.noise(seed, x, z), SwampPools.noise(seed, x, z - 1), SwampPools.noise(seed, x, z + 1),
                            SwampPools.noise(seed, x - 1, z), SwampPools.noise(seed, x + 1, z));
                    boolean near = SwampPools.wanted(seed, x, z) || SwampPools.wanted(seed, x, z - 1) || SwampPools.wanted(seed, x, z + 1)
                            || SwampPools.wanted(seed, x - 1, z) || SwampPools.wanted(seed, x + 1, z);
                    if (near) pools++;
                    assertEquals(near, e == 0.0, x + " " + z);
                }
            }
        }
        assertTrue(pools > 100);
    }
}
