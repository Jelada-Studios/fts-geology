// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What is kept of where ash fell and how far it is washed off again ({@link AshFall}). */
class AshFallTest {

    @Test
    void keptWithTheWorldAndAbsentInAnOldOne() {
        AshFall.Store s = new AshFall.Store();
        s.at.put(ChunkPos.asLong(-3, 4), 5000L);
        s.wash.put(ChunkPos.asLong(-12, 17), new long[]{5000, 11000});
        s.wash.put(ChunkPos.asLong(-11, 16), new long[]{5000, Long.MAX_VALUE});
        CompoundTag tag = s.save(new CompoundTag());
        AshFall.Store back = AshFall.Store.load(tag);
        assertEquals(5000, back.at.get(ChunkPos.asLong(-3, 4)));
        assertArrayEquals(new long[]{5000, 11000}, back.wash.get(ChunkPos.asLong(-12, 17)));
        assertArrayEquals(new long[]{5000, Long.MAX_VALUE}, back.wash.get(ChunkPos.asLong(-11, 16)));
        tag.remove("WashAt");
        tag.remove("Wash");
        AshFall.Store old = AshFall.Store.load(tag);
        assertTrue(old.wash.isEmpty() && old.at.size() == 1);
    }

    @Test
    void theOldestSquaresGoWithTheirChunks() {
        AshFall.Store s = new AshFall.Store();
        for (int i = 0; i < 8; i++) {
            s.at.put(ChunkPos.asLong(i - 4, 2), i);
            s.wash.put(ChunkPos.asLong((i - 4) * 4 + 3, 8), new long[]{i, i});
        }
        s.trim();
        assertEquals(5, s.at.size());
        assertEquals(5, s.wash.size());
        assertTrue(s.wash.containsKey(ChunkPos.asLong(15, 8)));
    }
}
