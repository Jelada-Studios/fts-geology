// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SlabSoilTest {

    @Test
    void scorchTurnsGrassAndDirtSlabsToCoarse() {
        assertEquals(SlabSoil.COARSE, SlabSoil.scorched("fts_geology:grass_slab"));
        assertEquals(SlabSoil.COARSE, SlabSoil.scorched("fts_geology:dirt_slab"));
        assertNull(SlabSoil.scorched("fts_geology:coarse_dirt_slab"));
        assertNull(SlabSoil.scorched("minecraft:stone_slab"));
        assertNull(SlabSoil.scorched("minecraft:grass_block"));
    }

    @Test
    void weatherGoesCoarseToDirtOnly() {
        assertEquals(SlabSoil.DIRT, SlabSoil.loosened("fts_geology:coarse_dirt_slab"));
        assertNull(SlabSoil.loosened("fts_geology:dirt_slab"));
        assertNull(SlabSoil.loosened("fts_geology:grass_slab"));
        assertNull(SlabSoil.loosened("minecraft:coarse_dirt"));
    }

    @Test
    void cycleComesBackToTheScorchedForm() {
        // grass slab -> coarse dirt slab -> dirt slab, and a dirt slab scorched again is coarse once more
        String s = SlabSoil.scorched(SlabSoil.GRASS);
        String l = SlabSoil.loosened(s);
        assertEquals(SlabSoil.DIRT, l);
        assertEquals(SlabSoil.COARSE, SlabSoil.scorched(l));
        assertTrue(SlabSoil.grass(SlabSoil.GRASS));
        assertFalse(SlabSoil.grass(SlabSoil.DIRT));
        assertTrue(SlabSoil.soil(SlabSoil.COARSE) && SlabSoil.soil(SlabSoil.DIRT) && SlabSoil.soil(SlabSoil.GRASS));
        assertFalse(SlabSoil.soil("minecraft:stone_slab"));
    }
}
