// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ReliefMagmaTest {

    private static ReliefMagma.Conduit conduit() {
        return new ReliefMagma.Conduit(0, 0, 300, -200, 10, 8, 30, 36, 0.4, 1.9, 3.5, 30, 110, new double[]{10, 14, 0.5},
                12345L, -100, 400, -300, 100);
    }

    @Test
    void itWindsOnItsWayAndIsNoStraightPipe() {
        ReliefMagma.Conduit c = conduit();
        double most = 0;
        for (int y = -40; y <= 110; y += 2) {
            double[] m = ReliefMagma.middle(c, y);
            double t = ReliefMagma.along(c, y);
            double sx = c.bx() + (c.tx() - c.bx()) * t, sz = c.bz() + (c.tz() - c.bz()) * t;
            most = Math.max(most, Math.hypot(m[0] - sx, m[1] - sz));
            // Never far off its way.
            assertTrue(Math.hypot(m[0] - sx, m[1] - sz) < 1.4 * (c.ax() + c.az()));
        }
        assertTrue(most > 6, "wanders only " + most);
    }

    @Test
    void itRisesFromItsFootToUnderItsPlaceAndNarrows() {
        ReliefMagma.Conduit c = conduit();
        double[] foot = ReliefMagma.middle(c, -54), head = ReliefMagma.middle(c, 110);
        assertEquals(0, foot[0], 1e-6);
        assertEquals(0, foot[1], 1e-6);
        assertEquals(300, head[0], 2 * (c.ax() + c.az()));
        assertEquals(-200, head[1], 2 * (c.ax() + c.az()));
        assertTrue(ReliefMagma.width(c, 140) < ReliefMagma.width(c, -40));
        for (double y = -60; y < 160; y += 5) assertTrue(ReliefMagma.along(c, y) <= ReliefMagma.along(c, y + 5));
    }
}
