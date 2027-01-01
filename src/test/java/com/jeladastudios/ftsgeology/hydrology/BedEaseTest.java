// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** BED_EASE: a river's shaped bed eases to flat toward water laid out by design. */
class BedEaseTest {

    @Test
    void theShapedBedEasesToFlatTowardDesignedWater() {
        assertEquals(0.0, BedProfile.designEase(1), 1e-9);
        double last = 0;
        for (int k = 2; k <= BedProfile.DESIGN_STEPS; k++) {
            double e = BedProfile.designEase(k);
            assertTrue(e > last && e < 1.0, "step " + k + ": " + e);
            // No step of the bed over a quarter of its shaping between two columns three blocks apart.
            assertTrue(e - last <= 0.25);
            last = e;
        }
    }
}
