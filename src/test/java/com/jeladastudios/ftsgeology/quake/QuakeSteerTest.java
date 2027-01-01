// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuakeSteerTest {

    private static final double E = 1e-9;

    /** On the line a rupture goes straight along it. */
    @Test
    void onTheLineItGoesAlongIt() {
        double[] t = QuakePlanner.steer(0.6, 0.8, 0.8, -0.6, 0.0, 8);
        assertEquals(0.6, t[0], E);
        assertEquals(0.8, t[1], E);
    }

    /** Off it, it turns towards it, never more than half a step in a step. */
    @Test
    void offItItTurnsBackAtMostHalfAStep() {
        double[] near = QuakePlanner.steer(1, 0, 0, 1, 2.0, 8);
        assertEquals(Math.atan(0.25), Math.atan2(near[1], near[0]), E);
        double[] far = QuakePlanner.steer(1, 0, 0, 1, 500.0, 8);
        assertEquals(Math.atan(0.5), Math.atan2(far[1], far[0]), E);
        assertEquals(1.0, Math.hypot(far[0], far[1]), E);
        double[] behind = QuakePlanner.steer(1, 0, 0, 1, -3.0, 8);
        assertEquals(0.0, behind[1], E);
    }

    /**
     * A bend: a line round a circle of 600 blocks, walked eight blocks a step for 1200 blocks reading the way along it
     * where each step lands. Taken straight the walk drifts some eight blocks outside the bend; turned back it keeps
     * within a block or two.
     */
    @Test
    void aBendIsFollowed() {
        double r = 600;
        double free = walk(r, false), kept = walk(r, true);
        assertTrue(free > 5, "unsteered drift " + free);
        assertTrue(kept < 2, "steered drift " + kept);
    }

    /** The most a walk round a circle of radius {@code r} centred on the origin stands off it, from (r, 0) north. */
    private static double walk(double r, boolean steered) {
        double x = r, z = 0, sx = 0, sz = -1, most = 0;
        for (int i = 0; i < 150; i++) {
            x += sx * 8;
            z += sz * 8;
            double d = Math.hypot(x, z);
            double off = d - r;
            most = Math.max(most, Math.abs(off));
            // Along the circle the way the walk goes, and across to it.
            double tx = z / d, tz = -x / d;
            if (tx * sx + tz * sz < 0) { tx = -tx; tz = -tz; }
            double nx = off > 0 ? -x / d : x / d, nz = off > 0 ? -z / d : z / d;
            double[] t = steered ? QuakePlanner.steer(tx, tz, nx, nz, Math.abs(off), 8) : new double[]{tx, tz};
            sx = t[0];
            sz = t[1];
        }
        return most;
    }
}
