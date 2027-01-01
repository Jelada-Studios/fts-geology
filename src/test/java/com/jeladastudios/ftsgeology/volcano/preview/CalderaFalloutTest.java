// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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

    @Test
    void theCurrentsRimIsNoDrawnLine() {
        // The complaint it answers: the ash bed ending in a line as sharp as a ruler's edge. A column's place is moved
        // only out from RIM_FROM, only ever toward "further out" (nothing burns outside the ellipse), by a bounded
        // number of blocks, and by different amounts at neighbouring columns and at places some way apart.
        double full = 0.35, blocks = CalderaTimeline.FRONT_Z * full;
        double most = (CalderaFallout.RIM_LOBES + CalderaFallout.RIM_FINE + CalderaFallout.RIM_SPECK) / blocks;
        double low = 9, high = -9;
        for (int i = 0; i < 4000; i++) {
            int x = i * 37 - 70_000, z = i * 91 + 13_000;
            assertEquals(0.5, CalderaFallout.rim(x, z, 0.5, full), 0.0);
            assertEquals(CalderaFallout.RIM_FROM - 0.001, CalderaFallout.rim(x, z, CalderaFallout.RIM_FROM - 0.001, full), 0.0);
            double moved = CalderaFallout.rim(x, z, 0.95, full) - 0.95;
            assertTrue(moved >= 0 && moved <= most + 1e-9, "moved " + moved);
            assertEquals(moved, CalderaFallout.rim(x, z, 0.95, full) - 0.95, 0.0);
            low = Math.min(low, moved);
            high = Math.max(high, moved);
        }
        assertTrue(high - low > 0.6 * most, "the rim barely wanders: " + low + " to " + high);
        // A caldera's current is wider: the same blocks are a smaller share of it.
        assertTrue(CalderaFallout.rim(40, 40, 0.95, 1.0) - 0.95 < most);
    }

    @Test
    void theBedThinsToItsEndAndADustingLiesOnPast() {
        assertEquals(1.0, CalderaFallout.thin(0.5), 0.0);
        assertEquals(1.0, CalderaFallout.thin(CalderaFallout.BEHIND - CalderaFallout.RIM_THIN), 1e-12);
        assertEquals(0.0, CalderaFallout.thin(CalderaFallout.BEHIND), 0.0);
        assertEquals(0.0, CalderaFallout.thin(1.2), 0.0);
        double last = 2;
        for (double e = 0.7; e <= 1.0; e += 0.01) {
            double t = CalderaFallout.thin(e);
            assertTrue(t <= last);
            last = t;
        }
        // The dusting: none inside the bed (it has its own ash) or past the scorch; most columns just past the bed's
        // end, few near the scorch's.
        int near = 0, far = 0, n = 5000;
        for (int i = 0; i < n; i++) {
            int x = i * 13 + 5, z = 7000 - i * 29;
            assertTrue(!CalderaFallout.dusted(x, z, CalderaFallout.BEHIND - 0.01));
            assertTrue(!CalderaFallout.dusted(x, z, CalderaFallout.BURN));
            if (CalderaFallout.dusted(x, z, CalderaFallout.BEHIND + 0.005)) near++;
            if (CalderaFallout.dusted(x, z, CalderaFallout.BURN - 0.02)) far++;
        }
        assertTrue(near > n * 0.8, near + " dusted just past the bed");
        assertTrue(far > 0 && far < n * 0.1, far + " dusted at the scorch's end");
    }

    @Test
    void aColumnsRollIsItsOwnAndEven() {
        int[] tenths = new int[10];
        for (int i = 0; i < 20_000; i++) {
            double s = CalderaFallout.speck(i % 141 - 70, i / 141 + 900, 0x51L);
            assertTrue(s >= 0 && s < 1);
            assertEquals(s, CalderaFallout.speck(i % 141 - 70, i / 141 + 900, 0x51L), 0.0);
            tenths[(int) (s * 10)]++;
        }
        for (int t : tenths) assertTrue(t > 1700 && t < 2300, "uneven: " + t);
    }

    @Test
    void aChunkCountsAsAshedOnlyWithTheAshDueThere() {
        // A minute or two of ash three kilometres out, one column in five: the aftermath still beds it.
        assertFalse(CalderaFallout.ashedEnough(50, 0.24, 1));
        // Two layers over its 256 columns: left as it lies.
        assertTrue(CalderaFallout.ashedEnough(492, 0.24, 1));
        // Near the vent more is due, over the shorter Plinian eruption less.
        assertFalse(CalderaFallout.ashedEnough(1_024, 1, 1));
        assertTrue(CalderaFallout.ashedEnough(2_048, 1, 1));
        assertTrue(CalderaFallout.ashedEnough(820, 1, EruptionProfile.PLINIAN.time()));
        // Never fewer than the least, however thin the ash.
        assertFalse(CalderaFallout.ashedEnough(CalderaFallout.ASHED_SAMPLES - 1, 0.001, 1));
        // A player there all through an eruption sees a chunk past the count: 30 columns a tick over 321 by 321 blocks.
        double through = 30.0 * (CalderaTimeline.DURATION - 2_000) / (321 * 321) * 256;
        assertTrue(CalderaFallout.ashedEnough((int) through, 1, 1));
        assertTrue(CalderaFallout.ashedEnough((int) (through * 0.4), 1, 0.4));
    }
}
