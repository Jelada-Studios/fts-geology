// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.panel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The live panel's geyser and ground sums, checked by hand and against steam tables. */
class GeoMathTest {

    @Test
    void waterBoilsAtAHundredAtTheSurface() {
        assertEquals(101.325, GeoMath.hydrostaticKpa(0), 1e-9);
        assertEquals(100.0, GeoMath.boilingC(GeoMath.P0_KPA), 1e-9);
        assertEquals(100.0, GeoMath.boilingAtDepthC(-5), 1e-9);
    }

    @Test
    void theColumnOverItRaisesTheBoilingPoint() {
        // Ten metres: p = 101.325 + 98.1 kPa, about two atmospheres; the steam tables give 120.2 degrees.
        assertEquals(199.425, GeoMath.hydrostaticKpa(10), 1e-9);
        assertEquals(120.3, GeoMath.boilingAtDepthC(10), 0.2);
        // Three hundred metres, about thirty bar: the steam tables give 234 degrees; a constant latent heat a little under.
        double deep = GeoMath.boilingAtDepthC(300);
        assertTrue(deep > 225 && deep < 236, String.valueOf(deep));
        assertTrue(GeoMath.boilingAtDepthC(50) > GeoMath.boilingAtDepthC(20));
    }

    @Test
    void pastTheCriticalPointThereIsNoBoiling() {
        // Old Faithful's chamber on seed 12345 stands 252 blocks under its mouth, 2520 m at ten metres a block.
        assertTrue(GeoMath.supercritical(GeoMath.hydrostaticKpa(2520)));
        assertTrue(Double.isNaN(GeoMath.boilingAtDepthC(2520)));
        assertFalse(GeoMath.supercritical(GeoMath.hydrostaticKpa(2200)));
        assertTrue(GeoMath.boilingAtDepthC(2200) < GeoMath.CRITICAL_C + 5);
    }

    @Test
    void noPressureNoBoilingPoint() {
        assertTrue(Double.isNaN(GeoMath.boilingC(0)));
        assertTrue(Double.isNaN(GeoMath.boilingC(Double.NaN)));
    }

    @Test
    void gradientAsTheProbeReadsIt() {
        assertEquals(25, GeoMath.gradient(0, 0));
        assertEquals(150, GeoMath.gradient(1, 0));
        assertEquals(125, GeoMath.gradient(0, 1));
        // Past 1 the setting's heat levels off: 2 is felt as 1.5.
        assertEquals(1.5, GeoMath.felt(2), 1e-12);
        assertEquals(263, GeoMath.gradient(2, 0.5));
        assertEquals(165.0, GeoMath.rockC(150, 1000), 1e-9);
        assertEquals(15.0, GeoMath.rockC(150, -20), 1e-9);
    }

    @Test
    void nextEruptionWhereTheModelKnowsIt() {
        assertEquals(221.0, GeoMath.nextEruptionSeconds(GeoMath.COOLING, 100, 120, 0, 0, 4000), 1e-9);
        assertEquals(90.0, GeoMath.nextEruptionSeconds(GeoMath.PRESSURIZING, 0, 120, 30, 4500, 4000), 1e-9);
        assertEquals(0.0, GeoMath.nextEruptionSeconds(GeoMath.PRESSURIZING, 0, 120, 200, 4500, 4000), 1e-9);
        assertTrue(Double.isNaN(GeoMath.nextEruptionSeconds(GeoMath.PRESSURIZING, 0, 120, 30, 3999, 4000)));
        assertEquals(0.0, GeoMath.nextEruptionSeconds(GeoMath.ERUPTING, 0, 120, 0, 0, 4000), 1e-9);
        assertTrue(Double.isNaN(GeoMath.nextEruptionSeconds(GeoMath.HEATING, 0, 120, 0, 0, 4000)));
        assertTrue(Double.isNaN(GeoMath.nextEruptionSeconds(GeoMath.RECHARGING, 0, 120, 0, 0, 4000)));
    }

    @Test
    void aBlockGeysersNextWater() {
        assertEquals(1500, GeoMath.lipNextWater(GeoMath.LIP_QUIET, 100, 1000, 1000, 600));
        assertEquals(500, GeoMath.lipNextWater(GeoMath.LIP_PREPLAY, 100, 600, 1000, 600));
        assertEquals(0, GeoMath.lipNextWater(GeoMath.LIP_WATER, 100, 400, 1000, 600));
        assertEquals(1690, GeoMath.lipNextWater(GeoMath.LIP_STEAM, 10, 100, 1000, 600));
    }

    @Test
    void liquefactionAsTheQuakeDecidesIt() {
        int unknown = Integer.MIN_VALUE;
        assertFalse(GeoMath.liquefies(true, 6, true, true, true, 0), "rock on top");
        assertFalse(GeoMath.liquefies(false, 2, true, true, true, 0), "too few loose blocks");
        assertTrue(GeoMath.liquefies(false, 3, false, true, false, unknown), "water beside");
        assertTrue(GeoMath.liquefies(false, 3, false, false, true, unknown), "wet biome");
        assertFalse(GeoMath.liquefies(false, 6, false, false, false, 1), "soil needs water beside it");
        assertTrue(GeoMath.liquefies(false, 6, true, false, false, 3), "sand on a high table");
        assertTrue(GeoMath.liquefies(false, 6, true, false, false, -2), "a table over the ground");
        assertFalse(GeoMath.liquefies(false, 6, true, false, false, 4), "table too deep");
        assertFalse(GeoMath.liquefies(false, 6, true, false, false, unknown), "table not known");
    }
}
