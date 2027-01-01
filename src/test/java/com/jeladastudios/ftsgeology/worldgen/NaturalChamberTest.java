// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** The hollow under a spring or a geyser (NATURAL_CHAMBERS). */
class NaturalChamberTest {

    @Test
    void holdsWhatTheBoxHeldInOnePieceRoundTheColumn() {
        for (int rad = 1; rad <= 3; rad++) {
            int area = (2 * rad + 1) * (2 * rad + 1);
            for (int layers = 3; layers <= 6; layers++) {
                for (int k = 0; k < 40; k++) {
                    long seed = 1234567L * k + rad;
                    int x = 37 * k - 400, z = 91 * k + 13;
                    for (boolean exact : new boolean[]{false, true}) {
                        List<int[]> cells = NaturalChamber.cells(seed, x, -60, z, rad, layers, exact);
                        int[] counts = NaturalChamber.layerCounts(area, layers, exact);
                        int sum = 0;
                        for (int c : counts) sum += c;
                        assertEquals(sum, cells.size());
                        // Within a block or so of what the box held: the same water, the same pressure.
                        assertTrue(Math.abs(sum - area * layers) <= 2 + area * layers / 20,
                                "rad " + rad + " layers " + layers + ": " + sum + " against " + area * layers);
                        if (exact) assertEquals(area, counts[layers - 1]);
                        Set<Long> in = new HashSet<>();
                        for (int[] c : cells) {
                            assertTrue(Math.abs(c[0]) <= rad + 2 && Math.abs(c[2]) <= rad + 2);
                            in.add(key(c[0], c[1], c[2]));
                        }
                        assertEquals(cells.size(), in.size(), "no cell twice");
                        for (int dy = 1; dy <= layers; dy++) assertTrue(in.contains(key(0, dy, 0)), "the column");
                        // One piece: every cell reached from the column's bottom through face neighbours.
                        Set<Long> reached = new HashSet<>();
                        java.util.ArrayDeque<long[]> q = new java.util.ArrayDeque<>();
                        q.add(new long[]{0, 1, 0});
                        reached.add(key(0, 1, 0));
                        while (!q.isEmpty()) {
                            long[] p = q.poll();
                            for (int[] d : new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}}) {
                                long kk = key((int) p[0] + d[0], (int) p[1] + d[1], (int) p[2] + d[2]);
                                if (in.contains(kk) && reached.add(kk)) q.add(new long[]{p[0] + d[0], p[1] + d[1], p[2] + d[2]});
                            }
                        }
                        assertEquals(in.size(), reached.size());
                    }
                }
            }
        }
    }

    @Test
    void notASquare() {
        // Over many places, the layers do not all come out as the box.
        int square = 0, total = 0;
        for (int k = 0; k < 50; k++) {
            List<int[]> cells = NaturalChamber.cells(99L, k * 53, -60, k * 29, 2, 3, false);
            total++;
            boolean box = true;
            for (int[] c : cells) if (Math.abs(c[0]) > 2 || Math.abs(c[2]) > 2) box = false;
            if (box) square++;
        }
        assertTrue(square < total / 5, square + " of " + total + " inside the old box");
    }

    private static long key(int x, int y, int z) {
        return ((long) x & 0xFFFFF) | (((long) y & 0xFFFFF) << 20) | (((long) z & 0xFFFFF) << 40);
    }
}
