// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How far a reservoir reaches, and how often one waiting for ground to load is looked at. */
class ReservoirReachTest {

    @Test
    void aReservoirEndsAtItsReach() {
        assertFalse(Reservoirs.beyond(160, -160, 160));
        assertTrue(Reservoirs.beyond(161, 0, 160));
        assertTrue(Reservoirs.beyond(0, -161, 160));
    }

    @Test
    void aLongWaitIsLookedAtSeldom() {
        for (int i = 0; i < 30; i++) assertTrue(Reservoirs.looks(i));
        assertTrue(Reservoirs.looks(30));
        assertFalse(Reservoirs.looks(31));
        assertTrue(Reservoirs.looks(45));
    }
}
