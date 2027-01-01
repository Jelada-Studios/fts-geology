// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The way back from a summer to the climate's temperature parameter, and from a height's temperature to the sea's. */
class AltitudeBeltsTest {

    @Test
    void temperatureForSummerUndoesSummerOfSeaLevel() {
        for (double t = -0.99; t <= 0.99; t += 0.01) {
            double summer = AltitudeBelts.summer(AltitudeBelts.seaLevel(t));
            assertEquals(t, AltitudeBelts.temperatureForSummer(summer), 1e-6, "t " + t);
        }
    }

    @Test
    void temperatureForSummerHoldsAtTheEnds() {
        assertEquals(-1.0, AltitudeBelts.temperatureForSummer(-40.0), 0.0);
        assertEquals(1.0, AltitudeBelts.temperatureForSummer(60.0), 0.0);
    }

    @Test
    void seaForUndoesTheCoolingWithHeight() {
        for (int y = 63; y <= 320; y += 17) {
            double sea = AltitudeBelts.seaFor(12.0, y, 63, 10.0);
            assertEquals(12.0, AltitudeBelts.at(sea, y, 63, 10.0), 1e-9, "y " + y);
        }
        // Ten metres a block: 0.065 degrees a block.
        assertEquals(12.0 + 0.065 * 87, AltitudeBelts.seaFor(12.0, 150, 63, 10.0), 1e-9);
    }
}
