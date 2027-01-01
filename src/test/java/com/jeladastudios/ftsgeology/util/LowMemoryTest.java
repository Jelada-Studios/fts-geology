// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LowMemoryTest {

    @Test
    void warnsBelowThreeGigabytes() {
        assertTrue(LowMemory.tooLittle(1024));
        assertTrue(LowMemory.tooLittle(1600));
        assertTrue(LowMemory.tooLittle(2048));
        assertTrue(LowMemory.tooLittle(2560));
    }

    /** A real three gigabytes, as each collector reports it: whole, or less one survivor space. */
    @Test
    void threeGigabytesIsEnoughHoweverReported() {
        assertFalse(LowMemory.tooLittle(3072));
        assertFalse(LowMemory.tooLittle(3072 - 3072 / 30));
        assertFalse(LowMemory.tooLittle(3072 - 3072 / 24));
        assertFalse(LowMemory.tooLittle(2731)); // the parallel collector at -Xmx3g
        assertFalse(LowMemory.tooLittle(4096));
        assertFalse(LowMemory.tooLittle(Integer.MAX_VALUE));
    }

    @Test
    void readsThisGame() {
        assertTrue(LowMemory.givenMb() > 0);
    }
}
