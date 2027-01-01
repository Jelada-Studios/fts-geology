// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** A vent's fountain height (round 375). */
class FountainTest {

    @Test
    void theDefaultFlowFountainsSomeSevenBlocks() {
        assertEquals(7.6, Fountain.blocks(15, LavaType.BASALT, 10), 0.1);
        assertEquals(36.0, Fountain.blocks(200, LavaType.BASALT, 10), 0.5);
    }

    @Test
    void fluidLavaFountainsHigherAndViscousOnlySpatters() {
        double b = Fountain.blocks(15, LavaType.BASALT, 10);
        assertTrue(Fountain.blocks(15, LavaType.FLUID_BASALT, 10) > b);
        assertTrue(Fountain.blocks(15, LavaType.BASALTIC_ANDESITE, 10) < b / 3 + 1e-9);
        assertEquals(0.0, Fountain.blocks(0, LavaType.BASALT, 10), 1e-12);
    }
}
