package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CalderaFalloutTest {

    @Test
    void ashThinsAwayFromTheVentAndStopsAtTheUmbrellaEdge() {
        double u = 7_000;
        assertTrue(CalderaFallout.ashRate(0, u) > 0.95);
        assertTrue(CalderaFallout.ashRate(2_000, u) < CalderaFallout.ashRate(500, u));
        assertTrue(CalderaFallout.ashRate(6_900, u) >= 0.1);
        assertEquals(0, CalderaFallout.ashRate(7_000, u));
        assertEquals(0, CalderaFallout.ashRate(10, 0));
    }

    @Test
    void theCurrentIsTheEllipseTheShaderDraws() {
        assertTrue(CalderaFallout.inCurrent(5_400, 0, 1) < 1);
        assertTrue(CalderaFallout.inCurrent(0, 3_100, 1) > 1);
        // Turned with its caldera: its long way where the caldera's is.
        double turn = Math.toRadians(90);
        assertTrue(CalderaFallout.inCurrent(0, 5_400, 1, turn) < 1);
        assertTrue(CalderaFallout.inCurrent(3_100, 0, 1, turn) > 1);
        assertEquals(CalderaCollapse.inRing(300, 200, 1.2, turn) < 1, true);
        assertTrue(CalderaFallout.inCurrent(1_200, 0, 0.2) > 1);
        assertEquals(Double.MAX_VALUE, CalderaFallout.inCurrent(0, 0, 0));
    }

    @Test
    void theFloorSinksInJoltsWithAStepAtTheRing() {
        assertEquals(0, CalderaCollapse.sunk(0.5, 0));
        assertEquals(CalderaCollapse.DEPTH / CalderaCollapse.JOLTS, CalderaCollapse.sunk(0.5, 1));
        assertEquals(CalderaCollapse.DEPTH, CalderaCollapse.sunk(0.5, CalderaCollapse.JOLTS));
        assertEquals(CalderaCollapse.DEPTH, CalderaCollapse.sunk(0.5, 9));
        int floor = CalderaCollapse.sunk(0.5, 3), step1 = CalderaCollapse.sunk(0.9, 3), step2 = CalderaCollapse.sunk(0.94, 3);
        int lip = CalderaCollapse.sunk(0.98, 3), out = CalderaCollapse.sunk(1.01, 3);
        assertTrue(floor > step1 && step1 > step2 && step2 > lip && lip > out);
        assertEquals(0, out);
        assertTrue(CalderaCollapse.inRing(CalderaCollapse.RADIUS_X * 0.99, 0) < 1);
        assertTrue(CalderaCollapse.inRing(0, CalderaCollapse.RADIUS_Z * 1.01) > 1);
    }

    @Test
    void theFloorGoesDownOnlyOnceTheCurrentHasRunOverTheRing() {
        // Yellowstone's ring: the package's scale, turned 233 degrees.
        for (double turn : new double[]{0, 1.0, Math.toRadians(233), Math.PI / 2}) {
            double first = CalderaCollapse.firstJolt(1.2, turn);
            double past = first - CalderaCollapse.AFTER_CURRENT;
            assertTrue(CalderaCollapse.ringCovered(past * 20 + 1, 1.2, turn));
            assertFalse(CalderaCollapse.ringCovered(past * 20 - 40, 1.2, turn));
            // Well after the old minute: the current needs minutes to reach the ring.
            assertTrue(first > 120, "first jolt " + first);
            assertTrue(first < (CalderaTimeline.DURATION - CalderaTimeline.IGNITION_TICK) / 20.0 / 2, "first jolt " + first);
        }
    }
}
