// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** A river's bed shaped across under its water (round 243, BED_PROFILES). */
class BedProfileTest {

    /** Mean depth over the wet width, -1 to 1. */
    private static double meanUnder(double wet, double mean, double bend, double steep) {
        int n = 2000;
        double sum = 0;
        for (int i = 0; i <= n; i++) sum += BedProfile.under(-1.0 + 2.0 * i / n, wet, mean, bend, steep);
        return sum / (n + 1);
    }

    @Test
    void straightReachIsSymmetricAndKeepsItsDepth() {
        for (double steep : new double[]{0.0, 1.0}) {
            for (double v = 0; v <= 1.0; v += 0.05) {
                assertEquals(BedProfile.under(v, 14, 4, 0, steep), BedProfile.under(-v, 14, 4, 0, steep), 1e-9);
            }
            assertEquals(4.0, meanUnder(14, 4, 0, steep), 4.0 * 0.15, "steep " + steep);
        }
    }

    @Test
    void aBendIsDeepAtTheOuterBankAndShallowOnTheInner() {
        double deepestV = 0, deepest = 0;
        for (double v = -1; v <= 1.0; v += 0.01) {
            double u = BedProfile.under(v, 14, 4, 1, 0);
            if (u > deepest) {
                deepest = u;
                deepestV = v;
            }
        }
        assertEquals(BedProfile.THALWEG_SHIFT, deepestV, 0.03);
        assertEquals(4 * BedProfile.BEND_DEEP, deepest, 0.05);
        // Two to three times the bend's own mean depth.
        double ratio = deepest / meanUnder(14, 4, 1, 0);
        assertTrue(ratio > 1.8 && ratio < 3.2, "ratio " + ratio);
        // The bar's top on the inner side is at the water.
        assertEquals(0.0, BedProfile.under(-0.9, 14, 4, 1, 0), 1e-9);
        // The cut bank: still deep close to the outer edge.
        assertTrue(BedProfile.under(0.8, 14, 4, 1, 0) > 0.3 * deepest);
        // Never deeper than the cap past the mean.
        assertTrue(BedProfile.under(BedProfile.THALWEG_SHIFT, 30, 8, 1, 0) <= 8 + BedProfile.DEEPEST_EXTRA + 1e-9);
    }

    @Test
    void continuousAndDryAtTheEdges() {
        for (double bend : new double[]{0, 0.3, 0.7, 1}) {
            double vt = BedProfile.THALWEG_SHIFT * bend;
            assertEquals(BedProfile.under(vt - 1e-7, 14, 4, bend, 0.3), BedProfile.under(vt + 1e-7, 14, 4, bend, 0.3), 1e-4);
            assertEquals(0.0, BedProfile.under(1.0, 14, 4, bend, 0.3), 1e-9);
        }
    }

    @Test
    void aRillKeepsItsMeanDepth() {
        for (double v = -1; v <= 1; v += 0.1) assertTrue(BedProfile.under(v, 1.5, 1.2, 1, 0) <= 1.2 * 1.05);
    }

    @Test
    void theFloorStaysUnderTheWaterAndBlendsToFlat() {
        for (double v = -1; v <= 1; v += 0.05) {
            double f = BedProfile.floor(70.4, 70, 66.4, 4, v, 14, 1, 0, 1, 1);
            assertTrue(f <= 69.5, "v " + v + " floor " + f);
            assertEquals(66.4, BedProfile.floor(70.4, 70, 66.4, 4, v, 14, 1, 0, 0, 1), 1e-9);
        }
    }

    @Test
    void turningTowardPlusZIsPositive() {
        assertTrue(BedProfile.turn(1, 0, 0, 1) > 0);
        assertTrue(BedProfile.turn(1, 0, 0, -1) < 0);
        // A river heading +x turning toward +z: a column at +z has cross(direction, column - nearest) > 0, the inner side.
        double ax = 1, az = 0, dx = 0, dz = -1; // nearest minus column, column at +z
        assertTrue(az * dx - ax * dz > 0);
    }

    @Test
    void kinds() {
        assertEquals(BedProfile.ROCK, BedProfile.kind(0, 0, 0.8, 2, 2));
        assertEquals(BedProfile.BAR, BedProfile.kind(-0.6, 0.6, 0, 1, 4));
        assertEquals(BedProfile.PLAIN, BedProfile.kind(0.6, 0.6, 0, 1, 4));
    }

    @Test
    void aShallowBedsDeepLineIsHeldUp() {
        // SHALLOW_BEDS, the complaint it answers: a trench at a bend that a swimmer lost the light in. Whatever the
        // bend and the fall, the deepest line lies at most three blocks under the reach's own depth and no deeper than
        // a third of the river's width; and it never comes up over the reach's own depth.
        for (double wet : new double[]{3, 6, 10, 14, 22, 30}) {
            for (double mean : new double[]{1, 2, 3, 4, 6, 8}) {
                for (double bend = 0; bend <= 1.0001; bend += 0.25) {
                    for (double steep = 0; steep <= 1.0001; steep += 0.5) {
                        double deepest = 0, old = 0;
                        for (double v = -1; v <= 1.0001; v += 0.01) {
                            deepest = Math.max(deepest, BedProfile.under(v, wet, mean, bend, steep, true));
                            old = Math.max(old, BedProfile.under(v, wet, mean, bend, steep, false));
                        }
                        String at = "wet " + wet + " mean " + mean + " bend " + bend + " steep " + steep;
                        assertTrue(deepest <= mean + BedProfile.SHALLOW_EXTRA + 1e-9, at + ": " + deepest);
                        assertTrue(deepest <= Math.max(mean, 2 * wet * BedProfile.WIDTH_SHARE) + 1e-9, at + ": " + deepest);
                        assertTrue(deepest <= old + 1e-9, at + ": deeper than before");
                        // The reach keeps the depth it had where it is not narrow: the rule only takes the trench.
                        if (wet >= BedProfile.NARROW_FROM + BedProfile.NARROW_OVER) assertTrue(deepest >= Math.min(old, mean) - 0.05, at + ": " + deepest);
                    }
                }
            }
        }
        // The river the complaint named: some thirty blocks wide, four deep on its reach, at its tightest bend.
        assertEquals(7.0, BedProfile.under(BedProfile.THALWEG_SHIFT, 15, 4, 1, 0, true), 1e-9);
        assertTrue(BedProfile.under(BedProfile.THALWEG_SHIFT, 15, 4, 1, 0, false) > 10.0);
        // And a world made before is as it was.
        for (double v = -1; v <= 1; v += 0.1) {
            assertEquals(BedProfile.under(v, 14, 4, 0.7, 0.2), BedProfile.under(v, 14, 4, 0.7, 0.2, false), 0.0);
        }
    }
}
