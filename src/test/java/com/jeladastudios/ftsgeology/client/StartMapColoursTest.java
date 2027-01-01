// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The start place's map: which dots a view is drawn with, and what a dot shows. */
class StartMapColoursTest {

    private static int red(int dot) {
        return dot & 0xFF;
    }

    private static int blue(int dot) {
        return dot >> 16 & 0xFF;
    }

    @Test
    void aDotCoversOneAndAHalfPixelsAtLeast() {
        assertEquals(0, StartMap.level(0.5));
        assertEquals(0, StartMap.level(2.6));
        assertEquals(1, StartMap.level(2.7));
        assertEquals(3, StartMap.level(17));
    }

    @Test
    void aSlopeFacingTheLightIsBrighterThanOneFacingAway() {
        int lit = StartMapColours.dot(100, 0x808080, 0.3, 0.2, false, false, (byte) 0, 32);
        int level = StartMapColours.dot(100, 0x808080, 0, 0, false, false, (byte) 0, 32);
        int dark = StartMapColours.dot(100, 0x808080, -0.3, 0.2, false, false, (byte) 0, 32);
        assertTrue(red(lit) > red(level) && red(level) > red(dark));
        assertEquals(0x80, red(level));
    }

    @Test
    void theSeaIsBlueAndDarkerWhereItIsDeep() {
        int shore = StartMapColours.dot(62, 0, 0, 0, false, false, (byte) 0, 32);
        int deep = StartMapColours.dot(0, 0, 0, 0, false, false, (byte) 0, 32);
        assertTrue(blue(shore) > red(shore) && blue(deep) > red(deep));
        assertTrue(blue(deep) < blue(shore));
    }
}
