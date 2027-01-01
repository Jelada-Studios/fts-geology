// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The colour of molten lava by its heat (round 375). */
class LavaGlowTest {

    @Test
    void theVentIsTheSpritesOwnYellowAndTheFrontDeepRed() {
        assertEquals(0xFFFFFFFF, LavaGlow.argb(LavaGlow.level(LavaGlow.heat(0, 0.0))));
        int front = LavaGlow.argb(LavaGlow.level(LavaGlow.heat(CrustLook.CRUSTED_FROM, 1.0)));
        int r = front >> 16 & 255, g = front >> 8 & 255, b = front & 255;
        assertTrue(r > g && g > b, "red over green over blue");
        assertTrue(r < 255 && g < 120, "dark and red");
    }

    @Test
    void lavaDarkensAndReddensAsItCools() {
        int prevG = 256;
        for (int l = 0; l < LavaGlow.LEVELS; l++) {
            int g = LavaGlow.argb(l) >> 8 & 255;
            assertTrue(g <= prevG, "green never rises with the heat index");
            prevG = g;
        }
    }

    @Test
    void heatTakesTheCrustAndTheTravelTogether() {
        assertEquals(0.0, LavaGlow.heat(0, 0.0), 1e-12);
        assertEquals(1.0, LavaGlow.heat(255, 1.0), 1e-12);
        assertTrue(LavaGlow.heat(0, 1.0) < LavaGlow.heat(CrustLook.CRUSTED_FROM, 0.0));
        // Travel not known: halfway.
        assertEquals(0.425, LavaGlow.heat(0, Double.NaN), 1e-12);
        // Round 389: the open front is well down the scale, a forming skin darker still.
        assertEquals(0.85, LavaGlow.heat(0, 1.0), 1e-12);
        assertTrue(LavaGlow.heat(CrustLook.CRUSTED_FROM / 2, 0.5) > LavaGlow.heat(0, 0.5));
    }

    @Test
    void travelIsTheArrivalOverTheAge() {
        assertEquals(0.5, LavaGlow.travel(100, 200), 1e-12);
        assertEquals(1.0, LavaGlow.travel(260, 200), 1e-12);
        assertTrue(Double.isNaN(LavaGlow.travel(100, 0)));
        assertTrue(Double.isNaN(LavaGlow.travel(Integer.MAX_VALUE, 200)));
    }

    @Test
    void cornersBlendTheColumnsSharingThem() {
        // Round 389: a corner takes the mean of the columns with lava round it; one with none is left out.
        assertEquals(6.0, LavaGlow.cornerLevel(4, 8, Double.NaN, 6), 1e-12);
        assertTrue(Double.isNaN(LavaGlow.cornerLevel(Double.NaN, Double.NaN, Double.NaN, Double.NaN)));
        // A whole level gives the same tint either way; a blend lies between its neighbours.
        assertEquals(LavaGlow.argb(7), LavaGlow.argb(7.0));
        int g6 = LavaGlow.argb(6) >> 8 & 255, g7 = LavaGlow.argb(7) >> 8 & 255, gm = LavaGlow.argb(6.5) >> 8 & 255;
        assertTrue(gm <= g6 && gm >= g7, "between: " + g6 + " " + gm + " " + g7);
    }

    @Test
    void openFrontIsDeepRedAndChannelClearlyDarkerThanVent() {
        int front = LavaGlow.argb(LavaGlow.level(LavaGlow.heat(0, 1.0)));
        int mid = LavaGlow.argb(LavaGlow.level(LavaGlow.heat(0, 0.5)));
        assertTrue((front >> 8 & 255) < 90, "front green " + (front >> 8 & 255));
        assertTrue((front >> 16 & 255) < 210, "front red " + (front >> 16 & 255));
        assertTrue((mid >> 8 & 255) < 200, "channel green " + (mid >> 8 & 255));
    }
}
