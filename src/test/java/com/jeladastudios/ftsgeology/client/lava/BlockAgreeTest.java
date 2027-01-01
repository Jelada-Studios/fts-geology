// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The drawn lava surface following the molten blocks under it (round 385): height, look and broken columns. */
class BlockAgreeTest {

    @Test
    void aProbeKeepsItsBlock() {
        for (int y : new int[]{-64, -1, 0, 63, 319}) {
            int code = BlockAgree.pack(y, 5, 2);
            assertTrue(BlockAgree.found(code));
            assertEquals(y + 5 / 8.0, BlockAgree.top(code), 1e-12);
            assertEquals(2, BlockAgree.stage(code));
        }
        assertFalse(BlockAgree.found(BlockAgree.NONE));
        assertFalse(BlockAgree.found(BlockAgree.UNKNOWN));
    }

    @Test
    void theSurfaceStandsOnTheBlockAndAPixelOverAtMost() {
        int code = BlockAgree.pack(64, 4, 1);
        // Drawn a quarter under the block's top: lifted to it, so the block's own top never shows through.
        assertEquals(64.5, BlockAgree.clamp(64.25, code), 1e-12);
        // Drawn a quarter over it: brought down to a pixel over, so the foot does not sink into what is seen.
        assertEquals(64.5 + 1 / 16.0, BlockAgree.clamp(64.75, code), 1e-12);
        // Within the give: as drawn.
        assertEquals(64.53, BlockAgree.clamp(64.53, code), 1e-12);
        // Nothing found: as drawn.
        assertEquals(64.75, BlockAgree.clamp(64.75, BlockAgree.NONE), 1e-12);
    }

    @Test
    void openLavaIsDrawnAheadOfItsBlock() {
        // Round 389: an open block lets the surface run six eighths over it, so a thickening front is not held down.
        int open = BlockAgree.pack(64, 1, 0);
        assertEquals(64.375, BlockAgree.clamp(64.375, open), 1e-12);
        assertEquals(64.75, BlockAgree.clamp(64.75, open), 1e-12);
        assertEquals(64.875, BlockAgree.clamp(65.25, open), 1e-12);
        // Never under the block.
        assertEquals(64.125, BlockAgree.clamp(64.0, open), 1e-12);
    }

    @Test
    void theProbeWindowHoldsTheTopBlock() {
        // A surface drawn a quarter over or under a full block's top still finds that block.
        for (double h : new double[]{65.25, 64.75, 65.0, 64.9, 65.75, 66.0}) {
            assertTrue(BlockAgree.probeHigh(h) >= 64 && BlockAgree.probeLow(h) <= 64, "h " + h);
        }
    }

    @Test
    void aColumnIsGoneOnlyOnceItsBlockWasThere() {
        // The front ahead of the blocks: drawn.
        assertFalse(BlockAgree.gone(BlockAgree.NONE, false, 40));
        // A block seen before and gone now: not drawn.
        assertTrue(BlockAgree.gone(BlockAgree.NONE, true, 40));
        // Never seen, but the lava has stood there a minute: the server wrote it long ago.
        assertTrue(BlockAgree.gone(BlockAgree.NONE, false, BlockAgree.LATE));
        assertFalse(BlockAgree.gone(BlockAgree.NONE, false, Double.NaN));
        // A chunk the client does not hold, or a block found: drawn.
        assertFalse(BlockAgree.gone(BlockAgree.UNKNOWN, true, 1e6));
        assertFalse(BlockAgree.gone(BlockAgree.pack(64, 8, 0), true, 1e6));
    }

    @Test
    void theLookIsNeverMoreCrustedThanTheBlock() {
        int open = BlockAgree.pack(64, 8, CrustLook.OPEN), crusted = BlockAgree.pack(64, 8, CrustLook.CRUSTED),
                hot = BlockAgree.pack(64, 8, CrustLook.HOT);
        // A crust broken open by a player: drawn open.
        assertEquals(CrustLook.OPEN, BlockAgree.look(CrustLook.HOT, open, false));
        assertEquals(CrustLook.CRUSTED, BlockAgree.look(CrustLook.HOT, crusted, false));
        assertEquals(CrustLook.HOT, BlockAgree.look(CrustLook.HOT, hot, false));
        // The block never adds a crust the field does not have.
        assertEquals(CrustLook.OPEN, BlockAgree.look(CrustLook.OPEN, hot, false));
        assertEquals(CrustLook.CRUSTED, BlockAgree.look(CrustLook.CRUSTED, BlockAgree.NONE, false));
        // Plates: frames, not looks; only an open block takes the crust away.
        assertEquals(0, BlockAgree.look(7, open, true));
        assertEquals(7, BlockAgree.look(7, crusted, true));
    }
}
