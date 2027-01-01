// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CloudReachTest {

    @Test void theReachFollowsTheFarFogAndStopsAtTheCap() {
        assertEquals(CloudReach.CAP, CloudReach.reach(256, 1f), 0f);
        assertEquals(64 * 16f * 0.95f, CloudReach.reach(64, 1f), 1e-3);
        assertEquals(128 * 16f * 0.5f * 0.95f, CloudReach.reach(128, 0.5f), 1e-3);
    }

    @Test void noFarFieldWhereItWouldBarelyPassTheNearOne() {
        assertEquals(0f, CloudReach.reach(32, 1f), 0f);
        assertEquals(0f, CloudReach.reach(0, 1f), 0f);
        assertEquals(0f, CloudReach.reach(256, 0f), 0f);
        assertEquals(0f, CloudReach.reach(256, Float.NaN), 0f);
    }

    @Test void cellsAreKeptOnlyInTheRing() {
        assertFalse(CloudReach.keeps(-24, -24, 400, 2000));
        assertFalse(CloudReach.keeps(200, 200, 400, 2000));
        assertTrue(CloudReach.keeps(390, 0, 400, 2000));
        assertTrue(CloudReach.keeps(-440, -24, 400, 2000));
        assertTrue(CloudReach.keeps(1960, -24, 400, 2000));
        assertFalse(CloudReach.keeps(2000, 0, 400, 2000));
        assertFalse(CloudReach.keeps(1430, 1430, 400, 2000));
    }

    @Test void theFarFieldThickensAsTheNearOneThins() {
        assertEquals(0f, CloudReach.alpha(300, 0, 400, 480, 2000), 0f);
        assertEquals(0.5f, CloudReach.alpha(0, -440, 400, 480, 2000), 1e-5);
        assertEquals(1f, CloudReach.alpha(480, 0, 400, 480, 2000), 1e-5);
        // Its share and the near field's add up to all of it over the ring.
        for (float d = 400; d <= 480; d += 10) {
            float near = CloudRim.alpha(d, 0, 480, 80);
            assertEquals(1f, near + CloudReach.alpha(d, 0, 400, 480, 2000), 1e-5, "at " + d);
        }
    }

    @Test void theFarFieldThinsOutAtItsReach() {
        assertEquals(1f, CloudReach.alpha(1700, 0, 400, 480, 2000), 1e-5);
        assertEquals(0.5f, CloudReach.alpha(0, 1850, 400, 480, 2000), 1e-4);
        assertEquals(0f, CloudReach.alpha(2000, 0, 400, 480, 2000), 0f);
        assertEquals(0f, CloudReach.alpha(1500, 1500, 400, 480, 2000), 0f);
    }
}
