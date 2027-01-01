// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The great eruptions' column starts narrow and opens out at the blast (round 310), as drawn and as the bombs see it. */
class ColumnStartTest {

    @Test
    void theColumnStartsNarrowAndOpensOutAfterTheBlast() {
        for (EruptionProfile p : new EruptionProfile[]{EruptionProfile.CALDERA, EruptionProfile.PLINIAN}) {
            int blast = p.ignition();
            assertEquals(EruptionProfile.GROW_START, p.columnGrow(0), 1e-9);
            assertEquals(EruptionProfile.GROW_BLAST, p.columnGrow(blast), 1e-9);
            assertEquals(1.0, p.columnGrow(blast + EruptionProfile.GROW_OPEN * 20), 1e-9);
            assertEquals(1.0, p.columnGrow(p.duration() - 1), 1e-9);
            double last = 0;
            for (int t = 0; t <= blast + 200; t += 5) {
                double g = p.columnGrow(t);
                assertTrue(g >= last - 1e-12, "narrower at " + t);
                last = g;
            }
            // Three seconds in: well under the third of its width that was asked for (0.35 of the old start's).
            assertTrue(p.columnGrow(60) <= 0.35 * EruptionProfile.GROW_BLAST + EruptionProfile.GROW_START);
        }
        // Yellowstone's three seconds in: a sixth of its width, some 47 blocks round its foot.
        assertTrue(EruptionProfile.CALDERA.columnGrow(60) < 0.16);
        // The blast opens it more than half as wide again within its four seconds.
        double before = EruptionProfile.CALDERA.columnGrow(EruptionProfile.CALDERA.ignition());
        double after = EruptionProfile.CALDERA.columnGrow(EruptionProfile.CALDERA.ignition() + 80);
        assertTrue(after >= 2 * before);
    }

    @Test
    void aSmallVolcanosColumnIsDrawnAsBefore() {
        EruptionProfile s = EruptionProfile.summit(300);
        assertEquals(1.0, s.columnGrow(0), 0);
        assertEquals(1.0, s.startFade(0), 0);
    }

    @Test
    void theCloudComesInOverThreeSecondsAtTheCaldera() {
        EruptionProfile c = EruptionProfile.CALDERA;
        assertEquals(0.0, c.startFade(0), 1e-9);
        assertTrue(c.startFade(25) < 0.5);
        assertEquals(1.0, c.startFade(EruptionProfile.START_FADE), 1e-9);
        // A Plinian one on its own shorter clock.
        assertEquals(1.0, EruptionProfile.PLINIAN.startFade(EruptionProfile.START_FADE * EruptionProfile.PLINIAN.time()), 1e-9);
    }

    @Test
    void theBombsSeeTheColumnAsNarrowAsItIsDrawn() {
        CalderaSight.Column full = CalderaSight.Column.CALDERA;
        CalderaSight.Column narrow = new CalderaSight.Column(0.30, 0, 0, EruptionProfile.GROW_START, 0);
        // 0.1 units (100 blocks) off the axis, half way up a column 0.32 units high: inside the full one, outside the narrow.
        assertTrue(CalderaSight.column(0.1, 0.16, 0, 0.32, 1, 0, 0, full, 0) > 0);
        assertTrue(CalderaSight.column(0.1, 0.16, 0, 0.32, 1, 0, 0, narrow, 0) < 0);
        // No head before the blast: at the top the narrow one is no wider than its plain width.
        assertTrue(CalderaSight.column(0.08, 0.32, 0, 0.32, 1, 0, 0, narrow, 0) < 0);
    }
}
