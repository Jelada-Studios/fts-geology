// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GroundSteamRangeTest {
    @Test void boundsKeepSteamBesideTheMouth() {
        assertTrue(GroundSteamRange.near(0, 0, 0));
        assertTrue(GroundSteamRange.near(2, 0, 0));
        assertTrue(GroundSteamRange.near(-1, -1, 1));
        assertFalse(GroundSteamRange.near(2, 1, 0));
        assertFalse(GroundSteamRange.near(0, 3, 0));
        assertFalse(GroundSteamRange.near(20, 0, 0));
    }
    @Test void splashWidthsStayWithinTheThreeClasses() {
        assertEquals(0.3, GroundSteamRange.splashSpread(0), 1e-9);
        assertEquals(0.5, GroundSteamRange.splashSpread(1), 1e-9);
        assertEquals(0.7, GroundSteamRange.splashSpread(2), 1e-9);
        assertEquals(0.3, GroundSteamRange.splashSpread(-1), 1e-9);
        assertEquals(0.7, GroundSteamRange.splashSpread(3), 1e-9);
    }
}
