// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The river's surface beside a dam as a wall is read (round 375): a broken dam's flood standing on the river below is
 * not the river's surface, so a wall built again while it stands takes the river's own top below it; and a reservoir
 * stopped at a limit rises again once the limit is raised.
 */
class ReservoirTopTest {

    /** A column: river water from 60 to 62, a flood's water from 63 to 65, air over it. */
    private static boolean river(int y) {
        return y >= 60 && y <= 65;
    }

    private static boolean flood(int y) {
        return y >= 63 && y <= 65;
    }

    @Test
    void theFloodIsNotTheSurface() {
        assertEquals(62, Reservoirs.topOf(60, 32, y -> river(y) && !flood(y)));
        // Read as before, any river water: the flood's top, three blocks too high.
        assertEquals(65, Reservoirs.topOf(60, 32, ReservoirTopTest::river));
    }

    @Test
    void noHigherThanAsked() {
        assertEquals(61, Reservoirs.topOf(60, 1, y -> true));
        assertEquals(60, Reservoirs.topOf(60, 32, y -> false));
    }

    @Test
    void aRaisedLimitLetsItRiseAgain() {
        // Stopped at the area limit 8000.
        assertFalse(Reservoirs.raised(8000, 8000, 160));
        assertTrue(Reservoirs.raised(8000, 20000, 160));
        assertFalse(Reservoirs.raised(8000, 8000, 400));      // the reach is not what stopped it
        // Stopped at the reach limit 160.
        assertFalse(Reservoirs.raised(-160, 50000, 160));
        assertTrue(Reservoirs.raised(-160, 8000, 300));
        // Not stopped at a limit.
        assertFalse(Reservoirs.raised(0, 200000, 512));
    }
}
