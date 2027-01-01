// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LodSlopeTest {

    @Test
    void theRiseIsTheSteeperAxisOverTwoBlocks() {
        // A slope of a block and a half a block along x: twelve across the eight blocks between the samples either side.
        assertEquals(3.0, LodSlope.rise(12, 0, 4), 1e-9);
        assertEquals(3.0, LodSlope.rise(-12, 5, 4), 1e-9);
        assertEquals(2.0, LodSlope.rise(3, -8, 4), 1e-9);
        assertEquals(0.0, LodSlope.rise(0, 0, 4), 1e-9);
    }

    @Test
    void aDryFaceGoesBareAtTheChunksRise() {
        // The chunks bare ground climbing three within two blocks; the old map line needed close to six.
        assertTrue(LodSlope.bare(LodSlope.rise(12, 0, 4), 3.0, 0.0));
        assertFalse(LodSlope.bare(LodSlope.rise(11, 0, 4), 3.0, 0.0));
        // On the diagonal the steeper axis decides, as it does in the chunks.
        assertTrue(LodSlope.bare(LodSlope.rise(12, 12, 4), 3.0, 0.0));
    }

    @Test
    void inTheGreenTheLineIsTheMiddleOfTheSoftBand() {
        // A wet slope's rise of four with a band of a block and a half: half the columns bare from three and a quarter.
        assertTrue(LodSlope.bare(3.25, 4.0, 1.5));
        assertFalse(LodSlope.bare(3.2, 4.0, 1.5));
    }

    @Test
    void overTheTreeLineTheAlpineRiseTakesOverHalfWayIntoItsFade() {
        assertEquals(3.0, LodSlope.need(3.0, 2005, 2000), 1e-9);
        assertEquals(2.0, LodSlope.need(3.0, 2006, 2000), 1e-9);
        assertEquals(2.0, LodSlope.need(3.0, 2100, 2000), 1e-9);
        // A rise already under the alpine one stays.
        assertEquals(1.5, LodSlope.need(1.5, 2100, 2000), 1e-9);
        assertEquals(4.0, LodSlope.need(4.0, 1990, 2000), 1e-9);
    }

    @Test
    void theLeastRiseIsUnderEveryLineTheClimateCanDraw() {
        double least = LodSlope.least(3, 5);
        assertEquals(1.25, least, 1e-9);
        for (double green = 0; green <= 1.0; green += 0.25) {
            double need = 3 + 2 * green;
            assertTrue(least <= LodSlope.need(need, 3000, 0) - LodSlope.SOFT_BAND * green / 2);
            assertTrue(least <= need - LodSlope.SOFT_BAND * green / 2);
        }
    }
}
