// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The record of the small and middling volcanoes' soil (round 233). */
class VolcanoSoilsTest {

    @Test
    void fullOnTheApronThenFading() {
        assertEquals(1, VolcanoSoils.share(0, 40, 64));
        assertEquals(1, VolcanoSoils.share(40, 40, 64));
        assertEquals(0.5, VolcanoSoils.share(72, 40, 64), 1e-12);
        assertEquals(0, VolcanoSoils.share(104, 40, 64));
        assertEquals(0, VolcanoSoils.share(500, 40, 64));
        assertEquals(0, VolcanoSoils.share(41, 40, 0));
    }

    @Test
    void filedInEverySquareItsSoilReachesAndKeptOnce() {
        VolcanoSoils.Store s = new VolcanoSoils.Store();
        assertTrue(s.add(1000, -300, 60, 64));
        assertFalse(s.add(1000, -300, 90, 64), "the same middle twice");
        int r = 60 + 64;
        // Each corner of the soil's square is filed, and a square past it is not.
        for (int[] at : new int[][]{{1000 - r, -300 - r}, {1000 + r, -300 + r}, {1000, -300}}) {
            int[][] near = s.bySquare.get(ChunkPos.asLong(Math.floorDiv(at[0], VolcanoSoils.SQUARE), Math.floorDiv(at[1], VolcanoSoils.SQUARE)));
            assertNotNull(near);
            assertEquals(1000, near[0][0]);
        }
        assertNull(s.bySquare.get(ChunkPos.asLong(Math.floorDiv(1000 + r + VolcanoSoils.SQUARE, VolcanoSoils.SQUARE),
                Math.floorDiv(-300, VolcanoSoils.SQUARE))));
    }

    @Test
    void savedAndLoadedAlike() {
        VolcanoSoils.Store s = new VolcanoSoils.Store();
        s.add(5, 6, 30, 64);
        s.add(-900, 1200, 140, 64);
        VolcanoSoils.Store back = VolcanoSoils.Store.load(s.save(new CompoundTag()));
        assertEquals(2, back.volcanoes.size());
        assertArrayEquals(new int[]{-900, 1200, 140, 64}, back.volcanoes.get(1));
        assertTrue(back.centres.contains(ChunkPos.asLong(5, 6)));
        assertEquals(s.bySquare.size(), back.bySquare.size());
    }
}
