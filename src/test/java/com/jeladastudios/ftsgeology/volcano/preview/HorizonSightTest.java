// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The skyline round an eye hides smoke behind a hill however far off the hill is (round 259). */
class HorizonSightTest {

    /** Flat ground at 100 with a ridge 40 blocks high and 40 across, running north-south 1000 blocks east of the eye. */
    private static final CalderaSight.Ground RIDGE = (x, z) -> Math.abs(x - 1000) < 20 ? 140 : 100;

    private static HorizonSight read(CalderaSight.Ground g) {
        HorizonSight h = new HorizonSight();
        h.restart(0, 102, 0);
        for (int b = h.nextUnread(); b >= 0; b = h.nextUnread()) h.readBin(b, g);
        assertTrue(h.complete());
        return h;
    }

    @Test
    void aNarrowRidgeFarOffHidesWhatIsBehindIt() {
        HorizonSight h = read(RIDGE);
        // Behind the ridge and lower than its skyline: hidden.
        assertEquals(0f, h.visibility(1500, 130, 0, 2), 1e-6);
        // Well over the skyline behind it: in sight.
        assertEquals(1f, h.visibility(1500, 300, 0, 2), 1e-6);
        // In front of the ridge: in sight.
        assertEquals(1f, h.visibility(800, 110, 0, 2), 1e-6);
        // Another direction, no ridge in the way.
        assertEquals(1f, h.visibility(-1500, 110, 0, 2), 1e-6);
    }

    @Test
    void theOldSparseLineMissedTheSameRidge() {
        // What the test before round 259 made of it: a dozen points along a kilometre and a half step over the ridge.
        float old = CalderaSight.visibility(RIDGE, 1000, 0, 102, 0, 1500, 130, 0, HorizonSight.FROM, 2);
        assertEquals(1f, old, 1e-6);
    }

    @Test
    void noAnswerNearTheEyeOrBeforeTheDirectionIsRead() {
        HorizonSight h = new HorizonSight();
        assertTrue(Float.isNaN(h.visibility(500, 100, 0, 1)));
        h.restart(0, 102, 0);
        assertTrue(Float.isNaN(h.visibility(500, 100, 0, 1)));
        h = read(RIDGE);
        assertTrue(Float.isNaN(h.visibility(20, 100, 0, 1)));
    }

    @Test
    void anEyeThatClimbedSeesMoreOverTheRidge() {
        HorizonSight h = read(RIDGE);
        // Read at 102; the eye has climbed to 112 since: smoke just over the old skyline is better seen from up there.
        float stored = h.visibility(1500, 158, 0, 2);
        float climbed = h.visibility(1500, 158, 0, 2, 0, 112, 0);
        assertTrue(climbed > stored, climbed + " over " + stored);
        // And from an eye gone down, smoke the stored eye saw is behind the ridge.
        assertEquals(0f, h.visibility(1500, 150, 0, 2, 0, 90, 0), 1e-6);
    }

    @Test
    void aWallNearByIsCaught() {
        // A wall a block thick, 8 high, 60 blocks north; smoke behind it, low.
        CalderaSight.Ground wall = (x, z) -> Math.floor(z) == 60 && Math.abs(x) < 20 ? 110 : 100;
        HorizonSight h = read(wall);
        assertEquals(0f, h.visibility(0.5, 104, 300, 1), 1e-6);
    }

    @Test
    void pointsCloseEnoughToCatchARidge() {
        for (int k = 1; k < HorizonSight.DIST.length; k++) {
            double gap = HorizonSight.DIST[k] - HorizonSight.DIST[k - 1];
            assertTrue(gap <= HorizonSight.step(HorizonSight.DIST[k - 1]) + 1e-9);
            // A ridge forty blocks across is never stepped over within a kilometre and a half.
            if (HorizonSight.DIST[k - 1] < 1500) assertTrue(gap < 40);
        }
        assertTrue(HorizonSight.DIST[HorizonSight.DIST.length - 1] >= HorizonSight.REACH - 200);
    }
}
