// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/** A dike's foothold is no place to stand where a tree stands on it or over it. */
class DikeFootTest {

    @Test
    void openGroundPasses() {
        assertNull(DikeLanding.Foot.tree(80, 80, false));
    }

    @Test
    void leavesOverTheFootAreRefused() {
        assertEquals("leaves over the foot", DikeLanding.Foot.tree(80, 86, false));
        assertEquals("leaves over the foot", DikeLanding.Foot.tree(80, 81, false));
    }

    @Test
    void aFootOnALogOrLeavesIsRefused() {
        assertEquals("foot on a tree", DikeLanding.Foot.tree(85, 88, true));
        assertEquals("foot on a tree", DikeLanding.Foot.tree(85, 85, true));
    }
}
