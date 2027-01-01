// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.Map;

/**
 * A weather instrument hung on a wall, as a sign is: the thermometer, the barometer and the hygrometer have one. It is
 * the same instrument as the one that stands ({@link #instrument()} is the same, a terminal finds it the same way and
 * it reads the same), set against the face of a solid block and dropped when that block goes. One item places either:
 * on the ground the standing one, against a wall this.
 */
public class WallInstrumentBlock extends WeatherInstrumentBlock {

    private final Map<Direction, VoxelShape> shapes = new EnumMap<>(Direction.class);

    /**
     * @param north the shape when the instrument faces north, hung on the block to its south (z 13 to 16 in pixels);
     *              the other three are turned from it
     */
    public WallInstrumentBlock(Instrument instrument, VoxelShape north, Properties props) {
        super(instrument, props);
        shapes.put(Direction.NORTH, north);
        shapes.put(Direction.EAST, turned(north, 1));
        shapes.put(Direction.SOUTH, turned(north, 2));
        shapes.put(Direction.WEST, turned(north, 3));
    }

    /** The shape turned a quarter clockwise seen from above, {@code quarters} times: (x, z) to (1 - z, x). */
    private static VoxelShape turned(VoxelShape shape, int quarters) {
        VoxelShape s = shape;
        for (int q = 0; q < quarters; q++) {
            VoxelShape[] out = {Shapes.empty()};
            s.forAllBoxes((x0, y0, z0, x1, y1, z1) ->
                    out[0] = Shapes.or(out[0], Shapes.box(1 - z1, y0, x0, 1 - z0, y1, x1)));
            s = out[0];
        }
        return s;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext c) {
        return shapes.get(state.getValue(FACING));
    }

    /** Hung on the block behind it, whose face towards it must be solid. */
    @Override
    public boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        Direction facing = state.getValue(FACING);
        BlockPos behind = pos.relative(facing.getOpposite());
        return level.getBlockState(behind).isFaceSturdy(level, behind, facing);
    }

    @Override
    public BlockState updateShape(BlockState state, Direction from, BlockState fromState, LevelAccessor level, BlockPos pos, BlockPos fromPos) {
        if (from == state.getValue(FACING).getOpposite() && !state.canSurvive(level, pos)) return Blocks.AIR.defaultBlockState();
        return super.updateShape(state, from, fromState, level, pos, fromPos);
    }

    /** Against the wall the player looks at most, among those it can hang on; null where there is none. */
    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        BlockState state = defaultBlockState();
        for (Direction d : ctx.getNearestLookingDirections()) {
            if (!d.getAxis().isHorizontal()) continue;
            state = state.setValue(FACING, d.getOpposite());
            if (state.canSurvive(ctx.getLevel(), ctx.getClickedPos())) return state;
        }
        return null;
    }
}
