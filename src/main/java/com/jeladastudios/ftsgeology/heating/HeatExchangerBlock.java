package com.jeladastudios.ftsgeology.heating;

import com.jeladastudios.ftsgeology.registry.ModBlockEntities;
import com.jeladastudios.ftsgeology.registry.ModSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * A heat exchanger (round 277): a copper drum set against a geothermal source -- in a hot spring's floor beside its
 * warm bed, on a geyser's vent, against a steam vent or a mud pot, or on a well of casing down to a hot reservoir --
 * that takes the heat off it and sends it through copper heat pipe to radiators; see {@link HeatExchangerBlockEntity}.
 * Lit while it takes heat. Right-click reads what it stands on, how much it gives and where it goes.
 */
public class HeatExchangerBlock extends BaseEntityBlock {

    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    public static final com.mojang.serialization.MapCodec<HeatExchangerBlock> CODEC = simpleCodec(HeatExchangerBlock::new);

    @Override
    protected com.mojang.serialization.MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    public HeatExchangerBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(LIT, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(LIT);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new HeatExchangerBlockEntity(pos, state);
    }

    /** Drawn as its model: a block entity's block is drawn by nothing otherwise. */
    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return createTickerHelper(type, ModBlockEntities.HEAT_EXCHANGER.get(), HeatExchangerBlockEntity::serverTick);
    }

    /** Reads out what it draws on and serves; with a block in hand the click places it instead, as against any block. */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (stack.getItem() instanceof BlockItem) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level instanceof ServerLevel)) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof HeatExchangerBlockEntity be)) return InteractionResult.PASS;
        for (Component c : be.report()) player.sendSystemMessage(c);
        return InteractionResult.CONSUME;
    }

    /** Set down: another exchanger whose pipe runs past here walks it again, since it no longer reaches beyond. */
    @Override
    @SuppressWarnings("deprecation")
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (!old.is(this) && level instanceof ServerLevel server) HeatNetwork.changed(server, pos);
    }

    /** Broken (not unloaded, not a change of its own state): its radiators go cold at once. */
    @Override
    @SuppressWarnings("deprecation")
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (!state.is(now.getBlock()) && level instanceof ServerLevel server) {
            if (level.getBlockEntity(pos) instanceof HeatExchangerBlockEntity be) be.broken(server);
            HeatNetwork.changed(server, pos);
        }
        super.onRemove(state, level, pos, now, moving);
    }

    /** A little steam off its top and a quiet hiss while it takes heat, as a steam vent but less. */
    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!state.getValue(LIT)) return;
        if (random.nextInt(4) == 0 && level.getBlockState(pos.above()).isAir()) {
            level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, pos.getX() + 0.3 + random.nextDouble() * 0.4,
                    pos.getY() + 1.02, pos.getZ() + 0.3 + random.nextDouble() * 0.4, 0.0, 0.015 + random.nextDouble() * 0.01, 0.0);
        } else if (random.nextInt(4) == 0) {
            Direction side = Direction.Plane.HORIZONTAL.getRandomDirection(random);
            if (level.getBlockState(pos.relative(side)).isAir()) {
                level.addParticle(ParticleTypes.CLOUD, pos.getX() + 0.5 + side.getStepX() * 0.55,
                        pos.getY() + 0.7, pos.getZ() + 0.5 + side.getStepZ() * 0.55,
                        side.getStepX() * 0.01, 0.02, side.getStepZ() * 0.01);
            }
        }
        if (random.nextInt(10) == 0) {
            level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.8, pos.getZ() + 0.5, ModSounds.FUMAROLE_HISS.get(),
                    SoundSource.BLOCKS, 0.06f, 1.4f + random.nextFloat() * 0.3f, false);
        }
    }
}
