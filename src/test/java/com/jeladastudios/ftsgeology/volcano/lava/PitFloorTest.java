// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The pit floor a vent is moved to (round 355): crater floors found, slopes and shallow dips left alone. */
class PitFloorTest {

    /**
     * A crater: a cone of ground rising 2 a column to a rim at radius 10, falling outside; the floor at radius under 4
     * is 0 and lowest at 3, -2; one notch in the rim on the east side, 8 lower than the rest.
     */
    private static double crater(int x, int z) {
        double r = Math.sqrt(x * x + z * z);
        double g;
        if (r < 4) g = 0;
        else if (r <= 10) g = (r - 4) * 4; // inner wall up to 24 at the rim
        else g = 24 - (r - 10) * 2; // outer flank
        if (x == 3 && z == 0) g = -2;
        if (r > 6 && x > 0 && Math.abs(z) <= 1) g = Math.min(g, 16 - (r - 6)); // the notch: 16 at radius 6 and lower outward
        return g;
    }

    @Test
    void startOnTheInnerWallGoesToTheFloor() {
        PitFloor.Result r = PitFloor.find(PitFloorTest::crater, -6, 2, 24, 8.0);
        assertTrue(r.moved);
        assertEquals(3, r.x);
        assertEquals(0, r.z);
        assertEquals(-2.0, r.floor, 1e-9);
        // The notch is the rim's lowest column on the way out, and the spill level is its ground, under the rim's 24.
        assertEquals(8, r.notchX);
        assertEquals(1, Math.abs(r.notchZ));
        assertEquals(crater(r.notchX, r.notchZ), r.spill, 1e-9);
        assertTrue(r.spill < 24.0, "spill " + r.spill);
        // The pit's own columns (round 407): the floor and the foot of the wall, not the rim nor the flank.
        assertTrue(r.has(0, 0) && r.has(3, 0) && r.has(-5, 0));
        assertFalse(r.has(-10, 0) || r.has(0, 14) || r.has(40, 0));
    }

    @Test
    void startOnTheFloorStaysNearItsLowestColumn() {
        PitFloor.Result r = PitFloor.find(PitFloorTest::crater, 0, 0, 24, 8.0);
        assertTrue(r.moved);
        assertEquals(3, r.x);
        assertEquals(0, r.z);
    }

    @Test
    void aSlopeHasNoPit() {
        PitFloor.Result r = PitFloor.find((x, z) -> -x * 1.5 + z * 0.25, 5, 5, 16, 8.0);
        assertFalse(r.moved);
        assertEquals(5, r.x);
        assertEquals(5, r.z);
    }

    @Test
    void aShallowDipIsNotACrater() {
        // A plain with a dip 4 deep: under the depth asked, the vent stays.
        PitFloor.Result r = PitFloor.find((x, z) -> x * x + z * z <= 4 ? -4.0 : 0.0, 1, 0, 16, 8.0);
        assertFalse(r.moved);
        assertEquals(1, r.x);
        assertEquals(4.0, r.spill - r.floor, 1e-9);
    }

    @Test
    void startOnTheRimStaysThere() {
        // The rim's top at radius 10 on the west, far from the notch: the way out is downhill, no pit round it.
        PitFloor.Result r = PitFloor.find(PitFloorTest::crater, -10, 0, 24, 8.0);
        assertFalse(r.moved);
        assertEquals(-10, r.x);
    }

    @Test
    void noGroundIsAWall() {
        // A closed bowl whose only way out is through columns with no ground: the flood cannot leave, nothing moves.
        PitFloor.Result r = PitFloor.find((x, z) -> {
            int d2 = x * x + z * z;
            return d2 >= 36 ? Double.NaN : d2 <= 4 ? -10.0 : 0.0;
        }, 3, 0, 16, 8.0);
        assertFalse(r.moved);
        assertTrue(Double.isNaN(r.spill));
    }

    @Test
    void sameAnswerEachTime() {
        PitFloor.Result a = PitFloor.find(PitFloorTest::crater, -5, -5, 24, 8.0);
        PitFloor.Result b = PitFloor.find(PitFloorTest::crater, -5, -5, 24, 8.0);
        assertEquals(a.x, b.x);
        assertEquals(a.z, b.z);
        assertEquals(a.spill, b.spill);
        assertEquals(a.columns, b.columns);
    }

    @Test
    void holdIsTheVolumeUnderTheSpillLevel() {
        // A square pit 3 by 3 of depth 10 in a plain at 0, with no rim: it holds 9 columns of 10.
        PitFloor.Result r = PitFloor.find((x, z) -> Math.abs(x) <= 1 && Math.abs(z) <= 1 ? -10.0 : 0.0, 0, 0, 8, 2.0);
        assertTrue(r.moved);
        assertEquals(9, r.columns);
        assertEquals(90.0, r.hold, 1e-9);
    }

    @Test
    void timeToPourInvertsTheCurve() {
        EffusionCurve c = new EffusionCurve(40.0, 600.0, 8 * 3600.0, 20000.0);
        for (double v : new double[] {1.0, 5000.0, 12000.0, 300000.0}) {
            double t = c.timeToPour(v);
            assertEquals(v, c.volumeTo(t), v * 1e-9 + 1e-6);
        }
        assertEquals(0.0, c.timeToPour(0.0));
        assertTrue(Double.isNaN(c.timeToPour(c.volumeTo(c.tEnd) * 1.01)), "more than the flow pours");
    }
}
