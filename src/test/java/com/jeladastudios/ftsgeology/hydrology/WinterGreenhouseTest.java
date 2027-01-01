// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** How far a hot spring's warmth keeps a field through the winter (round 235). */
class WinterGreenhouseTest {

    @Test
    void theWarmthReachesEightBlocksAcrossAndRisesFromBelow() {
        BlockPos bed = new BlockPos(100, 60, -40);
        assertTrue(WinterGreenhouse.within(bed, new BlockPos(108, 61, -32)));
        assertTrue(WinterGreenhouse.within(bed, new BlockPos(92, 76, -48)));
        assertTrue(WinterGreenhouse.within(bed, new BlockPos(100, 56, -40)));
        assertFalse(WinterGreenhouse.within(bed, new BlockPos(109, 61, -40)));
        assertFalse(WinterGreenhouse.within(bed, new BlockPos(100, 77, -40)));
        assertFalse(WinterGreenhouse.within(bed, new BlockPos(100, 55, -40)));
    }

    @Test
    void bedsTendTheirFieldsAtTheGamesOwnPace() {
        // Three random ticks a section a tick: each of the 289 columns about once in 1365 ticks, 21 of them in 100.
        assertEquals(21, WinterGreenhouse.columns(3, 100));
        assertEquals(0, WinterGreenhouse.columns(0, 100));
        assertEquals(289, WinterGreenhouse.columns(1000, 100));
    }

    @Test
    void onlyTheColdEndOfTheYear() {
        assertFalse(WinterGreenhouse.cold(0.1));
        assertFalse(WinterGreenhouse.cold(0.5));
        assertTrue(WinterGreenhouse.cold(0.7));
        assertTrue(WinterGreenhouse.cold(0.95));
        assertFalse(WinterGreenhouse.cold(Double.NaN));
    }
}
