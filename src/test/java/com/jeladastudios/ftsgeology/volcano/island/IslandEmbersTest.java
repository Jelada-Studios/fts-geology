// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.block.MoltenLavaBlock;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.testworld.FakeLevel;
import com.jeladastudios.ftsgeology.testworld.TestBoot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;

import static org.junit.jupiter.api.Assertions.*;

/** Round 422: lava a closed world left on an island, its flow gone, goes cold from its edges in and none stays. */
@ExtendWith(TestBoot.class)
class IslandEmbersTest {

    @TempDir
    File dir;

    private final BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();

    private static int molten(FakeLevel l) {
        return l.count(s -> s.is(ModBlocks.MOLTEN_LAVA.get()));
    }

    /** Ground at 70 with a pool of radius 12 on it, two blocks deep, the upper one five eighths. */
    private FakeLevel pool() {
        FakeLevel l = FakeLevel.make(dir, Blocks.STONE.defaultBlockState(), (x, z) -> 70);
        BlockState lava = ModBlocks.MOLTEN_LAVA.get().defaultBlockState();
        for (int x = -12; x <= 12; x++) for (int z = -12; z <= 12; z++) {
            if (x * x + z * z > 144) continue;
            l.put(x, 71, z, lava.setValue(MoltenLavaBlock.LAYERS, 8));
            l.put(x, 72, z, lava.setValue(MoltenLavaBlock.LAYERS, 5));
        }
        return l;
    }

    private static SeaIsland island() {
        return new SeaIsland(1, IslandShape.plan(5L, 0, 0, 12, 10));
    }

    private int run(FakeLevel l, IslandEmbers e, SeaIsland i, int most, boolean hurry) {
        int n = 0;
        while (n < most && !e.tick(l, i, m, 6, 6000, hurry)) n++;
        return n;
    }

    @Test
    void itGoesColdFromTheEdgesInAndNoneIsLeft() {
        FakeLevel l = pool();
        SeaIsland i = island();
        IslandEmbers e = new IslandEmbers();
        int all = molten(l);
        assertTrue(all > 800);
        // Looking for it changes nothing.
        int half = (int) i.foot(), looks = (2 * half + 1) * (2 * half + 1) / 400;
        run(l, e, i, looks, false);
        assertEquals(all, molten(l));
        // A top that sets by itself in between leaves nothing molten under it.
        l.put(1, 72, 1, ModBlocks.BASALT_LAYER.get().defaultBlockState());
        // Half of the thousand ticks its six thousand are at this pace.
        run(l, e, i, 500, false);
        assertEquals(all / 2.0, molten(l), 0.1 * all);
        assertTrue(l.getBlockState(new BlockPos(0, 72, 0)).is(ModBlocks.MOLTEN_LAVA.get()));
        assertFalse(l.getBlockState(new BlockPos(12, 72, 0)).is(ModBlocks.MOLTEN_LAVA.get()));
        assertTrue(l.getBlockState(new BlockPos(12, 72, 0)).is(ModBlocks.BASALT_LAYER.get()));
        assertTrue(l.getBlockState(new BlockPos(12, 71, 0)).is(ModBlocks.COOLING_LAVA_CRUST.get()));
        int n = run(l, e, i, 2000, false);
        assertTrue(n < 700, "ticks " + n);
        assertEquals(0, molten(l));
    }

    @Test
    void groundNotInMemoryIsWaitedForAndHurryIsQuick() {
        FakeLevel l = pool();
        SeaIsland i = island();
        IslandEmbers e = new IslandEmbers();
        l.unloaded.add(ChunkPos.asLong(0, 0));
        assertEquals(3000, run(l, e, i, 3000, false));
        assertTrue(molten(l) > 0);
        l.unloaded.clear();
        assertTrue(run(l, e, i, 400, true) < 200);
        assertEquals(0, molten(l));
    }

    @Test
    void buriedLavaSetsAtOnceAndACleanIslandIsDone() {
        FakeLevel l = FakeLevel.make(dir, Blocks.STONE.defaultBlockState(), (x, z) -> 70);
        l.put(3, 64, 3, ModBlocks.MOLTEN_LAVA.get().defaultBlockState().setValue(MoltenLavaBlock.LAYERS, 8));
        assertTrue(run(l, new IslandEmbers(), island(), 2000, false) < 2000);
        assertEquals(0, molten(l));
    }
}
