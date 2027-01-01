// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.block;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The dirt slab (ModBlocks.DIRT_SLAB): a half step of bare dirt, the step a lava flow's scorched edge loosens back to
 * as its coarse dirt slab weathers (round 402). The grass round it creeps back over it as it does over a dirt block:
 * now and then, in the light, a grass block or a grass slab near it (a block to the side, from one under to three
 * over, the grass block's own reach turned round) turns it to a grass slab, of the same half and with the same water.
 * Not in the dirt tag, as the grass slab is not: a half step is no ground the game's own dirt rules know.
 */
public class DirtSlabBlock extends SlabBlock {

    /** The light the dirt slab needs over it for grass to take it, the grass block's own. */
    static final int LIGHT = 9;

    public DirtSlabBlock(Properties properties) {
        super(properties);
    }

    @Override
    public boolean isRandomlyTicking(BlockState state) {
        return true;
    }

    @Override
    public void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!level.isAreaLoaded(pos, 3)) return;
        BlockPos up = pos.above();
        if (state.getValue(TYPE) == net.minecraft.world.level.block.state.properties.SlabType.DOUBLE
                && level.getBlockState(up).isSolidRender(level, up)) return;
        if (level.getMaxLocalRawBrightness(up) < LIGHT) return;
        // Nor in a drought, as the grass block's own spreading (GrassSpreadMixin).
        if (com.jeladastudios.ftsgeology.hydrology.SoilWater.parched(level, pos)) return;
        BlockPos from = pos.offset(random.nextInt(3) - 1, random.nextInt(5) - 1, random.nextInt(3) - 1);
        BlockState g = level.getBlockState(from);
        if (!(g.is(Blocks.GRASS_BLOCK) || g.is(ModBlocks.GRASS_SLAB.get()))) return;
        level.setBlock(pos, ModBlocks.GRASS_SLAB.get().defaultBlockState().setValue(TYPE, state.getValue(TYPE))
                .setValue(WATERLOGGED, state.getValue(WATERLOGGED)), 3);
    }
}
