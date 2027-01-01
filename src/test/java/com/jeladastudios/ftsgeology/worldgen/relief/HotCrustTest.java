// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The pockets of Yellowstone's hot ground (HOT_CRUST): where a cell's pocket stands, what a column is to it, and when its crust breaks. */
class HotCrustTest {

    private static final long SEED = 12345L;

    @Test
    void aCellsPocketStandsInsideItAndIsTheSameEveryTime() {
        int pockets = 0;
        for (int i = -40; i < 40; i++) {
            for (int j = -40; j < 40; j++) {
                HotCrust.Pocket p = HotCrust.cell(SEED, i, j);
                assertEquals(p, HotCrust.cell(SEED, i, j));
                if (p == null) continue;
                pockets++;
                int lx = p.x() - i * HotCrust.CELL, lz = p.z() - j * HotCrust.CELL;
                assertTrue(lx >= 4 && lx < 20 && lz >= 4 && lz < 20, "middle " + lx + "," + lz + " of its cell");
                assertTrue(p.r() >= 2 && p.r() <= 4);
            }
        }
        // About the dice's share of the cells.
        assertEquals(HotCrust.DICE, pockets / 6400.0, 0.04);
    }

    @Test
    void twoPocketsNeverShareAnInnerOrRimColumn() {
        // Their middles keep four blocks inside their cells: the nearest two can stand is nine blocks, and the widest
        // rims reach four each.
        for (int i = -30; i < 30; i++) {
            for (int j = -30; j < 30; j++) {
                HotCrust.Pocket a = HotCrust.cell(SEED, i, j);
                if (a == null) continue;
                for (int di = -1; di <= 1; di++) {
                    for (int dj = -1; dj <= 1; dj++) {
                        HotCrust.Pocket b = di == 0 && dj == 0 ? null : HotCrust.cell(SEED, i + di, j + dj);
                        if (b == null) continue;
                        assertTrue(Math.hypot(a.x() - b.x(), a.z() - b.z()) > a.r() + b.r(), "rims touch");
                    }
                }
            }
        }
    }

    @Test
    void aColumnIsInnerThenRimThenHaloThenNothing() {
        for (int r = 2; r <= 4; r++) {
            byte last = HotCrust.INNER;
            for (double d = 0; d <= r + HotCrust.HALO + 2; d += 0.25) {
                byte part = HotCrust.part(d, r);
                assertTrue(part <= last, "further out is never more of the pocket");
                last = part;
            }
            assertEquals(HotCrust.INNER, HotCrust.part(0, r));
            assertEquals(HotCrust.RIM, HotCrust.part(r, r));
            assertEquals(HotCrust.HALO_PART, HotCrust.part(r + HotCrust.HALO, r));
            assertEquals(HotCrust.OUT, HotCrust.part(r + HotCrust.HALO + 0.01, r));
        }
    }

    @Test
    void thePocketIsAClosedBox() {
        // Every inner column's four neighbours are inner or rim, whatever its middle and radius: nothing of the pocket's
        // water stands against a column that is not its own.
        int[][] ways = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int r = 2; r <= 4; r++) {
            for (int x = -r - 1; x <= r + 1; x++) {
                for (int z = -r - 1; z <= r + 1; z++) {
                    if (HotCrust.part(Math.hypot(x, z), r) != HotCrust.INNER) continue;
                    for (int[] w : ways) {
                        byte beside = HotCrust.part(Math.hypot(x + w[0], z + w[1]), r);
                        assertTrue(beside == HotCrust.INNER || beside == HotCrust.RIM, "open at " + x + "," + z + " r " + r);
                    }
                }
            }
        }
    }

    @Test
    void itsChimneyStandsOnItsRim() {
        int seen = 0;
        for (int i = -30; i < 30; i++) {
            for (int j = -30; j < 30; j++) {
                HotCrust.Pocket p = HotCrust.cell(SEED, i, j);
                if (p == null) continue;
                int[] v = HotCrust.vent(p);
                assertNotNull(v);
                assertEquals(HotCrust.RIM, HotCrust.part(Math.hypot(v[0] - p.x(), v[1] - p.z()), p.r()));
                seen++;
            }
        }
        assertTrue(seen > 1000);
    }

    @Test
    void hotGroundIsAModestShareOfTheFloor() {
        int hot = 0, n = 0;
        for (int x = -2000; x < 2000; x += 20) {
            for (int z = -2000; z < 2000; z += 20) {
                n++;
                if (HotCrust.hot(SEED, x, z) > HotCrust.HOT_EDGE) hot++;
            }
        }
        double share = hot / (double) n;
        assertTrue(share > 0.08 && share < 0.35, "hot share " + share);
    }

    @Test
    void notByTheWallTheBasinsOrTheLake() {
        assertTrue(HotCrust.allowed(0.5, 0.0, 2.0, 0.5));
        assertFalse(HotCrust.allowed(HotCrust.RING_MOST, 0.0, 2.0, 0.5));
        assertFalse(HotCrust.allowed(0.5, HotCrust.THERMAL_MOST, 2.0, 0.5));
        assertFalse(HotCrust.allowed(0.5, 0.0, HotCrust.LAKE_LEAST - 0.01, 0.5));
        assertFalse(HotCrust.allowed(0.5, 0.0, 2.0, HotCrust.HOT_EDGE));
    }

    @Test
    void theCrustHoldsUnderACarefulFootAndBreaksSoonerUnderARunningOne() {
        assertEquals(0.0, HotCrust.breakChance(0.03, 1.0, false, true, 1.0), 1e-12);
        double walk = HotCrust.breakChance(0.03, 1.0, false, false, -1), run = HotCrust.breakChance(0.03, 1.0, true, false, -1);
        assertEquals(0.03, walk, 1e-12);
        assertEquals(0.075, run, 1e-12);
        assertEquals(0.09, HotCrust.breakChance(0.03, 1.0, false, false, 1.0), 1e-12);
        // A heavier body sooner, a chicken hardly, and never past one in two a tick.
        assertTrue(HotCrust.breakChance(0.03, 2.5, false, false, 0) > walk);
        assertTrue(HotCrust.breakChance(0.03, 0.1, false, false, 0) < walk);
        assertEquals(0.5, HotCrust.breakChance(0.4, 3.0, true, false, 1.0), 1e-12);
    }
}
