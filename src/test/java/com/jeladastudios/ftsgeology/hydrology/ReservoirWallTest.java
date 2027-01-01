// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Which wall is a dam already known, and what the reservoirs keep with the world. */
class ReservoirWallTest {

    @Test
    void onlyAWallAgainstTheKnownOneIsTheSameDam() {
        LongOpenHashSet wall = new LongOpenHashSet();
        for (int x = 0; x < 6; x++) wall.add(ChunkPos.asLong(x, -40));
        assertTrue(Reservoirs.touches(wall, 3, -40), "a column of it");
        assertTrue(Reservoirs.touches(wall, 6, -39), "one laid against its end");
        assertFalse(Reservoirs.touches(wall, 3, -30), "a second dam ten blocks down the river is its own");
    }

    @Test
    void waterLeftInGroundNotLoadedIsKept() {
        Reservoirs.Store s = new Reservoirs.Store();
        s.left.add(BlockPos.asLong(-5, 70, 900));
        Reservoirs.Store back = Reservoirs.Store.load(s.save(new CompoundTag()));
        assertEquals(s.left, back.left);
        assertTrue(Reservoirs.Store.load(new CompoundTag()).left.isEmpty(), "a world from before");
    }
}
