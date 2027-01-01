// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Travertine terrace stairs (round 218, TRAVERTINE_TERRACES): sealed, sized from the slope, the same from the same dice. */
class TerraceLayoutTest {

    static final int R = 49;

    /** A slope falling one block in {@code run} along a direction, with a cross tilt and a little roughness. */
    static int[] slope(double run, double angle, double cross, long rough) {
        int size = 2 * R + 1;
        int[] g = new int[size * size];
        Random rnd = new Random(rough);
        double[] bump = new double[size * size];
        for (int k = 0; k < bump.length; k++) bump[k] = rough == 0 ? 0 : rnd.nextDouble() * 0.9;
        double dx = Math.cos(angle), dz = Math.sin(angle);
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                double s = (i - R) * dx + (j - R) * dz, t = -(i - R) * dz + (j - R) * dx;
                g[i * size + j] = (int) Math.floor(150 - s / run + t * cross + bump[i * size + j]);
            }
        }
        return g;
    }

    @Test
    void everyPoolIsSealedAndSized() {
        int plans = 0;
        for (double run : new double[]{1, 1.5, 2, 3, 4, 6, 8, 12}) {
            for (double angle : new double[]{0, 0.4, Math.PI / 4, 2.0, 3.6}) {
                for (double cross : new double[]{0, 0.15, -0.3}) {
                    for (long rough : new long[]{0, 7}) {
                        for (long seed = 1; seed <= 4; seed++) {
                            TerraceLayout t = TerraceLayout.plan(slope(run, angle, cross, rough), R, seed * 31 + rough);
                            if (t.empty()) continue;
                            plans++;
                            assertTrue(t.sealed(), "open water at run " + run + " angle " + angle + " cross " + cross + " seed " + seed);
                            assertTrue(t.pools().size() >= TerraceLayout.MIN_POOLS);
                            int last = Integer.MAX_VALUE;
                            for (TerraceLayout.Pool p : t.pools()) {
                                assertTrue(p.water() >= TerraceLayout.MIN_WATER);
                                assertTrue(p.rows() >= 1 && p.rows() <= 7, "rows " + p.rows());
                                assertTrue(p.width() >= 3 && p.width() <= 8, "width " + p.width());
                                int step = last - p.level();
                                assertTrue(last == Integer.MAX_VALUE || step == 1 || step == TerraceLayout.CURTAIN, "step " + step);
                                last = p.level();
                            }
                            // Nothing on the grid's edge row.
                            for (int i = 0; i < t.size(); i++) {
                                for (int j = 0; j < t.size(); j++) {
                                    if (i == 0 || j == 0 || i == t.size() - 1 || j == t.size() - 1) {
                                        assertTrue(t.kind(i, j) == TerraceLayout.NONE || t.kind(i, j) == TerraceLayout.RIM
                                                || t.kind(i, j) == TerraceLayout.DRY_RIM);
                                        assertTrue(t.kind(i, j) != TerraceLayout.WATER);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        assertTrue(plans > 300, "plans " + plans);
    }

    /** The median length of water rows on a plain slope of one in {@code run}, over several dice. */
    static double medianRows(double run) {
        List<Integer> rows = new ArrayList<>();
        for (long seed = 1; seed <= 12; seed++) {
            TerraceLayout t = TerraceLayout.plan(slope(run, 0.3, 0, 0), R, seed);
            for (TerraceLayout.Pool p : t.pools()) rows.add(p.rows());
        }
        Integer[] a = rows.toArray(new Integer[0]);
        Arrays.sort(a);
        return a.length == 0 ? -1 : a[a.length / 2];
    }

    @Test
    void poolsAreAsLongAsTheSlopeGivesAStep() {
        assertEquals(1, medianRows(1), 0.01);
        assertEquals(1, medianRows(2), 0.01);
        assertEquals(3, medianRows(4), 1.01);
        assertEquals(7, medianRows(8), 1.01);
    }

    @Test
    void steepSlopesGetCurtains() {
        int curtains = 0;
        for (long seed = 1; seed <= 8; seed++) {
            TerraceLayout t = TerraceLayout.plan(slope(1, 0, 0, 0), R, seed);
            for (int k = 1; k < t.pools().size(); k++) {
                if (t.pools().get(k - 1).level() - t.pools().get(k).level() == TerraceLayout.CURTAIN) curtains++;
            }
        }
        assertTrue(curtains > 0);
    }

    @Test
    void flatGroundHasNone() {
        int size = 2 * R + 1;
        int[] g = new int[size * size];
        Arrays.fill(g, 100);
        assertTrue(TerraceLayout.plan(g, R, 5).empty());
    }

    @Test
    void sameDiceSameStair() {
        int[] g = slope(4, 1.1, 0.1, 3);
        TerraceLayout a = TerraceLayout.plan(g, R, 99), b = TerraceLayout.plan(g.clone(), R, 99);
        assertArrayEquals(a.kind, b.kind);
        assertArrayEquals(a.level, b.level);
    }

    @Test
    void neighbouringStairsKeepOffEachOthersGround() {
        long seed = 424242L;
        double chance = 0.25;
        int pairs = 0;
        for (int cx = -20; cx < 20; cx++) {
            for (int cz = -20; cz < 20; cz++) {
                if (TravertineTerraces.roll(seed, cx, cz) >= chance) continue;
                int[] me = TravertineTerraces.site(seed, cx, cz);
                List<int[]> others = TravertineTerraces.rolledNear(seed, cx, cz, chance);
                for (int[] o : others) {
                    // The other's own list holds this one; no column may be both stairs' ground, or closer than the margin.
                    int ocx = Math.floorDiv(o[0], 16), ocz = Math.floorDiv(o[1], 16);
                    List<int[]> theirs = TravertineTerraces.rolledNear(seed, ocx, ocz, chance);
                    int r = TravertineTerraces.REACH + 1;
                    for (int px = me[0] - r; px <= me[0] + r; px++) {
                        for (int pz = me[1] - r; pz <= me[1] + r; pz++) {
                            if (!TravertineTerraces.own(px, pz, me[0], me[1], others)) continue;
                            for (int qx = px - 5; qx <= px + 5; qx++) {
                                for (int qz = pz - 5; qz <= pz + 5; qz++) {
                                    assertTrue(!TravertineTerraces.own(qx, qz, o[0], o[1], theirs), "shared ground near " + px + "," + pz);
                                }
                            }
                        }
                    }
                    pairs++;
                    if (pairs > 6) return;
                }
            }
        }
        assertTrue(pairs > 0);
    }
}
