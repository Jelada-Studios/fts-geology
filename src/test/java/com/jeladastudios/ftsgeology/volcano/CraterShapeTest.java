// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.volcano.VolcanoPlan.Ctx;
import com.jeladastudios.ftsgeology.volcano.lava.LakeLook;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A live stratovolcano's crater (CraterShape, round 409): no funnel turned on a lathe, and its lake held on every side. */
class CraterShapeTest {

    @BeforeEach
    void newest() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    @AfterEach
    void back() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    private static Ctx strato(int seed, int craterR) {
        Random r = new Random(seed);
        Ctx c = new Ctx();
        c.type = VolcanoType.STRATOVOLCANO;
        c.size = VolcanoSize.LARGE;
        c.activity = VolcanoActivity.ACTIVE;
        c.scale = 2.5;
        c.x = 4000 + 700 * seed;
        c.z = -2600 * seed;
        c.craterR = craterR;
        c.baseY = 100;
        c.coneHeight = 300;
        c.summitY = 400;
        c.coneSlope = 1.6;
        c.coneBaseR = craterR + 480;
        c.flankExponent = 1.5;
        c.magnitude = 8;
        c.noFlankCones = true;
        c.phaseA = r.nextDouble() * Math.PI * 2;
        c.phaseB = r.nextDouble() * Math.PI * 2;
        c.phaseC = r.nextDouble() * Math.PI * 2;
        return c;
    }

    @Test
    void theLakeIsHeldOnEverySideAndTheVentStandsInIt() {
        for (int s = 0; s < 40; s++) {
            Ctx c = strato(s, s % 4 == 0 ? 9 : 14 + s);
            int floor = VolcanoSummit.funnelDepth(c), reach = CraterShape.reach(c), lake = 0;
            assertTrue(CraterShape.lake(c, 0, 0), "the vent is out of the lake at " + s);
            for (int dx = -reach - 1; dx <= reach + 1; dx++) {
                for (int dz = -reach - 1; dz <= reach + 1; dz++) {
                    int d = CraterShape.depth(c, dx, dz);
                    if (Math.max(Math.abs(dx), Math.abs(dz)) > reach) assertEquals(CraterShape.OUTSIDE, d);
                    if (d == CraterShape.OUTSIDE) continue;
                    assertTrue(d >= 0 && d <= floor, "depth " + d);
                    if (!CraterShape.lake(c, dx, dz)) continue;
                    lake++;
                    assertEquals(floor, d);
                    for (int k = 0; k < 4; k++) {
                        int nx = dx + (k == 0 ? 1 : k == 1 ? -1 : 0), nz = dz + (k == 2 ? 1 : k == 3 ? -1 : 0);
                        // Beside it the pit, whose ground lies at the lake's level at the lowest: never the open flank.
                        assertTrue(CraterShape.depth(c, nx, nz) != CraterShape.OUTSIDE, "a lake over the rim at " + s);
                    }
                }
            }
            double share = lake / (Math.PI * c.craterR * c.craterR);
            assertTrue(share > 0.12 && share < 0.6, "the lake takes " + share);
        }
    }

    @Test
    void theRimIsNoCircleAndLowerOnOneSide() {
        for (int s = 1; s < 12; s++) {
            Ctx c = strato(s, 49);
            double least = 9, most = 0, low = CraterShape.drop(c, CraterShape.lowSide(c)), far = CraterShape.drop(c, CraterShape.lowSide(c) + Math.PI);
            for (int k = 0; k < 360; k++) {
                double r = CraterShape.rim(c, Math.toRadians(k) - Math.PI);
                least = Math.min(least, r);
                most = Math.max(most, r);
            }
            assertTrue(most - least > 0.15, "a round rim: " + least + " to " + most);
            assertTrue(most <= CraterShape.RIM_MOST, "past the farthest: " + most);
            assertTrue(low >= 5.0 && low - far > 3.0, "low side " + low + ", far side " + far);
            // The rim still stands well over the lake there.
            assertTrue(low < 0.5 * VolcanoSummit.funnelDepth(c), "low side " + low);
        }
    }

    /** The flank meets the lowered rim without a step, and nothing past the hollow under it is moved. */
    @Test
    void theFlankFollowsTheRimDown() {
        Ctx c = strato(3, 49);
        double a = CraterShape.lowSide(c), rim = VolcanoEdifice.craterEdge(c, a);
        double last = CraterShape.lowered(c, a, rim, rim);
        assertEquals(CraterShape.drop(c, a), last, 1e-9);
        for (double d = rim; d < rim + 100; d++) {
            double l = CraterShape.lowered(c, a, d, rim);
            assertTrue(l <= last + 1e-9 && last - l < 0.35, "falls by " + (last - l));
            last = l;
        }
        assertEquals(0.0, last, 0.0);
    }

    @Test
    void anOlderWorldsAndAColdVolcanosCraterStayAsTheyWere() {
        Ctx c = strato(5, 49);
        assertTrue(CraterShape.applies(c));
        c.activity = VolcanoActivity.DORMANT;
        assertFalse(CraterShape.applies(c));
        c.activity = VolcanoActivity.ACTIVE;
        WorldgenRevision.setForTests(WorldgenRevision.VOLC_FIELDS - 1);
        assertFalse(CraterShape.applies(c));
        assertEquals(c.craterR * (1.0 + 0.10 * Math.sin(2 * 0.7 + c.phaseB)), VolcanoEdifice.craterEdge(c, 0.7), 1e-9);
    }

    @Test
    void theShoreIsCountedInwards() {
        List<BlockPos> cells = new ArrayList<>();
        for (int x = 0; x < 21; x++) for (int z = 0; z < 21; z++) cells.add(new BlockPos(x, 60, z));
        byte[] e = CraterShape.edges(cells);
        assertEquals(1, e[0]);
        assertEquals(1, e[5]);
        assertEquals(2, e[21 + 5]);
        assertEquals(LakeLook.SHORE_MOST, e[21 * (LakeLook.SHORE_MOST - 1) + 10]);
        assertEquals(LakeLook.SHORE_MOST + 1, e[21 * 10 + 10]);
    }
}
