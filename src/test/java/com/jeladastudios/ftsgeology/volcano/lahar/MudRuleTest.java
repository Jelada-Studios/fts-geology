// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lahar;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How mud is written in whole blocks (round 409). */
class MudRuleTest {

    @Test
    void thinMudIsNotWrittenAndWrittenMudStaysTillItIsThinner() {
        assertEquals(0, MudRule.blocks(0.0, 0.3, 0));
        assertEquals(1, MudRule.blocks(0.0, 0.36, 0));
        assertEquals(1, MudRule.blocks(0.0, 0.25, 1));
        assertEquals(0, MudRule.blocks(0.0, 0.15, 1));
        assertEquals(0, MudRule.blocks(0.5, 0.15, 1));
    }

    @Test
    void itFollowsTheDepthToHalfABlock() {
        for (double h = 0.4; h < 12; h += 0.07) {
            int n = MudRule.blocks(0.0, h, 0);
            assertTrue(Math.abs(n - h) <= 0.6, h + " as " + n);
            // On a half step the block the step is in counts.
            assertTrue(Math.abs(MudRule.blocks(0.5, h, 0) - 0.5 - h) <= 0.6);
        }
    }

    @Test
    void aFaceThatTremblesIsNotWrittenOverAndOver() {
        int shown = 0, changes = 0;
        for (int i = 0; i < 1000; i++) {
            int n = MudRule.blocks(0.0, 2.5 + 0.2 * Math.sin(i), shown);
            if (n != shown) changes++;
            shown = n;
        }
        assertEquals(1, changes);
    }

    @Test
    void allColumnsTogetherKeepWhatIsToBeLeft() {
        Random r = new Random(7);
        for (double thick : new double[] {0.25, 0.6, 1.4, 3.0}) {
            double[] settled = new double[5000];
            double total = 0;
            for (int i = 0; i < settled.length; i++) total += settled[i] = thick * (0.6 + 0.8 * r.nextDouble());
            double offset = MudRule.offset(settled, settled.length, total);
            double sum = 0;
            for (double s : settled) {
                int left = MudRule.left(s, offset);
                assertTrue(left >= 0 && Math.abs(left - s) <= 1.0);
                sum += left;
            }
            assertEquals(total, sum, total * 0.02, "thickness " + thick);
        }
    }

    @Test
    void whatIsAlmostNothingLeavesNothing() {
        assertEquals(0, MudRule.left(0.1, 1.0));
        assertEquals(0.0, MudRule.left(0.0, 1.0));
    }
}
