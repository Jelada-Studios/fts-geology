// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import org.junit.jupiter.api.Test;

/** The geothermal fields' mask (THERMAL_FIELDS), worked out from the seed with no world. */
class ThermalFieldsTest {
    private static final long[] SEEDS = {12345L, 424242L, 2024L};

    /** The widest a field's floor is, corner to corner, on a grid of eight blocks, and its share of its cell. */
    private static double[] extent(long seed, ThermalFields.Field f) {
        int half = 800, step = 8, x0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z0 = x0, z1 = x1, n = 0;
        for (int dx = -half; dx <= half; dx += step) {
            for (int dz = -half; dz <= half; dz += step) {
                int x = (int) f.x() + dx, z = (int) f.z() + dz;
                if (ThermalFields.shape(seed, f, x, z) <= ThermalFields.EDGE) continue;
                n++;
                x0 = Math.min(x0, x); x1 = Math.max(x1, x);
                z0 = Math.min(z0, z); z1 = Math.max(z1, z);
            }
        }
        return new double[] {n == 0 ? 0 : Math.max(x1 - x0, z1 - z0), n == 0 ? 0 : 2.0 * step * Math.sqrt(n / Math.PI),
                n * step * step / (ThermalFields.CELL * ThermalFields.CELL)};
    }

    @Test
    void aFieldIsAFewHundredBlocksAcross() {
        for (long seed : SEEDS) {
            double share = 0, mean = 0;
            int n = 0;
            for (int cx = 0; cx < 6; cx++) {
                for (int cz = 0; cz < 6; cz++) {
                    double[] e = extent(seed, ThermalFields.candidate(seed, cx, cz, 0));
                    assertTrue(e[0] > 120 && e[0] < 700, "field " + cx + "," + cz + " reaches " + e[0]);
                    mean += e[1];
                    share += e[2];
                    n++;
                }
            }
            assertTrue(mean / n > 200 && mean / n < 420, "mean width " + mean / n);
            assertTrue(share / n > 0.01 && share / n < 0.05, "share of the hot country " + share / n);
        }
    }

    @Test
    void ordinaryCountryLiesBetweenTheFields() {
        for (long seed : SEEDS) {
            double sum = 0;
            int n = 0;
            for (int cx = 0; cx < 12; cx++) {
                for (int cz = 0; cz < 12; cz++) {
                    ThermalFields.Field a = ThermalFields.candidate(seed, cx, cz, cx & 7);
                    double near = Double.MAX_VALUE;
                    for (int i = -2; i <= 2; i++) {
                        for (int j = -2; j <= 2; j++) {
                            if (i == 0 && j == 0) continue;
                            ThermalFields.Field b = ThermalFields.candidate(seed, cx + i, cz + j, (cx + i) & 7);
                            near = Math.min(near, Math.hypot(a.x() - b.x(), a.z() - b.z()) - a.r() - b.r());
                        }
                    }
                    assertTrue(near > 100, "gap " + near);
                    sum += near;
                    n++;
                }
            }
            assertTrue(sum / n > 700 && sum / n < 1500, "the nearest field lies " + sum / n + " off");
        }
    }

    @Test
    void aFieldReachesNoFurtherOutOfItsCellThanIsAsked() {
        // depth() asks the cells within SPILL of a column.
        double r = ThermalFields.R_MAX * Math.sqrt(ThermalFields.STRETCH) * 1.5;
        assertTrue(r + ThermalFields.JITTER * ThermalFields.CELL <= ThermalFields.CELL / 2 + ThermalFields.SPILL + 1e-9);
        ThermalFields.Field f = new ThermalFields.Field(0, 0, ThermalFields.R_MAX, ThermalFields.STRETCH, 1, 0);
        assertTrue(ThermalFields.reach(f) <= r + 1e-9);
        for (int a = 0; a < 360; a += 3) {
            int x = (int) Math.round((r + 1) * Math.cos(Math.toRadians(a))), z = (int) Math.round((r + 1) * Math.sin(Math.toRadians(a)));
            assertEquals(0.0, ThermalFields.shape(7L, f, x, z));
        }
    }

    @Test
    void theEdgeIsNoCircleAndNoChunkLine() {
        long seed = 12345L;
        ThermalFields.Field f = new ThermalFields.Field(1000, 1000, 200, 1.0, 1, 0);
        double least = Double.MAX_VALUE, most = 0;
        int onLine = 0, crossings = 0;
        for (int a = 0; a < 360; a += 2) {
            double c = Math.cos(Math.toRadians(a)), s = Math.sin(Math.toRadians(a)), edge = 0;
            for (int d = 0; d < 330; d++) {
                if (ThermalFields.shape(seed, f, (int) (1000 + d * c), (int) (1000 + d * s)) > ThermalFields.EDGE) edge = d;
            }
            least = Math.min(least, edge);
            most = Math.max(most, edge);
            crossings++;
            if (Math.floorMod((int) (1000 + edge * c), 16) == 0 || Math.floorMod((int) (1000 + edge * s), 16) == 0) onLine++;
        }
        assertTrue(most > 1.35 * least, "edge from " + least + " to " + most);
        assertTrue(onLine < crossings / 4, onLine + " of " + crossings + " on a chunk's edge");
    }

    @Test
    void theSameAnswerWhateverIsAskedFirst() {
        long seed = 2024L;
        ThermalFields.Field f = ThermalFields.candidate(seed, 3, -5, 1);
        assertEquals(f, ThermalFields.candidate(seed, 3, -5, 1));
        double[] there = new double[1000], back = new double[1000];
        for (int i = 0; i < 1000; i++) there[i] = at(seed, f, i);
        for (int i = 999; i >= 0; i--) {
            ThermalFields.shape(seed + 1, ThermalFields.candidate(seed + 1, i, 0, 0), i, i);
            back[i] = at(seed, f, i);
        }
        for (int i = 0; i < 1000; i++) assertEquals(there[i], back[i], 0.0);
        for (int cx = -20; cx < 20; cx++) {
            assertTrue(!ThermalFields.candidate(seed, cx, 0, 0).equals(ThermalFields.candidate(seed + 1, cx, 0, 0)));
        }
    }

    private static double at(long seed, ThermalFields.Field f, int i) {
        long h = SeedHash.mix(i * 0x9E3779B97F4A7C15L);
        return ThermalFields.shape(seed, f, (int) f.x() + (int) (h & 511) - 256, (int) f.z() + (int) ((h >>> 20) & 511) - 256);
    }

    @Test
    void onlyNewReliefWorldsHaveThem() {
        WorldgenRevision.setForTests(WorldgenRevision.FOREST_FLOOR);
        assertTrue(!ThermalFields.on());
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertTrue(WorldgenRevision.has(WorldgenRevision.THERMAL_FIELDS));
    }
}
