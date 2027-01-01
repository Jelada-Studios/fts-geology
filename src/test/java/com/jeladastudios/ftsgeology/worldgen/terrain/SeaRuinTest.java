// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The sea's ruins stand under water or nowhere (WHOLE_WATERS). */
class SeaRuinTest {

    @Test
    void aRuinNeedsTheSeaOverIt() {
        // A large one in the shallows, on the shelf and in the deep.
        assertTrue(GeologyChunkGenerator.standsOut(16, 57.6));
        assertTrue(GeologyChunkGenerator.standsOut(16, 51.0));
        assertFalse(GeologyChunkGenerator.standsOut(16, 48.0));
        assertFalse(GeologyChunkGenerator.standsOut(16, -20.0));
        // A small one is content with less.
        assertTrue(GeologyChunkGenerator.standsOut(7, 59.0));
        assertFalse(GeologyChunkGenerator.standsOut(7, 54.0));
    }
}
