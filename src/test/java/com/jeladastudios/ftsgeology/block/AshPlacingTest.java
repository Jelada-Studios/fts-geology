// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.block;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** What may take the place of an ash layer: more ash deepens it, a falling block (a volcano's bomb) sinks into it. */
class AshPlacingTest {

    @Test
    void fallingBlocksTakeAnyDepthOfAsh() {
        for (int layers = 1; layers <= 8; layers++) {
            assertTrue(AshPlacing.replaceable(layers, false, false, false, true), "layers " + layers);
        }
    }

    @Test
    void otherBlocksTakeOnlyADusting() {
        assertTrue(AshPlacing.replaceable(1, false, true, true, false));
        assertTrue(AshPlacing.replaceable(1, false, false, false, false));
        for (int layers = 2; layers <= 8; layers++) {
            assertFalse(AshPlacing.replaceable(layers, false, true, true, false), "layers " + layers);
            assertFalse(AshPlacing.replaceable(layers, false, false, false, false), "layers " + layers);
        }
    }

    @Test
    void moreAshDeepensItAsBefore() {
        assertTrue(AshPlacing.replaceable(3, true, true, true, false));
        assertFalse(AshPlacing.replaceable(3, true, true, false, false));
        assertTrue(AshPlacing.replaceable(3, true, false, false, false));
        assertTrue(AshPlacing.replaceable(7, true, true, true, false));
        // A full block of ash takes no more from the hand, as before.
        assertFalse(AshPlacing.replaceable(8, true, true, true, false));
        assertFalse(AshPlacing.replaceable(8, true, false, false, false));
    }
}
