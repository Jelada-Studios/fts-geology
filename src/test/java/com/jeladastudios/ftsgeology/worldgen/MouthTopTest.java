// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The floor of a river's mouth in blocks (RiverWater.mouthTop). */
class MouthTopTest {
    @Test
    void theLastDigitOfTheWaterMakesNoPit() {
        double over = 62.00000000000001;
        assertEquals(58, RiverWater.mouthTop(58.0, over, 62, false) + 1, "the older worlds' count, kept as it was");
        for (double o : new double[]{61.99999999999999, 62.0, over}) assertEquals(59, RiverWater.mouthTop(59.0, o, 62, true));
        for (double o : new double[]{61.99999999999999, 62.0, over}) assertEquals(59, RiverWater.mouthTop(59.5, o, 62, true));
    }

    @Test
    void aDeeperMouthStaysDeeper() {
        for (int d = 1; d < 9; d++) assertEquals(62 - d, RiverWater.mouthTop(62.0 - d, 62.0, 62, true));
        assertEquals(61, RiverWater.mouthTop(61.9, 62.0, 62, true));
    }
}
