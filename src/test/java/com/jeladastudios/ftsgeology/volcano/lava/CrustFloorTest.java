// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Who stands on a thin crust's top (round 399, Y3). */
class CrustFloorTest {

    @Test
    void feetOnAThinLayerStandOnIt() {
        assertTrue(LavaHeat.standsOnTop(64.125, 64, 1));
        assertTrue(LavaHeat.standsOnTop(64.5, 64, 4));
    }

    @Test
    void feetLowerInTheCellStandBesideIt() {
        assertFalse(LavaHeat.standsOnTop(64.0, 64, 1));
        assertFalse(LavaHeat.standsOnTop(64.25, 64, 4));
    }

    @Test
    void feetWellAboveDoNotStandOnIt() {
        assertFalse(LavaHeat.standsOnTop(64.9, 64, 4));
    }
}
