// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Bombs marked by hand (round 239): each comes down where and when it was marked. */
class CalderaAimedBombTest {

    private static final double IGNITION = 30.0;

    private static void landsAt(CalderaScene.Bomb b, double x, double y, double z, double land) {
        double[] at = b.at(b.flight());
        assertEquals(x, at[0], 1e-6, "x");
        assertEquals(y, at[1], 1e-6, "y");
        assertEquals(z, at[2], 1e-6, "z");
        assertEquals(land, b.start() + b.flight(), 1e-6, "when");
        // Still above where it comes down until then.
        double[] half = b.at(b.flight() * 0.5);
        assertTrue(half[1] > y, "high in between");
    }

    @Test
    void comesDownWhereAndWhenMarked() {
        for (double[] t : new double[][]{{1200, -40, 300}, {-800, 35, -900}, {250, 0, 0}, {40, 90, -20}, {0.3, 12, 0.2}}) {
            double land = IGNITION + 60;
            CalderaScene.Bomb b = CalderaScene.aimed(t[0], t[1], t[2], land, 0.7, 42L, 1, 0, IGNITION);
            landsAt(b, t[0], t[1], t[2], land);
            assertTrue(b.start() >= IGNITION, "not before the main blast");
        }
    }

    @Test
    void tooSoonComesDownAsSoonAsItCan() {
        CalderaScene.Bomb b = CalderaScene.aimed(2000, 0, 0, IGNITION + 1, 0.7, 42L, 1, 0, IGNITION);
        assertEquals(IGNITION, b.start(), 1e-6);
        landsAt(b, 2000, 0, 0, IGNITION + b.flight());
    }

    @Test
    void aLevelBombIsTheOldArc() {
        CalderaScene.Bomb b = new CalderaScene.Bomb(0, 0, 0, 10, 60, 0, 0.5);
        assertEquals(4.0, b.flight(), 1e-9);
    }

    @Test
    void fromANearRingVentOnceOpen() {
        double[] v = CalderaScene.vent(42L, 2);
        double land = CalderaScene.ventOpens(42L, 2, 1, 0) + 60;
        CalderaScene.Bomb b = CalderaScene.aimed(v[0] + 30, 0, v[1] + 30, land, 0.7, 42L, 1, 0, IGNITION);
        assertEquals(v[0], b.x(), 1e-9);
        assertEquals(v[1], b.z(), 1e-9);
        landsAt(b, v[0] + 30, 0, v[1] + 30, land);
    }
}
