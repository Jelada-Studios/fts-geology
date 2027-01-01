// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.block;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The half step under the ash: which one is kept, and when the ash over it is gone. */
class AshStepTest {

    @Test
    void theStepUnderTheAshIsToldByItsSlab() {
        assertEquals(AshStep.EARTH, AshStep.of("fts_geology:grass_slab"));
        assertEquals(AshStep.EARTH, AshStep.of("fts_geology:dirt_slab"));
        assertEquals(AshStep.SCORCHED, AshStep.of("fts_geology:coarse_dirt_slab"));
        assertEquals(AshStep.ROCK, AshStep.of("minecraft:blackstone_slab"));
        // A spring's crust and mats: by the block under them, each in its own colour.
        assertEquals(AshStep.ROCK, AshStep.of("fts_geology:sinter_crust_slab"));
        assertEquals(AshStep.ROCK, AshStep.of("fts_geology:microbial_mat_orange_slab"));
        assertEquals(AshStep.NONE, AshStep.of(""));
        assertEquals(AshStep.NONE, AshStep.of(null));
    }

    @Test
    void ashOnWholeGroundGoesLayerByLayer() {
        for (int layers = 1; layers <= 8; layers++) {
            assertEquals(layers, AshStep.NONE.fallen(layers));
            assertEquals(layers - 1, AshStep.NONE.less(layers, 1));
            assertEquals(0, AshStep.NONE.less(layers, 8));
        }
    }

    @Test
    void theStepIsThereAgainWhenWhatFellOnItIsGone() {
        for (AshStep step : new AshStep[] {AshStep.EARTH, AshStep.SCORCHED, AshStep.ROCK}) {
            // One layer fell: the block is a step and a layer deep, and the first layer off uncovers the step.
            assertEquals(1, step.fallen(AshStep.LAYERS + 1));
            assertEquals(0, step.less(AshStep.LAYERS + 1, 1));
            // Filled up, it takes as many layers off as fell, and never shows ash lower than the step.
            int layers = 8, taken = 0;
            while (layers > 0) {
                layers = step.less(layers, 1);
                taken++;
                assertTrue(layers == 0 || layers > AshStep.LAYERS, step + " at " + layers);
            }
            assertEquals(8 - AshStep.LAYERS, taken);
            assertEquals(0, step.less(8, 8));
            assertEquals(8, step.less(8, 0));
        }
    }
}
