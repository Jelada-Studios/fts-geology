// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How hot a cave under Yellowstone's caldera is (CALDERA_CAVES), and which dressing that gives it. */
class CalderaCavesTest {

    @Test
    void noHeatAtTheWallOrOutsideIt() {
        assertEquals(0.0, CalderaCaves.heat(1.0, 100, 5, 0), 1e-12);
        assertEquals(0.0, CalderaCaves.heat(1.4, 100, 5, 0), 1e-12);
        assertTrue(CalderaCaves.heat(0.95, 100, 5, 0) > 0);
        assertTrue(CalderaCaves.heat(0.95, 100, 5, 0) < CalderaCaves.heat(0.5, 100, 5, 0));
    }

    @Test
    void hotterWithDepthAndOverTheLensAndNeverOverOne() {
        double last = -1;
        for (int depth = 0; depth <= 200; depth += 10) {
            double h = CalderaCaves.heat(0.3, depth, 1e9, 0);
            assertTrue(h >= last);
            last = h;
        }
        assertEquals(0.6, last, 1e-9);
        // Over the lens it is hotter the nearer, and the hottest a cave gets is 1.
        assertTrue(CalderaCaves.heat(0.3, 100, 2, 0) > CalderaCaves.heat(0.3, 100, 20, 0));
        assertEquals(CalderaCaves.heat(0.3, 100, 1e9, 0), CalderaCaves.heat(0.3, 100, CalderaCaves.LENS_REACH, 0), 1e-9);
        assertEquals(1.0, CalderaCaves.heat(0.0, 500, 0, 0), 1e-9);
    }

    @Test
    void theBandsFollowTheHeat() {
        assertEquals(CalderaCaves.NONE, CalderaCaves.band(CalderaCaves.WARM - 0.01));
        assertEquals(CalderaCaves.WARM_BAND, CalderaCaves.band(CalderaCaves.WARM));
        assertEquals(CalderaCaves.HOT_BAND, CalderaCaves.band(CalderaCaves.HOT));
        assertEquals(CalderaCaves.STEAM_BAND, CalderaCaves.band(CalderaCaves.STEAMING));
        // A shallow cave is plain; a deep one away from the lens is hot at the most; steam only near the lens.
        assertEquals(CalderaCaves.NONE, CalderaCaves.band(CalderaCaves.heat(0.3, 20, 1e9, 0)));
        assertEquals(CalderaCaves.HOT_BAND, CalderaCaves.band(CalderaCaves.heat(0.3, 200, 1e9, 0)));
        assertEquals(CalderaCaves.STEAM_BAND, CalderaCaves.band(CalderaCaves.heat(0.3, 200, 5, 0)));
    }

    @Test
    void aCaveInAnUpflowZoneIsHotAtAnyDepth() {
        // The complaint it answers: the shallow caves of the caldera were plain grey stone. In an upflow zone a cave
        // just under the ground is hot already, and steaming once it is deep; outside one nothing has changed.
        assertEquals(CalderaCaves.HOT_BAND, CalderaCaves.band(CalderaCaves.heat(0.3, CalderaCaves.LEAST_DEPTH, 1e9, 1.0)));
        assertEquals(CalderaCaves.WARM_BAND, CalderaCaves.band(CalderaCaves.heat(0.3, CalderaCaves.LEAST_DEPTH, 1e9, 0.5)));
        assertEquals(CalderaCaves.STEAM_BAND, CalderaCaves.band(CalderaCaves.heat(0.3, 40, 1e9, 1.0)));
        assertEquals(CalderaCaves.heat(0.3, 50, 12, 0), CalderaCaves.heat(0.3, 50, 12, -3), 1e-12);
        assertEquals(0.0, CalderaCaves.heat(1.0, 100, 5, 1.0), 1e-12);
        assertTrue(CalderaCaves.heat(0.0, 500, 0, 1.0) <= 1.0);
    }
}
