// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A large stratovolcano that has lost a flank (SECTOR_COLLAPSE, round 267): who, how wide, how deep, where its deposit lies. */
class SectorCollapseTest {

    @AfterEach
    void back() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    /** A large stratocone's plan by hand, as VolcanoPlan lays one out. */
    private static VolcanoPlan.Ctx plan(VolcanoActivity activity, long seed) {
        VolcanoPlan.Ctx c = new VolcanoPlan.Ctx();
        java.util.Random r = new java.util.Random(seed);
        c.type = VolcanoType.STRATOVOLCANO;
        c.size = VolcanoSize.LARGE;
        c.activity = activity;
        c.scale = 1.0;
        c.magnitude = 20 + r.nextInt(8);
        c.x = r.nextInt(20000) - 10000;
        c.z = r.nextInt(20000) - 10000;
        c.baseY = 80;
        c.craterR = 20 + r.nextInt(5);
        c.coneHeight = 112 + r.nextInt(15);
        c.coneSlope = 2.0;
        c.coneBaseR = (int) Math.round(c.craterR + c.coneHeight * c.coneSlope);
        c.summitY = c.baseY + c.coneHeight;
        c.flankExponent = 1.5;
        c.phaseA = r.nextDouble() * Math.PI * 2;
        c.phaseB = r.nextDouble() * Math.PI * 2;
        c.phaseC = r.nextDouble() * Math.PI * 2;
        c.apronLen = Math.min(130.0, c.coneBaseR * 0.45);
        c.apronReach = (int) Math.ceil(c.coneBaseR * 1.21 + c.apronLen) + 1;
        return c;
    }

    @Test
    void noBreachWithoutTheRevision() {
        WorldgenRevision.setForTests(WorldgenRevision.SECTOR_COLLAPSE - 1);
        for (long s = 0; s < 500; s++) assertNull(SectorCollapse.plan(plan(VolcanoActivity.ACTIVE, s), s * 977));
    }

    @Test
    void sharesByActivity() {
        int n = 6000, active = 0, dormant = 0, dead = 0;
        for (long s = 0; s < n; s++) {
            if (SectorCollapse.plan(plan(VolcanoActivity.ACTIVE, s), s * 31 + 7) != null) active++;
            if (SectorCollapse.plan(plan(VolcanoActivity.DORMANT, s), s * 31 + 7) != null) dormant++;
            if (SectorCollapse.plan(plan(VolcanoActivity.EXTINCT, s), s * 31 + 7) != null) dead++;
        }
        assertEquals(SectorCollapse.BREACH_ACTIVE, active / (double) n, 0.02);
        assertEquals(SectorCollapse.BREACH_DORMANT, dormant / (double) n, 0.02);
        assertEquals(0, dead);
    }

    @Test
    void proportionsAfterStHelens() {
        int seen = 0;
        for (long s = 0; s < 4000 && seen < 300; s++) {
            VolcanoPlan.Ctx c = plan(VolcanoActivity.ACTIVE, s);
            SectorCollapse.Breach b = SectorCollapse.plan(c, s * 131 + 3);
            if (b == null) continue;
            seen++;
            c.breach = b;
            // The whole old crater lies in the breach.
            assertTrue(b.headR() > c.craterR * 1.1);
            // Not a quarter of the mountain gone: at 0.8 of the foot the amphitheatre is under half the base radius across.
            assertTrue(2 * SectorCollapse.half(b, 0.8 * b.footU()) <= 0.5 * c.coneBaseR + 1, "too wide");
            // The floor never rises down the axis.
            double last = Double.MAX_VALUE;
            for (int u = -40; u <= (int) b.footU(); u += 4) {
                double f = SectorCollapse.floor(b, u);
                assertTrue(f <= last + 1e-9);
                last = f;
            }
            // The headwall: behind the vent the cut meets the flank well under the old summit, high over the floor.
            double headTop = 0;
            for (int u = 0; u <= 120; u++) {
                int gx = c.x - (int) Math.round(b.cos() * u), gz = c.z - (int) Math.round(b.sin() * u);
                double dist = Math.hypot(gx - c.x, gz - c.z), ang = Math.atan2(gz - c.z, gx - c.x);
                int profile = VolcanoEdifice.coneUnbrokenY(c, gx, gz, c.baseY, dist, ang);
                if (profile == Integer.MIN_VALUE) continue;
                int top = SectorCollapse.top(c, gx, gz, c.baseY, profile);
                assertTrue(top <= profile, "the breach raised the back");
                headTop = Math.max(headTop, top);
            }
            double wall = headTop - b.floorY0();
            assertTrue(wall >= 25 && wall <= 70, "headwall " + wall);
            assertTrue(c.summitY - headTop >= 5, "crest at the old summit");
            // The deposit ends inside the volcano's reach on every bearing.
            for (int a = 0; a < 360; a += 3) {
                double ang = Math.toRadians(a);
                for (int r = (int) b.lobeStartU(); r <= c.apronReach + 20; r += 2) {
                    int gx = c.x + (int) Math.round(Math.cos(ang) * r), gz = c.z + (int) Math.round(Math.sin(ang) * r);
                    if (SectorCollapse.lobe(c, gx, gz) != null) assertTrue(Math.hypot(gx - c.x, gz - c.z) <= c.apronReach - 1, "lobe past the reach");
                }
            }
        }
        assertTrue(seen > 100);
    }

    @Test
    void noCliffBehindTheHeadwallOfAScaledCone() {
        // The relief and tall worlds scale a large volcano 2.5 times: the back must still come down to the flank in a wall,
        // never step down at the edge of the breach's reach.
        int seen = 0;
        for (long s = 0; s < 3000 && seen < 60; s++) {
            VolcanoPlan.Ctx c = plan(VolcanoActivity.DORMANT, s);
            double k = 2.5;
            c.scale = k;
            c.craterR = (int) Math.round(c.craterR * k);
            c.coneHeight = (int) Math.round(c.coneHeight * k);
            c.coneBaseR = (int) Math.round(c.craterR + c.coneHeight * c.coneSlope);
            c.summitY = c.baseY + c.coneHeight;
            c.apronLen = Math.min(130.0 * k, c.coneBaseR * 0.45);
            c.apronReach = (int) Math.ceil(c.coneBaseR * 1.21 + c.apronLen) + 1;
            SectorCollapse.Breach b = SectorCollapse.plan(c, s * 17 + 1);
            if (b == null) continue;
            seen++;
            c.breach = b;
            int last = Integer.MIN_VALUE;
            for (int u = 0; u <= (int) (c.coneBaseR * 0.9); u++) {
                int gx = c.x - (int) Math.round(b.cos() * u), gz = c.z - (int) Math.round(b.sin() * u);
                double dist = Math.hypot(gx - c.x, gz - c.z), ang = Math.atan2(gz - c.z, gx - c.x);
                int profile = VolcanoEdifice.coneUnbrokenY(c, gx, gz, c.baseY, dist, ang);
                if (profile == Integer.MIN_VALUE) continue;
                int top = SectorCollapse.top(c, gx, gz, c.baseY, profile);
                // Going outward the ground rises up the headwall and then falls with the flank, a few blocks a step at most.
                if (last != Integer.MIN_VALUE) assertTrue(Math.abs(top - last) <= 6, "step " + (top - last) + " at " + u);
                last = top;
            }
        }
        assertTrue(seen > 20);
    }

    @Test
    void hummocksAreTheSameWhereverAsked() {
        VolcanoPlan.Ctx c = plan(VolcanoActivity.DORMANT, 5);
        SectorCollapse.Breach b = null;
        for (long s = 0; b == null; s++) b = SectorCollapse.plan(c, s);
        c.breach = b;
        for (int i = 0; i < 2000; i++) {
            int gx = c.x + (i * 37) % 600 - 300, gz = c.z + (i * 53) % 600 - 300;
            double[] l1 = SectorCollapse.lobe(c, gx, gz), l2 = SectorCollapse.lobe(c, gx, gz);
            assertEquals(l1 == null, l2 == null);
            if (l1 != null) {
                assertEquals(l1[1], l2[1]);
                assertTrue(l1[1] >= 0 && l1[1] <= SectorCollapse.SHEET + SectorCollapse.LEVEE + SectorCollapse.HUMMOCK_MAX + 1);
            }
        }
    }

    @Test
    void domeHasAPitAndATalusSkirt() {
        int seen = 0;
        for (long s = 0; s < 400 && seen < 20; s++) {
            VolcanoPlan.Ctx c = plan(VolcanoActivity.ACTIVE, s);
            SectorCollapse.Breach b = SectorCollapse.plan(c, s * 31 + 7);
            if (b == null || b.domeR() <= 0) continue;
            seen++;
            double mid = SectorCollapse.dome(b, 0, 0);
            double ring = 0;
            for (int k = 0; k < 16; k++) {
                double a = Math.PI * 2 * k / 16;
                ring = Math.max(ring, SectorCollapse.dome(b, Math.cos(a) * b.domeR() * 0.4, Math.sin(a) * b.domeR() * 0.4));
            }
            assertTrue(mid < ring - 0.5, "the vent's pit lies under the dome's top");
            // Past its lobed edge the dome falls away at the angle of repose, not at once.
            double edge = SectorCollapse.dome(b, b.domeR() * 1.45, 0), out = SectorCollapse.dome(b, b.domeR() * 1.45 + 1, 0);
            assertTrue(edge - out <= SectorCollapse.DOME_REPOSE + 1e-9);
        }
        assertTrue(seen > 5);
    }
}
