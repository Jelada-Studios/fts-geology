// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The bends a river leaves behind (OXBOWS): on a made river over made ground, over many seeds. */
class OxbowTest {
    private static final int SIZE = 512, SEA = 63;
    private static final double WATER = 70.4;

    /** A river winding through the middle of the square in waves, {@code fall} blocks lower for every block it runs. */
    private static RiverNetwork.Point[] river(double high, double half, double fall) {
        List<RiverNetwork.Point> out = new ArrayList<>();
        double x = -40, z = 256 + bend(-40, high), way = 0;
        for (double nx = -36; nx <= 552; nx += 4) {
            double nz = 256 + bend(nx, high), l = Math.hypot(nx - x, nz - z);
            float w = (float) (WATER - way * fall), e = (float) (WATER - (way + l) * fall);
            out.add(new RiverNetwork.Point((float) x, (float) z, (float) nx, (float) nz, w, e, w - 2, e - 2, (float) half, 1000f, 0f, 0f,
                    RiverPieces.CHANNEL, (byte) 0, 1L));
            way += l;
            x = nx;
            z = nz;
        }
        return out.toArray(new RiverNetwork.Point[0]);
    }

    private static double bend(double x, double high) {
        return high * Math.sin(x / 22.0) + 0.5 * high * Math.sin(x / 51.0 + 1.0);
    }

    private static List<Oxbow> all(RiverNetwork.Point[] river, DrainageLattice.Ground ground) {
        List<Oxbow> out = new ArrayList<>();
        for (int seed = 0; seed < 120; seed++) {
            Oxbow o = Oxbow.of(seed, 0, 0, SIZE, river, null, ground, SEA, null);
            if (o != null) out.add(o);
        }
        return out;
    }

    private static double toRiver(RiverNetwork.Point[] river, double x, double z) {
        double best = Double.MAX_VALUE;
        for (RiverNetwork.Point p : river) {
            double ax = p.ex() - p.x(), az = p.ez() - p.z(), l2 = ax * ax + az * az;
            double t = Math.max(0, Math.min(1, ((x - p.x()) * ax + (z - p.z()) * az) / l2));
            best = Math.min(best, Math.hypot(x - p.x() - ax * t, z - p.z() - az * t) - 0.5 * RiverSwing.wet(p.halfWidth()));
        }
        return best;
    }

    @Test
    void besideAWindingRiverOnAPlain() {
        RiverNetwork.Point[] river = river(16, 3, 0.0005);
        DrainageLattice.Ground plain = (x, z) -> 72.6 + 0.5 * Math.sin(x / 40.0);
        List<Oxbow> made = all(river, plain);
        assertTrue(made.size() > 5, "made " + made.size());
        int open = 0;
        for (Oxbow o : made) {
            assertTrue(o.x0 >= 0 && o.z0 >= 0 && o.x1 <= SIZE && o.z1 <= SIZE, o.toString());
            // The river's own water beside it stands no lower than the loop's.
            assertTrue(o.water <= WATER && o.water >= WATER - 2, o.toString());
            int wet = 0;
            for (int x = o.x0; x <= o.x1; x++) {
                for (int z = o.z0; z <= o.z1; z++) {
                    double f = o.floor(x, z);
                    if (f == f) {
                        wet++;
                        int top = (int) Math.floor(f);
                        assertTrue(top <= o.water - 1 && top >= o.water - 3, "floor " + f + " under " + o.water);
                        assertTrue(toRiver(river, x + 0.5, z + 0.5) > Oxbow.CLEAR - 1.5, "water at the river: " + o);
                    } else {
                        double g = plain.heightAt(x, z), d = o.dry(x, z, g);
                        assertTrue(d <= g && Math.floor(d) >= o.water, "bank " + d + " by water " + o.water);
                        // Whatever is lowered is the loop's own, for the caves and the rock faces to keep off it.
                        assertTrue(g - d < 1.0 || o.owns(x, z), "lowered by " + (g - d) + " and not its own");
                        // A step a block high at the most from the water up the bank.
                        if (o.floor(x + 1, z) == o.floor(x + 1, z)) assertTrue(Math.floor(d) <= o.water + 1, "a wall by the water: " + d);
                    }
                }
            }
            if (wet > 0) open++;
        }
        assertTrue(open * 2 > made.size(), "most of them hold water: " + open + " of " + made.size());
    }

    @Test
    void theSameEveryTime() {
        RiverNetwork.Point[] river = river(16, 3, 0.0005);
        List<Oxbow> a = all(river, (x, z) -> 72.5), b = all(river, (x, z) -> 72.5);
        assertEquals(a.size(), b.size());
        for (int i = 0; i < a.size(); i++) assertEquals(a.get(i).toString(), b.get(i).toString());
        assertNotNull(a.get(0));
    }

    @Test
    void noneWhereNoneBelongs() {
        DrainageLattice.Ground plain = (x, z) -> 72.5;
        assertEquals(0, all(river(0.5, 3, 0.0005), plain).size(), "a straight river");
        assertEquals(0, all(river(16, 3, 0.03), plain).size(), "a steep river");
        assertEquals(0, all(river(16, 1, 0.0005), plain).size(), "a brook");
        assertEquals(0, all(river(16, 3, 0.0005), (x, z) -> 80.0).size(), "a gorge");
        assertEquals(0, all(river(16, 3, 0.0005), (x, z) -> 69.5).size(), "ground under the water");
        assertEquals(0, all(river(16, 3, 0.0005), (x, z) -> 72.5 + 0.3 * Math.abs(z - 256)).size(), "a valley's sides");
    }
}
