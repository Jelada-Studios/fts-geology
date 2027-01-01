// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where a spring and a geyser find level ground (FITTED_SPRINGS). */
class FittedSpringsTest {

    /** A slope falling one block in so many. */
    private static HotSpringSites.Ground slope(double in) {
        return (x, z) -> 100 - (int) Math.floor(x / in);
    }

    @Test
    void aSlopeTakesOnlyThePoolItIsLevelUnder() {
        for (int stage = 1; stage <= HotSpringShape.GIANT_STAGE; stage++) {
            assertTrue(HotSpringSites.level((x, z) -> 70, 5, -9, stage), "flat, stage " + stage);
            assertFalse(HotSpringSites.level(slope(1.2), 0, 0, stage), "a mountainside, stage " + stage);
            int r = HotSpringSites.levelReach(stage);
            assertTrue(HotSpringSites.level(slope(2.0 * r / 2.0), 0, 0, stage), "a gentle one, stage " + stage);
        }
    }

    @Test
    void aBankInsideThePoolIsSeenThoughItsEdgeIsLevel() {
        HotSpringSites.Ground pit = (x, z) -> x * x + z * z <= 9 ? 60 : 70;
        assertTrue(HotSpringSites.rise(pit, 0, 0, 14, 3) > 3);
        assertEquals(Integer.MAX_VALUE, HotSpringSites.rise((x, z) -> x > 4 ? Integer.MIN_VALUE : 70, 0, 0, 8, 3));
    }

    @Test
    void aSmallerGeyserStandsWhereABigOneDoesNot() {
        assertEquals(15, SurfaceFeatures.levelMagnitude((x, z) -> 70, 0, 0, 15));
        assertEquals(0, SurfaceFeatures.levelMagnitude(slope(1), 0, 0, 15));
        // Level for eight blocks round, a bank beyond.
        int m = SurfaceFeatures.levelMagnitude((x, z) -> x * x + z * z <= 64 ? 70 : 60, 0, 0, 15);
        assertTrue(m > 0 && m <= 12, "magnitude " + m);
    }

    @Test
    void aLesserGiantFindsRoomWhereAFullOneHasNone() {
        // A level floor fifty blocks wide with a slope past it: too narrow for a full giant, wide enough for a lesser one.
        HotSpringSites.Ground floor = (x, z) -> 70 + Math.max(0, (int) Math.round(Math.hypot(x, z)) - 21);
        int full = HotSpringSites.poolReach(HotSpringShape.GRAND_RADIUS), lesser = HotSpringSites.poolReach(GiantPools.LESSER_RADIUS);
        assertTrue(lesser < full);
        int most = HotSpringSites.LEVEL_GIANT;
        assertTrue(HotSpringSites.rise(floor, 0, 0, full, most) > most);
        assertTrue(HotSpringSites.rise(floor, 0, 0, lesser, most) <= most);
    }

    @Test
    void aGiantStandsOnAFloorThatGathersWater() {
        assertTrue(GiantPools.gathers((x, z) -> 70, 40, -90), "a plain");
        assertTrue(GiantPools.gathers((x, z) -> 250 + (int) (Math.hypot(x, z) / 8), 0, 0), "a basin, however high");
        // A valley along x, falling gently toward its mouth: high sides, and its own way out.
        HotSpringSites.Ground valley = (x, z) -> 120 - Math.floorDiv(x, 30) + Math.max(0, (Math.abs(z) - 40) / 3);
        assertTrue(GiantPools.gathers(valley, 0, 0), "a valley's floor");
    }

    @Test
    void noGiantStandsOnHighGround() {
        assertFalse(GiantPools.gathers((x, z) -> 200 - (int) (Math.hypot(x, z) / 8), 0, 0), "a summit");
        assertFalse(GiantPools.gathers((x, z) -> 200 - Math.max(0, (Math.abs(z) - 40) / 3), 0, 0), "a ridge, level along its top");
        // A saddle, level in its middle: up along x both ways, down along z both ways.
        HotSpringSites.Ground saddle = (x, z) -> 290 + (Math.abs(x) - Math.abs(z)) / 4;
        assertFalse(GiantPools.gathers(saddle, 0, 0), "a saddle");
        // A bench forty blocks wide on a hillside.
        HotSpringSites.Ground bench = (x, z) -> 150 + (Math.abs(x) <= 40 ? 0 : (x - Integer.signum(x) * 40) / 3);
        assertFalse(GiantPools.gathers(bench, 0, 0), "a bench on a hillside");
    }
}
