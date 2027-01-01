// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import net.minecraft.world.level.levelgen.GenerationStep;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which columns of a slope take a half step (SURFACE_SLABS). */
class SurfaceSlabsTest {

    @Test
    void theLowerSideOfAOneBlockStepTakesOne() {
        assertTrue(SurfaceSlabs.lowerStep(70, 71, 70, 70, 70));
        assertTrue(SurfaceSlabs.lowerStep(70, 70, 70, 70, 71));
        assertTrue(SurfaceSlabs.lowerStep(70, 69, 71, 69, 69));
    }

    @Test
    void flatGroundTheUpperSideAndScarpsTakeNone() {
        assertFalse(SurfaceSlabs.lowerStep(70, 70, 70, 70, 70));
        // The upper side of the step: its neighbour is lower.
        assertFalse(SurfaceSlabs.lowerStep(71, 70, 71, 71, 71));
        // Two or more is a scarp.
        assertFalse(SurfaceSlabs.lowerStep(70, 72, 73, 70, 69));
    }

    @Test
    void aScarpBesideAOneBlockStepStillTakesOne() {
        assertTrue(SurfaceSlabs.lowerStep(70, 74, 71, 70, 70));
    }

    @Test
    void anEvenSlopeTakesAnEvenPattern() {
        // A slope rising a block in six columns: the upper half of each block takes the half step, three in six.
        double rise = 1.0 / 6.0;
        StringBuilder row = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            double h = 70.04 + i * rise;
            row.append(SurfaceSlabs.halfStep(h, h, h + rise, h, h - rise) ? 'h' : 'f');
        }
        assertEquals("fffhhhfffhhh", row.toString());
    }

    @Test
    void steepFacesKeepWholeSteps() {
        assertFalse(SurfaceSlabs.halfStep(70.7, 70.7, 71.8, 70.7, 69.6));
        assertEquals(0, SurfaceSlabs.snowLayers(70.7, 70.7, 71.8, 70.7, 69.6));
        // Just under a block a column still takes one.
        assertTrue(SurfaceSlabs.halfStep(70.7, 70.7, 71.6, 70.7, 69.8));
    }

    @Test
    void nearlyFlatGroundTakesOneOnlyBesideAStep() {
        // A field in the upper half of its blocks: no sheet of slabs.
        assertFalse(SurfaceSlabs.halfStep(70.7, 70.7, 70.71, 70.7, 70.69));
        // The lower side of a one-block step on it does.
        assertTrue(SurfaceSlabs.halfStep(70.97, 70.97, 71.01, 70.97, 70.95));
        // The lower half of a block never does.
        assertFalse(SurfaceSlabs.halfStep(70.3, 70.3, 71.0, 70.3, 70.3));
    }

    @Test
    void snowRisesInEighths() {
        int last = 0;
        for (int i = 0; i < 8; i++) {
            double h = 70.0 + i / 8.0 + 0.01;
            int n = SurfaceSlabs.snowLayers(h, h, h + 0.1, h, h - 0.1);
            assertEquals(i + 1, n);
            assertTrue(n > last);
            last = n;
        }
        // The top of eight layers on one block meets one layer on the next block up.
        assertEquals(8, SurfaceSlabs.snowLayers(70.99, 70.99, 71.09, 70.99, 70.89));
    }

    @Test
    void onlyStructuresOnTheSurfaceStopTheSteps() {
        assertTrue(SurfaceSlabs.onSurface(GenerationStep.Decoration.SURFACE_STRUCTURES));
        assertFalse(SurfaceSlabs.onSurface(GenerationStep.Decoration.UNDERGROUND_STRUCTURES));
        assertFalse(SurfaceSlabs.onSurface(GenerationStep.Decoration.UNDERGROUND_DECORATION));
        assertFalse(SurfaceSlabs.onSurface(GenerationStep.Decoration.STRONGHOLDS));
    }
    @Test
    void waterOverAStepFillsItAndAirOverItDriesIt() {
        SurfaceSlabs.Placed w = SurfaceSlabs.Placed.WATER;
        assertEquals(SurfaceSlabs.Meet.FILL, SurfaceSlabs.meet(w, true, false, false));
        assertEquals(SurfaceSlabs.Meet.NONE, SurfaceSlabs.meet(w, true, false, true));
        assertEquals(SurfaceSlabs.Meet.DRY, SurfaceSlabs.meet(SurfaceSlabs.Placed.AIR, true, false, true));
        assertEquals(SurfaceSlabs.Meet.NONE, SurfaceSlabs.meet(SurfaceSlabs.Placed.AIR, true, false, false));
        assertEquals(SurfaceSlabs.Meet.NONE, SurfaceSlabs.meet(SurfaceSlabs.Placed.OTHER, true, false, true));
    }

    @Test
    void waterBesideAStepOrHeldInAnotherNeverTakesIt() {
        // No slab is washed away any more, nor filled from the side or by a filled step's own water.
        for (SurfaceSlabs.Placed p : SurfaceSlabs.Placed.values()) {
            assertEquals(SurfaceSlabs.Meet.NONE, SurfaceSlabs.meet(p, false, false, false));
            assertEquals(SurfaceSlabs.Meet.NONE, SurfaceSlabs.meet(p, false, false, true));
            assertTrue(SurfaceSlabs.meet(p, true, false, false) != SurfaceSlabs.Meet.WASH);
        }
        assertEquals(SurfaceSlabs.Meet.NONE, SurfaceSlabs.meet(SurfaceSlabs.Placed.HELD_WATER, true, false, false));
    }

    @Test
    void waterStillWashesDeepenedSnow() {
        assertEquals(SurfaceSlabs.Meet.WASH, SurfaceSlabs.meet(SurfaceSlabs.Placed.WATER, false, true, false));
        assertEquals(SurfaceSlabs.Meet.WASH, SurfaceSlabs.meet(SurfaceSlabs.Placed.HELD_WATER, true, true, false));
        assertEquals(SurfaceSlabs.Meet.NONE, SurfaceSlabs.meet(SurfaceSlabs.Placed.AIR, true, true, false));
    }

    @Test
    void aWideBandOfFilledStepsDriesWhole() {
        // Nine columns of stream over a gentle slope: far more steps than one filling takes, all joined at one height.
        java.util.Set<Long> filled = new java.util.HashSet<>();
        for (int x = -10; x < 10; x++) for (int z = -10; z < 10; z++) {
            filled.add(net.minecraft.core.BlockPos.asLong(x, 71, z));
        }
        // Another band a block lower, and one apart from it, are other steps.
        filled.add(net.minecraft.core.BlockPos.asLong(0, 70, 0));
        filled.add(net.minecraft.core.BlockPos.asLong(12, 71, 0));
        long start = net.minecraft.core.BlockPos.asLong(3, 71, 4);
        assertEquals(400, SurfaceSlabs.joined(start, filled::contains, 4096).size());
        assertEquals(50, SurfaceSlabs.joined(start, filled::contains, 50).size());
        assertEquals(0, SurfaceSlabs.joined(net.minecraft.core.BlockPos.asLong(99, 71, 0), filled::contains, 4096).size());
    }

    @Test
    void aFilledStepFillsOnlyDownTheSlope() {
        // Straight down the slope, and slanting with half the steepest fall or more.
        assertTrue(SurfaceSlabs.downhill(70.8, 70.5, 0.3));
        assertTrue(SurfaceSlabs.downhill(70.8, 70.6, 0.3));
        // Along the band across the slope the ground falls a hair a column: no.
        assertFalse(SurfaceSlabs.downhill(70.8, 70.78, 0.3));
        // Never up, nor level.
        assertFalse(SurfaceSlabs.downhill(70.5, 70.8, 0.3));
        assertFalse(SurfaceSlabs.downhill(70.5, 70.5, 0.0));
    }
}
