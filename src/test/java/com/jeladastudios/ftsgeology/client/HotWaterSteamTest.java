// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HotWaterSteamTest {

    @Test
    void aWiderPoolSteamsMoreButNotInStep() {
        double last = 0;
        for (int n = 1; n < 2600; n++) {
            double p = HotWaterSteam.puffs(n, 1.0);
            assertTrue(p > last);
            last = p;
        }
        assertEquals(2 * HotWaterSteam.puffs(40, 1.0), HotWaterSteam.puffs(80, 1.0), 1e-9);
        assertTrue(HotWaterSteam.puffs(3200, 1.0) < 4 * HotWaterSteam.puffs(320, 1.0));
        assertTrue(last < HotWaterSteam.MOST);
    }

    @Test
    void coldRainAndNightMakeMoreOfIt() {
        assertTrue(HotWaterSteam.air(0f, false, 6000) > HotWaterSteam.air(0.6f, false, 6000));
        assertTrue(HotWaterSteam.air(0.6f, false, 6000) > HotWaterSteam.air(1.2f, false, 6000));
        assertTrue(HotWaterSteam.air(0.6f, true, 6000) > HotWaterSteam.air(0.6f, false, 6000));
        assertTrue(HotWaterSteam.air(0.6f, false, 18000) > HotWaterSteam.air(0.6f, false, 6000));
        assertEquals(HotWaterSteam.air(0.6f, false, 18000), HotWaterSteam.air(0.6f, false, 24000 * 7 + 18000), 1e-9);
    }

    @Test
    void aWidePoolsSteamRisesHigherAndNoFasterThanItsMost() {
        assertTrue(HotWaterSteam.lift(1200) > HotWaterSteam.lift(30));
        assertEquals(HotWaterSteam.lift(600), HotWaterSteam.lift(5000), 1e-9);
    }

    @Test
    void itThinsWithDistanceAndEnds() {
        assertEquals(1.0, HotWaterSteam.seen(0));
        assertEquals(1.0, HotWaterSteam.seen(HotWaterSteam.FULL));
        assertTrue(HotWaterSteam.seen(40) < 1.0 && HotWaterSteam.seen(40) > HotWaterSteam.seen(60));
        assertTrue(HotWaterSteam.seen(HotWaterSteam.FAR - 0.1) > 0.2);
        assertEquals(0.0, HotWaterSteam.seen(HotWaterSteam.FAR));
    }

    @Test
    void aPoolsDistanceIsToItsEdge() {
        long[] cells = {ClientPoolTint.key(-3, 5), ClientPoolTint.key(4, -2)};
        HotWaterSteam.Pool p = HotWaterSteam.Pool.of(cells, 60);
        assertEquals(-3, p.minX());
        assertEquals(5, p.maxZ());
        assertEquals(0.0, p.distance(0, 60, 0));
        assertEquals(10.0, p.distance(15, 60, 0), 1e-9);
    }
}
