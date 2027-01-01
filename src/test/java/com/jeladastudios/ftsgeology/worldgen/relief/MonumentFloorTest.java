// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An ocean monument stands on the sea's floor (CLIMATE_RIFTS). */
class MonumentFloorTest {

    @Test
    void itStandsOnAFloorWithinItsLegs() {
        assertTrue(MonumentFloor.fits(100, -300, (x, z) -> 39));
        assertTrue(MonumentFloor.fits(100, -300, (x, z) -> 39 - MonumentFloor.LEGS));
        assertTrue(MonumentFloor.fits(100, -300, (x, z) -> 30 + (x - 100) * 0.2));
        assertFalse(MonumentFloor.fits(100, -300, (x, z) -> 38 - MonumentFloor.LEGS));
        assertFalse(MonumentFloor.fits(100, -300, (x, z) -> -54));
        assertFalse(MonumentFloor.fits(100, -300, (x, z) -> 55));
    }

    /** One corner over the shelf's edge, and one ridge through the middle, are enough to turn a place down. */
    @Test
    void allOfTheFloorUnderItCounts() {
        assertFalse(MonumentFloor.fits(0, 0, (x, z) -> x > 50 && z > 50 ? 15 : 36));
        assertFalse(MonumentFloor.fits(0, 0, (x, z) -> x == 24 ? 50 : 36));
        assertTrue(MonumentFloor.fits(0, 0, (x, z) -> x > 57 || z > 57 || x < 0 || z < 0 ? -54 : 36));
    }

    /** A place over the abyss costs one question. */
    @Test
    void theAbyssIsPutAsideAtOnce() {
        AtomicInteger asked = new AtomicInteger();
        assertFalse(MonumentFloor.fits(0, 0, (x, z) -> {
            asked.incrementAndGet();
            return -54;
        }));
        assertEquals(1, asked.get());
    }
}
