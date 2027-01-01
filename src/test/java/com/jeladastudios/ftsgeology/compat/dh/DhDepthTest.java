// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat.dh;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DhDepthTest {

    @Test
    void aFrameCountsOnlyIfDrawnInTheLevelNowShown() {
        // None told of yet.
        assertFalse(DhDepth.drawnSince(0L, -5L));
        // The last one was the world's before; then one in this.
        assertFalse(DhDepth.drawnSince(100L, 200L));
        assertTrue(DhDepth.drawnSince(300L, 200L));
        // System.nanoTime may be negative, and wraps.
        assertTrue(DhDepth.drawnSince(-100L, -200L));
        assertTrue(DhDepth.drawnSince(Long.MIN_VALUE + 5, Long.MAX_VALUE - 5));
    }
}
