// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Old explosion craters: where the dice put them, and the shape every chunk lays its own part of. */
class ExplosionCratersTest {

    @Test
    void candidatesStayInTheirCellAndSize() {
        long seed = 8377306132866180213L;
        int rolled = 0, n = 0;
        for (int cx = -100; cx < 100; cx++) {
            for (int cz = -100; cz < 100; cz++) {
                int[] c = ExplosionCraters.candidate(seed, cx, cz);
                assertEquals(cx, Math.floorDiv(c[0], ExplosionCraters.CELL));
                assertEquals(cz, Math.floorDiv(c[1], ExplosionCraters.CELL));
                assertTrue(c[2] >= ExplosionCraters.MIN_R && c[2] <= ExplosionCraters.MAX_R, "radius " + c[2]);
                n++;
                if (ExplosionCraters.rolled(seed, cx, cz, 0.35)) rolled++;
            }
        }
        double share = rolled / (double) n;
        assertTrue(share > 0.33 && share < 0.37, "share " + share);
    }

    @Test
    void noTwoCratersMeet() {
        long seed = 12345L;
        double chance = 0.9;
        List<int[]> kept = new ArrayList<>();
        for (int cx = -40; cx < 40; cx++) {
            for (int cz = -40; cz < 40; cz++) {
                if (!ExplosionCraters.rolled(seed, cx, cz, chance) || ExplosionCraters.crowded(seed, cx, cz, chance)) continue;
                kept.add(ExplosionCraters.candidate(seed, cx, cz));
            }
        }
        assertTrue(kept.size() > 1000, "kept " + kept.size());
        for (int i = 0; i < kept.size(); i++) {
            for (int j = i + 1; j < kept.size(); j++) {
                int[] a = kept.get(i), b = kept.get(j);
                double d = Math.hypot(a[0] - b[0], a[1] - b[1]);
                assertTrue(d >= ExplosionCraters.reach(a[2]) + ExplosionCraters.reach(b[2]), "meet at " + a[0] + "," + a[1]);
            }
        }
    }

    @Test
    void theWaterIsWalledOnEverySide() {
        Random rnd = new Random(7);
        for (int k = 0; k < 300; k++) {
            int r = ExplosionCraters.MIN_R + rnd.nextInt(ExplosionCraters.MAX_R - ExplosionCraters.MIN_R + 1);
            int water = 70 + rnd.nextInt(30);
            ExplosionCraters.Crater c = new ExplosionCraters.Crater(rnd.nextInt(2000) - 1000, rnd.nextInt(2000) - 1000, r, water,
                    2 + r / 4 + rnd.nextInt(2), rnd.nextDouble() * 6.28);
            int reach = c.reach();
            int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, bowl = 0;
            for (int x = c.x() - reach - 1; x <= c.x() + reach + 1; x++) {
                for (int z = c.z() - reach - 1; z <= c.z() + reach + 1; z++) {
                    ExplosionCraters.Part p = ExplosionCraters.part(c, x, z);
                    if (p != ExplosionCraters.Part.NONE) {
                        assertTrue(Math.hypot(x - c.x(), z - c.z()) <= reach, "outside its reach");
                    }
                    if (p != ExplosionCraters.Part.BOWL) continue;
                    bowl++;
                    if (z == c.z()) {
                        minX = Math.min(minX, x);
                        maxX = Math.max(maxX, x);
                    }
                    int floor = ExplosionCraters.floorY(c, x, z);
                    assertTrue(floor <= water - 1 && floor > c.low(), "floor " + floor);
                    int[][] side = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
                    for (int[] s : side) {
                        ExplosionCraters.Part q = ExplosionCraters.part(c, x + s[0], z + s[1]);
                        assertTrue(q == ExplosionCraters.Part.BOWL || q == ExplosionCraters.Part.WALL,
                                "open side at " + (x + s[0]) + "," + (z + s[1]) + " of r " + r);
                    }
                }
            }
            int across = maxX - minX + 1;
            assertTrue(across >= 13 && across <= 34, "across " + across + " for r " + r);
            assertTrue(bowl > 0);
        }
    }

    @Test
    void theRubbleThinsOutwards() {
        ExplosionCraters.Crater c = new ExplosionCraters.Crater(0, 0, 12, 80, 5, 1.0);
        double last = Double.MAX_VALUE, lastCover = 2.0;
        for (double out = 0.0; out <= 1.0; out += 0.05) {
            double h = ExplosionCraters.heap(c, out), cover = ExplosionCraters.cover(out);
            assertTrue(h <= last && cover <= lastCover);
            last = h;
            lastCover = cover;
        }
        assertTrue(ExplosionCraters.heap(c, 0.0) >= 3.0 && ExplosionCraters.heap(c, 1.0) < 0.3);
        assertTrue(ExplosionCraters.cover(0.1) == 1.0 && ExplosionCraters.cover(1.0) < 0.2);
    }
}
