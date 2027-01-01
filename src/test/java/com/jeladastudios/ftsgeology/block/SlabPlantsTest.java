// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.block;

import net.minecraft.world.level.block.state.properties.SlabType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How far a plant on the grass slab is drawn down, and the ground bone meal walks over. */
class SlabPlantsTest {

    @Test
    void aPlantOnTheSlabGoesDownHalfABlock() {
        assertEquals(-0.5, SlabPlants.drop(false, true, false));
        assertEquals(0.0, SlabPlants.drop(false, false, true));
    }

    @Test
    void theUpperHalfFollowsTheSlabUnderItsLowerHalf() {
        assertEquals(-0.5, SlabPlants.drop(true, false, true));
        assertEquals(0.0, SlabPlants.drop(true, true, false));
    }

    @Test
    void elsewhereNothingMoves() {
        assertEquals(0.0, SlabPlants.drop(false, false, false));
        assertEquals(0.0, SlabPlants.drop(true, false, false));
    }

    @Test
    void onlyTheLowerSlabLetsThePlantDown() {
        assertTrue(SlabPlants.halfDown(SlabType.BOTTOM));
        assertFalse(SlabPlants.halfDown(SlabType.TOP));
        assertFalse(SlabPlants.halfDown(SlabType.DOUBLE));
        for (SlabType half : SlabType.values()) {
            double down = half == SlabType.BOTTOM ? -0.5 : 0.0;
            assertEquals(down, SlabPlants.drop(false, SlabPlants.halfDown(half), false));
            assertEquals(down, SlabPlants.drop(true, false, SlabPlants.halfDown(half)));
        }
    }

    @Test
    void boneMealWalksOverGrassBlocksAndGrassSlabs() {
        assertTrue(SlabPlants.grassGround(true, false));
        assertTrue(SlabPlants.grassGround(false, true));
    }

    @Test
    void otherGroundStopsTheWalk() {
        assertFalse(SlabPlants.grassGround(false, false));
    }
}
