// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A dead crater's lake (CRATER_LAKES): its shelf, islets, cinder cone, strand and ice. */
class CraterLakeTest {

    private static final int SUMMIT = 220, LAKE = SUMMIT - 4;

    /** A crater of the tall world's size, or the normal world's, spread over a world. */
    private static CraterLake.Lake lake(int i, double craterR, boolean strato) {
        double depth = strato ? Math.max(7.0, craterR * 0.5) : 7.0;
        return CraterLake.of(3170 + i * 1913, -811 + i * 2671, SUMMIT, LAKE, depth, craterR, strato, false);
    }

    /** The bowl alone, as VolcanoEdifice.coneTargetY turns it, without its roughness. */
    private static int bowl(CraterLake.Lake l, double s) {
        return SUMMIT - (int) Math.round(l.depth() * (1.0 - s * s));
    }

    @Test
    void theSameLakeIsTheSameEveryTime() {
        CraterLake.Lake a = lake(4, 30, true), b = lake(4, 30, true);
        assertEquals(a, b);
        for (int dx = -30; dx <= 30; dx++) {
            for (int dz = -30; dz <= 30; dz++) {
                double s = Math.hypot(dx, dz) / 30.0;
                if (s > 1) continue;
                int x = a.cx() + dx, z = a.cz() + dz;
                assertEquals(CraterLake.top(a, x, z, s, bowl(a, s)), CraterLake.top(b, x, z, s, bowl(b, s)));
                assertEquals(CraterLake.ice(a, x, z, 0.3, 2), CraterLake.ice(b, x, z, 0.3, 2));
                assertEquals(CraterLake.ground(a, x, z, LAKE - 1), CraterLake.ground(b, x, z, LAKE - 1));
            }
        }
    }

    @Test
    void theRimIsNeverLoweredAndTheLakeIsHeld() {
        // Ground the bowl leaves over the water holds the lake in: nothing here may cut it down, or the water runs out.
        for (int i = 0; i < 60; i++) {
            double r = 10 + i % 30;
            CraterLake.Lake l = lake(i, r, i % 2 == 0);
            for (int dx = -(int) r; dx <= r; dx++) {
                for (int dz = -(int) r; dz <= r; dz++) {
                    double s = Math.hypot(dx, dz) / r;
                    if (s > 1) continue;
                    int was = bowl(l, s), now = CraterLake.top(l, l.cx() + dx, l.cz() + dz, s, was);
                    if (was >= LAKE) assertTrue(now >= was, "rim lowered from " + was + " to " + now);
                }
            }
        }
    }

    @Test
    void theShoreShelvesAndTheMiddleIsDeep() {
        // The complaint it answers: a level disc of water, one depth from shore to shore. Over many lakes a good share of
        // the water is a block or two deep, a good share deeper than three, and the deepest is under the old bowl's.
        long shelf = 0, deep = 0, wet = 0;
        for (int i = 0; i < 40; i++) {
            double r = 14 + i % 24;
            CraterLake.Lake l = lake(i, r, true);
            int deepest = 0;
            for (int dx = -(int) r; dx <= r; dx++) {
                for (int dz = -(int) r; dz <= r; dz++) {
                    double s = Math.hypot(dx, dz) / r;
                    if (s > 1) continue;
                    int was = bowl(l, s);
                    if (was >= LAKE) continue;
                    int now = CraterLake.top(l, l.cx() + dx, l.cz() + dz, s, was);
                    if (now >= LAKE) continue;
                    wet++;
                    int depth = LAKE - now;
                    if (depth <= 2) shelf++;
                    if (depth >= CraterLake.DROP) deep++;
                    deepest = Math.max(deepest, depth);
                }
            }
            assertTrue(deepest >= CraterLake.DEEPEST_LEAST, "lake " + i + " only " + deepest + " deep");
        }
        double shelfShare = shelf / (double) wet, deepShare = deep / (double) wet;
        assertTrue(shelfShare > 0.2 && shelfShare < 0.65, "shelf share " + shelfShare);
        assertTrue(deepShare > 0.3, "deep share " + deepShare);
    }

    @Test
    void isletsStandAFewBlocksOutOfTheWater() {
        int lakesWithIslets = 0;
        for (int i = 0; i < 40; i++) {
            double r = 24 + i % 12;
            CraterLake.Lake l = lake(i, r, false);
            boolean any = false;
            for (int dx = -(int) r; dx <= r; dx++) {
                for (int dz = -(int) r; dz <= r; dz++) {
                    double s = Math.hypot(dx, dz) / r;
                    if (s > 1) continue;
                    int was = bowl(l, s);
                    if (was >= LAKE) continue;
                    int now = CraterLake.top(l, l.cx() + dx, l.cz() + dz, s, was);
                    if (now > LAKE) {
                        any = true;
                        assertTrue(now <= LAKE + CraterLake.ISLET_TALLEST, "an islet " + (now - LAKE) + " high");
                        assertTrue(s < CraterLake.ISLET_REACH, "an islet out by the shore at " + s);
                    }
                }
            }
            if (any) lakesWithIslets++;
        }
        assertTrue(lakesWithIslets >= 8, lakesWithIslets + " of 40 lakes with islets");
    }

    @Test
    void aboutAThirdOfStratoconesHaveACinderConeInTheWater() {
        int cones = 0, big = 0;
        for (int i = 0; i < 300; i++) {
            CraterLake.Lake l = lake(i, 30, true);
            big++;
            double[] k = CraterLake.cone(l);
            assertEquals(null, CraterLake.cone(lake(i, 30, false)), "a shield with a cinder cone");
            if (k == null) continue;
            cones++;
            double water = l.craterR() * CraterLake.shore(l) * 0.6;
            // Inside the water on every side, however its bays wander.
            assertTrue(Math.hypot(k[0] - l.cx(), k[1] - l.cz()) + k[2] < water + 0.01, "the cone reaches the shore");
            int peak = Integer.MIN_VALUE;
            for (int dx = -12; dx <= 12; dx++) {
                for (int dz = -12; dz <= 12; dz++) {
                    peak = Math.max(peak, CraterLake.coneTop(l, (int) Math.round(k[0]) + dx, (int) Math.round(k[1]) + dz));
                }
            }
            assertTrue(peak - LAKE >= CraterLake.CONE_LOWEST - 1 && peak - LAKE <= CraterLake.CONE_HIGHEST,
                    "a cone " + (peak - LAKE) + " over the water");
            // Its crater: the very middle under the top.
            int middle = CraterLake.coneTop(l, (int) Math.round(k[0]), (int) Math.round(k[1]));
            assertTrue(middle < peak, "no crater on the cone");
        }
        double share = cones / (double) big;
        assertTrue(share > 0.22 && share < 0.45, "cone share " + share);
        // Too small a crater has none.
        for (int i = 0; i < 50; i++) assertEquals(null, CraterLake.cone(lake(i, 8, true)));
    }

    @Test
    void theShelfAndStrandAreLaidAndTheDeepBedMostlyLeft() {
        for (int i = 0; i < 20; i++) {
            CraterLake.Lake l = lake(i, 30, false);
            for (int dx = -30; dx <= 30; dx++) {
                for (int dz = -30; dz <= 30; dz++) {
                    int x = l.cx() + dx, z = l.cz() + dz;
                    byte shelf = CraterLake.ground(l, x, z, LAKE - 1);
                    assertTrue(shelf == CraterLake.GRAVEL || shelf == CraterLake.BLACK_SAND, "shelf " + shelf);
                    byte strand = CraterLake.ground(l, x, z, LAKE + 1);
                    assertNotEquals(CraterLake.KEEP, strand);
                    byte bed = CraterLake.ground(l, x, z, LAKE - 8);
                    assertTrue(bed == CraterLake.KEEP || bed == CraterLake.GRAVEL);
                    assertEquals(CraterLake.KEEP, CraterLake.ground(l, x, z, LAKE + 3));
                }
            }
        }
    }

    @Test
    void aFrozenLakeIsIceAndDriftsAndRidgesNotOnePlate() {
        long snow = 0, ice = 0, packed = 0, cells = 0, lee = 0, leeSnow = 0, wind = 0, windSnow = 0;
        for (int i = 0; i < 30; i++) {
            CraterLake.Lake l = lake(i, 30, true);
            for (int dx = -30; dx <= 30; dx++) {
                for (int dz = -30; dz <= 30; dz++) {
                    if (dx * dx + dz * dz > 900) continue;
                    double ang = Math.atan2(dz, dx);
                    int depth = 1 + (int) (6 * (1.0 - Math.hypot(dx, dz) / 30.0));
                    byte k = CraterLake.ice(l, l.cx() + dx, l.cz() + dz, ang, depth);
                    cells++;
                    if (k == CraterLake.SNOW) snow++;
                    else if (k == CraterLake.PACKED_ICE) {
                        packed++;
                        assertTrue(depth <= CraterLake.RIDGE_DEPTH, "a pressure ridge out in deep water");
                    } else {
                        assertEquals(CraterLake.ICE, k);
                        ice++;
                    }
                }
            }
            // The sheltered side against the windward one, for one lake's own wind.
            for (int a = 0; a < 360; a += 3) {
                double ang = Math.toRadians(a);
                for (int d = 3; d < 28; d++) {
                    byte k = CraterLake.ice(l, l.cx() + (int) Math.round(Math.cos(ang) * d), l.cz() + (int) Math.round(Math.sin(ang) * d), ang, 5);
                    // Which half the bearing falls in, worked out from the lake's drifts alone: count both, compare after.
                    if (Math.cos(ang - leeOf(l)) > 0.5) {
                        lee++;
                        if (k == CraterLake.SNOW) leeSnow++;
                    } else if (Math.cos(ang - leeOf(l)) < -0.5) {
                        wind++;
                        if (k == CraterLake.SNOW) windSnow++;
                    }
                }
            }
        }
        double snowShare = snow / (double) cells, packedShare = packed / (double) cells;
        assertTrue(snowShare > 0.35 && snowShare < 0.65, "snow share " + snowShare);
        assertTrue(ice > cells * 0.25, "too little bare ice: " + ice + " of " + cells);
        assertTrue(packedShare > 0.005 && packedShare < 0.15, "packed share " + packedShare);
        assertTrue(leeSnow / (double) lee > windSnow / (double) wind, "no more snow on the sheltered side");
    }

    /** The bearing the wind drops its snow on, as CraterLake.ice reckons it. */
    private static double leeOf(CraterLake.Lake l) {
        return ((l.hash() >>> 8) & 0xFFF) / 4096.0 * Math.PI * 2;
    }

    /** The longest run of shore along an axis, of the islets of a wide crater's lake, over many places. */
    private static double straight(boolean ragged) {
        double sum = 0;
        for (int i = 0; i < 60; i++) {
            CraterLake.Lake l = CraterLake.of(3170 + i * 1913, -811 + i * 2671, SUMMIT, LAKE, 14, 60, false, ragged);
            int most = 0;
            for (int turn = 0; turn < 2; turn++) {
                for (int a = -48; a < 48; a++) {
                    int run = 0;
                    for (int b = -48; b < 48; b++) {
                        boolean here = isle(l, turn == 0 ? a : b, turn == 0 ? b : a);
                        boolean next = isle(l, turn == 0 ? a + 1 : b, turn == 0 ? b : a + 1);
                        run = here != next ? run + 1 : 0;
                        most = Math.max(most, run);
                    }
                }
            }
            sum += most;
        }
        return sum / 60;
    }

    private static boolean isle(CraterLake.Lake l, int dx, int dz) {
        return CraterLake.isletNoise(l, l.cx() + dx, l.cz() + dz, l.craterR() * 0.35) > CraterLake.ISLET;
    }

    @Test
    void aRaggedLakesIsletsHaveNoRuledShores() {
        double old = straight(false), now = straight(true);
        assertTrue(now < 0.75 * old && now < 10, "straight shore " + old + " then, " + now + " now");
    }
}
