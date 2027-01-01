// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.heating;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The pure rules added after the round 277 reviews: crops past the column cap, shared sources, spring pruning. */
class HeatingReviewTest {

    @Test
    void unbreakableCropsAreGivenAllTheirTicksAtTheStrictest() {
        assertEquals(1.0, HeatOutput.outOfSeasonScale(2, true), 1e-12);
        assertEquals(0.0, HeatOutput.outOfSeasonScale(2, false), 1e-12);
        // The tag changes nothing at the other settings.
        assertEquals(5.0 / 6.0, HeatOutput.outOfSeasonScale(0, true), 1e-12);
        assertEquals(1.0, HeatOutput.outOfSeasonScale(1, true), 1e-12);
        assertEquals(0.0, HeatOutput.outOfSeasonScale(-1, true), 1e-12);
    }

    @Test
    void theBoostMakesUpForColumnsLeftOut() {
        assertEquals(1.0, HeatOutput.columnBoost(100, 100), 1e-12);
        assertEquals(1.0, HeatOutput.columnBoost(50, 128), 1e-12);
        assertEquals(144.0 / 128.0, HeatOutput.columnBoost(144, 128), 1e-12);
        assertEquals(1.0, HeatOutput.columnBoost(10, 0), 1e-12);
    }

    @Test
    void ticksKeepTheExpectedNumber() {
        assertEquals(0, HeatOutput.ticks(0, 0.0, 8));
        assertEquals(0, HeatOutput.ticks(Double.NaN, 0.0, 8));
        assertEquals(1, HeatOutput.ticks(0.5, 0.4, 8));
        assertEquals(0, HeatOutput.ticks(0.5, 0.6, 8));
        assertEquals(2, HeatOutput.ticks(2.0, 0.99, 8));
        assertEquals(3, HeatOutput.ticks(2.25, 0.1, 8));
        assertEquals(8, HeatOutput.ticks(40, 0.1, 8));
        // Over many rolls the mean is the chance.
        Random rng = new Random(7);
        double chance = (5.0 / 6.0) * 1.4;
        long sum = 0;
        int n = 200_000;
        for (int i = 0; i < n; i++) sum += HeatOutput.ticks(chance, rng.nextDouble(), 8);
        assertEquals(chance, sum / (double) n, 0.01);
    }

    @Test
    void aDrawCountsOnlyWhileItIsSaidAgain() {
        long now = 10_000;
        assertTrue(HeatSources.recent(now, now));
        assertTrue(HeatSources.recent(now, now - HeatSources.RECENT + 1));
        assertFalse(HeatSources.recent(now, now - HeatSources.RECENT));
        assertFalse(HeatSources.recent(now, now + 5));
        // Longer than the longest gap between two surveys of one exchanger.
        assertTrue(HeatSources.RECENT > HeatExchangerBlockEntity.SURVEY_EVERY);
    }

    @Test
    void springsArePrunedOnAClock() {
        assertFalse(SpringHeat.prune(256, 1000, Long.MIN_VALUE));
        assertTrue(SpringHeat.prune(257, 1000, Long.MIN_VALUE));
        assertFalse(SpringHeat.prune(400, 1000, 1000 - SpringHeat.STALE + 1));
        assertTrue(SpringHeat.prune(400, 1000, 1000 - SpringHeat.STALE));
        // A clock gone back (another world loaded) does not stop it for good.
        assertTrue(SpringHeat.prune(400, 1000, 5000));
    }
}
