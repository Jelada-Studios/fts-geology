// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The parts a lake's water falls into, and the lines of the ways between them (JOINED_LAKES). */
class JoinedLakesTest {

    private static RiverPieces.LakeMask lake(float[]... rows) {
        int wi = rows[0].length;
        float[] d = new float[wi * rows.length];
        for (int b = 0; b < rows.length; b++) System.arraycopy(rows[b], 0, d, b * wi, wi);
        return new RiverPieces.LakeMask(1L, 100.0, 90.0, 10, 0, 0, wi, rows.length, d);
    }

    @Test
    void partsMeetSideToSideAndNotByCorners() {
        RiverPieces.LakeMask m = lake(new float[]{4, 3, -1, -1}, new float[]{3, -1, 2, 5});
        int[] part = m.parts(0.35);
        assertEquals(part[0], part[1]);
        assertEquals(part[0], part[4]);
        assertEquals(part[6], part[7]);
        assertNotEquals(part[0], part[6]);
        assertEquals(-1, part[2]);
    }

    @Test
    void aFilmJoinsNoPartsButBelongsToOne() {
        RiverPieces.LakeMask m = lake(new float[]{4, 0.2f, 0.2f, 5});
        int[] part = m.parts(0.35);
        assertNotEquals(part[0], part[3]);
        assertEquals(part[0], part[1]);
        assertEquals(part[3], part[2]);
    }

    @Test
    void aPartNotKeptIsGround() {
        RiverPieces.LakeMask m = lake(new float[]{4, 3, -1, 2});
        int[] part = m.parts(0.35);
        boolean[] keep = new boolean[2];
        keep[part[0]] = true;
        m.dry(part, keep);
        assertTrue(m.wet(0, 0) && m.wet(1, 0));
        assertFalse(m.wet(3, 0));
        assertEquals(-1, part[3]);
    }

    @Test
    void aStaircaseIsEvenedOutWithItsEndsInPlace() {
        List<double[]> stairs = new ArrayList<>();
        for (int i = 0; i <= 10; i++) stairs.add(new double[]{10 * ((i + 1) / 2), 10 * (i / 2)});
        List<double[]> way = RiverPieces.evened(stairs, 5);
        assertArrayEquals(stairs.get(0), way.get(0));
        assertArrayEquals(stairs.get(10), way.get(10));
        for (int i = 2; i < 9; i++) {
            double ax = way.get(i)[0] - way.get(i - 1)[0], az = way.get(i)[1] - way.get(i - 1)[1];
            double bx = way.get(i + 1)[0] - way.get(i)[0], bz = way.get(i + 1)[1] - way.get(i)[1];
            assertTrue((ax * bx + az * bz) / (Math.hypot(ax, az) * Math.hypot(bx, bz)) > 0.9);
        }
    }

    @Test
    void aWayIsSpacedEvenly() {
        List<double[]> way = RiverPieces.spaced(List.of(new double[]{0, 0}, new double[]{30, 0}, new double[]{30, 20}), 5.0);
        assertEquals(11, way.size());
        assertArrayEquals(new double[]{30, 5}, way.get(7), 1e-6);
        assertArrayEquals(new double[]{30, 20}, way.get(10));
    }

    /** A way that has to turn off the river's line sets out along that line, and turns over some length, at either end. */
    @Test
    void aWayTurnsOffTheRiversLineInABend() {
        List<double[]> path = new ArrayList<>();
        for (int i = 0; i <= 20; i++) path.add(new double[]{i * 5.0, 0.0});
        List<double[]> out = RiverPieces.turned(path, 8.0, new double[]{0.0, 1.0}, false);
        double[] a = out.get(0), b = out.get(1);
        assertEquals(0.0, a[0], 1e-9);
        assertTrue(b[1] - a[1] > 2.0 * Math.abs(b[0] - a[0]), "sets out along the river");
        for (int i = 1; i < out.size() - 1; i++) {
            double[] p = out.get(i - 1), q = out.get(i), r = out.get(i + 1);
            double turn = Math.abs(Math.atan2(r[1] - q[1], r[0] - q[0]) - Math.atan2(q[1] - p[1], q[0] - p[0]));
            assertTrue(turn < Math.toRadians(40.0), "no corner at " + i + ": " + Math.toDegrees(turn));
        }
        assertEquals(100.0, out.get(out.size() - 1)[0], 1e-9);
    }
}
