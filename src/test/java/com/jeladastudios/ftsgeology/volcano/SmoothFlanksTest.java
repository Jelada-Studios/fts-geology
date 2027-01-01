// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A shield's summit as broad as its lobed lake, and a flank laid on the ground's own height (SMOOTH_FLANKS). */
class SmoothFlanksTest {

    @AfterEach
    void back() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    /** A large plan at the relief world's scale, craters sixty blocks across the shield's. */
    private static VolcanoPlan.Ctx plan(VolcanoType type, VolcanoActivity activity, long seed) {
        VolcanoPlan.Ctx c = OldFlowsTest.plan(type, VolcanoSize.LARGE, activity, seed);
        c.craterR = 24 + (int) (seed % 40);
        c.coneHeight *= 2;
        c.coneBaseR = (int) Math.round(c.craterR + c.coneHeight * c.coneSlope);
        c.summitY = c.baseY + c.coneHeight;
        c.noFlankCones = true;
        return c;
    }

    private static int top(VolcanoPlan.Ctx c, int dx, int dz, double ground) {
        return VolcanoEdifice.coneTargetY(c, c.x + dx, c.z + dz, ground, Math.sqrt((double) dx * dx + (double) dz * dz), Math.atan2(dz, dx));
    }

    @Test
    void theLakeAndItsWallLieOnLevelGroundWithNoWallOutside() {
        int held = 0, before = 0;
        for (long s = 0; s < 40; s++) {
            VolcanoPlan.Ctx c = plan(VolcanoType.SHIELD, s % 2 == 0 ? VolcanoActivity.ACTIVE : VolcanoActivity.DORMANT, s);
            int r = (int) Math.ceil(c.craterR * 1.58) + 40;
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    double d = Math.hypot(dx, dz), lake = VolcanoSummit.lakeEdge(c, Math.atan2(dz, dx));
                    int t = top(c, dx, dz, 77.3);
                    // Level with the summit under the lake, its rim and a pit's wall: held on every side.
                    if (d <= lake + DormantCrater.PIT_WALL) {
                        assertEquals(c.summitY, t);
                        held++;
                    }
                    assertTrue(t <= c.summitY + 1, "over the summit");
                    if (d > lake) {
                        // No wall stands round it, and near it no more than a block's step.
                        for (int k = 0; k < 2; k++) {
                            int o = top(c, dx + 1 - k, dz + k, 77.3);
                            assertTrue(Math.abs(t - o) <= (d <= lake + 12 ? 1 : 2), "a step of " + (t - o) + " at " + dx + " " + dz);
                        }
                    }
                }
            }
            WorldgenRevision.setForTests(WorldgenRevision.CRATER_STEPS);
            for (int a = 0; a < 360; a++) {
                double lake = VolcanoSummit.lakeEdge(c, Math.toRadians(a)) + 1.5;
                if (top(c, (int) Math.round(Math.cos(Math.toRadians(a)) * lake), (int) Math.round(Math.sin(Math.toRadians(a)) * lake), 77) <= c.summitY - 3) before++;
            }
            WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        }
        assertTrue(held > 100000);
        assertTrue(before > 500, before + " bearings of a wall before");
    }

    @Test
    void groundKnownOnlyToTheBlockGivesTheSameFlankAsBefore() {
        for (VolcanoType type : new VolcanoType[]{VolcanoType.STRATOVOLCANO, VolcanoType.SHIELD}) {
            for (long s = 0; s < 20; s++) {
                VolcanoPlan.Ctx c = plan(type, VolcanoActivity.EXTINCT, s);
                for (int dx = -c.coneBaseR; dx <= c.coneBaseR; dx += 13) {
                    for (int dz = -c.coneBaseR; dz <= c.coneBaseR; dz += 11) {
                        int now = top(c, dx, dz, VolcanoEdifice.laidOn(80.5));
                        WorldgenRevision.setForTests(WorldgenRevision.CRATER_STEPS);
                        assertEquals(top(c, dx, dz, VolcanoEdifice.laidOn(80.93)), now);
                        assertFalse(VolcanoEdifice.broadSummit(c));
                        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
                    }
                }
            }
        }
    }

    @Test
    void aFlankClimbsWithTheGroundUnderIt() {
        // Ground rising one block in nine along x: laid on it to the block, one step in so many was a whole block over the
        // flank's own; laid on its own height, the flank's level changes as steadily as the ground does.
        int[] lines = new int[2];
        for (long s = 0; s < 12; s++) {
            VolcanoPlan.Ctx c = plan(VolcanoType.SHIELD, VolcanoActivity.DORMANT, s);
            for (int pass = 0; pass < 2; pass++) {
                WorldgenRevision.setForTests(pass == 0 ? WorldgenRevision.CRATER_STEPS : WorldgenRevision.CURRENT);
                int from = (int) (0.45 * c.coneBaseR), to = (int) (0.75 * c.coneBaseR);
                for (int dx = from; dx < to; dx++) {
                    double was = Double.NaN;
                    for (int dz = -40; dz <= 40; dz++) {
                        double g = 80 + (dx * 0.6 + dz) / 9.0;
                        double v = VolcanoEdifice.flankLevel(c, c.x + dx, c.z + dz, VolcanoEdifice.laidOn(g),
                                Math.sqrt((double) dx * dx + (double) dz * dz), Math.atan2(dz, dx));
                        if (Math.abs(v - was) > 0.6) lines[pass]++;
                        if (!Double.isNaN(v)) assertEquals((int) Math.floor(v), top(c, dx, dz, VolcanoEdifice.laidOn(g)));
                        was = v;
                    }
                }
            }
        }
        assertTrue(lines[0] > 1000 && lines[1] < lines[0] / 20, lines[0] + " before, " + lines[1] + " now");
    }

    @Test
    void theStepsRunUpToARimAndDownADeadCratersBowl() {
        int ring = 0, bowl = 0;
        for (VolcanoType type : new VolcanoType[]{VolcanoType.STRATOVOLCANO, VolcanoType.SHIELD}) {
            for (long s = 0; s < 16; s++) {
                VolcanoActivity activity = s % 2 == 0 || type == VolcanoType.SHIELD ? VolcanoActivity.EXTINCT : VolcanoActivity.ACTIVE;
                VolcanoPlan.Ctx c = plan(type, activity, s);
                int r = (int) (c.craterR * 1.35) + 3;
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        double d = Math.sqrt((double) dx * dx + (double) dz * dz), ang = Math.atan2(dz, dx);
                        double v = VolcanoEdifice.flankLevel(c, c.x + dx, c.z + dz, 76.8, d, ang);
                        boolean in = d <= VolcanoEdifice.craterEdge(c, ang);
                        if (Double.isNaN(v)) {
                            // None in a live pit, nor at a dead crater's lake.
                            if (!in) assertTrue(OldFlows.at(c, c.x + dx, c.z + dz) >= 0);
                            continue;
                        }
                        int t = top(c, dx, dz, 76.8);
                        assertEquals(t, (int) Math.floor(v));
                        if (in) {
                            assertTrue(activity == VolcanoActivity.EXTINCT && t > VolcanoEdifice.craterLakeY(c) + 1);
                            bowl++;
                        } else {
                            ring++;
                        }
                    }
                }
            }
        }
        assertTrue(ring > 20000 && bowl > 5000, ring + " round, " + bowl + " in");
    }

    @Test
    void theWarmRockRoundALakeIsOfNoOneWidth() {
        for (long s = 0; s < 8; s++) {
            VolcanoPlan.Ctx c = plan(VolcanoType.SHIELD, VolcanoActivity.ACTIVE, s);
            int thin = 0, wide = 0;
            for (int a = 0; a < 360; a++) {
                double ang = Math.toRadians(a), lake = VolcanoSummit.lakeEdge(c, ang);
                assertTrue(VolcanoSummit.warmShore(c, c.x + (int) (Math.cos(ang) * lake * 0.9), c.z + (int) (Math.sin(ang) * lake * 0.9)));
                int w = 0;
                while (VolcanoSummit.warmShore(c, c.x + (int) Math.round(Math.cos(ang) * (lake + w)), c.z + (int) Math.round(Math.sin(ang) * (lake + w)))) w++;
                if (w <= 3) thin++;
                if (w >= 6) wide++;
                assertTrue(w <= VolcanoSummit.WARM_MOST + 3, w + " wide");
            }
            assertTrue(thin > 40 && wide > 20, thin + " thin, " + wide + " wide");
        }
    }
}
