// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A new relief world's start place (round 402): the names, the distances, the order the points are tried in. */
class StartPlaceTest {

    @Test
    void namesRoundTrip() {
        for (StartPlace p : StartPlace.values()) assertEquals(p, StartPlace.parse(p.id()));
        assertEquals(StartPlace.RIVER_PLAIN, StartPlace.parse(" river-plain "));
        assertEquals(StartPlace.RANDOM, StartPlace.parse("moon"));
        assertEquals(StartPlace.RANDOM, StartPlace.parse(null));
        assertEquals(StartPlace.RANDOM, StartPlace.values()[0]);
    }

    @Test
    void bands() {
        assertArrayEquals(new int[]{300, 1500}, StartPlace.band(StartPlace.MOUNTAIN_FOOT, 0));
        assertArrayEquals(new int[]{300, 1500}, StartPlace.band(StartPlace.RIFT, 900));
        assertArrayEquals(new int[]{40, 300}, StartPlace.band(StartPlace.COAST, 0));
        assertArrayEquals(new int[]{40, 300}, StartPlace.band(StartPlace.RIVER_PLAIN, 0));
        // A small volcano: the usual band; a large one: past its reach, as wide again.
        assertArrayEquals(new int[]{300, 1500}, StartPlace.band(StartPlace.VOLCANO, 50));
        assertArrayEquals(new int[]{1100, 2300}, StartPlace.band(StartPlace.VOLCANO, 900));
        int[] y = StartPlace.band(StartPlace.YELLOWSTONE, 0);
        assertEquals(1100, y[0]);
        assertEquals(2700, y[1]);
    }

    @Test
    void rimDistance() {
        assertEquals(0.0, StartPlace.rimDistance(1200, 1.0), 1e-9);
        assertEquals(600.0, StartPlace.rimDistance(1200, 2.0), 1e-9);
        assertTrue(StartPlace.rimDistance(600, 0.5) < 0);
        assertTrue(StartPlace.rimDistance(500, 0.0) < 0);
    }

    @Test
    void aroundNearestFirstFacingSideFirst() {
        List<int[]> pts = StartPlace.around(1000, -500, 300, 620, 80, 0.0);
        // The first point lies the near distance out on the facing side (east), the next one either side of it.
        assertArrayEquals(new int[]{1300, -500}, pts.get(0));
        assertTrue(pts.get(1)[1] > -500 && pts.get(2)[1] < -500);
        double last = 0;
        for (int[] p : pts) {
            double d = Math.hypot(p[0] - 1000, p[1] + 500);
            assertTrue(d >= 299 && d <= 621, "distance " + d);
            assertTrue(d >= last - 1.5, "not nearest first at " + d);
            last = Math.max(last, d);
        }
        // About a point every 80 blocks round each ring: 2 pi 300 / 80 at the first.
        int first = 0;
        for (int[] p : pts) if (Math.abs(Math.hypot(p[0] - 1000, p[1] + 500) - 300) < 2) first++;
        assertEquals(24, first);
        assertTrue(StartPlace.around(0, 0, 500, 400, 80, 0).isEmpty());
    }

    @Test
    void nearAny() {
        List<int[]> tried = new ArrayList<>();
        assertFalse(StartPlace.nearAny(tried, 0, 0, 100));
        tried.add(new int[]{0, 0});
        assertTrue(StartPlace.nearAny(tried, 60, 60, 100));
        assertFalse(StartPlace.nearAny(tried, 80, 80, 100));
    }

    @Test
    void aClosedPondIsNotTheSea() {
        // A pond 170 blocks across, and a sea that is all of the land past x 2000.
        StartPlace.Wet wet = (x, z) -> Math.hypot(x, z) < 85 || x > 2000;
        java.util.Set<Long> closed = new java.util.HashSet<>();
        org.junit.jupiter.api.Assertions.assertFalse(StartPlace.openSea(10, -20, wet, closed, () -> false));
        org.junit.jupiter.api.Assertions.assertFalse(closed.isEmpty());
        // Its other shore is known without going over it again.
        int[] asked = {0};
        org.junit.jupiter.api.Assertions.assertFalse(StartPlace.openSea(-30, 30, (x, z) -> {
            asked[0]++;
            return wet.at(x, z);
        }, closed, () -> false));
        org.junit.jupiter.api.Assertions.assertTrue(asked[0] <= 4);
        org.junit.jupiter.api.Assertions.assertTrue(StartPlace.openSea(2050, 0, wet, closed, () -> false));
        org.junit.jupiter.api.Assertions.assertFalse(StartPlace.openSea(2050, 0, wet, new java.util.HashSet<>(), () -> true));
    }

    @Test
    void theConfigOffersEveryPlaceButTheMaps() {
        assertEquals(StartPlace.values().length - 1, StartPlace.FOR_CONFIG.size());
        for (StartPlace p : StartPlace.values()) assertEquals(p != StartPlace.MAP, StartPlace.FOR_CONFIG.contains(p));
    }
}
