// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlantsBackTest {

    @BeforeAll
    static void boot() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void whatIsRememberedOfABlock() {
        BlockState tall = Blocks.TALL_SEAGRASS.defaultBlockState();
        assertEquals(PlantsBack.LILY, PlantsBack.kindOf(Blocks.WATER.defaultBlockState(), true));
        assertEquals(PlantsBack.LILY | PlantsBack.GRASS, PlantsBack.kindOf(Blocks.SEAGRASS.defaultBlockState(), true));
        assertEquals(PlantsBack.TALL, PlantsBack.kindOf(tall.setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER), false));
        assertEquals(0, PlantsBack.kindOf(tall.setValue(DoublePlantBlock.HALF, DoubleBlockHalf.LOWER), false));
        assertEquals(0, PlantsBack.kindOf(Blocks.KELP.defaultBlockState(), false));
        assertEquals(0, PlantsBack.kindOf(Blocks.OAK_FENCE.defaultBlockState(), false));
    }

    @Test
    void theRecordIsKeptWithTheWorldAndAnOldOneLoads() {
        long a = BlockPos.asLong(-5, 79, 33), b = BlockPos.asLong(-6, 79, 33);
        LakeDrying.LeftDry r = new LakeDrying.LeftDry();
        PlantsBack.remember(r, a, PlantsBack.LILY);
        PlantsBack.remember(r, b, (byte) 0);
        assertTrue(r.isDirty());
        LakeDrying.LeftDry back = LakeDrying.LeftDry.load(r.save(new CompoundTag()));
        assertEquals(PlantsBack.LILY, back.plants.at(a));
        assertEquals(0, back.plants.at(b));
        assertTrue(back.plants.any(-1, 2));
        back.plants.remove(a);
        assertFalse(back.plants.any(-1, 2));
        CompoundTag old = new CompoundTag();
        old.putLongArray("Dry", new long[]{a});
        LakeDrying.LeftDry before = LakeDrying.LeftDry.load(old);
        assertTrue(before.has(a));
        assertFalse(before.plants.any(-1, 2));
    }

    @Test
    void theyComeBackOverSomeDays() {
        int n = 0, one = 0, two = 0, all = 0;
        for (int x = 0; x < 40; x++) {
            for (int z = 0; z < 40; z++) {
                long p = BlockPos.asLong(x, 79, z);
                assertFalse(PlantsBack.due(p, 11999));
                n++;
                if (PlantsBack.due(p, 36000)) one++;
                if (PlantsBack.due(p, 54000)) two++;
                if (PlantsBack.due(p, 96000)) all++;
            }
        }
        assertEquals(n, all);
        assertEquals(1 / 3.5, one / (double) n, 0.05);
        assertEquals(0.5, two / (double) n, 0.05);
    }

    @Test
    void aSecondPlantOfAPlaceIsAdded() {
        long a = BlockPos.asLong(3, 79, 4);
        LakeDrying.LeftDry r = new LakeDrying.LeftDry();
        PlantsBack.remember(r, a, PlantsBack.LILY);
        PlantsBack.remember(r, a, PlantsBack.GRASS);
        assertEquals(PlantsBack.LILY | PlantsBack.GRASS, r.plants.at(a));
    }

    @Test
    void aLilyLiesOnStillWaterAndItsPlants() {
        BlockState water = Blocks.WATER.defaultBlockState();
        assertTrue(LakeDrying.bearsLily(water));
        assertTrue(LakeDrying.bearsLily(Blocks.SEAGRASS.defaultBlockState()));
        assertTrue(LakeDrying.bearsLily(Blocks.TALL_SEAGRASS.defaultBlockState()));
        assertFalse(LakeDrying.bearsLily(water.setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, 3)));
        assertFalse(LakeDrying.bearsLily(Blocks.DIRT.defaultBlockState()));
        assertFalse(LakeDrying.bearsLily(Blocks.AIR.defaultBlockState()));
        // The lily come down stands in the layer that went, and is not taken for a plant left in it.
        assertNull(LakeDrying.lowered(Blocks.LILY_PAD.defaultBlockState(), true, false));
        // A lily whose water is the river's own is remembered though nothing in that water is.
        assertEquals(PlantsBack.LILY, PlantsBack.kindOf(null, true));
    }
}
