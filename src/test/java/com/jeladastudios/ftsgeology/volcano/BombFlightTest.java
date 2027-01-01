// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The client flies a bomb the server threw by the same steps the server worked its throw out with. */
class BombFlightTest {

    @Test
    void aTickIsTheFallingBlocksOwn() {
        BombFlight f = new BombFlight(0, 100, 0, 0.5, 1.0, -0.25);
        f.step();
        // Pulled down, moved, then slowed.
        assertEquals(0.5, f.x(), 1e-12);
        assertEquals(100.96, f.y(), 1e-12);
        assertEquals(-0.25, f.z(), 1e-12);
        assertEquals(0.49, f.vx(), 1e-12);
        assertEquals(0.96 * 0.98, f.vy(), 1e-12);
        assertEquals(-0.245, f.vz(), 1e-12);
        assertEquals(1, f.ticks());
    }

    @Test
    void theReplayLandsWhereTheThrowWasWorkedOutFor() {
        double fromY = 120;
        int checked = 0;
        for (double ground : new double[] {60, 95, 120, 135}) {
            for (double rise = 0.9; rise <= 3.0; rise += 0.1) {
                int ticks = BombFlight.ticksToGround(fromY, ground, rise, 300);
                if (ticks < 0) continue;
                for (double d : new double[] {12, 40, 130}) {
                    double a = 0.7;
                    double push = d / BombFlight.carry(ticks);
                    BombFlight f = new BombFlight(10.5, fromY, -20.5, Math.cos(a) * push, rise, Math.sin(a) * push);
                    for (int t = 1; t < ticks; t++) {
                        f.step();
                        assertFalse(f.down(ground), "down early at " + t + " of " + ticks);
                    }
                    f.step();
                    assertTrue(f.down(ground), "not down at " + ticks);
                    assertEquals(d, Math.hypot(f.x() - 10.5, f.z() + 20.5), 1e-6);
                    checked++;
                }
            }
        }
        assertTrue(checked > 100);
    }

    @Test
    void aThrowNotDownWithinItsTicksIsNone() {
        // Some six hundred blocks at the most in 300 ticks, falling as fast as the air lets it.
        assertEquals(-1, BombFlight.ticksToGround(100, -10_000, 0.9, 300));
        assertTrue(BombFlight.ticksToGround(100, 90, 0.9, 300) > 0);
    }

    @Test
    void theRimTestFollowsTheSameFlight() {
        // Thrown up hard and out a little, it is over a rim a few blocks up all the way out; thrown flat, it is not.
        assertTrue(BombFlight.clears(100, 2.0, 0.4, 2, 12, 104, 300));
        assertFalse(BombFlight.clears(100, 0.1, 0.8, 2, 12, 104, 300));
        // Agrees with the replay: over the rim at every tick between in and out.
        BombFlight f = new BombFlight(0, 100, 0, 0.4, 2.0, 0);
        while (f.x() < 12) {
            f.step();
            if (f.x() >= 2) assertTrue(f.y() >= 104);
        }
    }

    @Test
    void aPushCarriesItsBombAsFarAsTheSumOfWhatTheAirLeaves() {
        assertEquals(1.0, BombFlight.carry(1), 1e-12);
        assertEquals(1.98, BombFlight.carry(2), 1e-12);
        assertEquals(50.0, BombFlight.carry(100_000), 1e-9);
    }

    @Test
    void aSummitsSquareReachesPastItsBombs() {
        int cells = SummitGround.cells(60);
        assertEquals(1, cells % 2);
        assertTrue((cells - 1) / 2 * SummitGround.CELL >= 60 + SummitGround.MARGIN);
        assertEquals(SummitGround.MOST_CELLS, SummitGround.cells(100_000));
    }

    @Test
    void aSummitsSquareGoesStaleOnceTheEruptionHasBeenQuiet() {
        // Told of every tick while it erupts: kept.
        assertFalse(SummitGround.stale(1000, 999));
        assertFalse(SummitGround.stale(1200, 1000));
        // Quiet past the keeping, or the clock set back: read again.
        assertTrue(SummitGround.stale(1201, 1000));
        assertTrue(SummitGround.stale(500, 1000));
    }

    @Test
    void settlingPrefersTheNearestSpotAtTheSameHeight() {
        assertEquals(0, BombFlight.settleCost(0, 0, 0));
        assertTrue(BombFlight.settleCost(0, 1, 0) < BombFlight.settleCost(0, -1, 0));
        assertTrue(BombFlight.settleCost(0, -1, 0) < BombFlight.settleCost(1, 0, 0));
        assertTrue(BombFlight.settleCost(1, 0, 0) < BombFlight.settleCost(1, 1, 1));
        assertTrue(BombFlight.settleCost(1, 1, 1) < BombFlight.settleCost(2, 0, 0));
        assertEquals(BombFlight.settleCost(2, 0, -1), BombFlight.settleCost(-1, 0, 2));
    }
}
