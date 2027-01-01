// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The old lava flows down a volcano's flanks (OWNER_420): how wide, how long, how they end; and the flank's own height. */
class OldFlowsTest {

    @AfterEach
    void back() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    /** A plan by hand, as VolcanoPlan lays a large one out (slope 2.0 strato, 3.4 shield). */
    static VolcanoPlan.Ctx plan(VolcanoType type, VolcanoSize size, VolcanoActivity activity, long seed) {
        VolcanoPlan.Ctx c = new VolcanoPlan.Ctx();
        java.util.Random r = new java.util.Random(seed);
        c.type = type;
        c.size = size;
        c.activity = activity;
        c.scale = 2.0;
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
    void noneInAnOlderWorldOrOnADeadVolcano() {
        VolcanoPlan.Ctx dead = plan(VolcanoType.SHIELD, VolcanoSize.LARGE, VolcanoActivity.EXTINCT, 3);
        assertEquals(0, OldFlows.of(dead).length);
        WorldgenRevision.setForTests(WorldgenRevision.OWNER_420 - 1);
        assertFalse(OldFlows.on(plan(VolcanoType.SHIELD, VolcanoSize.LARGE, VolcanoActivity.ACTIVE, 3)));
    }

    @Test
    void theyAreFewNarrowAndEachItsOwnLength() {
        for (VolcanoType type : new VolcanoType[]{VolcanoType.STRATOVOLCANO, VolcanoType.SHIELD}) {
            double widest = type == VolcanoType.SHIELD ? OldFlows.WIDEST_SHIELD : OldFlows.WIDEST_STEEP;
            for (long s = 0; s < 300; s++) {
                OldFlows.Flow[] k = OldFlows.of(plan(type, VolcanoSize.LARGE, VolcanoActivity.DORMANT, s));
                assertTrue(k.length >= 1 && k.length <= 11, k.length + " flows");
                java.util.Set<Long> lengths = new java.util.HashSet<>();
                for (OldFlows.Flow f : k) {
                    assertTrue(f.wide() >= 3.0 && f.wide() <= widest, "wide " + f.wide());
                    lengths.add(Math.round(f.len()));
                }
                assertTrue(lengths.size() >= k.length - 1);
            }
        }
    }

    @Test
    void aFlowNarrowsAndIsRoundAtItsEnd() {
        int flows = 0;
        for (long s = 0; s < 200; s++) {
            for (OldFlows.Flow f : OldFlows.of(plan(VolcanoType.SHIELD, VolcanoSize.LARGE, VolcanoActivity.ACTIVE, s))) {
                double body = 0;
                for (double at = f.split() + f.wide(); at <= f.len() - f.taper(); at++) {
                    double half = OldFlows.half(f, at);
                    assertTrue(half <= f.wide() / 2.0 + 1e-9);
                    body = Math.max(body, half);
                    // Across the whole flow, its ragged edges and any toe with it.
                    int across = 0;
                    for (int off = -12; off <= 12; off++) if (OldFlows.inside(f, at, off, (int) at, off) > 0) across++;
                    assertTrue(across <= f.wide() + 1, across + " across of " + f.wide());
                }
                assertTrue(OldFlows.half(f, f.len() - 2.0) < body || body == 0);
                assertTrue(OldFlows.half(f, f.len()) < 0.01);
                assertTrue(OldFlows.half(f, f.len() + 1.0) < 0);
                flows++;
            }
        }
        assertTrue(flows > 400);
    }

    @Test
    void leveesStandOnTheWideOnesOnly() {
        int levees = 0;
        for (long s = 0; s < 40; s++) {
            VolcanoPlan.Ctx c = plan(VolcanoType.SHIELD, VolcanoSize.LARGE, VolcanoActivity.ACTIVE, s);
            for (int x = c.x - c.coneBaseR; x <= c.x + c.coneBaseR; x += 3) {
                for (int z = c.z - c.coneBaseR; z <= c.z + c.coneBaseR; z += 3) {
                    int at = OldFlows.at(c, x, z);
                    if (OldFlows.lift(at) == 0) continue;
                    levees++;
                    assertEquals(OldFlows.LEVEE, OldFlows.kind(at));
                    assertTrue(OldFlows.of(c)[at / 4].wide() >= OldFlows.LEVEED);
                }
            }
        }
        assertTrue(levees > 100);
    }

    @Test
    void theFlanksFractionSitsOnTheBlockTheConeIsBuiltTo() {
        int columns = 0;
        for (VolcanoType type : new VolcanoType[]{VolcanoType.STRATOVOLCANO, VolcanoType.SHIELD}) {
            for (long s = 0; s < 20; s++) {
                VolcanoPlan.Ctx c = plan(type, VolcanoSize.LARGE, VolcanoActivity.DORMANT, s);
                for (int x = c.x - c.coneBaseR; x <= c.x + c.coneBaseR; x += 5) {
                    for (int z = c.z - c.coneBaseR; z <= c.z + c.coneBaseR; z += 5) {
                        double dx = x - c.x, dz = z - c.z, dist = Math.sqrt(dx * dx + dz * dz), ang = Math.atan2(dz, dx);
                        int ground = 78 + Math.floorMod(x / 9 + z / 11, 5);
                        double v = VolcanoEdifice.flankLevel(c, x, z, ground, dist, ang);
                        if (dist < c.craterR && !DormantCrater.stepped(c)) assertTrue(Double.isNaN(v));
                        if (Double.isNaN(v) || v == Double.POSITIVE_INFINITY) continue;
                        assertEquals(VolcanoEdifice.coneTargetY(c, x, z, ground, dist, ang), (int) Math.floor(v));
                        columns++;
                    }
                }
            }
        }
        assertTrue(columns > 10000);
    }

    @Test
    void aShieldsStepsComeUpToItsCrater() {
        int ring = 0, bare = 0, before = 0;
        try {
            for (long s = 0; s < 30; s++) {
                VolcanoActivity activity = VolcanoActivity.values()[(int) (s % VolcanoActivity.values().length)];
                boolean dead = activity == VolcanoActivity.EXTINCT;
                VolcanoPlan.Ctx c = plan(VolcanoType.SHIELD, VolcanoSize.LARGE, activity, s);
                assertTrue(DormantCrater.stepped(c));
                CraterFloor.Shape pit = DormantCrater.shape(c);
                int r = (int) (c.craterR * 1.35) + 3;
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        double dist = Math.sqrt(dx * dx + dz * dz), ang = Math.atan2(dz, dx);
                        double v = VolcanoEdifice.flankLevel(c, c.x + dx, c.z + dz, 78, dist, ang);
                        // The lake or the pit, its shore and its wall take none, nor a dead one's bowl.
                        if (dist <= (dead ? VolcanoEdifice.craterEdge(c, ang) : pit.edgeAt(dx, dz) + DormantCrater.PIT_WALL)) {
                            // Since SMOOTH_FLANKS a dead one's bowl takes them down to its shore.
                            if (dead && !Double.isNaN(v)) assertEquals(VolcanoEdifice.coneTargetY(c, c.x + dx, c.z + dz, 78, dist, ang), (int) Math.floor(v));
                            else assertTrue(Double.isNaN(v));
                            continue;
                        }
                        if (dist > r || OldFlows.at(c, c.x + dx, c.z + dz) >= 0) continue;
                        ring++;
                        if (Double.isNaN(v)) bare++;
                        else assertEquals(VolcanoEdifice.coneTargetY(c, c.x + dx, c.z + dz, 78, dist, ang), (int) Math.floor(v));
                        // Level with the summit and over it the ground is swept clean: whole blocks there.
                        if (!dead && v >= c.summitY && dist <= VolcanoSummit.sweptR(c)) assertEquals(Math.floor(v), v);
                    }
                }
                WorldgenRevision.setForTests(WorldgenRevision.THERMAL_FIELDS);
                assertFalse(DormantCrater.stepped(c));
                for (int d = 0; d <= c.craterR * 1.35 + 4; d++) {
                    assertTrue(Double.isNaN(VolcanoEdifice.flankLevel(c, c.x + d, c.z, 78, d, 0.0)));
                    before++;
                }
                WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
            }
        } finally {
            WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        }
        assertTrue(before > 0 && ring > 2000 && bare < ring / 3, bare + " of " + ring + " without");
    }
}
