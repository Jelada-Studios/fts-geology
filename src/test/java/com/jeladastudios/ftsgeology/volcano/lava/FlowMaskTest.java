// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Round 406: a flow weathers its own ground, not its box. */
class FlowMaskTest {

    @Test
    void itHoldsTheColumnsGivenAndNoOthers() {
        FlowMask m = new FlowMask();
        assertTrue(m.isEmpty());
        m.add(-1, -17);
        m.add(15, 16);
        m.add(16, 16);
        assertTrue(m.has(-1, -17) && m.has(15, 16) && m.has(16, 16));
        assertFalse(m.has(0, -17) || m.has(-1, -16) || m.has(17, 16) || m.has(15, 0));
        assertTrue(m.touches(-1, -2) && m.touches(0, 1) && m.touches(1, 1));
        assertFalse(m.touches(0, 0));
    }

    @Test
    void widenedItTakesInTheEdgeAcrossChunks() {
        FlowMask m = new FlowMask();
        m.add(0, 0);
        m.add(-40, 100);
        FlowMask w = m.widened(3);
        for (int z = -5; z <= 5; z++) {
            for (int x = -5; x <= 5; x++) assertEquals(Math.abs(x) <= 3 && Math.abs(z) <= 3, w.has(x, z), x + "," + z);
        }
        assertTrue(w.has(-43, 97) && w.has(-37, 103) && !w.has(-44, 100));
        assertFalse(m.has(1, 0), "the mask itself is as it was");
    }

    @Test
    void itIsSavedAndReadBack() {
        FlowMask m = new FlowMask();
        for (int i = -50; i < 50; i++) m.add(i, i * 3);
        FlowMask back = FlowMask.load(m.save());
        assertNotNull(back);
        for (int z = -160; z < 160; z++) for (int x = -60; x < 60; x++) assertEquals(m.has(x, z), back.has(x, z));
        // A flow kept before masks were has none.
        assertNull(FlowMask.load(new long[0]));
        assertNull(FlowMask.load(new long[7]));
    }
}
