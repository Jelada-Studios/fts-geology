// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.tree;

import com.jeladastudios.ftsgeology.worldgen.tree.WoodStands.Kind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The forests that turn in autumn: few, wide, whole, and the same whoever asks. */
class WoodStandsTest {

    /** Land that is good for any wood everywhere, on one long slope. */
    private static final WoodStands.Country OPEN = new WoodStands.Country() {
        @Override
        public double middle(Kind kind, int x, int z) {
            return 1;
        }

        @Override
        public double spreads(Kind kind, int x, int z) {
            return 1;
        }

        @Override
        public double uphill(int x, int z) {
            return 0.7;
        }

        @Override
        public boolean sure() {
            return true;
        }
    };

    private static final int HALF = 6144, STEP = 16;

    private static double share(WoodStands w, Kind k) {
        int in = 0, n = 0;
        for (int z = -HALF; z < HALF; z += STEP) {
            for (int x = -HALF; x < HALF; x += STEP) {
                n++;
                if (w.at(OPEN, k, x, z) > WoodStands.WOOD) in++;
            }
        }
        return in / (double) n;
    }

    /** Even where all the land suits them they hold a small part of it, and a share of the settings thins them. */
    @Test
    void theyAreFew() {
        for (Kind k : Kind.values()) {
            double full = share(new WoodStands(12345, 1), k), half = share(new WoodStands(12345, 0.5), k);
            assertTrue(full > 0.05 && full < 0.30, k + " " + full);
            assertTrue(half < full * 0.75 && half > full * 0.25, k + " " + half + " of " + full);
        }
    }

    /** A wood is wide and unbroken: round nearly every place inside, the wood goes on for a hundred blocks some way. */
    @Test
    void eachIsWide() {
        WoodStands w = new WoodStands(12345, 1);
        for (Kind k : Kind.values()) {
            int in = 0, deep = 0;
            for (int z = -HALF; z < HALF; z += 64) {
                for (int x = -HALF; x < HALF; x += 64) {
                    if (w.at(OPEN, k, x, z) <= WoodStands.WOOD) continue;
                    in++;
                    int far = 0;
                    for (int d = 0; d < 8; d++) {
                        if (w.at(OPEN, k, x + (int) (100 * Math.cos(d * Math.PI / 4)), z + (int) (100 * Math.sin(d * Math.PI / 4))) > WoodStands.WOOD) far++;
                    }
                    if (far >= 4) deep++;
                }
            }
            assertTrue(in > 100, k + " " + in);
            assertTrue(deep > in * 0.8, k + " " + deep + " of " + in);
        }
    }

    /** What a box is told of its woods holds for each place in it, and a fresh object gives the same answers. */
    @Test
    void theBoxAgreesWithItsPlaces() {
        WoodStands a = new WoodStands(77, 1), b = new WoodStands(77, 1);
        for (Kind k : Kind.values()) {
            for (int cz = 200; cz > -200; cz -= 7) {
                for (int cx = -200; cx < 200; cx += 7) {
                    int x = cx * 16, z = cz * 16;
                    boolean near = a.near(OPEN, k, x, z, x + 15, z + 15);
                    for (int i = 0; i < 4; i++) {
                        double v = a.at(OPEN, k, x + i * 5, z + i * 5);
                        assertEquals(v, b.at(OPEN, k, x + i * 5, z + i * 5));
                        if (!near) assertFalse(v > 0);
                    }
                }
            }
        }
    }
}
