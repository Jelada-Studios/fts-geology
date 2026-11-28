package com.jeladastudios.ftsgeology.heating;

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
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A radiator (round 277): a cast-iron cabinet of fins that gives off the heat a heat exchanger sends it through copper
 * pipe. It is a whole block, so it closes a wall like any other, and takes pipe on its back, sides, top and bottom; its
 * front, where the fins are, faces whoever set it down. Radiators side by side pass the heat on, as a bank of them.
 *
 * <p>It has no block entity. The exchanger feeding it sets {@link #LIT} and writes it in the
 * {@link RadiatorIndex}; a hot radiator gives a faint steam off its fins and a quiet tick and hiss. Its random tick
 * (only while lit) turns it cold again once no exchanger has said it is hot for a while: the exchanger was broken, its
 * source went cold, or its chunk is no longer loaded. Right-click tells where its heat comes from.</p>
 */
public class RadiatorBlock extends Block {

    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty LIT = BlockStateProperties.LIT;
    /** What a radiator's state is written with: the client told, no neighbour, no shape updates (only LIT changes). */
    static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    public RadiatorBlock(Properties props) {
        super(props);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(LIT, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(FACING, LIT);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    @SuppressWarnings("deprecation")
    public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    @SuppressWarnings("deprecation")
    public BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    public boolean isRandomlyTicking(BlockState state) {
        return state.getValue(LIT);
    }

    /** Cold again once no exchanger keeps it hot: nothing in the index for it. One map lookup. */
    @Override
    @SuppressWarnings("deprecation")
    public void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (state.getValue(LIT) && RadiatorIndex.heat(level, pos) == 0) {
            level.setBlock(pos, state.setValue(LIT, false), FLAGS);
        }
    }

    /** Says where its heat comes from; with a block in hand the click places it instead, as against any block. */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (stack.getItem() instanceof BlockItem) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(level instanceof ServerLevel server)) return InteractionResult.SUCCESS;
        int heat = RadiatorIndex.heat(server, pos);
        long owner = RadiatorIndex.owner(server, pos);
        if (heat == 0 || owner == RadiatorIndex.NOBODY) {
            player.sendSystemMessage(Component.translatable("message.fts_geology.heating.radiator.cold"));
        } else {
            BlockPos o = BlockPos.of(owner);
            player.sendSystemMessage(Component.translatable(heat >= 2
                            ? "message.fts_geology.heating.radiator.ample" : "message.fts_geology.heating.radiator.hot",
                    o.getX(), o.getY(), o.getZ()));
        }
        return InteractionResult.CONSUME;
    }

    /**
     * Put down: the exchangers reaching here walk their pipe again. Not for a change of its own state, but for a turn
     * (a wrench, a structure set down turned), since which way it faces decides which faces take pipe.
     */
    @Override
    @SuppressWarnings("deprecation")
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        boolean turned = old.is(this) && old.getValue(FACING) != state.getValue(FACING);
        if ((!old.is(this) || turned) && level instanceof ServerLevel server) HeatNetwork.changed(server, pos);
    }

    /** Taken up: the same, and it leaves the index at once. */
    @Override
    @SuppressWarnings("deprecation")
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (!state.is(now.getBlock()) && level instanceof ServerLevel server) {
            RadiatorIndex.removeAny(server, pos);
            HeatNetwork.changed(server, pos);
        }
        super.onRemove(state, level, pos, now, moving);
    }

    /** A faint steam off the fins and now and then a quiet tick and hiss, drawn by each player's own game. */
    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!state.getValue(LIT)) return;
        Direction front = state.getValue(FACING);
        if (random.nextInt(6) == 0) {
            double along = (random.nextDouble() - 0.5) * 0.8;
            double x = pos.getX() + 0.5 + front.getStepX() * 0.56 + (front.getStepX() == 0 ? along : 0);
            double z = pos.getZ() + 0.5 + front.getStepZ() * 0.56 + (front.getStepZ() == 0 ? along : 0);
            level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, x, pos.getY() + 0.5 + random.nextDouble() * 0.4, z,
                    0.0, 0.01 + random.nextDouble() * 0.01, 0.0);
        }
        if (random.nextInt(14) == 0) {
            level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, ModSounds.FUMAROLE_HISS.get(),
                    SoundSource.BLOCKS, 0.03f + random.nextFloat() * 0.02f, 1.8f + random.nextFloat() * 0.2f, false);
        }
    }
}
