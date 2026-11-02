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
    void geyserSizesFromMagnitude() {
        assertEquals(0, GeyserPlatform.sizeClass(5));
        assertEquals(0, GeyserPlatform.sizeClass(7));
        assertEquals(1, GeyserPlatform.sizeClass(8));
        assertEquals(1, GeyserPlatform.sizeClass(12));
        assertEquals(2, GeyserPlatform.sizeClass(13));
        assertEquals(2, GeyserPlatform.sizeClass(20));
    }
}
