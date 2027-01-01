// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.eruption;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GeyserUnrestTest {
    @Test void quietGroundIsExactlyUnchanged() {
        for (long key = -100; key < 100; key++) {
            for (int wait : new int[]{0, 1, 30, 600, Integer.MAX_VALUE / 2}) {
                assertEquals(wait, GeyserUnrest.cooldown(wait, key, 0));
                assertEquals(wait, GeyserUnrest.remaining(wait, key, 0, 0));
                assertEquals(wait, GeyserUnrest.waterTicks(wait, key, 0));
            }
            assertFalse(GeyserUnrest.frequent(key, 0));
        }
        assertEquals(0, GeyserUnrest.cutChance(0));
        assertEquals(1, GeyserUnrest.waitFactor(0));
    }

    @Test void factorsHaveTheSpecifiedBounds() {
        assertEquals(0.2, GeyserUnrest.waitFactor(1), 1e-12);
        assertEquals(1.0 / 3, GeyserUnrest.waitFactor(0.5), 1e-12);
        assertEquals(1, GeyserUnrest.waitFactor(-1));
        assertEquals(0.2, GeyserUnrest.waitFactor(2), 1e-12);
        assertEquals(1, GeyserUnrest.waitFactor(Double.NaN));
        double previous = 1;
        for (int i = 0; i <= 100; i++) {
            double factor = GeyserUnrest.waitFactor(i / 100.0);
            assertTrue(factor <= previous);
            previous = factor;
        }
    }

    @Test void stableQuarterHasBoundedWaitsAndShorterWater() {
        int picked = 0;
        for (long key = -5000; key < 5000; key++) {
            assertFalse(GeyserUnrest.frequent(key, 0.8499));
            assertEquals(GeyserUnrest.frequent(key, 0.85), GeyserUnrest.frequent(key, 1));
            int cap = GeyserUnrest.shortWait(key);
            assertTrue(cap >= 30 && cap <= 90);
            if (GeyserUnrest.frequent(key, 1)) {
                picked++;
                assertEquals(cap, GeyserUnrest.cooldown(6000, key, 1));
                assertEquals(30, GeyserUnrest.cooldown(1, key, 1));
                assertEquals(160, GeyserUnrest.waterTicks(200, key, 1));
                assertEquals(10, GeyserUnrest.waterTicks(10, key, 1));
            } else {
                assertEquals(1200, GeyserUnrest.cooldown(6000, key, 1));
                assertEquals(200, GeyserUnrest.waterTicks(200, key, 1));
            }
        }
        assertTrue(picked >= 2300 && picked <= 2700, "Seeded share should be about one quarter");
    }

    @Test void risingUnrestAppliesOnlyItsNewShareAndNeverExtendsRemainingTime() {
        long ordinary = 0;
        while (GeyserUnrest.frequent(ordinary, 1)) ordinary++;
        int first = GeyserUnrest.cooldown(3000, ordinary, 0.5);
        assertEquals(1000, first);
        assertEquals(600, GeyserUnrest.remaining(first, ordinary, 0.5, 1));
        assertEquals(first, GeyserUnrest.remaining(first, ordinary, 0.5, 0.5));
        assertEquals(first, GeyserUnrest.remaining(first, ordinary, 0.5, 0.1));
        long frequent = 0;
        while (!GeyserUnrest.frequent(frequent, 1)) frequent++;
        for (int left = 0; left < 120; left++) {
            assertTrue(GeyserUnrest.remaining(left, frequent, 0, 1) <= left);
        }
        assertTrue(GeyserUnrest.cutChance(0.85) > 0);
        assertEquals(0.08, GeyserUnrest.cutChance(1), 1e-12);
    }
}
