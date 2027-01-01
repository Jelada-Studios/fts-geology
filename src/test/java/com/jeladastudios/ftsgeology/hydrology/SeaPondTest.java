// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A river's end on a coast (round 409, SEA_MOUTHS): a hollow of the coastal plain whose floor lies under the sea's level
 * is crossed and the river goes on to the sea; a water of a sensible size, or one behind a hill, is an end as it was.
 */
class SeaPondTest {

    private static final double CELL = 80.0, SEA = 61.0;

    /**
     * Land falling to a sea at x under 0, with a round hollow of {@code reach} blocks about (1200, 0), its floor
     * {@code deep} blocks under the plain, and a ridge {@code ridge} blocks high between it and the sea.
     */
    private static DrainageLattice.Ground coast(double reach, double deep, double ridge) {
        return (x, z) -> {
            double y = x < 0 ? 61.0 + x * 0.05 : 62.5 + x * 0.004 + Math.abs(z) * 0.002;
            double d = Math.hypot(x - 1200, z);
            if (d < reach) y -= deep * Math.min(1.0, 2.0 * (1.0 - d / reach));
            if (x > 300 && x < 700) y += ridge;
            return y;
        };
    }

    private static DrainageLattice of(DrainageLattice.Ground g) {
        return new DrainageLattice(g, 7L, CELL, SEA, 16384, 2048);
    }

    /** The node a river from (3000, 0) ends at. */
    private static long end(DrainageLattice l) {
        long k = DrainageLattice.key((int) Math.floor(3000 / CELL), 0);
        for (int n = 0; n < 10_000; n++) {
            long r = l.receiver(k);
            if (r == Long.MIN_VALUE) return k;
            k = r;
        }
        throw new AssertionError("no end");
    }

    @Test
    void aRiverCrossesAPondOnItsWayToTheSea() {
        DrainageLattice before = of(coast(180, 12, 0)), after = of(coast(180, 12, 0)).ponds();
        assertTrue(before.x(end(before)) > 900, "before, it ended in the hollow");
        assertTrue(after.isSea(end(after)));
        assertTrue(after.x(end(after)) < 0, "it ends in the sea itself: " + after.x(end(after)));
        assertTrue(after.pondsLed.sum() > 0);
    }

    @Test
    void aWaterOfASensibleSizeIsAnEnd() {
        DrainageLattice l = of(coast(700, 40, 0)).ponds();
        assertTrue(l.isSea(end(l)));
        assertTrue(l.x(end(l)) > 400);
        assertEquals(0, l.pondsLed.sum());
    }

    @Test
    void aPondBehindAHillIsLeftAsItWas() {
        DrainageLattice before = of(coast(180, 12, 40)), after = of(coast(180, 12, 40)).ponds();
        assertEquals(end(before), end(after));
        assertTrue(after.isSea(end(after)));
        assertEquals(0, after.pondsLed.sum());
        assertTrue(after.pondsShut.sum() > 0);
    }

    @Test
    void theAnswerDoesNotDependOnWhoAsksFirst() {
        DrainageLattice one = of(coast(180, 12, 0)).ponds(), two = of(coast(180, 12, 0)).ponds();
        for (int i = -10; i < 40; i++) for (int j = -8; j < 8; j++) one.receiver(DrainageLattice.key(i, j));
        for (int i = 39; i >= -10; i--) for (int j = 7; j >= -8; j--) two.g(DrainageLattice.key(i, j));
        for (int i = -10; i < 40; i++) {
            for (int j = -8; j < 8; j++) {
                long k = DrainageLattice.key(i, j);
                assertEquals(one.receiver(k), two.receiver(k));
                assertEquals(one.g(k), two.g(k));
            }
        }
    }

    @Test
    void anOlderWorldsLatticeIsAsItWas() {
        DrainageLattice l = of(coast(180, 12, 0));
        end(l);
        assertEquals(0, l.pondsLed.sum() + l.pondsShut.sum());
        assertFalse(l.lifted(DrainageLattice.key(15, 0)));
    }
}
