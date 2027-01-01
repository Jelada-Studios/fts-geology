// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.eruption;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The geysers' size classes, their cones and the block geysers' clock (round 218). */
class GeyserClassTest {

    @Test
    void classesFollowTheMagnitudeTiers() {
        assertEquals(GeyserClass.SMALL, GeyserClass.of(5));
        assertEquals(GeyserClass.SMALL, GeyserClass.of(7));
        assertEquals(GeyserClass.MEDIUM, GeyserClass.of(8));
        assertEquals(GeyserClass.MEDIUM, GeyserClass.of(12));
        assertEquals(GeyserClass.LARGE, GeyserClass.of(13));
        assertEquals(GeyserClass.LARGE, GeyserClass.of(20));
    }

    @Test
    void columnsSpanTheirClassRanges() {
        assertEquals(8, GeyserClass.columnHeight(5));
        assertEquals(15, GeyserClass.columnHeight(7));
        assertEquals(15, GeyserClass.columnHeight(8));
        assertEquals(25, GeyserClass.columnHeight(12));
        assertEquals(30, GeyserClass.columnHeight(13));
        assertEquals(50, GeyserClass.columnHeight(20));
        for (int m = 5; m < 20; m++) assertTrue(GeyserClass.columnHeight(m + 1) >= GeyserClass.columnHeight(m));
    }

    @Test
    void waterAndSteamPhases() {
        assertEquals(200, GeyserClass.waterTicks(5));
        assertEquals(600, GeyserClass.waterTicks(7));
        assertEquals(600, GeyserClass.waterTicks(8));
        assertEquals(1200, GeyserClass.waterTicks(12));
        assertEquals(1200, GeyserClass.waterTicks(13));
        assertEquals(2400, GeyserClass.waterTicks(20));
        assertEquals(900, GeyserClass.steamTicks(600));
        assertTrue(GeyserClass.scaldRadius(GeyserClass.LARGE) > GeyserClass.scaldRadius(GeyserClass.MEDIUM));
        assertEquals(128, GeyserClass.seenFrom(GeyserClass.SMALL));
        assertEquals(160, GeyserClass.seenFrom(GeyserClass.MEDIUM));
        assertEquals(256, GeyserClass.seenFrom(GeyserClass.LARGE));
    }

    @Test
    void conesStandAtTheirRimAndFallAway() {
        assertEquals(2, GeyserCone.rimHeight(6));
        assertEquals(3, GeyserCone.rimHeight(9));
        assertEquals(4, GeyserCone.rimHeight(12));
        assertEquals(4, GeyserCone.rimHeight(16));
        for (int m : new int[]{5, 9, 12, 16, 20}) {
            assertEquals(GeyserCone.rimHeight(m), GeyserCone.profile(m, 1.0), 1e-9);
            double last = GeyserCone.profile(m, 1.5);
            for (double d = 1.6; d <= GeyserCone.reach(m) + 1; d += 0.1) {
                double h = GeyserCone.profile(m, d);
                assertTrue(h <= last + 1e-9, "falls away for magnitude " + m + " at " + d);
                last = h;
            }
            assertTrue(GeyserCone.profile(m, GeyserCone.reach(m) + 1) < 0.5, "ends inside its reach, magnitude " + m);
        }
        // An Old Faithful's is a hill: wider than twenty blocks at a block high.
        assertTrue(GeyserCone.profile(16, 10.0) >= 1.0);
    }

    @Test
    void blockGeyserCycleAddsUp() {
        for (long key = -5000; key < 5000; key += 37) {
            for (int cls = 0; cls <= 1; cls++) {
                int p = GeyserClock.period(key, cls), w = GeyserClock.waterTicks(key, cls);
                assertTrue(p >= 9600 && p <= 24000, "eight to twenty minutes: " + p);
                assertTrue(cls == 0 ? w >= 200 && w <= 600 : w >= 600 && w <= 1200);
                int seenWater = 0, seenSteam = 0, quiet = 0;
                int last = -1;
                for (long t = 0; t < p; t++) {
                    int[] st = GeyserClock.at(key, cls, 1_000_000L + t);
                    if (st[0] == GeyserClock.WATER) seenWater++;
                    if (st[0] == GeyserClock.STEAM) seenSteam++;
                    if (st[0] == GeyserClock.QUIET) quiet++;
                    assertTrue(st[1] >= 0 && st[1] < st[2]);
                    last = st[0];
                }
                assertEquals(w, seenWater);
                assertEquals(GeyserClass.steamTicks(w), seenSteam);
                assertTrue(quiet >= GeyserClock.LEAST_QUIET);
                assertTrue(last >= 0);
            }
        }
    }
}
