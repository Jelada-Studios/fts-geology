// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Random;
import org.junit.jupiter.api.Test;

/** The cut of a tile's valleys: the same to the last bit through the index of its runs as looked over run by run. */
class ValleyCutTest {
    private static final int RUNS = 900;

    /** Rivers of short lengths wandering over the country round a tile, some wide, some troughs. */
    private static ReliefValleys.Channels rivers(Random r, double x0, double z0) {
        float[] ax = new float[RUNS], az = new float[RUNS], bx = new float[RUNS], bz = new float[RUNS];
        float[] za = new float[RUNS], zb = new float[RUNS], half = new float[RUNS], trough = new float[RUNS];
        for (int i = 0; i < RUNS; ) {
            double x = x0 + r.nextInt(2400) - 1100, z = z0 + r.nextInt(2400) - 1100, bed = 62 + r.nextInt(90), wide = 2 + r.nextInt(30);
            float ice = r.nextInt(3) == 0 ? r.nextFloat() : 0;
            for (int k = 5 + r.nextInt(30); k > 0 && i < RUNS; k--, i++) {
                ax[i] = (float) x;
                az[i] = (float) z;
                za[i] = (float) bed;
                x += r.nextGaussian() * 40;
                z += r.nextGaussian() * 40;
                bed -= r.nextDouble();
                bx[i] = (float) x;
                bz[i] = (float) z;
                zb[i] = (float) bed;
                half[i] = (float) wide;
                trough[i] = ice;
            }
        }
        return new ReliefValleys.Channels(ax, az, bx, bz, za, zb, half, trough, new float[RUNS], RUNS);
    }

    private static void sameEitherWay(double x0, double z0) {
        Random r = new Random(418);
        double[] listed = new double[2], bare = new double[2];
        for (int round = 0; round < 6; round++) {
            ReliefValleys.Channels c = rivers(r, x0, z0);
            ReliefValleys.Index index = c.index(x0, z0, x0 + 256, z0 + 256);
            for (int i = 0; i < 1500; i++) {
                double x = x0 + r.nextInt(256), z = z0 + r.nextInt(256), sides = 0.1 + 0.7 * r.nextDouble(), ground = 50 + r.nextDouble() * 220;
                assertEquals(c.cut(x, z, sides, ground, bare, null), c.cut(x, z, sides, ground, listed, index), 0.0);
                assertEquals(bare[0], listed[0], 0.0);
                assertEquals(bare[1], listed[1], 0.0);
            }
        }
    }

    @Test
    void indexChangesNothing() {
        sameEitherWay(-20480, 14336);
    }

    @Test
    void norFarOut() {
        // A block apart is all a float tells out there: the runs' middles are rounded, and none may be passed over for it.
        sameEitherWay(12_000_256, -9_000_192);
    }
}
