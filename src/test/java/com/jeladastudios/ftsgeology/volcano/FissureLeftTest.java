// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a fissure eruption's end leaves for ground that was not loaded: kept, and taken out a chunk at a time. */
class FissureLeftTest {

    private static long chunk(int cx, int cz) {
        return (long) cx << 32 | (cz & 0xFFFFFFFFL);
    }

    private static long column(int x, int z) {
        return (long) x << 32 | (z & 0xFFFFFFFFL);
    }

    @Test
    void takenChunkByChunkAfterAReload() {
        FissureEruptions.Left l = new FissureEruptions.Left(7);
        l.box = new int[]{-40, -40, 40, 40, 60, 80};
        l.cells.add(BlockPos.asLong(-5, 70, -20));
        l.cells.add(BlockPos.asLong(-6, 64, -21));
        l.cells.add(BlockPos.asLong(5, 66, 3));
        l.water.put(column(-3, -18), 99L);
        l.sweep.add(chunk(-1, -2));

        FissureEruptions.Left back = FissureEruptions.Left.load(l.save());
        assertEquals(7, back.id);
        assertArrayEquals(l.box, back.box);
        assertEquals(2, back.chunks().size());
        assertTrue(back.chunks().contains(chunk(-1, -2)));
        assertTrue(back.chunks().contains(chunk(0, 0)));

        // The lowest first, so thin lava finds rock under it.
        assertArrayEquals(new long[]{BlockPos.asLong(-6, 64, -21), BlockPos.asLong(-5, 70, -20)}, back.takeCells(chunk(-1, -2)));
        assertArrayEquals(new long[]{column(-3, -18), 99L}, back.takeWater(chunk(-1, -2)));
        back.sweep.remove(chunk(-1, -2));
        assertFalse(back.isEmpty());
        assertEquals(1, back.takeCells(chunk(0, 0)).length);
        assertTrue(back.isEmpty());
    }
}
