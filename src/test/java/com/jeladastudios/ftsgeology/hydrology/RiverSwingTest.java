// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The bends of a river's line (LOOSE_RIVERS), on lines laid by hand: no world and no lattice. */
class RiverSwingTest {

    private static final long SEED = 12345L;

    /** A straight river east along z = 0 from {@code x0}, in cells of 80 blocks, {@code pin} its distance to a pinned end. */
    private static RiverSwing.Line straight(double x0, int cells, double half, double slope, boolean pinned) {
        int per = 16, n = cells * per + 1;
        RiverSwing.Line l = new RiverSwing.Line();
        l.x = new double[n];
        l.z = new double[n];
        l.half = new double[n];
        l.slope = new double[n];
        l.pin = new double[n];
        l.from = new double[n];
        l.at = new int[cells + 1];
        for (int j = 0; j < n; j++) {
            l.x[j] = x0 + j * 5.0;
            l.half[j] = half;
            l.slope[j] = slope;
            l.pin[j] = pinned ? j * 5.0 : 1e9;
        }
        for (int i = 0; i <= cells; i++) l.at[i] = i * per;
        return l;
    }

    private static RiverSwing.Line bent(RiverSwing.Line b, double room) {
        double[] r = new double[b.size()], keep = new double[b.size()];
        Arrays.fill(r, room);
        Arrays.fill(keep, 1.0);
        return RiverSwing.bent(SEED, b, r, r, keep);
    }

    private static double length(RiverSwing.Line l) {
        double s = 0;
        for (int j = 1; j < l.size(); j++) s += Math.hypot(l.x[j] - l.x[j - 1], l.z[j] - l.z[j - 1]);
        return s;
    }

    @Test
    void theRulerGrowsWithTheRiverAndStaysInItsLimits() {
        double last = 0;
        for (double half = 0.5; half < 40; half += 0.25) {
            double r = RiverSwing.ruler(half);
            assertTrue(r >= last && r >= RiverSwing.RULER_LEAST && r < RiverSwing.RULER_MOST, "half " + half);
            last = r;
        }
    }

    @Test
    void aRiverOnAPlainWandersAndOneInAGorgeDoesNot() {
        RiverSwing.Line plain = bent(straight(3000, 40, 4, 0.0, false), 500);
        assertTrue(length(plain) > 1.25 * 3200, "a plain river " + length(plain));
        RiverSwing.Line gorge = bent(straight(3000, 40, 4, 0.0, false), 0);
        assertEquals(3200, length(gorge), 1.0);
    }

    @Test
    void noRiverGoesPastItsReachOrItsRoom() {
        for (double half : new double[]{1, 4, 12, 20}) {
            double reach = RiverSwing.REACH * RiverSwing.ruler(half);
            RiverSwing.Line l = bent(straight(-7000, 50, half, 0.04, false), 1e6);
            for (int j = 0; j < l.size(); j++) assertTrue(Math.abs(l.z[j]) <= reach, half + " at " + l.x[j] + ": " + l.z[j]);
        }
        RiverSwing.Line tight = bent(straight(-7000, 50, 6, 0.0, false), 20);
        for (int j = 0; j < tight.size(); j++) assertTrue(Math.abs(tight.z[j]) <= 22, "in a valley " + tight.z[j]);
    }

    @Test
    void aPlaceTheRiverPassesExactlyStays() {
        RiverSwing.Line l = bent(straight(500, 20, 6, 0.0, true), 500);
        assertEquals(500, l.x[0], 1e-9);
        assertEquals(0, l.z[0], 1e-9);
        assertTrue(Math.abs(l.z[2]) < 0.5, "right after it " + l.z[2]);
    }

    @Test
    void twoStretchesOfOneRiverGiveOneLineWhereTheyOverlap() {
        // The same river seen from two cells: ten cells of it lie in both.
        RiverSwing.Line a = bent(straight(0, 40, 5, 0.0, false), 300), b = bent(straight(1200, 40, 5, 0.0, false), 300);
        for (int c = 0; c <= 8; c++) {
            int i = a.at[23 + c], j = b.at[8 + c];
            assertEquals(a.x[i], b.x[j], 1.0, "cell " + c);
            assertEquals(a.z[i], b.z[j], 1.0, "cell " + c);
        }
    }

    @Test
    void aRiverDoesNotComeRoundToItself() {
        RiverSwing.Line l = bent(straight(20000, 60, 5, 0.0, false), 1e6);
        double w = RiverSwing.wet(5);
        double[] s = new double[l.size()];
        for (int j = 1; j < l.size(); j++) s[j] = s[j - 1] + Math.hypot(l.x[j] - l.x[j - 1], l.z[j] - l.z[j - 1]);
        for (int i = 0; i < l.size(); i++) {
            for (int j = i + 1; j < l.size(); j++) {
                if (s[j] - s[i] < 5 * w) continue;
                assertTrue(Math.hypot(l.x[j] - l.x[i], l.z[j] - l.z[i]) > w, "at " + l.x[i] + "," + l.z[i]);
            }
        }
    }

    /** Which side of the line from a to b the point c lies on, by its sign. */
    private static double side(double ax, double az, double bx, double bz, double cx, double cz) {
        return (bx - ax) * (cz - az) - (bz - az) * (cx - ax);
    }

    @Test
    void aRiverRoundSharpCornersNeitherCurlsNorCrossesItself() {
        for (double half : new double[]{1.5, 4, 9, 18}) {
            // Down one side of a square corner after another, on a steep fall: the ground often gives such a way.
            RiverSwing.Line b = straight(-3000, 40, half, 0.04, false);
            for (int j = 1; j < b.size(); j++) {
                boolean across = j / 24 % 2 == 1;
                b.x[j] = b.x[j - 1] + (across ? 0.0 : 5.0);
                b.z[j] = b.z[j - 1] + (across ? j / 48 % 2 == 0 ? 5.0 : -5.0 : 0.0);
            }
            RiverSwing.Line l = bent(b, 400);
            for (int i = 0; i + 1 < l.size(); i++) {
                for (int j = i + 2; j + 1 < l.size(); j++) {
                    boolean x = side(l.x[i], l.z[i], l.x[i + 1], l.z[i + 1], l.x[j], l.z[j])
                            * side(l.x[i], l.z[i], l.x[i + 1], l.z[i + 1], l.x[j + 1], l.z[j + 1]) < 0
                            && side(l.x[j], l.z[j], l.x[j + 1], l.z[j + 1], l.x[i], l.z[i])
                            * side(l.x[j], l.z[j], l.x[j + 1], l.z[j + 1], l.x[i + 1], l.z[i + 1]) < 0;
                    assertTrue(!x, "half " + half + " crosses itself at " + l.x[i] + "," + l.z[i]);
                }
            }
        }
    }

    @Test
    void aLineIsLaidAgainInEvenShortSteps() {
        RiverSwing.Line l = RiverSwing.respaced(bent(straight(0, 12, 8, 0.0, false), 200));
        for (int j = 1; j < l.size(); j++) {
            assertTrue(Math.hypot(l.x[j] - l.x[j - 1], l.z[j] - l.z[j - 1]) <= RiverSwing.STEP + 1e-6);
        }
        assertEquals(l.size() - 1, l.at[12]);
    }

    @Test
    void theTurningIsReadToItsOwnSide() {
        // A ring of radius 50 walked the way that keeps its middle on the side of (-tz, tx).
        int n = 80;
        double[] x = new double[n], z = new double[n], half = new double[n];
        for (int j = 0; j < n; j++) {
            x[j] = 50 * Math.cos(j * 0.1);
            z[j] = 50 * Math.sin(j * 0.1);
            half[j] = 3;
        }
        assertEquals(0.02, RiverSwing.bends(x, z, half, 1.1)[40], 1e-3);
    }
}
