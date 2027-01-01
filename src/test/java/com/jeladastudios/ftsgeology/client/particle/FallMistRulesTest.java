// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.particle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.jeladastudios.ftsgeology.config.ClientConfig;
import org.junit.jupiter.api.Test;

class FallMistRulesTest {

    @Test
    void noMistUnderThreeBlocksAndMoreTheHigherTheFall() {
        assertEquals(0.0, FallMistRules.puffs(1));
        assertEquals(0.0, FallMistRules.puffs(2));
        assertTrue(FallMistRules.puffs(3) > 4 && FallMistRules.puffs(3) < 12);
        for (int h = 4; h <= 24; h++) assertTrue(FallMistRules.puffs(h) > FallMistRules.puffs(h - 1), "at " + h);
        assertEquals(FallMistRules.puffs(24), FallMistRules.puffs(200), 1e-9);
    }

    @Test
    void thinsOutToNothingAtTheReach() {
        assertEquals(1.0, FallMistRules.near(5));
        assertEquals(1.0, FallMistRules.near(FallMistRules.FULL_WITHIN));
        assertEquals(0.5, FallMistRules.near((FallMistRules.FULL_WITHIN + FallMistRules.REACH) / 2), 1e-9);
        assertEquals(0.0, FallMistRules.near(FallMistRules.REACH));
        assertEquals(0.0, FallMistRules.near(500));
    }

    @Test
    void sendsWhatDiesAndNeverMoreThanTheCapHolds() {
        // As many as asked for, standing.
        assertEquals(50.0, FallMistRules.perTick(50, 1, 260) * FallMistRules.LIFE_MEAN, 1e-9);
        assertEquals(25.0, FallMistRules.perTick(50, 0.5, 260) * FallMistRules.LIFE_MEAN, 1e-9);
        // A whole valley of falls: the cap, thinned alike.
        assertEquals(260.0, FallMistRules.perTick(9000, 2, 260) * FallMistRules.LIFE_MEAN, 1e-9);
        assertEquals(0.0, FallMistRules.perTick(9000, 0, 0));
    }

    @Test
    void aPuffComesSoftlyAndGoesSlowly() {
        int life = 120;
        assertEquals(0.0f, FallMistRules.alpha(0, life));
        assertEquals(0.0f, FallMistRules.alpha(life, life));
        float most = 0, before = 0;
        for (int age = 0; age <= life; age++) {
            float a = FallMistRules.alpha(age, life);
            assertTrue(a >= 0 && a <= FallMistRules.ALPHA);
            assertTrue(Math.abs(a - before) < 0.03f, "no jump at " + age);
            most = Math.max(most, a);
            before = a;
        }
        assertEquals(FallMistRules.ALPHA, most, 1e-6);
        assertTrue(FallMistRules.LIFE_LEAST + FallMistRules.LIFE_MORE < SteamCount.RING);
    }

    @Test
    void takesUpTheWindAsItLeavesTheFoot() {
        assertTrue(FallMistRules.wind(0) < 0.1);
        for (int age = 1; age < 200; age++) assertTrue(FallMistRules.wind(age) >= FallMistRules.wind(age - 1));
        assertEquals(0.5, FallMistRules.wind(200), 1e-9);
    }

    @Test
    void swellsAndIsBiggerUnderAHighFall() {
        assertEquals(1.0f, FallMistRules.swell(0));
        assertTrue(FallMistRules.swell(1) > 2 && FallMistRules.swell(1) < 3);
        assertTrue(FallMistRules.size(20, 0.5f) > FallMistRules.size(3, 0.5f));
        assertTrue(FallMistRules.size(200, 1f) < 2.5f);
        assertEquals(5.0, FallMistRules.startsWithin(60));
    }

    @Test
    void isGoneBeforeTheEyeAndInTheFog() {
        assertEquals(0.0f, FallMistRules.eye(0.5));
        assertEquals(1.0f, FallMistRules.eye(5));
        assertEquals(1.0f, FallMistRules.fog(10, 20, 100));
        assertEquals(0.5f, FallMistRules.fog(60, 20, 100), 1e-6);
        assertEquals(0.0f, FallMistRules.fog(120, 20, 100));
        assertEquals(0.0f, FallMistRules.fog(120, 100, 100));
    }

    @Test
    void picksAColumnByWhatItAsksFor() {
        double[] sums = {1, 1, 4, 10, 99};
        assertEquals(0, FallMistRules.pick(sums, 4, 0.0));
        assertEquals(0, FallMistRules.pick(sums, 4, 0.09));
        // The second asks for nothing and is never picked.
        assertEquals(2, FallMistRules.pick(sums, 4, 0.1));
        assertEquals(3, FallMistRules.pick(sums, 4, 0.5));
        assertEquals(3, FallMistRules.pick(sums, 4, 1.0));
        assertEquals(-1, FallMistRules.pick(sums, 0, 0.5));
        assertEquals(-1, FallMistRules.pick(new double[] {0, 0}, 2, 0.5));
    }

    @Test
    void readsTheChunksNearestFirstAndEachOnce() {
        int[] rings = FallMistRules.rings(4);
        assertEquals(2 * 81, rings.length);
        assertEquals(0, rings[0]);
        assertEquals(0, rings[1]);
        java.util.Set<Long> seen = new java.util.HashSet<>();
        int before = 0;
        for (int i = 0; i < rings.length; i += 2) {
            int d = rings[i] * rings[i] + rings[i + 1] * rings[i + 1];
            assertTrue(d >= before);
            before = d;
            assertTrue(seen.add(rings[i] * 100L + rings[i + 1]));
        }
    }

    @Test
    void theSettingsRise() {
        assertFalse(ClientConfig.WaterfallMist.OFF.drawn);
        ClientConfig.WaterfallMist[] all = ClientConfig.WaterfallMist.values();
        assertEquals(4, all.length);
        for (int i = 1; i < all.length; i++) {
            assertTrue(all[i].drawn && all[i].share > all[i - 1].share && all[i].cap > all[i - 1].cap && all[i].drops > all[i - 1].drops);
        }
        assertEquals(1.0, ClientConfig.WaterfallMist.NORMAL.share);
    }
}
