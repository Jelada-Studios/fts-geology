// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Cinder cones on a big volcano's flanks (FLANK_CONES, round 267): where they stand, their shape, the gate. */
class FlankConesTest {

    @AfterEach
    void back() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    /** A plan by hand, as VolcanoPlan lays a large one out (slope 2.0 strato, 3.4 shield). */
    private static VolcanoPlan.Ctx plan(VolcanoType type, VolcanoSize size, VolcanoActivity activity, long seed) {
        VolcanoPlan.Ctx c = new VolcanoPlan.Ctx();
        java.util.Random r = new java.util.Random(seed);
        c.type = type;
        c.size = size;
        c.activity = activity;
        c.scale = 1.0;
        c.magnitude = 20;
        c.x = r.nextInt(20000) - 10000;
        c.z = r.nextInt(20000) - 10000;
        c.baseY = 80;
        boolean strato = type == VolcanoType.STRATOVOLCANO;
        c.craterR = strato ? 22 : 18;
        c.coneHeight = size == VolcanoSize.LARGE ? (strato ? 112 + r.nextInt(15) : 62 + r.nextInt(12)) : 22 + r.nextInt(6);
        c.coneSlope = strato ? 2.0 : size == VolcanoSize.LARGE ? 3.4 : 5.0;
        c.coneBaseR = (int) Math.round(c.craterR + c.coneHeight * c.coneSlope);
        c.summitY = c.baseY + c.coneHeight;
        c.flankExponent = strato ? 1.5 : 0.85;
        c.phaseA = r.nextDouble() * Math.PI * 2;
        c.phaseB = r.nextDouble() * Math.PI * 2;
        c.phaseC = r.nextDouble() * Math.PI * 2;
        if (r.nextBoolean()) {
            double a = r.nextDouble() * Math.PI * 2;
            c.strikeX = Math.cos(a);
            c.strikeZ = Math.sin(a);
            c.strikeKnown = true;
        }
        return c;
    }

    @Test
    void noConesWithoutTheRevision() {
        WorldgenRevision.setForTests(WorldgenRevision.FLANK_CONES - 1);
        for (long s = 0; s < 200; s++) {
            VolcanoPlan.Ctx c = plan(VolcanoType.STRATOVOLCANO, VolcanoSize.LARGE, VolcanoActivity.ACTIVE, s);
            assertEquals(0, FlankCones.of(c).length);
            assertEquals(123.456, FlankCones.top(c, c.x + 150, c.z, 123.456));
        }
    }

    @Test
    void noneOnSmallOrOtherKinds() {
        for (long s = 0; s < 100; s++) {
            assertEquals(0, FlankCones.of(plan(VolcanoType.STRATOVOLCANO, VolcanoSize.MEDIUM, VolcanoActivity.ACTIVE, s)).length);
            assertEquals(0, FlankCones.of(plan(VolcanoType.CALDERA, VolcanoSize.LARGE, VolcanoActivity.ACTIVE, s)).length);
            assertEquals(0, FlankCones.of(plan(VolcanoType.FISSURE, VolcanoSize.LARGE, VolcanoActivity.ACTIVE, s)).length);
        }
    }

    @Test
    void conesStandOnTheFlankOffTheSummitAndApart() {
        int total = 0, plans = 0;
        for (VolcanoType type : new VolcanoType[]{VolcanoType.STRATOVOLCANO, VolcanoType.SHIELD}) {
            for (VolcanoActivity act : VolcanoActivity.values()) {
                for (long s = 0; s < 400; s++) {
                    VolcanoPlan.Ctx c = plan(type, VolcanoSize.LARGE, act, s * 31 + act.ordinal());
                    FlankCones.Cone[] k = FlankCones.of(c);
                    plans++;
                    total += k.length;
                    assertTrue(k.length <= 4);
                    for (int i = 0; i < k.length; i++) {
                        FlankCones.Cone n = k[i];
                        double d = Math.hypot(n.x() - c.x, n.z() - c.z);
                        double theta = Math.atan2(n.z() - c.z, n.x() - c.x);
                        // Inside the lobed foot, downhill stretch and all.
                        for (int b = 0; b < 72; b++) {
                            double a = b * Math.PI * 2 / 72;
                            double stretch = Math.cos(a) > 0 ? FlankCones.ELONG : 1.0;
                            double px = n.x() + Math.cos(a) * n.r() * stretch * n.outX() - Math.sin(a) * n.r() * n.outZ();
                            double pz = n.z() + Math.cos(a) * n.r() * stretch * n.outZ() + Math.sin(a) * n.r() * n.outX();
                            double pd = Math.hypot(px - c.x, pz - c.z), pa = Math.atan2(pz - c.z, px - c.x);
                            assertTrue(pd < VolcanoEdifice.coneRadius(c, pa), "cone past the foot");
                        }
                        assertTrue(d - n.r() >= Math.max(2.2 * c.craterR, c.craterR + 24) - 1e-6, "cone on the summit");
                        if (type == VolcanoType.STRATOVOLCANO) assertTrue(d - n.r() >= FlankCones.BLAST_KEEP - 1e-6, "in the blast's reach");
                        assertTrue(n.h() > 0 && n.r() > n.rc() && n.dep() > 0);
                        assertTrue(Math.abs(theta - Math.atan2(n.outZ(), n.outX())) < 1e-9
                                || Math.abs(Math.abs(theta - Math.atan2(n.outZ(), n.outX())) - Math.PI * 2) < 1e-9);
                        for (int j = 0; j < i; j++) {
                            assertTrue(Math.hypot(n.x() - k[j].x(), n.z() - k[j].z()) >= FlankCones.ELONG * (n.r() + k[j].r()) + FlankCones.SPACING - 1e-6);
                        }
                    }
                }
            }
        }
        // About one and a half to two and a half a volcano on average.
        double mean = total / (double) plans;
        assertTrue(mean > 1.0 && mean < 3.0, "mean " + mean);
    }

    @Test
    void theShapeOfACone() {
        for (long s = 0; s < 300; s++) {
            VolcanoPlan.Ctx c = plan(VolcanoType.STRATOVOLCANO, VolcanoSize.LARGE, VolcanoActivity.ACTIVE, s);
            for (FlankCones.Cone n : FlankCones.of(c)) {
                int cx = (int) Math.round(n.x()), cz = (int) Math.round(n.z());
                double host = n.floor() - n.h() + n.dep();
                // Off the cone the flank is left exactly as it was.
                int fx = (int) Math.round(n.x() + n.outZ() * (n.r() + 3)), fz = (int) Math.round(n.z() - n.outX() * (n.r() + 3));
                assertEquals(host, FlankCones.coneTop(n, fx, fz, host));
                // Never under the flank, and the crater's middle at its floor.
                assertEquals(n.floor(), FlankCones.coneTop(n, cx, cz, host), 1.1);
                // The rim on the uphill side stands over the floor.
                int ux = (int) Math.round(n.x() - n.outX() * n.rc()), uz = (int) Math.round(n.z() - n.outZ() * n.rc());
                assertTrue(FlankCones.coneTop(n, ux, uz, host) > n.floor());
            }
        }
    }

    @Test
    void sameConesEveryTime() {
        for (long s = 0; s < 50; s++) {
            VolcanoPlan.Ctx a = plan(VolcanoType.SHIELD, VolcanoSize.LARGE, VolcanoActivity.DORMANT, s);
            VolcanoPlan.Ctx b = plan(VolcanoType.SHIELD, VolcanoSize.LARGE, VolcanoActivity.DORMANT, s);
            FlankCones.Cone[] ka = FlankCones.of(a), kb = FlankCones.of(b);
            assertEquals(ka.length, kb.length);
            for (int i = 0; i < ka.length; i++) {
                assertArrayEquals(new double[]{ka[i].x(), ka[i].z(), ka[i].h(), ka[i].r()},
                        new double[]{kb[i].x(), kb[i].z(), kb[i].h(), kb[i].r()});
            }
        }
    }

    @Test
    void noTongueOnADeadVolcano() {
        for (long s = 0; s < 100; s++) {
            VolcanoPlan.Ctx c = plan(VolcanoType.STRATOVOLCANO, VolcanoSize.LARGE, VolcanoActivity.EXTINCT, s);
            for (FlankCones.Cone n : FlankCones.of(c)) {
                assertTrue(n.tongueLen() == 0.0 && !n.breached());
            }
        }
    }
}
