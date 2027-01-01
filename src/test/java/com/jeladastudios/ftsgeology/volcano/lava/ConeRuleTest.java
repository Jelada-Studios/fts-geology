// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Round 389: tephra round a crater thins outward and is shared out without being doubled; the dug crater is a bowl. */
class ConeRuleTest {

    @Test
    void tephraThinsOutwardAndNothingInTheCrater() {
        assertEquals(0.0, ConeRule.weight(3.0, 4.0, 3.0), 0.0);
        assertEquals(0.0, ConeRule.weight(4.0 + ConeRule.REACH * 3.0 + 0.1, 4.0, 3.0), 0.0);
        double prev = Double.MAX_VALUE;
        for (double d = 4.5; d <= 13.0; d += 0.5) {
            double w = ConeRule.weight(d, 4.0, 3.0);
            assertTrue(w <= prev, "thinner further out at " + d);
            prev = w;
        }
    }

    @Test
    void theVolumeIsSharedOutNotDoubled() {
        double r = 6.0, l = 6.0, total = 3000.0;
        double norm = ConeRule.norm(r, l);
        int reach = (int) Math.ceil(r + ConeRule.REACH * l);
        long laid = 0;
        for (int dz = -reach; dz <= reach; dz++) {
            for (int dx = -reach; dx <= reach; dx++) laid += ConeRule.eighths(Math.sqrt(dx * dx + dz * dz), r, l, total, norm);
        }
        assertTrue(laid <= total * 1.05, "not doubled: " + laid);
        assertTrue(laid >= total * 0.8, "most of it laid: " + laid);
        // The rim takes the most, capped at two blocks.
        assertTrue(ConeRule.eighths(6.5, r, l, 1e9, norm) == ConeRule.MOST);
        assertEquals(0, ConeRule.eighths(7.0, r, l, 0.0, norm));
    }

    @Test
    void aThinFallIsLaidWholeWithTheRemainderCarried() {
        // The spatter of a crater flow (review of round 389): 55 eighths over r 6.4, L 2 laid 8 rounded column by column.
        double r = 6.4, l = 2.0, total = 55.0;
        double norm = ConeRule.norm(r, l);
        int reach = (int) Math.ceil(r + ConeRule.REACH * l);
        int side = 2 * reach + 1;
        long[] over = new long[1];
        int[] e = ConeRule.share(reach, r, l, total, norm, ConeRule.scatterStep(side * side), over);
        long laid = 0;
        int cols = 0;
        for (int k = 0; k < e.length; k++) {
            int dx = k % side - reach, dz = k / side - reach;
            if (Math.sqrt(dx * dx + dz * dz) <= r) assertEquals(0, e[k], "nothing in the crater");
            laid += e[k];
            if (e[k] > 0) cols++;
        }
        assertEquals(55, laid);
        assertEquals(0, over[0]);
        assertTrue(cols >= 40, "spread over the rim, not heaped: " + cols);
        // A fall too big for the rim: what is cut at MOST is counted, laid and cut add up.
        double big = 1e5;
        int[] b = ConeRule.share(reach, r, l, big, norm, ConeRule.scatterStep(side * side), over);
        long sum = 0;
        for (int v : b) {
            assertTrue(v <= ConeRule.MOST);
            sum += v;
        }
        assertTrue(over[0] > 0);
        assertEquals(big, sum + over[0], 1.0);
    }

    @Test
    void theDugCraterIsABowl() {
        assertEquals(469, ConeRule.bowlFloor(0.0, 6.0, 469, 476));
        assertEquals(476, ConeRule.bowlFloor(6.0, 6.0, 469, 476));
        assertEquals(476, ConeRule.bowlFloor(9.0, 6.0, 469, 476));
        int prev = 0;
        for (double d = 0; d <= 6.0; d += 0.5) {
            int f = ConeRule.bowlFloor(d, 6.0, 469, 476);
            assertTrue(f >= prev, "floor rises outward");
            prev = f;
        }
        assertTrue(ConeRule.digs(470, 469, true));
        assertFalse(ConeRule.digs(468, 469, true));
        assertFalse(ConeRule.digs(470, 469, false));
    }

    @Test
    void theBookFindsTheCraterAVentStandsIn() {
        CraterBook b = new CraterBook();
        b.add(100, 200, 10, 469, 476);
        CraterBook.Entry e = b.entryAt(103, 201, 474);
        assertNotNull(e);
        assertEquals(469, e.floorY());
        assertNull(b.entryAt(130, 201, 474));
        assertNull(b.entryAt(103, 201, 490));
    }

    @Test
    void scatterVisitsEveryColumnOnce() {
        for (int n : new int[]{1, 2, 9, 81, 625, 6561, 10201}) {
            int step = ConeRule.scatterStep(n);
            boolean[] seen = new boolean[n];
            for (int i = 0; i < n; i++) {
                int k = ConeRule.scatter(i, n, step);
                org.junit.jupiter.api.Assertions.assertFalse(seen[k], "twice " + k + " of " + n);
                seen[k] = true;
            }
        }
    }

    @Test
    void scatterDoesNotSweepRows() {
        int side = 81, n = side * side, step = ConeRule.scatterStep(n);
        int a = ConeRule.scatter(0, n, step), b = ConeRule.scatter(1, n, step);
        org.junit.jupiter.api.Assertions.assertTrue(Math.abs(a / side - b / side) > 5, "next column far off");
    }

    @Test
    void wakingStratoDeepensShieldBuildsItsLip() {
        double strato = ConeRule.explosivity(com.jeladastudios.ftsgeology.volcano.VolcanoType.STRATOVOLCANO, LavaType.BASALT);
        double shield = ConeRule.explosivity(com.jeladastudios.ftsgeology.volcano.VolcanoType.SHIELD, LavaType.BASALT);
        assertTrue(strato > shield);
        for (double s = 0.0; s <= 1.0; s += 0.25) {
            assertTrue(ConeRule.deepen(strato, s) > ConeRule.deepen(shield, s), "strato deeper at " + s);
            assertTrue(ConeRule.lip(shield, s) >= ConeRule.lip(strato, s), "shield lip at " + s);
            assertTrue(ConeRule.lip(strato, s) >= 1 && ConeRule.lip(shield, s) >= 1, "a lip always");
            assertTrue(ConeRule.deepen(strato, s) <= ConeRule.DEEP_MOST && ConeRule.widen(strato, s) <= ConeRule.WIDE_MOST);
        }
        assertTrue(ConeRule.deepen(strato, 1.0) > ConeRule.deepen(strato, 0.0), "stronger digs deeper");
        assertTrue(ConeRule.lip(shield, 1.0) > ConeRule.lip(shield, 0.0), "stronger builds higher");
        // No planned volcano: by the lava.
        assertTrue(ConeRule.explosivity(null, LavaType.BASALTIC_ANDESITE) > ConeRule.explosivity(null, LavaType.FLUID_BASALT));
    }

    @Test
    void wakingStrengthByMagnitudeOrVolume() {
        assertEquals(0.0, ConeRule.strength(-1, 900.0), 1e-9);
        assertEquals(1.0, ConeRule.strength(-1, 1e6), 1e-9);
        assertEquals(1.0, ConeRule.strength(40, 0.0), 1e-9);
        assertEquals(0.0, ConeRule.strength(4, 0.0), 1e-9);
        assertTrue(ConeRule.strength(22, 0.0) > 0.4 && ConeRule.strength(22, 0.0) < 0.6);
    }

    @Test
    void rampartRaisesTheRingToTheLipOnly() {
        // Inside the lake, past the ring, or at the lip already: nothing.
        assertEquals(0, ConeRule.rampart(4.5, 5.0, 8.5, 410, 416, 2));
        assertEquals(0, ConeRule.rampart(8.6, 5.0, 8.5, 410, 416, 2));
        assertEquals(0, ConeRule.rampart(7.0, 5.0, 8.5, 416, 416, 2));
        // Up to the lip, from the bowl's edge a block inside the lake on.
        assertEquals(8, ConeRule.rampart(7.0, 5.0, 8.5, 415, 416, 2));
        assertEquals(24, ConeRule.rampart(5.5, 5.0, 8.5, 413, 416, 2));
        // A low outer flank gets a ridge of lip + 1 blocks, not a wall.
        assertEquals(24, ConeRule.rampart(8.0, 5.0, 8.5, 400, 416, 2));
    }

    @Test
    void wakingDigsCraterRockAndLidOverTheNewFloor() {
        assertTrue(ConeRule.digsWaking(405, 404, false, true));
        assertTrue(ConeRule.digsWaking(410, 404, true, false));
        assertFalse(ConeRule.digsWaking(403, 404, true, true));
        assertFalse(ConeRule.digsWaking(410, 404, false, false));
    }

    @Test
    void aColumnStandingAloneTakesNoFall() {
        assertTrue(ConeRule.standsAlone(100, 92, 90, 80, 100));
        assertTrue(ConeRule.standsAlone(100, 92, 92, 92, 92));
        assertFalse(ConeRule.standsAlone(100, 92, 92, 93, 100));
        assertFalse(ConeRule.standsAlone(100, 100, 100, 100, 100));
    }
}
