// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The glow of the molten blocks (round 385): each tile looked at once a period, the tiles spread over it. */
class LavaTintTest {

    @Test
    void eachTileIsDueOnceAPeriod() {
        for (int tx = -3; tx <= 3; tx++) {
            for (int tz = -3; tz <= 3; tz++) {
                long k = FlowView.key(tx, tz);
                int n = 0;
                for (int phase = 0; phase < LavaTint.PERIOD; phase++) if (LavaTint.due(k, phase)) n++;
                assertEquals(1, n);
            }
        }
    }

    @Test
    void theTilesAreSpreadOverThePeriod() {
        int[] count = new int[LavaTint.PERIOD];
        for (int tx = 0; tx < 20; tx++) {
            for (int tz = 0; tz < 20; tz++) {
                for (int phase = 0; phase < LavaTint.PERIOD; phase++) if (LavaTint.due(FlowView.key(tx, tz), phase)) count[phase]++;
            }
        }
        // 400 tiles over 20 ticks: none of the ticks takes more than twice its share.
        for (int c : count) assertTrue(c <= 40, "count " + c);
    }

    @Test
    void theFallbackIsAnOrange() {
        int c = LavaGlow.argb(LavaTint.FALLBACK);
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        assertTrue(r > 200 && g < r && b < g, "colour " + Integer.toHexString(c));
    }
}
