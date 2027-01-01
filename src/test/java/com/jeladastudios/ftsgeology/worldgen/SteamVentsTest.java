// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The room a vent has to itself (FITTED_SPRINGS), and one put right. */
class SteamVentsTest {

    @Test
    void twoVentsAcrossAChunksEdgeHaveTwoColumnsBetweenThem() {
        for (int a = 0; a < 16; a++) {
            for (int b = 16; b < 32; b++) {
                if (SteamVents.offTheEdge(a, 8) && SteamVents.offTheEdge(b - 16, 8)) assertTrue(b - a - 1 >= SteamVents.APART);
            }
        }
    }

    @Test
    void aLiddedVentIsAsTallAsItWas() {
        assertEquals(2, SteamVents.tallAfter(1, true));
        assertEquals(3, SteamVents.tallAfter(2, true));
        assertEquals(3, SteamVents.tallAfter(4, true));
        assertEquals(3, SteamVents.tallAfter(5, false));
        assertEquals(2, SteamVents.tallAfter(2, false));
    }
}
