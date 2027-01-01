// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LakeDryingTest {

    @BeforeAll
    static void boot() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void waterloggedBlocksAreLeftDry() {
        BlockState fence = Blocks.OAK_FENCE.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true);
        BlockState d = LakeDrying.dried(fence);
        assertTrue(d.is(Blocks.OAK_FENCE));
        assertFalse(d.getValue(BlockStateProperties.WATERLOGGED));
        assertTrue(d.getFluidState().isEmpty());

        BlockState slab = Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP)
                .setValue(BlockStateProperties.WATERLOGGED, true);
        BlockState ds = LakeDrying.dried(slab);
        assertTrue(ds.is(Blocks.STONE_SLAB));
        assertEquals(SlabType.TOP, ds.getValue(SlabBlock.TYPE));
        assertFalse(ds.getValue(BlockStateProperties.WATERLOGGED));
    }

    @Test
    void seaPickleStaysDry() {
        BlockState pickle = Blocks.SEA_PICKLE.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true);
        BlockState d = LakeDrying.dried(pickle);
        assertTrue(d.is(Blocks.SEA_PICKLE));
        assertFalse(d.getValue(BlockStateProperties.WATERLOGGED));
    }

    @Test
    void underwaterPlantsGo() {
        assertTrue(LakeDrying.dried(Blocks.SEAGRASS.defaultBlockState()).isAir());
        assertTrue(LakeDrying.dried(Blocks.KELP.defaultBlockState()).isAir());
        assertTrue(LakeDrying.dried(Blocks.KELP_PLANT.defaultBlockState()).isAir());
        assertTrue(LakeDrying.dried(Blocks.TALL_SEAGRASS.defaultBlockState()
                .setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER)).isAir());
        assertTrue(LakeDrying.dried(Blocks.TALL_SEAGRASS.defaultBlockState()
                .setValue(DoublePlantBlock.HALF, DoubleBlockHalf.LOWER)).isAir());
        assertTrue(LakeDrying.dried(Blocks.LILY_PAD.defaultBlockState()).isAir());
    }

    @Test
    void dryAndOtherBlocksAreLeft() {
        assertNull(LakeDrying.dried(Blocks.OAK_FENCE.defaultBlockState()));
        assertNull(LakeDrying.dried(Blocks.AIR.defaultBlockState()));
        assertNull(LakeDrying.dried(Blocks.STONE.defaultBlockState()));
        assertNull(LakeDrying.dried(Blocks.WATER.defaultBlockState()));
        assertNull(LakeDrying.dried(Blocks.ICE.defaultBlockState()));
    }

    @Test
    void driedBlocksAreWettedAgain() {
        BlockState fence = Blocks.OAK_FENCE.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true);
        BlockState back = LakeDrying.wetAgain(LakeDrying.dried(fence));
        assertEquals(fence, back);
        BlockState slab = Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        BlockState ws = LakeDrying.wetAgain(slab);
        assertEquals(SlabType.BOTTOM, ws.getValue(SlabBlock.TYPE));
        // The state's fluid is cached only once the registries are frozen, which a unit test never does: the flag is
        // what is checked here.
        assertTrue(ws.getValue(BlockStateProperties.WATERLOGGED));
    }

    @Test
    void onlyDryWaterloggablesAreWetted() {
        assertNull(LakeDrying.wetAgain(Blocks.OAK_FENCE.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true)));
        assertNull(LakeDrying.wetAgain(Blocks.AIR.defaultBlockState()));
        assertNull(LakeDrying.wetAgain(Blocks.STONE.defaultBlockState()));
        assertNull(LakeDrying.wetAgain(Blocks.WATER.defaultBlockState()));
        assertNull(LakeDrying.wetAgain(Blocks.SEAGRASS.defaultBlockState()));
    }

    @Test
    void doubleSlabsTakeNoWater() {
        assertNull(LakeDrying.wetAgain(Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.DOUBLE)));
    }

    @Test
    void theRecordKeepsWhatTheLakesLeftDry() {
        LakeDrying.LeftDry r = new LakeDrying.LeftDry();
        long a = net.minecraft.core.BlockPos.asLong(-5, 70, 33), b = net.minecraft.core.BlockPos.asLong(-6, 70, 33);
        assertFalse(r.any(-1, 2));
        r.add(a);
        r.add(b);
        assertTrue(r.isDirty());
        assertTrue(r.any(-1, 2));
        assertFalse(r.any(0, 2));
        LakeDrying.LeftDry back = LakeDrying.LeftDry.load(r.save(new net.minecraft.nbt.CompoundTag()));
        assertFalse(back.isDirty());
        assertTrue(back.has(a));
        // The block over it was never dried.
        assertFalse(back.has(net.minecraft.core.BlockPos.asLong(-5, 71, 33)));
        back.remove(a);
        assertFalse(back.has(a));
        assertTrue(back.any(-1, 2));
        back.remove(b);
        assertFalse(back.any(-1, 2));
        assertTrue(back.isDirty());
    }

    @Test
    void treesKeepTheirOwnWater() {
        BlockState wetLeaves = Blocks.MANGROVE_LEAVES.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true);
        assertNull(LakeDrying.dried(wetLeaves));
        assertNull(LakeDrying.wetAgain(Blocks.OAK_LEAVES.defaultBlockState()));
        assertNull(LakeDrying.wetAgain(Blocks.MANGROVE_ROOTS.defaultBlockState()));
        assertNull(LakeDrying.dried(Blocks.MANGROVE_ROOTS.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true)));
    }

    @Test
    void wettedFiresGoOut() {
        BlockState fire = LakeDrying.wetAgain(Blocks.CAMPFIRE.defaultBlockState().setValue(BlockStateProperties.LIT, true)
                .setValue(BlockStateProperties.WATERLOGGED, false));
        assertTrue(fire.getValue(BlockStateProperties.WATERLOGGED));
        assertFalse(fire.getValue(BlockStateProperties.LIT));
        BlockState candle = LakeDrying.wetAgain(Blocks.CANDLE.defaultBlockState().setValue(BlockStateProperties.LIT, true));
        assertTrue(candle.getValue(BlockStateProperties.WATERLOGGED));
        assertFalse(candle.getValue(BlockStateProperties.LIT));
    }

    @Test
    void aLilysWaterGoesWithIt() {
        BlockState water = Blocks.WATER.defaultBlockState();
        for (boolean lake : new boolean[]{true, false}) {
            assertTrue(LakeDrying.lowered(water, lake, true).isAir());
            // Plain water with no lily on it may be a player's.
            assertNull(LakeDrying.lowered(water, lake, false));
            assertTrue(LakeDrying.lowered(Blocks.SEAGRASS.defaultBlockState(), lake, false).isAir());
            assertTrue(LakeDrying.lowered(Blocks.KELP.defaultBlockState(), lake, false).isAir());
            assertNull(LakeDrying.lowered(Blocks.STONE.defaultBlockState(), lake, true));
        }
        assertTrue(LakeDrying.lily(Blocks.LILY_PAD.defaultBlockState()));
        assertFalse(LakeDrying.lily(water));
    }

    @Test
    void aLowRiverLeavesWaterloggedBlocks() {
        BlockState fence = Blocks.OAK_FENCE.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true);
        assertNull(LakeDrying.lowered(fence, false, false));
        assertFalse(LakeDrying.lowered(fence, true, false).getValue(BlockStateProperties.WATERLOGGED));
    }
}
