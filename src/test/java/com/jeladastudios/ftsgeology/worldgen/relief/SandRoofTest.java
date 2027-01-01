// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import net.minecraft.world.level.chunk.CarvingMask;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The sand the cave carver leaves whole over its tunnels (SAND_ROOFS, round 406). */
class SandRoofTest {

    @Test
    void aCaveKeepsUnderTheRoofAndACanyonIsLetThrough() {
        int[] from = new int[256];
        java.util.Arrays.fill(from, Integer.MAX_VALUE);
        from[3 * 16 + 7] = 75 - ReliefChunkGenerator.SAND_ROOF + 1;
        CarvingMask mask = new CarvingMask(384, -64);
        mask.setAdditionalMask(ReliefChunkGenerator.roofMask(from));
        assertTrue(mask.get(3, 75, 7));
        assertTrue(mask.get(3, 70, 7));
        assertFalse(mask.get(3, 69, 7));
        assertFalse(mask.get(7, 75, 3));
        // What the caves were kept out of is not taken for carved when a canyon asks after them.
        mask.setAdditionalMask((x, y, z) -> false);
        assertFalse(mask.get(3, 75, 7));
        mask.set(3, 75, 7);
        assertTrue(mask.get(3, 75, 7));
    }

    /** A canyon's lowest open block in the sand's roof is where its column opens from; none, and the column stays. */
    @Test
    void aCanyonsGapIsFoundFromBelow() {
        assertEquals(74, ReliefChunkGenerator.lowestGap(y -> y == 74 || y > 76, 70, 80));
        assertEquals(70, ReliefChunkGenerator.lowestGap(y -> y < 72, 70, 80));
        assertEquals(Integer.MAX_VALUE, ReliefChunkGenerator.lowestGap(y -> y < 70, 70, 80));
    }
}
