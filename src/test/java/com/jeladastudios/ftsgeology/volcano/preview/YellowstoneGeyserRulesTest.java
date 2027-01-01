// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class YellowstoneGeyserRulesTest {
    @Test void manualWindowStartsAtZeroAndSurvivesTheSameSavedTimes() {
        long from = 12345, end = from + 40 * 1200;
        assertEquals(0, YellowstoneGeyserRules.progress(from - 20, from, end));
        assertEquals(0, YellowstoneGeyserRules.progress(from, from, end));
        assertEquals(0.5, YellowstoneGeyserRules.progress(from + 24000, from, end));
        assertEquals(1, YellowstoneGeyserRules.progress(end + 20, from, end));
    }
    @Test void sharesGrowWithProgressAndChoicesStayNested() {
        assertEquals(0, YellowstoneGeyserRules.frequentShare(0.3));
        assertEquals(0.4, YellowstoneGeyserRules.frequentShare(1), 1e-9);
        int frequent = 0, continuous = 0;
        for (long pos = 0; pos < 10000; pos++) {
            if (YellowstoneGeyserRules.frequent(pos, 1)) frequent++;
            if (YellowstoneGeyserRules.continuous(pos, 1)) continuous++;
            for (double p : new double[]{0.75, 0.85, 0.9, 1}) {
                if (YellowstoneGeyserRules.continuous(pos, p)) assertTrue(YellowstoneGeyserRules.frequent(pos, p));
            }
            assertFalse(YellowstoneGeyserRules.continuous(pos, 0.74));
            assertTrue(YellowstoneGeyserRules.delay(pos, 3) >= 0 && YellowstoneGeyserRules.delay(pos, 3) < 60);
        }
        assertTrue(frequent > 3700 && frequent < 4300);
        assertTrue(continuous > 3200 && continuous < 3800);
    }
    @Test void oldFaithfulKeepsItsPreplayAndTheQuietCaseIsUnchanged() {
        for (long pos = 0; pos < 100; pos++) {
            assertEquals(360, YellowstoneGeyserRules.oldFaithfulInterval(3600, pos, 0.6));
            int end = YellowstoneGeyserRules.oldFaithfulInterval(3600, pos, 1);
            assertTrue(end >= 180 && end <= 300);
            assertEquals(0, YellowstoneGeyserRules.quiet(3000, pos, 1, true, 600));
            assertEquals(3000, YellowstoneGeyserRules.quiet(3000, pos, -1, true, 600));
        }
    }
    @Test void signsKeepTheirRateAndLeaveRoomAroundFeatures() {
        assertEquals(3000, YellowstoneGeyserRules.signGap(0.3));
        assertEquals(1200, YellowstoneGeyserRules.signGap(0.6));
        assertEquals(600, YellowstoneGeyserRules.signGap(0.9));
        assertFalse(YellowstoneGeyserRules.safeSpacing(13.99, 6));
        assertTrue(YellowstoneGeyserRules.safeSpacing(14, 6));
    }
}
