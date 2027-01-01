// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParallelFeaturesTest {

    /** AUTO goes side by side with cores to spare, and never with C2ME in the game. */
    @Test
    void autoNeedsCoresAndNoC2me() {
        assertTrue(ParallelFeatures.autoOn(12, false));
        assertTrue(ParallelFeatures.autoOn(32, false));
        assertFalse(ParallelFeatures.autoOn(11, false));
        assertFalse(ParallelFeatures.autoOn(12, true));
        assertFalse(ParallelFeatures.autoOn(32, true));
    }
}
