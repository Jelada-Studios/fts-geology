// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.heating;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How much heat a geothermal source gives and how many radiators it keeps hot (round 277). */
class HeatOutputTest {

    private static final double PER = 4.0, LOSS = 0.05, AMPLE = 1.5;

    @Test
    void springRunsFromHalfToAllOfASourceByItsAge() {
        assertEquals(2.0, HeatOutput.springWarmth(0, 4, PER), 1e-9);
        assertEquals(3.0, HeatOutput.springWarmth(2, 4, PER), 1e-9);
        assertEquals(4.0, HeatOutput.springWarmth(4, 4, PER), 1e-9);
        assertEquals(4.0, HeatOutput.springWarmth(5, 5, PER), 1e-9);
        // Past its last stage it is grown, and a last stage of 0 counts as 1.
        assertEquals(4.0, HeatOutput.springWarmth(9, 4, PER), 1e-9);
        assertEquals(2.0, HeatOutput.springWarmth(0, 0, PER), 1e-9);
        assertEquals(4.0, HeatOutput.springWarmth(1, 0, PER), 1e-9);
        assertEquals(2.0, HeatOutput.springWarmth(-3, 4, PER), 1e-9);
    }

    @Test
    void geyserGoesBySizeAndSteam() {
        assertEquals(6.0, HeatOutput.geyserWarmth(3, 0, 200, 100, false, PER), 1e-9);
        assertEquals(12.0, HeatOutput.geyserWarmth(3, 1, 200, 100, false, PER), 1e-9);
        assertEquals(4.0, HeatOutput.geyserWarmth(1, 1, 200, 100, false, PER), 1e-9);
        assertEquals(2.0, HeatOutput.geyserWarmth(1, 0, 200, 100, false, PER), 1e-9);
        assertEquals(0.0, HeatOutput.geyserWarmth(3, 1, 200, 100, true, PER), 1e-9);
        // Under 60% of the boil the chamber is cold; at it, warm.
        assertEquals(0.0, HeatOutput.geyserWarmth(3, 1, 59.9, 100, false, PER), 1e-9);
        assertEquals(12.0, HeatOutput.geyserWarmth(3, 1, 60, 100, false, PER), 1e-9);
        assertEquals(6.0, HeatOutput.geyserWarmth(3, -0.5, 200, 100, false, PER), 1e-9);
        assertEquals(12.0, HeatOutput.geyserWarmth(3, 7, 200, 100, false, PER), 1e-9);
    }

    @Test
    void wellRunsFromItsFloorToFullHeat() {
        assertEquals(0.0, HeatOutput.wellWarmth(0, 8, 1, 1, PER), 1e-9);
        assertEquals(4.0, HeatOutput.wellWarmth(8, 8, 1, 1, PER), 1e-9);
        assertEquals(4.0, HeatOutput.wellWarmth(20, 8, 1, 1, PER), 1e-9);
        assertEquals(1.0 + 3.0 * 0.01 / 8, HeatOutput.wellWarmth(0.01, 8, 1, 1, PER), 1e-9);
        assertEquals(4.0 * 0.35, HeatOutput.wellWarmth(8, 8, 1, 0.35, PER), 1e-9);
        assertEquals(4.0 * 0.2, HeatOutput.wellWarmth(8, 8, 0.2, 1, PER), 1e-9);
    }

    @Test
    void ventsAndMudPotsGoByTheGround() {
        assertEquals(2.0, HeatOutput.contactWarmth(HeatOutput.VENT, 1, PER), 1e-9);
        assertEquals(1.0, HeatOutput.contactWarmth(HeatOutput.MUD, 1, PER), 1e-9);
        assertEquals(0.7, HeatOutput.contactWarmth(HeatOutput.VENT, 0.35, PER), 1e-9);
    }

    @Test
    void sharingDividesAndNeverGoesNegative() {
        assertEquals(6.0, HeatOutput.shared(12, 2), 1e-9);
        assertEquals(12.0, HeatOutput.shared(12, 0), 1e-9);
        assertEquals(0.0, HeatOutput.shared(-3, 1), 1e-9);
        assertEquals(4.0 / 3.0, HeatOutput.shared(4, 3), 1e-9);
    }

    @Test
    void pipeLossGoesInStepsOfSixteen() {
        assertEquals(1.0, HeatOutput.need(0, LOSS), 1e-9);
        assertEquals(1.0, HeatOutput.need(15, LOSS), 1e-9);
        assertEquals(1 / 0.95, HeatOutput.need(16, LOSS), 1e-9);
        assertEquals(Math.pow(1 / 0.95, 3), HeatOutput.need(63, LOSS), 1e-9);
        assertEquals(1.0, HeatOutput.need(63, 0), 1e-9);
        assertEquals(1.0, HeatOutput.need(-5, LOSS), 1e-9);
    }

    @Test
    void servesNearestFirstAndStopsAtTheFirstThatDoesNotFit() {
        // A spring giving exactly two keeps both of two near radiators hot: the loss goes in steps.
        HeatOutput.Served two = HeatOutput.serve(2.0, new int[]{1, 2}, LOSS, AMPLE);
        assertEquals(2, two.hot());
        assertFalse(two.ample());
        int[] far = new int[12];
        java.util.Arrays.fill(far, 50);
        assertEquals(10, HeatOutput.serve(12, far, LOSS, AMPLE).hot());
        assertEquals(0, HeatOutput.serve(0, new int[]{1, 2}, LOSS, AMPLE).hot());
        // A cheap near one after a dear far one is not served past it.
        assertEquals(1, HeatOutput.serve(2.1, new int[]{1, 40, 2}, LOSS, AMPLE).hot());
        assertEquals(0, HeatOutput.serve(5, new int[0], LOSS, AMPLE).hot());
        assertFalse(HeatOutput.serve(5, new int[0], LOSS, AMPLE).ample());
    }

    @Test
    void ampleWantsEveryRadiatorHotAndHeatToSpare() {
        assertTrue(HeatOutput.serve(4, new int[]{1, 2}, LOSS, AMPLE).ample());
        HeatOutput.Served three = HeatOutput.serve(4, new int[]{1, 2, 3}, LOSS, AMPLE);
        assertEquals(3, three.hot());
        assertFalse(three.ample());
        // Five on a finished spring: four hot, one cold, so not ample.
        HeatOutput.Served five = HeatOutput.serve(4, new int[]{1, 2, 3, 4, 5}, LOSS, AMPLE);
        assertEquals(4, five.hot());
        assertFalse(five.ample());
        assertTrue(HeatOutput.serve(2, new int[]{1}, LOSS, AMPLE).ample());
    }

    @Test
    void theOwnersNumbers() {
        int[] near = new int[20];
        for (int i = 0; i < near.length; i++) near[i] = i + 1 > 15 ? 15 : i + 1;
        assertEquals(2, HeatOutput.serve(HeatOutput.springWarmth(0, 4, PER), near, LOSS, AMPLE).hot());
        assertEquals(4, HeatOutput.serve(HeatOutput.springWarmth(4, 4, PER), near, LOSS, AMPLE).hot());
        assertEquals(6, HeatOutput.serve(HeatOutput.geyserWarmth(3, 0, 200, 100, false, PER), near, LOSS, AMPLE).hot());
        assertEquals(12, HeatOutput.serve(HeatOutput.geyserWarmth(3, 1, 200, 100, false, PER), near, LOSS, AMPLE).hot());
        assertEquals(2, HeatOutput.serve(HeatOutput.geyserWarmth(1, 0, 200, 100, false, PER), near, LOSS, AMPLE).hot());
        assertEquals(4, HeatOutput.serve(HeatOutput.geyserWarmth(1, 1, 200, 100, false, PER), near, LOSS, AMPLE).hot());
    }

    @Test
    void aRadiatorAlreadyHotHoldsThroughASmallDip() {
        int[] d = {1, 2, 3, 4, 5, 6, 7};
        boolean[] none = new boolean[7], all = new boolean[7];
        java.util.Arrays.fill(all, true);
        assertEquals(6, HeatOutput.serve(6.9, d, none, LOSS, AMPLE).hot());
        // Seven hot before: the seventh holds at 6.8, falls at 6.7.
        assertEquals(7, HeatOutput.serve(6.8, d, all, LOSS, AMPLE).hot());
        assertEquals(6, HeatOutput.serve(6.7, d, all, LOSS, AMPLE).hot());
        // Holding one does not let the next in.
        assertEquals(7, HeatOutput.serve(6.9, new int[]{1, 2, 3, 4, 5, 6, 7, 8}, java.util.Arrays.copyOf(all, 8), LOSS, AMPLE).hot());
    }

    @Test
    void smoothingFollowsAWobblingGeyserWithoutBlinking() {
        assertEquals(5.0, HeatOutput.smooth(-1, 5), 1e-9);
        assertEquals(0.0, HeatOutput.smooth(8, 0), 1e-9);
        assertEquals(6.0, HeatOutput.smooth(5, 8), 1e-9);
        // An Old Faithful whose steam swings between 0.6 and 0.8 (9.6 and 10.8 radiators' heat) every survey.
        double supply = -1;
        int[] d = new int[12];
        for (int i = 0; i < 12; i++) d[i] = i + 1;
        boolean[] was = new boolean[12];
        int changes = 0, lastHot = -1;
        for (int s = 0; s < 40; s++) {
            double raw = HeatOutput.geyserWarmth(3, s % 2 == 0 ? 0.6 : 0.8, 200, 100, false, PER);
            supply = HeatOutput.smooth(supply, raw);
            int hot = HeatOutput.serve(supply, d, was, LOSS, AMPLE).hot();
            for (int i = 0; i < 12; i++) was[i] = i < hot;
            if (s > 5 && hot != lastHot) changes++;
            lastHot = hot;
        }
        assertEquals(0, changes);
        assertEquals(10, lastHot);
    }
}
