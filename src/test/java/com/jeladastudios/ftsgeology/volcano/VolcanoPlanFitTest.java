// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A volcano a player lit is fitted to the room there is; the world's own are laid out as they always were. */
class VolcanoPlanFitTest {

    @Test
    void theWorldsOwnVolcanoesAreRefusedAsBefore() {
        // A small or medium cone that does not fit under the ceiling is not built; a large one is cut down as long
        // as three fifths of it still stands.
        assertEquals(-1, VolcanoPlan.fittedCone(40, 30, false, false));
        assertEquals(-1, VolcanoPlan.fittedCone(40, 39, false, false));
        assertEquals(60, VolcanoPlan.fittedCone(100, 60, true, false));
        assertEquals(-1, VolcanoPlan.fittedCone(100, 59, true, false));
        assertEquals(60, VolcanoPlan.fittedCone(100, 60, true, true));
        assertEquals(-1, VolcanoPlan.fittedCone(0, 60, true, false));
        assertEquals(24 + 30, VolcanoPlan.roughAllowed(false, 30, false));
        assertEquals(8 + 5, VolcanoPlan.roughAllowed(true, 30, false));
        assertEquals(1, VolcanoPlan.wetAllowed(false, false));
        assertEquals(1, VolcanoPlan.wetAllowed(true, false));
    }

    @Test
    void aLitVolcanoIsCutDownToTheRoomThereIs() {
        // The complaint it answers: the igniter refusing on a high mountain. Its cone is cut down to what fits, down
        // to a few blocks; under that there is no volcano to raise.
        assertEquals(30, VolcanoPlan.fittedCone(40, 30, false, true));
        assertEquals(VolcanoPlan.FIT_LEAST, VolcanoPlan.fittedCone(40, VolcanoPlan.FIT_LEAST, false, true));
        assertEquals(-1, VolcanoPlan.fittedCone(40, VolcanoPlan.FIT_LEAST - 1, false, true));
        assertEquals(-1, VolcanoPlan.fittedCone(0, 30, false, true));
    }

    @Test
    void aLitVolcanoStandsOnRougherAndWetterGround() {
        for (int radius = 8; radius <= 60; radius += 4) {
            assertTrue(VolcanoPlan.roughAllowed(false, radius, true) >= 2 * VolcanoPlan.roughAllowed(false, radius, false));
            // A caldera digs a level floor and drains what stands over it: never on worse ground than before.
            assertEquals(VolcanoPlan.roughAllowed(true, radius, false), VolcanoPlan.roughAllowed(true, radius, true));
        }
        assertEquals(3, VolcanoPlan.wetAllowed(false, true));
        assertEquals(1, VolcanoPlan.wetAllowed(true, true));
    }

    @Test
    void lowGroundIsRefusedOnlyBySeaForALitVolcano() {
        int sea = 63;
        // Ground at Y 64: refused at a coast (a beach biome near, or deep water under a quarter of the rings), taken inland.
        assertTrue(VolcanoPlan.lowGroundRefused(64, sea, true, 1, 0));
        assertTrue(VolcanoPlan.lowGroundRefused(64, sea, true, 0, VolcanoPlan.COAST_DEEP_WATER));
        assertFalse(VolcanoPlan.lowGroundRefused(64, sea, true, 0, 0));
        assertFalse(VolcanoPlan.lowGroundRefused(64, sea, true, 0, VolcanoPlan.COAST_DEEP_WATER - 1));
        // The world's own and those put by command keep the old rule.
        assertTrue(VolcanoPlan.lowGroundRefused(64, sea, false, 0, 0));
        assertTrue(VolcanoPlan.lowGroundRefused(sea + 2, sea, false, 0, 0));
        // Three blocks over the sea is never too low, by the sea or not.
        assertFalse(VolcanoPlan.lowGroundRefused(sea + 3, sea, false, 5, 24));
        assertFalse(VolcanoPlan.lowGroundRefused(sea + 3, sea, true, 5, 24));
    }

    @Test
    void theCeilingRefusalSaysHowMuchLowerItFits() {
        int ceiling = 320 - 12;
        // Lit: lowered by the figure, the least cone fits, and one block less does not.
        int lower = VolcanoPlan.lowerBy(306, ceiling, 30, false, true);
        assertEquals(4, lower);
        assertTrue(VolcanoPlan.fittedCone(30, ceiling - 1 - (306 - lower), false, true) >= 0);
        assertEquals(-1, VolcanoPlan.fittedCone(30, ceiling - 1 - (306 - lower + 1), false, true));
        // Put by command: the whole cone must fit.
        lower = VolcanoPlan.lowerBy(280, ceiling, 40, false, false);
        assertEquals(13, lower);
        assertEquals(-1, VolcanoPlan.fittedCone(40, ceiling - 1 - (280 - lower), false, false));
        assertTrue(280 - lower + 40 < ceiling);
        // A large one: three fifths of it.
        lower = VolcanoPlan.lowerBy(260, ceiling, 100, true, false);
        assertEquals(13, lower);
        assertTrue(VolcanoPlan.fittedCone(100, ceiling - 1 - (260 - lower), true, false) >= 0);
        // Never less than a block.
        assertEquals(1, VolcanoPlan.lowerBy(100, ceiling, 30, false, true));
    }

    @Test
    void aHouseWithinTheConesReachIsSeen() {
        // A box over the middle, one just inside the reach along an axis and one just past it at a corner.
        assertTrue(VolcanoPlan.within(0, 0, 40, -5, -5, 5, 5));
        assertTrue(VolcanoPlan.within(0, 0, 40, 40, -3, 50, 3));
        assertFalse(VolcanoPlan.within(0, 0, 40, 41, -3, 50, 3));
        assertFalse(VolcanoPlan.within(0, 0, 40, 30, 30, 50, 50));
        assertTrue(VolcanoPlan.within(-1000, 2000, 40, -1030, 1990, -1020, 1995));
    }
}
