// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.util.ColumnCache;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The ring search that tells which of two parts of a lake a node lies nearer gives the answer measuring to every point
 * of the two gave (RiverPieces.cascade before round 180), point sets and places at random, ties included: the
 * rivers' and lakes' water of every world made depends on it.
 */
class NearerToTest {

    @Test
    void ringSearchAnswersAsMeasuringToEveryPoint() {
        Random rnd = new Random(180L);
        int cases = 0, nearer = 0;
        for (int t = 0; t < 4000; t++) {
            int grid = 4 + rnd.nextInt(3) * 4;
            int n = 1 + rnd.nextInt(t % 7 == 0 ? 400 : 40);
            int spread = 2 + rnd.nextInt(30);
            int ox = rnd.nextInt(200) - 100, oz = rnd.nextInt(200) - 100;
            Long2IntOpenHashMap part = new Long2IntOpenHashMap();
            part.defaultReturnValue(-1);
            long[] keys = new long[n];
            for (int i = 0; i < n; i++) {
                int gi = ox + rnd.nextInt(spread), gk = oz + rnd.nextInt(spread);
                keys[i] = ColumnCache.key(gi, gk);
                // Parts 0 and 1 asked about, 2 a third part neither counts.
                part.put(keys[i], rnd.nextInt(3));
            }
            int c = 0, main = 1;
            Long2IntOpenHashMap sides = new Long2IntOpenHashMap();
            sides.defaultReturnValue(-1);
            int[] box = {Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE};
            for (long k : keys) {
                int pk = part.get(k);
                if (pk != c && pk != main) continue;
                sides.put(k, pk);
                box[0] = Math.min(box[0], (int) k);
                box[1] = Math.max(box[1], (int) k);
                box[2] = Math.min(box[2], (int) (k >>> 32));
                box[3] = Math.max(box[3], (int) (k >>> 32));
            }
            for (int q = 0; q < 20; q++) {
                // Places on the grid's points too, where ties between the parts are likeliest.
                double x = q % 2 == 0 ? (ox + rnd.nextInt(spread + 20) - 10) * (double) grid
                        : (ox - 10 + rnd.nextDouble() * (spread + 20)) * grid;
                double z = q % 2 == 0 ? (oz + rnd.nextInt(spread + 20) - 10) * (double) grid
                        : (oz - 10 + rnd.nextDouble() * (spread + 20)) * grid;
                double toC = Double.MAX_VALUE, toMain = Double.MAX_VALUE;
                for (long k : keys) {
                    int pk = part.get(k);
                    if (pk != c && pk != main) continue;
                    double dd = Math.hypot((int) k * (double) grid - x, (int) (k >>> 32) * (double) grid - z);
                    if (pk == c) toC = Math.min(toC, dd);
                    else toMain = Math.min(toMain, dd);
                }
                boolean brute = toC < toMain;
                assertEquals(brute, RiverPieces.nearerTo(sides, c, x, z, grid, box), "case " + t + "." + q);
                cases++;
                if (brute) nearer++;
            }
        }
        // Both answers came up often, or the comparison proves little.
        assertEquals(true, nearer > cases / 10 && nearer < cases * 9 / 10, nearer + " of " + cases);
    }
}
