// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** What a quake makes copies of, and what it takes for water left hanging. */
class QuakeFillTest {

    @BeforeAll
    static void blocks() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void rawOreIsNeverCopied() {
        assertTrue(QuakePlanner.ore(Blocks.RAW_IRON_BLOCK.defaultBlockState()));
        assertFalse(QuakePlanner.ore(Blocks.STONE.defaultBlockState()));
        assertFalse(QuakePlanner.ore(null));
    }

    @Test
    void aWaterloggedStairIsNotWaterLeftHanging() {
        assertTrue(Weathering.onlyWater(Blocks.WATER.defaultBlockState()));
        assertTrue(Weathering.onlyWater(Blocks.KELP_PLANT.defaultBlockState()));
        assertFalse(Weathering.onlyWater(Blocks.OAK_STAIRS.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true)));
        assertFalse(Weathering.openFluid(Blocks.AIR.defaultBlockState()));
    }
}
