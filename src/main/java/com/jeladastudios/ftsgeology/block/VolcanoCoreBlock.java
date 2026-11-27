package com.jeladastudios.ftsgeology.block;

import com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity;
import com.jeladastudios.ftsgeology.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** Technical block driving a volcano's eruption cycle (see {@link VolcanoCoreBlockEntity}). */
public class VolcanoCoreBlock extends BaseEntityBlock {
    public static final com.mojang.serialization.MapCodec<VolcanoCoreBlock> CODEC = simpleCodec(VolcanoCoreBlock::new);

    @Override
    protected com.mojang.serialization.MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }


    public VolcanoCoreBlock(Properties props) {
        super(props);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new VolcanoCoreBlockEntity(pos, state);
    }

    /** A core taken out (mined, built over, its volcano finished elsewhere): its far clock goes with it (FarPlinian). */
    @Override
    @SuppressWarnings("deprecation")
    public void onRemove(BlockState state, net.minecraft.world.level.Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.is(newState.getBlock()) && level instanceof net.minecraft.server.level.ServerLevel server) {
            com.jeladastudios.ftsgeology.volcano.FarPlinian.forget(server, pos);
        }
        super.onRemove(state, level, pos, newState, moved);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                  BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return createTickerHelper(type, ModBlockEntities.VOLCANO_CORE.get(),
                (l, p, st, be) -> {
                    long t0 = System.nanoTime();
                    VolcanoCoreBlockEntity.serverTick(l, p, st, be);
                    com.jeladastudios.ftsgeology.util.ServerReport.add(com.jeladastudios.ftsgeology.util.ServerReport.Part.VOLCANOES, t0);
                });
    }
}
