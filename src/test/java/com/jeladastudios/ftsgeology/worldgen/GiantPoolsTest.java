package com.jeladastudios.ftsgeology.worldgen;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The giant pool's stage and the twins' die (round 218, GIANT_POOLS, TWIN_POOLS). */
class GiantPoolsTest {

    @Test
    void theStagesASpringGrowsThroughAreAsTheyWere() {
        assertEquals(2, HotSpringShape.radiusFor(1));
        assertEquals(4, HotSpringShape.radiusFor(2));
        assertEquals(7, HotSpringShape.radiusFor(3));
        assertEquals(10, HotSpringShape.radiusFor(4));
        assertEquals(7, SpringForm.funnelDepth(4));
        assertEquals(8, SpringForm.apronReach(4));
    }

    @Test
    void aGiantIsAboutThirtyAcrossAndDeeper() {
        int r = HotSpringShape.radiusFor(HotSpringShape.GIANT_STAGE);
        assertEquals(15, r);
        assertTrue(2 * r + 1 >= 30 && 2 * r * 1.34 + 1 <= 42, "across " + (2 * r + 1));
        assertEquals(SpringForm.FUNNEL_CAP, SpringForm.funnelDepth(HotSpringShape.GIANT_STAGE));
        assertTrue(SpringForm.apronReach(HotSpringShape.GIANT_STAGE) > SpringForm.apronReach(HotSpringShape.MAX_STAGE));
        // Its colours and apron stay inside the reach the springs and geysers round it keep off.
        assertTrue(HotSpringSites.crackClearance(HotSpringShape.GIANT_STAGE) + SpringForm.apronReach(HotSpringShape.GIANT_STAGE)
                <= GiantPools.REACH);
    }

    @Test
    void aboutAThirdOfTheSinglePoolsHaveATwin() {
        int twins = 0, n = 0;
        for (int x = -3000; x < 3000; x += 13) {
            for (int z = -3000; z < 3000; z += 13) {
                n++;
                if (HotSpringSites.twinRoll(424242L, x, z)) twins++;
            }
        }
        double share = twins / (double) n;
        assertTrue(Math.abs(share - HotSpringSites.TWIN_SHARE) < 0.01, "share " + share);
    }
}
