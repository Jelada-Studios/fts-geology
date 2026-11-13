package com.jeladastudios.ftsgeology.volcano;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
