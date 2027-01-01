// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The pure rules of what a lava flow does to what it touches (round 341). */
class LavaHeatTest {

    @Test
    void hotterLavaLightsWoodSooner() {
        assertTrue(LavaHeat.flux(LavaHeat.OPEN) > LavaHeat.flux(LavaHeat.CRUSTED));
        assertTrue(LavaHeat.flux(LavaHeat.CRUSTED) > LavaHeat.flux(LavaHeat.HOT));
        // The design's table: under a second touching open lava, about 11 s a crusted front, minutes dark crust.
        assertTrue(LavaHeat.ignitionSeconds(LavaHeat.flux(LavaHeat.OPEN), false) < 1.0);
        assertEquals(10.6, LavaHeat.ignitionSeconds(LavaHeat.flux(LavaHeat.CRUSTED), false), 0.1);
        assertTrue(LavaHeat.ignitionSeconds(LavaHeat.flux(LavaHeat.HOT), false) > 240.0);
        // Thin fuel in a quarter of the time.
        assertEquals(LavaHeat.ignitionSeconds(40.0, false) / 4.0, LavaHeat.ignitionSeconds(40.0, true), 1e-9);
    }

    @Test
    void ignitionTicksFollowTheFlowsClock() {
        // At the 72 clock dark crust (302 model s) lights wood in about 4 game seconds, 30 % later at most.
        long t = LavaHeat.ignitionTicks(LavaHeat.HOT, false, 72.0, 0.0);
        assertEquals(Math.ceil(17000.0 / (7.5 * 7.5) / 72.0 * 20.0), t, 0.0);
        long late = LavaHeat.ignitionTicks(LavaHeat.HOT, false, 72.0, 0.999);
        assertTrue(late > t && late <= Math.ceil(t * 1.3) + 1);
        // Never sooner than the next tick, however hot.
        assertEquals(1L, LavaHeat.ignitionTicks(LavaHeat.OPEN, true, 72.0, 0.0));
        // A slower clock waits longer in game time.
        assertTrue(LavaHeat.ignitionTicks(LavaHeat.HOT, false, 36.0, 0.0) > t);
    }

    @Test
    void plantsGoInOneToThreeSeconds() {
        for (int stage = 0; stage <= 2; stage++) {
            for (double j = 0.0; j < 1.0; j += 0.1) {
                long t = LavaHeat.plantTicks(stage, j);
                assertTrue(t >= 20 && t <= 60, "stage " + stage + " jitter " + j + ": " + t);
            }
        }
        assertTrue(LavaHeat.plantTicks(LavaHeat.OPEN, 0.9) <= 40);
    }

    @Test
    void snowMeltsALayerAtATime() {
        int layers = 8;
        int steps = 0;
        while (layers > 0) {
            int next = LavaHeat.snowAfter(layers);
            assertEquals(layers - 1, next);
            layers = next;
            steps++;
        }
        assertEquals(8, steps);
        assertEquals(0, LavaHeat.snowAfter(0));
        assertEquals(7, LavaHeat.snowAfter(12));
    }

    @Test
    void atMostFourIgnitionsASecond() {
        LavaHeat.Tokens tokens = new LavaHeat.Tokens(4);
        int lit = 0;
        // Asked every tick for ten seconds: four at once, then one every five ticks.
        for (long tick = 1000; tick < 1200; tick++) {
            while (tokens.take(tick)) lit++;
        }
        assertTrue(lit >= 40 && lit <= 44, "lit " + lit);
        // A full second's worth at the first tick, no more.
        LavaHeat.Tokens fresh = new LavaHeat.Tokens(4);
        int first = 0;
        while (fresh.take(5)) first++;
        assertEquals(4, first);
        assertFalse(fresh.any(5));
        assertTrue(fresh.any(10));
        // A long pause does not store more than a second's worth.
        int after = 0;
        while (fresh.take(100000)) after++;
        assertEquals(4, after);
    }

    @Test
    void zonesAreEightByEight() {
        assertEquals(LavaHeat.zone(0, 0), LavaHeat.zone(7, 7));
        assertNotEquals(LavaHeat.zone(0, 0), LavaHeat.zone(8, 0));
        assertNotEquals(LavaHeat.zone(0, 0), LavaHeat.zone(0, 8));
        assertEquals(LavaHeat.zone(-1, -1), LavaHeat.zone(-8, -8));
        assertNotEquals(LavaHeat.zone(-1, 0), LavaHeat.zone(0, 0));
        assertNotEquals(LavaHeat.zone(1, -1), LavaHeat.zone(-1, 1));
    }

    @Test
    void aZonePuffsOnceAGap() {
        LavaHeat.Puffs p = new LavaHeat.Puffs(40);
        long z = LavaHeat.zone(10, 10);
        assertTrue(p.due(z, 100));
        assertFalse(p.due(z, 120));
        assertTrue(p.due(LavaHeat.zone(30, 10), 120));
        assertTrue(p.due(z, 140));
        assertEquals(2, p.zones());
    }
}
