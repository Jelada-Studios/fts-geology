// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Yellowstone's one climate over its swell (YELLOWSTONE_CLIMATE): its temperature, its edge and the valley meadows. */
class YellowstoneClimateTest {

    private static final long SEED = 12345L;

    private static ReliefYellowstone.Site site(double level) {
        return new ReliefYellowstone.Site(0, 0, 0, level, new double[0], 0);
    }

    @Test
    void theFloorsSummerIsTwelveDegreesAndSubalpine() {
        // Countries from low to high: the floor from y 95 to y 263.
        for (double level = 120; level <= 1_800; level += 140) {
            double floorY = ReliefYellowstone.floorY(site(level));
            double t = ReliefYellowstone.siteTemperature(floorY, 10.0);
            assertTrue(t > -1 && t < 1, "t " + t + " for a floor at " + floorY);
            double seaSummer = AltitudeBelts.summer(AltitudeBelts.seaLevel(t));
            double atFloor = seaSummer - 0.0065 * 10.0 * (floorY - 63);
            assertEquals(ReliefYellowstone.FLOOR_SUMMER, atFloor, 1e-6, "floor at " + floorY);
            assertEquals(AltitudeBelts.Belt.SUBALPINE, AltitudeBelts.belt(atFloor));
            // Even the wall's high crest, some forty-five blocks over the floor, is no higher than the meadow.
            assertTrue(AltitudeBelts.belt(atFloor - 0.065 * 45).ordinal() <= AltitudeBelts.Belt.MEADOW.ordinal());
        }
    }

    @Test
    void theClimateIsWholeOnTheSwellAndGoneOutside() {
        ReliefYellowstone.Site s = site(400);
        assertEquals(1.0, ReliefYellowstone.climateWeight(s, SEED, 0, 0), 0.0);
        assertEquals(1.0, ReliefYellowstone.climateWeight(s, SEED, 2_000, 0), 0.0);
        assertEquals(0.0, ReliefYellowstone.climateWeight(s, SEED, 0, 4_500), 0.0);
        assertEquals(0.0, ReliefYellowstone.climateWeight(s, SEED, -3_200, -3_200), 0.0);
        for (int k = 0; k < 360; k += 5) {
            double a = Math.toRadians(k);
            for (int r = 0; r <= 5_000; r += 250) {
                double w = ReliefYellowstone.climateWeight(s, SEED, (int) (Math.cos(a) * r), (int) (Math.sin(a) * r));
                assertTrue(w >= 0 && w <= 1, "w " + w);
            }
        }
    }

    @Test
    void theClimatesEdgeIsNoCircle() {
        ReliefYellowstone.Site s = site(400);
        double lo = 1, hi = 0;
        int r = (int) (ReliefYellowstone.SWELL + 0.5 * ReliefYellowstone.SWELL_FADE);
        for (int k = 0; k < 360; k += 3) {
            double a = Math.toRadians(k);
            double w = ReliefYellowstone.climateWeight(s, SEED, (int) (Math.cos(a) * r), (int) (Math.sin(a) * r));
            lo = Math.min(lo, w);
            hi = Math.max(hi, w);
        }
        assertTrue(hi - lo > 0.1, "edge from " + lo + " to " + hi);
    }

    @Test
    void theClimateIsTheSameWhoeverAsksFirst() {
        ReliefYellowstone.Site s = site(400);
        double a = ReliefYellowstone.climateWeight(s, SEED, 3_100, -1_700);
        ReliefYellowstone.climateWeight(s, SEED, -3_000, 900);
        assertEquals(a, ReliefYellowstone.climateWeight(s, SEED, 3_100, -1_700), 0.0);
    }

    @Test
    void theValleyMeadowLiesAlongTheRiverOverTheFloor() {
        // On the river's line, a little way out of the lake.
        double[] p = ReliefYellowstone.pointAlong(150);
        assertTrue(ReliefYellowstone.meadowFloor(SEED, p[0], p[1], ReliefYellowstone.ring(p[0], p[1]), 77, -91));
        // And a hundred blocks off it, across.
        assertTrue(ReliefYellowstone.meadowFloor(SEED, p[0] - 100, p[1], ReliefYellowstone.ring(p[0] - 100, p[1]), 11, 13));
    }

    @Test
    void theValleyMeadowKeepsOffTheLakeTheWallAndTheFarFloor() {
        // In the lake.
        assertFalse(ReliefYellowstone.meadowFloor(SEED, 290, 500, ReliefYellowstone.ring(290, 500), 0, 0));
        // Far across the floor from the river.
        assertFalse(ReliefYellowstone.meadowFloor(SEED, -500, 0, ReliefYellowstone.ring(-500, 0), 0, 0));
        // Down the canyon, past the wall.
        double[] c = ReliefYellowstone.pointAlong(ReliefYellowstone.wallAlong() + 200);
        assertFalse(ReliefYellowstone.meadowFloor(SEED, c[0], c[1], ReliefYellowstone.ring(c[0], c[1]), 0, 0));
        // On the north-east dome's crown.
        assertFalse(ReliefYellowstone.meadowFloor(SEED, 560, -260, ReliefYellowstone.ring(560, -260), 0, 0));
    }
}
