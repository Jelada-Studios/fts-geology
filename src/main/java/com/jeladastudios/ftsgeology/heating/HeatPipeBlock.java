// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.heating;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Map;

/**
 * Copper heat pipe (round 277): carries a heat exchanger's heat to radiators. It joins another heat pipe, an exchanger,
 * or a radiator on any face but the radiator's front, by what the block is alone, and has no block entity and no tick:
 * the exchanger walks the pipe itself ({@link HeatNetwork}) when one is put down or taken up. It takes water like a
 * slab does, so a pipe laid through a hot spring's pool keeps the pool whole.
 */
public class HeatPipeBlock extends Block implements SimpleWaterloggedBlock {

    public static final Map<Direction, BooleanProperty> PROPS = PipeBlock.PROPERTY_BY_DIRECTION;
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
    private static final VoxelShape CORE = Block.box(5, 5, 5, 11, 11, 11);
    private static final VoxelShape[] ARMS = {
            Block.box(5, 0, 5, 11, 5, 11),   // down
            Block.box(5, 11, 5, 11, 16, 11), // up
            Block.box(5, 5, 0, 11, 11, 5),   // north
            Block.box(5, 5, 11, 11, 11, 16), // south
            Block.box(0, 5, 5, 5, 11, 11),   // west
            Block.box(11, 5, 5, 16, 11, 11)  // east
    };
    private static final VoxelShape[] SHAPES = new VoxelShape[64];

    static {
        for (int mask = 0; mask < 64; mask++) {
            VoxelShape s = CORE;
            for (int i = 0; i < 6; i++) {
                if ((mask & (1 << i)) != 0) s = Shapes.or(s, ARMS[i]);
            }
            SHAPES[mask] = s;
        }
    }

    public HeatPipeBlock(Properties props) {
        super(props);
        BlockState def = stateDefinition.any().setValue(WATERLOGGED, false);
        for (BooleanProperty p : PROPS.values()) def = def.setValue(p, false);
        registerDefaultState(def);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PROPS.values().toArray(new BooleanProperty[0]));
        builder.add(WATERLOGGED);
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        int mask = 0;
        for (Direction d : Direction.values()) {
            if (state.getValue(PROPS.get(d))) mask |= 1 << d.get3DDataValue();
        }
        return SHAPES[mask];
    }

    /** Whether a pipe joins what is beside it on {@code dir}: by the block alone, as the walk does. */
    public static boolean joins(BlockState other, Direction dir) {
        if (other.is(ModBlocks.HEAT_PIPE.get()) || other.is(ModBlocks.HEAT_EXCHANGER.get())) return true;
        // A radiator on every face but its front, where its fins are.
        return other.is(ModBlocks.RADIATOR.get()) && other.getValue(RadiatorBlock.FACING) != dir.getOpposite();
    }

    private BlockState withConnections(LevelAccessor level, BlockPos pos, BlockState state) {
        for (Direction d : Direction.values()) {
            state = state.setValue(PROPS.get(d), joins(level.getBlockState(pos.relative(d)), d));
        }
        return state;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        boolean wet = ctx.getLevel().getFluidState(ctx.getClickedPos()).getType() == Fluids.WATER;
        return withConnections(ctx.getLevel(), ctx.getClickedPos(), defaultBlockState().setValue(WATERLOGGED, wet));
    }

    @Override
    @SuppressWarnings("deprecation")
    public BlockState updateShape(BlockState state, Direction dir, BlockState neighbor, LevelAccessor level,
                                  BlockPos pos, BlockPos neighborPos) {
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        return state.setValue(PROPS.get(dir), joins(neighbor, dir));
    }

    @Override
    @SuppressWarnings("deprecation")
    public FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    public boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return !state.getValue(WATERLOGGED);
    }

    /** Laid down: the exchangers reaching here walk their pipe again. Not for a change of its own state. */
    @Override
    @SuppressWarnings("deprecation")
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (!old.is(this) && level instanceof ServerLevel server) HeatNetwork.changed(server, pos);
    }

    /** Taken up: the same. */
    @Override
    @SuppressWarnings("deprecation")
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (!state.is(now.getBlock()) && level instanceof ServerLevel server) HeatNetwork.changed(server, pos);
        super.onRemove(state, level, pos, now, moving);
    }
}
