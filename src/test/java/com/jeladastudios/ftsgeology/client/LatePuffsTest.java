// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The light steam is laid in over a shader pack's picture. */
class LatePuffsTest {

    @Test
    void whiterByDayAndPlainAtSunset() {
        assertEquals(1.5f, LatePuffs.steamLight(0.9f, 0.9f), 1e-4f);
        assertEquals(1.0f, LatePuffs.steamLight(0.0f, 0.6f), 1e-4f);
        assertTrue(LatePuffs.steamLight(0.3f, 0.8f) > LatePuffs.steamLight(0.1f, 0.8f));
    }

    @Test
    void neverBlackAtNight() {
        assertEquals(0.2f, 0.05f * LatePuffs.steamLight(0.4f, 0.05f), 1e-4f);
        assertTrue(LatePuffs.steamLight(0.4f, 0) <= 20.001f);
    }
}
