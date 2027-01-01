// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The chunks marked done, by dimension. */
class RetrogenMarksTest {

    @Test
    void oneDimensionsChunksAreNotAnothers() {
        RetrogenHandler.Marks m = new RetrogenHandler.Marks();
        long at = ChunkPos.asLong(-3, 12);
        m.add(new RetrogenHandler.Key("overworld", at));
        assertTrue(m.contains(new RetrogenHandler.Key("overworld", at)));
        assertFalse(m.contains(new RetrogenHandler.Key("nether", at)));
        assertFalse(m.contains(new RetrogenHandler.Key("overworld", at + 1)));
        m.add(new RetrogenHandler.Key("nether", at));
        m.remove(new RetrogenHandler.Key("nether", at));
        m.remove(new RetrogenHandler.Key("end", at));
        assertFalse(m.contains(new RetrogenHandler.Key("nether", at)));
        assertTrue(m.contains(new RetrogenHandler.Key("overworld", at)));
        m.clear();
        assertFalse(m.contains(new RetrogenHandler.Key("overworld", at)));
    }

    /** The load event of a half-made chunk names no level: its stamps go to the world it was read into all the same. */
    @Test
    void aHalfMadeChunkIsFiledUnderItsWorld() throws Exception {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        java.lang.reflect.Field u = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        u.setAccessible(true);
        Object world = ((sun.misc.Unsafe) u.get(null)).allocateInstance(net.minecraft.server.level.ServerLevel.class);
        java.lang.reflect.Field d = net.minecraft.world.level.Level.class.getDeclaredField("dimension");
        d.setAccessible(true);
        d.set(world, net.minecraft.world.level.Level.OVERWORLD);
        RetrogenHandler.Key saved = RetrogenHandler.key(world, null, 5L), loaded = RetrogenHandler.key(null, world, 5L);
        assertEquals(saved, loaded);
        assertEquals("unknown", RetrogenHandler.key(null, null, 5L).dimension());
    }

    @Test
    void aPartThatFailsLeavesTheRest() {
        int[] done = new int[1];
        RetrogenHandler.part(new ChunkPos(0, 0), "first", () -> { throw new IllegalStateException("another mod's"); });
        RetrogenHandler.part(new ChunkPos(0, 0), "second", () -> done[0]++);
        assertEquals(1, done[0]);
    }
}
