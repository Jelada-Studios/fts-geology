// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** How a way between a river and a lake opens at the shore, and how it is laid along its line ({@link RiverPieces}). */
class LakeMouthShapeTest {

    @Test
    void aShortWayBetweenTwoLakesIsNarrowestHalfWay() {
        double room = 40, half = 8;
        assertEquals(1.0, RiverPieces.mouth(20, half, room), 1e-9);
        assertTrue(RiverPieces.mouth(0, half, room) > 1.5);
        double last = Double.MAX_VALUE;
        for (double off = 0; off <= 20; off++) {
            double wide = RiverPieces.mouth(off, half, room);
            assertTrue(wide <= last, "it only narrows away from the shore");
            last = wide;
        }
    }

    @Test
    void farFromTheShoreARiverIsAsWideAsItIs() {
        assertEquals(1.0, RiverPieces.mouth(60, 8, 1e6), 1e-9);
        assertEquals(1.0, RiverPieces.mouth(1e6, 8, 2e6), 1e-9);
        assertEquals(1.0, RiverPieces.mouth(0, 8, 0), 1e-9);
    }

    @Test
    void aLengthIsLaidAlongItsLine() {
        // A right angle taken in one length from (0, 0) to (10, 10).
        List<double[]> line = List.of(new double[]{0, 0}, new double[]{10, 0}, new double[]{10, 10}, new double[]{10, 40});
        List<RiverNetwork.Point> way = new ArrayList<>();
        way.add(new RiverNetwork.Point(0, 0, 10, 10, 20, 16, 18, 14, 4, 0, 0, 0, (byte) 0, (byte) 0, 1L));
        way.add(new RiverNetwork.Point(10, 10, 10, 40, 16, 16, 14, 14, 4, 0, 0, 0, (byte) 0, (byte) 0, 1L));
        List<RiverNetwork.Point> laid = RiverPieces.along(way, line);
        assertTrue(laid.size() > 8);
        double most = 0;
        for (int i = 0; i < laid.size(); i++) {
            RiverNetwork.Point p = laid.get(i);
            most = Math.max(most, p.ex() - p.ez());
            if (i == 0) continue;
            RiverNetwork.Point before = laid.get(i - 1);
            assertEquals(before.ex(), p.x());
            assertEquals(before.ez(), p.z());
            assertEquals(before.waterEnd(), p.water(), 1e-4);
        }
        assertTrue(most > 7, "it goes by the corner of the line, not across it");
        assertEquals(40, laid.get(laid.size() - 1).ez());
        assertEquals(16, laid.get(laid.size() - 1).waterEnd());
    }

    @Test
    void aWayBackTheWayTheRiverCameGoesRoundOnABend() {
        // The river comes in going east and the lake lies back to the west, a little to one side.
        List<double[]> path = new ArrayList<>();
        for (int i = 0; i <= 12; i++) path.add(new double[]{-5.0 * i, 0.5 * i});
        List<double[]> way = RiverPieces.turned(path, 4.0, new double[]{1, 0}, false);
        assertEquals(0.0, way.get(0)[0], 1e-9);
        assertEquals(-60.0, way.get(way.size() - 1)[0], 1e-9);
        double wide = 0;
        for (int i = 1; i < way.size() - 1; i++) {
            double[] a = way.get(i - 1), q = way.get(i), c = way.get(i + 1);
            double ux = q[0] - a[0], uz = q[1] - a[1], vx = c[0] - q[0], vz = c[1] - q[1];
            double turn = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, (ux * vx + uz * vz) / Math.hypot(ux, uz) / Math.hypot(vx, vz)))));
            assertTrue(turn < 45, "a corner of " + turn + " at " + i);
            wide = Math.max(wide, Math.abs(q[1]));
        }
        assertTrue(wide > 10, "the loop is as wide as the river can turn");
    }
}
