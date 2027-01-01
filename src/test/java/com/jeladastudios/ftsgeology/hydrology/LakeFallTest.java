// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** A lake goes down a block whole or not at all. */
class LakeFallTest {

    private static final int[] SMALL = {100, -40, 180, 20}, LONG = {0, 0, 40, LakeFall.MOST};

    @Test
    void aSmallLakeGoesDownAndComesBackOnlyWhenAllOfItIsLoaded() {
        assertEquals(LakeFall.Level.LOW, LakeFall.level(SMALL, true, true));
        assertEquals(LakeFall.Level.FULL, LakeFall.level(SMALL, false, true));
        assertEquals(LakeFall.Level.LEAVE, LakeFall.level(SMALL, true, false));
        assertEquals(LakeFall.Level.LEAVE, LakeFall.level(SMALL, false, false));
    }

    @Test
    void aWideLakeKeepsItsLevelWhateverIsLoaded() {
        for (boolean dry : new boolean[]{true, false}) for (boolean loaded : new boolean[]{true, false}) {
            assertEquals(LakeFall.Level.FULL, LakeFall.level(LONG, dry, loaded));
            assertEquals(LakeFall.Level.FULL, LakeFall.level(null, dry, loaded));
        }
    }
}
