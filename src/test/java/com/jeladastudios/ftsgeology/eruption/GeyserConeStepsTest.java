// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.eruption;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.testworld.FakeLevel;
import com.jeladastudios.ftsgeology.testworld.TestBoot;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The land's own half steps round a geyser whose cone grows: only those it lays a block in place of go. */
@ExtendWith(TestBoot.class)
class GeyserConeStepsTest {

    private static final int BASE = 80, MAGNITUDE = 8, R = 14;

    @TempDir
    File dir;

    private FakeLevel l;

    /** Every column of the land with a half step on it: of grass on one side, of sinter crust on the other. */
    @BeforeEach
    void steppedLand() throws ReflectiveOperationException {
        // Round cones: the drawn-out ones are shaped by the generator's ground, and there is none here.
        Method without = WorldgenRevision.class.getDeclaredMethod("setForTests", int.class, int[].class);
        without.setAccessible(true);
        without.invoke(null, WorldgenRevision.CURRENT, new int[]{WorldgenRevision.CONE_SHAPES});
        // A slope from six blocks over the cone's ground to six under it.
        l = FakeLevel.make(dir, Blocks.DIRT.defaultBlockState(), (x, z) -> BASE - Math.max(-6, Math.min(6, x)));
        l.handsOutChunks = true;
        for (int x = -R; x <= R; x++) {
            for (int z = -R; z <= R; z++) {
                int g = BASE - Math.max(-6, Math.min(6, x));
                if (z > 0) l.put(x, g, z, ModBlocks.SINTER_CRUST.get().defaultBlockState());
                l.put(x, g + 1, z, (z > 0 ? ModBlocks.SINTER_CRUST_SLAB : ModBlocks.GRASS_SLAB).get().defaultBlockState());
            }
        }
    }

    @AfterEach
    void theRevisionBack() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    private static boolean step(BlockState s) {
        return s.is(ModBlocks.SINTER_CRUST_SLAB.get()) || s.is(ModBlocks.GRASS_SLAB.get());
    }

    private static boolean cone(BlockState s) {
        Block b = s.getBlock();
        return b == ModBlocks.SINTER.get() || b == ModBlocks.SINTER_SLAB.get();
    }

    @Test
    void aStepGoesOnlyWhereTheConeLaysABlock() {
        int laid = 0;
        for (int i = 0; i < 6; i++) laid += GeyserCone.grow(l, 0, 0, BASE, BASE + 4, MAGNITUDE);
        assertTrue(laid > 20, "the cone grew: " + laid);
        int kept = 0;
        for (int x = -R; x <= R; x++) {
            for (int z = -R; z <= R; z++) {
                BlockState s = l.getBlockState(new BlockPos(x, BASE - Math.max(-6, Math.min(6, x)) + 1, z));
                assertTrue(step(s) || cone(s), "bare at " + x + " " + z + ": " + s);
                if (step(s)) kept++;
            }
        }
        assertTrue(kept > R * R, "the land beyond the cone keeps its steps: " + kept);
    }

    @Test
    void aFullGrownConeTakesNothingMore() {
        for (int i = 0; i < 12; i++) GeyserCone.grow(l, 0, 0, BASE, BASE + 4, MAGNITUDE);
        long before = l.print();
        assertEquals(0, GeyserCone.grow(l, 0, 0, BASE, BASE + 4, MAGNITUDE));
        assertEquals(before, l.print());
        assertFalse(l.count(s -> s.is(ModBlocks.GRASS_SLAB.get())) == 0);
    }
}
