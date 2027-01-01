// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The hot spring's form (round 218, SPRING_FORM): the water rule, the funnel, the colours' order. */
class SpringFormTest {

    @AfterEach
    void back() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    @Test
    void funnelDeepensByStage() {
        assertEquals(2, SpringForm.funnelDepth(1));
        assertEquals(3, SpringForm.funnelDepth(2));
        assertEquals(5, SpringForm.funnelDepth(3));
        assertEquals(7, SpringForm.funnelDepth(4));
        for (int s = 1; s <= 4; s++) assertTrue(SpringForm.funnelDepth(s) <= SpringForm.FUNNEL_CAP);
    }

    @Test
    void halfStepsAreTakenOffPastTheRingAndTheRim() {
        // The level is read from the ring, and the pool is looked over out to its apron: both lie on ground made clear.
        for (int s = 1; s <= HotSpringShape.GIANT_STAGE; s++) {
            assertTrue(SpringForm.footprint(s) >= SpringForm.ringInner(s) + 2 || SpringForm.footprint(s) == SpringForm.WRITE_REACH);
            assertTrue(SpringForm.footprint(s) >= SpringForm.apronEdge(s));
            if (s > 1) assertTrue(SpringForm.footprint(s) >= SpringForm.footprint(s - 1));
        }
    }

    @Test
    void eachStepDownIsARingNarrower() {
        // The middle is the deepest, a block shallower a block out, the shelf a block deep; the edge row always the shelf.
        assertEquals(7, SpringForm.columnDepth(7, 0.0, 6));
        assertEquals(6, SpringForm.columnDepth(7, 1.0, 6));
        assertEquals(5, SpringForm.columnDepth(7, 2.2, 6));
        assertEquals(1, SpringForm.columnDepth(7, 9.0, 3));
        assertEquals(1, SpringForm.columnDepth(7, 0.0, 1));
        assertEquals(SpringForm.FUNNEL_CAP, SpringForm.columnDepth(12, 0.0, 9));
    }

    @Test
    void smallPoolsAreFlushBigOnesOnTheirMound() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
        assertEquals(64, HotSpringShape.waterY(64, 1));
        assertEquals(64, HotSpringShape.waterY(64, 2));
        assertEquals(64 + SpringForm.MOUND, HotSpringShape.waterY(64, 3));
        assertEquals(64 + SpringForm.MOUND, HotSpringShape.waterY(64, 4));
        assertEquals(0, SpringForm.apronReach(2));
        assertEquals(4, SpringForm.apronReach(3));
        assertEquals(8, SpringForm.apronReach(4));
    }

    @Test
    void olderWorldsKeepThePoolInItsHollow() {
        WorldgenRevision.setForTests(WorldgenRevision.CRACK_FALLS);
        for (int s = 1; s <= 4; s++) assertEquals(63, HotSpringShape.waterY(64, s));
    }

    @Test
    void theRingIsReadOutsideTheMound() {
        // Past the widest wobbled edge, the apron and the bank: a re-siting never reads the spring's own work.
        for (int s = 1; s <= 4; s++) {
            double edge = HotSpringShape.radiusFor(s) * 1.34;
            assertTrue(SpringForm.ringInner(s) > edge + Math.max(SpringForm.apronReach(s), SpringForm.BANK));
        }
    }

    @Test
    void coloursRunHotToCoolOutward() {
        int last = 0;
        for (double d = 1.0; d <= 21.5; d += 0.5) {
            int i = SpringForm.bandIndex(d, 1.0);
            assertTrue(i >= last, "band at " + d);
            last = i;
        }
        assertEquals(4, last);
        assertEquals(-1, SpringForm.bandIndex(30.0, 1.0));
        // Green never touches the water: not within two blocks of it at any stage.
        for (double scale : new double[]{0.4, 0.55, 0.8, 1.0}) {
            for (double d = 0.0; d <= 2.0; d += 0.25) assertTrue(SpringForm.bandIndex(d, scale) < 4);
        }
        // The dry streak: bare to step 2, yellow 3-6, orange 7-11, brown 12-17, green after.
        assertEquals(0, SpringForm.streakIndex(2, 1.0));
        assertEquals(1, SpringForm.streakIndex(3, 1.0));
        assertEquals(1, SpringForm.streakIndex(6, 1.0));
        assertEquals(2, SpringForm.streakIndex(7, 1.0));
        assertEquals(3, SpringForm.streakIndex(17, 1.0));
        assertEquals(4, SpringForm.streakIndex(18, 1.0));
    }

    @Test
    void stagesComeOutThreeFourThree() {
        net.minecraft.util.RandomSource dice = net.minecraft.util.RandomSource.create(218L);
        int[] n = new int[5];
        for (int i = 0; i < 10000; i++) n[HotSpringSites.rollStage(dice)]++;
        assertEquals(3000, n[2], 200);
        assertEquals(4000, n[3], 200);
        assertEquals(3000, n[4], 200);
    }

    @Test
    void depositIsTheCountrysNotALoneReading() {
        // A node with a lone reading of marble among silica country never turns the flat round it to travertine.
        double lone = 1.0 / 9.0;
        for (double u = 0.0; u <= 1.0; u += 0.125) {
            for (double v = 0.0; v <= 1.0; v += 0.125) {
                for (double n : new double[]{-1.0, 0.0, 1.0}) {
                    assertTrue(!ThermalDeposit.fromShares(0.0, lone, 0.0, 0.0, u, v, n));
                    assertTrue(ThermalDeposit.fromShares(1.0, 1.0, 1.0, 1.0, u, v, n));
                }
            }
        }
        // Between a carbonate node and a silica one the answer changes once, part way across, not on the lattice's line.
        int changes = 0;
        boolean last = ThermalDeposit.fromShares(1.0, 0.0, 1.0, 0.0, 0.0, 0.5, 0.0);
        for (double u = 0.0; u <= 1.0; u += 1.0 / 64) {
            boolean t = ThermalDeposit.fromShares(1.0, 0.0, 1.0, 0.0, u, 0.5, 0.0);
            if (t != last) {
                changes++;
                assertTrue(u > 0.1 && u < 0.9, "changes at " + u);
            }
            last = t;
        }
        assertEquals(1, changes);
    }

    @Test
    void ringedPoolsHaveTheirShareAndKeepIt() {
        // About the share asked for, over many vents; the same vent rolls the same, whatever its stage or rebuild.
        int hits = 0, n = 20000;
        for (int i = 0; i < n; i++) if (SpringForm.ringRoll(12345L, i * 37, i * 91 - 5000) < SpringForm.RINGED_SHARE) hits++;
        assertEquals(SpringForm.RINGED_SHARE, hits / (double) n, 0.02);
        assertEquals(SpringForm.ringRoll(12345L, 15700, 1000), SpringForm.ringRoll(12345L, 15700, 1000));
        assertTrue(SpringForm.RINGED_SHARE_BASIN > SpringForm.RINGED_SHARE);
    }

    @Test
    void ringsRunHotToCoolAndAreLongDownTheOverflow() {
        // Down the overflow the full length, on the far side RING_BACK of it, smoothly between; a finger pulls it out.
        assertEquals(1.0, SpringForm.ringStretch(0.0, 1.0, 0.0), 1e-9);
        assertEquals(SpringForm.RING_BACK, SpringForm.ringStretch(Math.PI, 1.0, 0.0), 1e-9);
        double last = 2;
        for (double off = 0; off <= Math.PI; off += 0.05) {
            double s = SpringForm.ringStretch(off, 1.0, 0.0);
            assertTrue(s <= last + 1e-9, "stretch at " + off);
            last = s;
        }
        assertTrue(SpringForm.ringStretch(Math.PI, 1.0, 1.0) > 0.9);
        // Bare, yellow, orange, brown, green outward at any stretch; the lip a block whatever the stage.
        for (double stretch : new double[]{0.35, 0.4, 0.7, 1.0, 1.1}) {
            for (double scale : new double[]{0.8, 1.0, 1.5}) {
                int prev = 0;
                for (double d = 0.0; d <= 40; d += 0.25) {
                    int i = SpringForm.ringIndex(d, scale, stretch);
                    if (i < 0) break;
                    assertTrue(i >= prev, "band at " + d);
                    prev = i;
                }
                assertEquals(0, SpringForm.ringIndex(1.0, scale, stretch));
                assertTrue(SpringForm.ringIndex(1.5, scale, stretch) >= 1);
            }
        }
        // Round the far side of a stage three pool each ring is still a block or more.
        for (int i = 1; i <= 3; i++) {
            double back = SpringForm.RING_BACK, thin = back * 0.72;
            assertTrue(SpringForm.ringEdge(i, 0.8, back) - SpringForm.ringEdge(i - 1, 0.8, back) >= 1.0, "ring " + i);
            // At the wobble's narrowest, still most of a block.
            assertTrue(SpringForm.ringEdge(i, 0.8, thin) - SpringForm.ringEdge(i - 1, 0.8, thin) >= 0.75, "thin ring " + i);
        }
    }

    @Test
    void geyserSizesFromMagnitude() {
        assertEquals(0, GeyserPlatform.sizeClass(5));
        assertEquals(0, GeyserPlatform.sizeClass(7));
        assertEquals(1, GeyserPlatform.sizeClass(8));
        assertEquals(1, GeyserPlatform.sizeClass(12));
        assertEquals(2, GeyserPlatform.sizeClass(13));
        assertEquals(2, GeyserPlatform.sizeClass(20));
    }

    @Test
    void poolsHaveTheirOwnShareOfColour() {
        int[] kinds = new int[4];
        int n = 4_000;
        for (int k = 0; k < n; k++) {
            SpringForm.Mats m = SpringForm.Mats.of(12345L, k * 37, -k * 53, 0.8);
            kinds[m.kind()]++;
            for (int i = 1; i < m.edges().length; i++) assertTrue(m.edges()[i] > m.edges()[i - 1]);
            assertTrue(m.edges()[4] <= 21.5 * 0.8 + 1e-9);
            assertTrue(m.first() >= 1 && m.first() + m.count() <= 5);
            if (m.kind() == SpringForm.Mats.NONE) assertEquals(-1, m.index(5));
            assertEquals(m.kind() == SpringForm.Mats.NONE ? -1 : 0, m.index(0.5));
            // The same pool, the same colours.
            assertEquals(m.kind(), SpringForm.Mats.of(12345L, k * 37, -k * 53, 0.8).kind());
        }
        assertEquals(0.20, kinds[0] / (double) n, 0.03);
        assertEquals(0.30, kinds[1] / (double) n, 0.03);
        assertEquals(0.35, kinds[2] / (double) n, 0.03);
        assertEquals(0.15, kinds[3] / (double) n, 0.03);
    }
}
