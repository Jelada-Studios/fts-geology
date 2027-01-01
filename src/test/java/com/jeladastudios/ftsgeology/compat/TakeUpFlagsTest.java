// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TakeUpFlagsTest {

    @Test
    void withoutAFiniteWaterModTheFlagsAreTheQuietPair() {
        // UPDATE_CLIENTS (2) and UPDATE_KNOWN_SHAPE (16), as every such write was before.
        assertEquals(18, TakeUpFlags.of(false));
        assertEquals(18, TakeUpFlags.QUIET);
    }

    @Test
    void withOneThePistonsFlagIsAdded() {
        // Flowing Fluids pushes water aside for a block set with (flags & 18) == 18, and leaves it be with 64 set.
        int flags = TakeUpFlags.of(true);
        assertEquals(18, flags & 18);
        assertEquals(64, flags & 64);
        assertEquals(82, flags);
    }
}
