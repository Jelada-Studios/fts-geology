// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.block;

import com.jeladastudios.ftsgeology.fluid.RiverWaterFluid;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;

import javax.annotation.Nonnull;
import java.util.function.Supplier;

/**
 * The block of river water. A plain liquid block, carrying the way the river runs and whether the water runs at all
 * ({@link RiverWaterFluid#RUN}) as well as its level: the fluid a liquid block hands out is looked up from the level
 * alone, so the rest has to live on the block and be put back on the fluid here.
 */
public class RiverWaterBlock extends LiquidBlock {

    public RiverWaterBlock(Supplier<? extends FlowingFluid> fluid, Properties properties) {
        super(fluid, properties);
        // A boolean property's first value is true: left to itself the default state would run, and every block the
        // generator lays from it -- the curtains down the steps among them -- would spread as vanilla's water does.
        registerDefaultState(stateDefinition.any().setValue(LEVEL, 0).setValue(RiverWaterFluid.FLOW, 0).setValue(RiverWaterFluid.RUN, false));
    }

    @Override
    protected void createBlockStateDefinition(@Nonnull StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(RiverWaterFluid.FLOW, RiverWaterFluid.RUN);
    }

    /**
     * A bank beside the river opened: the river runs into the gap; plain water came onto the river's surface: it is
     * taken away (see {@code RiverSpill}).
     */
    @Override
    public void neighborChanged(@Nonnull BlockState state, @Nonnull net.minecraft.world.level.Level level, @Nonnull net.minecraft.core.BlockPos pos,
                                @Nonnull Block block, @Nonnull net.minecraft.core.BlockPos from, boolean moving) {
        super.neighborChanged(state, level, pos, block, from, moving);
        if (level instanceof net.minecraft.server.level.ServerLevel server) {
            com.jeladastudios.ftsgeology.hydrology.RiverSpill.consider(server, pos, from);
            com.jeladastudios.ftsgeology.hydrology.RiverSpill.absorb(server, pos, from);
        }
    }

    @Override
    @Nonnull
    public FluidState getFluidState(@Nonnull BlockState state) {
        FluidState f = super.getFluidState(state).setValue(RiverWaterFluid.FLOW, state.getValue(RiverWaterFluid.FLOW));
        return f.hasProperty(RiverWaterFluid.RUN) ? f.setValue(RiverWaterFluid.RUN, state.getValue(RiverWaterFluid.RUN)) : f;
    }
}
