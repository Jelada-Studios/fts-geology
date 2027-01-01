// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat.dh;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DhSkyLightTest {

    @Test
    void dryGroundHasFullSkyLight() {
        assertEquals(15, DhSkyLight.ground(0));
        assertEquals(15, DhSkyLight.ground(-1));
    }

    @Test
    void waterTakesALevelABlock() {
        assertEquals(14, DhSkyLight.ground(1));
        assertEquals(12, DhSkyLight.ground(3));
        assertEquals(0, DhSkyLight.ground(15));
        assertEquals(0, DhSkyLight.ground(40));
    }
}
