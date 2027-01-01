// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rock from Yellowstone's magma lens up to the ground (CalderaRock): its shells, its upflow zones, what they are. */
class CalderaRockTest {

    @Test
    void noPlainRockLiesNearTheLens() {
        // The complaint it answers: cold deepslate two blocks over the magma. Whatever the noise, a block within the
        // aureole's least reach is one of its shells, and they come in their order going up.
        for (double lump = -1; lump <= 1; lump += 0.05) {
            byte last = CalderaRock.CRUST;
            for (int gap = 1; gap <= CalderaRock.BLEACHED_TOP - 8; gap++) {
                byte z = CalderaRock.zone(gap, 0, lump);
                assertNotEquals(CalderaRock.PLAIN, z, "plain rock " + gap + " over the lens");
                assertTrue(z >= last, "the shells out of order at " + gap);
                last = z;
            }
            assertEquals(CalderaRock.CRUST, CalderaRock.zone(1, 0, lump));
            assertEquals(CalderaRock.CRUST, CalderaRock.zone(CalderaRock.CRUST_TOP, 0, lump));
            // And past its most nothing of it is left, so the fill need not ask.
            assertEquals(CalderaRock.PLAIN, CalderaRock.zone(CalderaRock.REACH + 1, 0, lump));
        }
    }

    @Test
    void anUpflowZoneRunsTheWholeColumn() {
        // Whole in its middle whatever the noise; nothing outside one; and at its edge some of each.
        int in = 0, out = 0;
        for (double lump = -1; lump <= 1; lump += 0.02) {
            for (int gap : new int[]{40, 90, 200, Integer.MAX_VALUE}) {
                assertEquals(CalderaRock.UPFLOW, CalderaRock.zone(gap, 1.0, lump));
                assertEquals(CalderaRock.PLAIN, CalderaRock.zone(gap, 0.0, lump));
            }
            if (CalderaRock.zone(100, 0.4, lump) == CalderaRock.UPFLOW) in++;
            else out++;
        }
        assertTrue(in > 20 && out > 20, in + " in, " + out + " out at the edge");
    }

    @Test
    void theUpflowFollowsTheFieldsAndTheBasinsInsideTheRing() {
        double edge = HotCrust.HOT_EDGE;
        assertEquals(0.0, CalderaRock.upflow(0.3, edge - 0.01, 0.0), 1e-12);
        assertEquals(1.0, CalderaRock.upflow(0.3, edge + CalderaRock.FIELD_FULL, 0.0), 1e-12);
        assertEquals(1.0, CalderaRock.upflow(0.3, -1.0, 0.9), 1e-12);
        assertEquals(0.0, CalderaRock.upflow(0.3, -1.0, CalderaRock.BASIN_FROM), 1e-12);
        double half = CalderaRock.upflow(0.3, edge + CalderaRock.FIELD_FULL / 2, 0.0);
        assertEquals(0.5, half, 1e-9);
        // Fading out toward the wall, none at it.
        assertTrue(CalderaRock.upflow(0.85, 1.0, 1.0) > 0 && CalderaRock.upflow(0.85, 1.0, 1.0) < 1);
        assertEquals(0.0, CalderaRock.upflow(0.9, 1.0, 1.0), 1e-12);
        assertEquals(0.0, CalderaRock.upflow(1.3, 1.0, 1.0), 1e-12);
    }

    @Test
    void eachShellIsItsOwnRock() {
        int[][] seen = new int[5][8];
        java.util.Random r = new java.util.Random(7);
        for (int i = 0; i < 40_000; i++) {
            double lump = (r.nextDouble() + r.nextDouble()) - 1, vein = (r.nextDouble() + r.nextDouble()) - 1, vein2 = (r.nextDouble() + r.nextDouble()) - 1;
            int gap = 1 + r.nextInt(40);
            byte zone = CalderaRock.zone(gap, 1.0, lump);
            seen[zone][CalderaRock.rock(zone, gap, lump, vein, vein2, r.nextDouble())]++;
        }
        // The crust and the baked rock are dark and hold no pale rock; the country's rock never shows through them.
        for (byte zone : new byte[]{CalderaRock.CRUST, CalderaRock.BAKED}) {
            assertEquals(0, seen[zone][CalderaRock.KEEP]);
            assertEquals(0, seen[zone][CalderaRock.ALTERED] + seen[zone][CalderaRock.SINTER] + seen[zone][CalderaRock.SULFUR]);
            assertTrue(seen[zone][CalderaRock.MAGMA] > 0, "no magma veins");
            assertTrue(seen[zone][CalderaRock.BASALT] > 0 && seen[zone][CalderaRock.BLACKSTONE] > 0);
        }
        assertTrue(seen[CalderaRock.BAKED][CalderaRock.BLACKSTONE] > seen[CalderaRock.BAKED][CalderaRock.BASALT]);
        // The bleached rock and the upflow are the altered rock, veined, and hold no magma.
        for (byte zone : new byte[]{CalderaRock.BLEACHED, CalderaRock.UPFLOW}) {
            int all = 0;
            for (int n : seen[zone]) all += n;
            assertEquals(0, seen[zone][CalderaRock.MAGMA] + seen[zone][CalderaRock.BASALT] + seen[zone][CalderaRock.BLACKSTONE]);
            assertTrue(seen[zone][CalderaRock.ALTERED] > all * 0.6, "altered " + seen[zone][CalderaRock.ALTERED] + " of " + all);
            assertTrue(seen[zone][CalderaRock.SINTER] > all * 0.01 && seen[zone][CalderaRock.SINTER] < all * 0.12);
            assertTrue(seen[zone][CalderaRock.SULFUR] > 0 && seen[zone][CalderaRock.SULFUR] < seen[zone][CalderaRock.SINTER]);
            assertTrue(seen[zone][CalderaRock.KEEP] > 0 && seen[zone][CalderaRock.KEEP] < all * 0.25);
        }
    }

    @Test
    void magmaVeinsThinOutUpward() {
        int low = 0, high = 0;
        for (double v = -1; v <= 1; v += 0.001) {
            if (CalderaRock.rock(CalderaRock.CRUST, 1, 0, v, 0, 0.5) == CalderaRock.MAGMA) low++;
            if (CalderaRock.rock(CalderaRock.BAKED, 4, 0, v, 0, 0.5) == CalderaRock.MAGMA) high++;
            assertNotEquals(CalderaRock.MAGMA, CalderaRock.rock(CalderaRock.BAKED, 6, 0, v, 0, 0.5));
        }
        assertTrue(low > high * 3 && high > 0, low + " on the lens, " + high + " four blocks up");
    }
}
