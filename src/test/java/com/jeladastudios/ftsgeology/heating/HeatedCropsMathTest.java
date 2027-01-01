// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.heating;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How often a heated room's crops are given the ticks Serene Seasons holds back (round 277, step 3). */
class HeatedCropsMathTest {

    @Test
    void columnsFollowTheGamesRandomTicks() {
        // 169 columns round a radiator six across; three random ticks a section a tick pick 12 of them in 100 ticks.
        assertEquals(12, HeatOutput.columns(3, 100, 6));
        assertEquals(0, HeatOutput.columns(0, 100, 6));
        assertEquals(169, HeatOutput.columns(1000, 100, 6));
        assertEquals(1, HeatOutput.columns(1000, 100, 0));
    }

    @Test
    void theSeasonsShareByItsBehaviour() {
        assertEquals(5.0 / 6.0, HeatOutput.outOfSeasonScale(0), 1e-12);
        assertEquals(1.0, HeatOutput.outOfSeasonScale(1), 1e-12);
        assertEquals(0.0, HeatOutput.outOfSeasonScale(2), 1e-12);
        assertEquals(0.0, HeatOutput.outOfSeasonScale(-1), 1e-12);
    }

    @Test
    void theShareIsSplitAmongTheExchangersReachingACrop() {
        assertEquals(5.0 / 6.0, HeatOutput.tendChance(5.0 / 6.0, 1), 1e-12);
        assertEquals(5.0 / 12.0, HeatOutput.tendChance(5.0 / 6.0, 2), 1e-12);
        assertEquals(1.0, HeatOutput.tendChance(1.0, 0), 1e-12);
        assertEquals(1.0, HeatOutput.tendChance(3.0, 1), 1e-12);
        assertEquals(0.0, HeatOutput.tendChance(-1.0, 1), 1e-12);
    }

    @Test
    void columnsPackBothWays() {
        for (int[] c : new int[][]{{0, 0}, {-1, -1}, {123456, -654321}, {-30000000, 30000000}}) {
            long p = HeatOutput.packColumn(c[0], c[1]);
            assertEquals(c[0], HeatOutput.columnX(p));
            assertEquals(c[1], HeatOutput.columnZ(p));
            assertTrue(p != HeatOutput.NO_COLUMN);
        }
    }

    @Test
    void coveringCountsTheRadiatorsReachingAColumn() {
        int[] rx = {0, 2, 20}, rz = {0, 0, 0};
        assertEquals(2, HeatOutput.covering(rx, rz, 1, 3, 6));
        assertEquals(1, HeatOutput.covering(rx, rz, -5, 0, 6));
        assertEquals(1, HeatOutput.covering(rx, rz, 14, 6, 6));
        assertEquals(0, HeatOutput.covering(rx, rz, 10, 0, 6));
    }

    /** How often a column is kept per survey, by Monte Carlo, with {@code per} draws for each radiator. */
    private static double keptPerSurvey(int[] rx, int[] rz, int reach, int per, int x, int z, int surveys, long seed) {
        Random rng = new Random(seed);
        long want = HeatOutput.packColumn(x, z), hits = 0;
        for (int s = 0; s < surveys; s++) {
            for (int d = 0; d < per * rx.length; d++) {
                if (HeatOutput.pickColumn(rx, rz, reach, rng::nextInt) == want) hits++;
            }
        }
        return hits / (double) surveys;
    }

    @Test
    void overlappingRadiatorsTendACropNoMoreOftenThanOne() {
        int reach = 6, per = HeatOutput.columns(3, 100, reach), surveys = 400_000;
        double expected = per / 169.0;
        double one = keptPerSurvey(new int[]{0}, new int[]{0}, reach, per, 1, 1, surveys, 7);
        double two = keptPerSurvey(new int[]{0, 2}, new int[]{0, 0}, reach, per, 1, 1, surveys, 8);
        double six = keptPerSurvey(new int[]{0, 2, -2, 0, 0, 1}, new int[]{0, 0, 0, 2, -2, 1}, reach, per, 1, 1, surveys, 9);
        assertEquals(expected, one, expected * 0.05);
        assertEquals(expected, two, expected * 0.05);
        assertEquals(expected, six, expected * 0.05);
        // Ground only one of two reaches is kept as often as ground both reach.
        double edge = keptPerSurvey(new int[]{0, 2}, new int[]{0, 0}, reach, per, 8, 0, surveys, 10);
        assertEquals(expected, edge, expected * 0.05);
    }

    @Test
    void aDrawnColumnLiesInARadiatorsSquare() {
        Random rng = new Random(3);
        int[] rx = {10, 30}, rz = {-5, 40};
        for (int i = 0; i < 10_000; i++) {
            long p = HeatOutput.pickColumn(rx, rz, 6, rng::nextInt);
            if (p == HeatOutput.NO_COLUMN) continue;
            assertTrue(HeatOutput.covering(rx, rz, HeatOutput.columnX(p), HeatOutput.columnZ(p), 6) >= 1);
        }
        assertEquals(HeatOutput.NO_COLUMN, HeatOutput.pickColumn(new int[0], new int[0], 6, rng::nextInt));
    }
}
