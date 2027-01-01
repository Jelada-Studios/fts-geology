// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import com.jeladastudios.ftsgeology.volcano.lava.WeatherRule.Act;
import com.jeladastudios.ftsgeology.volcano.lava.WeatherRule.Top;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Set lava weathering back into the land (round 385): the stages, the edge, the rings, the hash. */
class WeatherRuleTest {

    private static final WeatherRule.Stages ST = new WeatherRule.Stages(3, 8, 20);

    @Test
    void layerKinds() {
        assertEquals(Top.OTHER, WeatherRule.layerTop(0));
        assertEquals(Top.THIN_LAYER, WeatherRule.layerTop(1));
        assertEquals(Top.THIN_LAYER, WeatherRule.layerTop(2));
        assertEquals(Top.LAYER, WeatherRule.layerTop(3));
        assertEquals(Top.LAYER, WeatherRule.layerTop(7));
        assertEquals(Top.ROCK, WeatherRule.layerTop(8));
    }

    /** A thin layer goes only once old enough, on natural ground, and at the edge. */
    @Test
    void thinLayerBreaksFromTheEdge() {
        assertEquals(Act.NONE, WeatherRule.step(2, Top.THIN_LAYER, true, true, true, false, 0.5, ST));
        assertEquals(Act.REMOVE_LAYER, WeatherRule.step(3, Top.THIN_LAYER, true, true, true, false, 0.5, ST));
        assertEquals(Act.NONE, WeatherRule.step(30, Top.THIN_LAYER, true, true, false, true, 0.5, ST));
        assertEquals(Act.NONE, WeatherRule.step(30, Top.THIN_LAYER, false, false, true, true, 0.5, ST));
        // On bare stone a thin layer breaks too; a thicker one turns to soil only over soil.
        assertEquals(Act.REMOVE_LAYER, WeatherRule.step(3, Top.THIN_LAYER, true, false, true, false, 0.5, ST));
        assertEquals(Act.NONE, WeatherRule.step(30, Top.LAYER, true, false, true, true, 0.5, ST));
    }

    /** Thicker layers and single rock blocks on soil turn to soil only at the soil stage. */
    @Test
    void thinRockTurnsToSoilLater() {
        assertEquals(Act.NONE, WeatherRule.step(7, Top.LAYER, true, true, true, false, 0.5, ST));
        assertEquals(Act.LAYER_TO_SOIL, WeatherRule.step(8, Top.LAYER, true, true, true, false, 0.5, ST));
        assertEquals(Act.NONE, WeatherRule.step(7, Top.ROCK, true, true, true, false, 0.5, ST));
        assertEquals(Act.ROCK_TO_SOIL, WeatherRule.step(8, Top.ROCK, true, true, true, false, 0.5, ST));
    }

    /** A thick flow keeps its rock; its top takes moss and tuff in the hash's first slices, after the moss stage. */
    @Test
    void thickRockKeepsWithSpeckle() {
        assertEquals(Act.NONE, WeatherRule.step(19, Top.ROCK, false, false, true, true, 0.01, ST));
        assertEquals(Act.MOSS, WeatherRule.step(20, Top.ROCK, false, false, true, true, 0.01, ST));
        assertEquals(Act.TUFF, WeatherRule.step(20, Top.ROCK, false, false, true, true, WeatherRule.MOSS_SHARE + 0.01, ST));
        assertEquals(Act.NONE, WeatherRule.step(200, Top.ROCK, false, false, true, true, 0.5, ST));
    }

    @Test
    void coarseLoosensNextToGrass() {
        assertEquals(Act.NONE, WeatherRule.step(8, Top.COARSE, true, true, true, false, 0.5, ST));
        assertEquals(Act.NONE, WeatherRule.step(7, Top.COARSE, true, true, true, true, 0.5, ST));
        assertEquals(Act.LOOSEN, WeatherRule.step(8, Top.COARSE, true, true, true, true, 0.5, ST));
        assertEquals(Act.NONE, WeatherRule.step(100, Top.OTHER, true, true, true, true, 0.0, ST));
    }

    /** Only the acts that open soil move the front. */
    @Test
    void frontActs() {
        assertTrue(WeatherRule.opensSoil(Act.REMOVE_LAYER));
        assertTrue(WeatherRule.opensSoil(Act.LAYER_TO_SOIL));
        assertTrue(WeatherRule.opensSoil(Act.ROCK_TO_SOIL));
        assertFalse(WeatherRule.opensSoil(Act.LOOSEN));
        assertFalse(WeatherRule.opensSoil(Act.MOSS));
        assertFalse(WeatherRule.opensSoil(Act.NONE));
    }

    /** One ring a day, counted from the break stage, capped for a chunk long unloaded; time set back gives none. */
    @Test
    void ringsCount() {
        // Set on day 10, break after 3 days: the first ring is on day 13.
        assertEquals(0, WeatherRule.rings(11, 10, 10, 3, 8));
        assertEquals(1, WeatherRule.rings(13, 10, 10, 3, 8));
        assertEquals(1, WeatherRule.rings(14, 13, 10, 3, 8));
        assertEquals(4, WeatherRule.rings(16, 10, 10, 3, 8));
        assertEquals(8, WeatherRule.rings(500, 10, 10, 3, 8));
        assertEquals(0, WeatherRule.rings(9, 12, 10, 3, 8));
    }

    @Test
    void hashInRangeAndSpread() {
        int low = 0;
        int n = 0;
        for (int x = -50; x < 50; x++) {
            for (int z = -50; z < 50; z++) {
                double h = WeatherRule.hash(x, z, 0x5EA7L);
                assertTrue(h >= 0.0 && h < 1.0);
                if (h < 0.1) low++;
                n++;
            }
        }
        double share = low / (double) n;
        assertTrue(share > 0.08 && share < 0.12, "share " + share);
        assertEquals(WeatherRule.hash(3, 4, 1L), WeatherRule.hash(3, 4, 1L));
        assertNotEquals(WeatherRule.hash(3, 4, 1L), WeatherRule.hash(4, 3, 1L));
    }
}
