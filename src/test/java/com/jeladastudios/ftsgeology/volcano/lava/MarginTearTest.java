// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The margin's tear threshold (round 389): a flow's edge skins over before its channel does. */
class MarginTearTest {

    @Test
    void innerCellKeepsTheThreshold() {
        assertEquals(LavaGrid.TEAR_Q, LavaGrid.tearQ(LavaGrid.TEAR_Q, false), 1e-12);
        assertEquals(LavaGrid.CHANNEL_Q, LavaGrid.tearQ(LavaGrid.CHANNEL_Q, false), 1e-12);
    }

    @Test
    void marginNeedsAStrongerOutflow() {
        double q = 2.0 * LavaGrid.TEAR_Q;
        assertTrue(q > LavaGrid.tearQ(LavaGrid.TEAR_Q, false), "an inner cell at twice the threshold is torn");
        assertTrue(q < LavaGrid.tearQ(LavaGrid.TEAR_Q, true), "a margin at twice the threshold keeps its skin");
        assertTrue(LavaGrid.tearQ(LavaGrid.CHANNEL_Q, true) > LavaGrid.CHANNEL_Q);
    }
}
