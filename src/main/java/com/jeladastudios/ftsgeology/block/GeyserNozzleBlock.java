package com.jeladastudios.ftsgeology.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A small geyser's sinter cone, a block or three high: its mound at the foot, its throat, and its lip with the vent in it
 * at the top. One block with a part, as pointed dripstone is; the part follows what is stacked on it.
 *
 * <h2>Why it costs the server nothing</h2>
 * It has no block entity, no random tick and no scheduled tick. When it plays and what it plays is a clock every client
 * reads for itself, from the game time and where the lip is (see {@code ClientGeysers}): every client agrees, and the
 * server is never asked. Nothing here is a vent: a turbine or a well over it finds no reservoir, and the API's geyser
 * vents are the cores alone.
 */
public class GeyserNozzleBlock extends Block {

    /** Which piece of the cone this is. */
    public enum Part implements StringRepresentable {
        MOUND("mound"), THROAT("throat"), LIP("lip");

        private final String name;

        Part(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    public static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);

    private static final VoxelShape THROAT_SHAPE = Block.box(2, 0, 2, 14, 16, 14);
    private static final VoxelShape LIP_SHAPE = Shapes.or(Block.box(3, 0, 3, 13, 2, 13),
            Block.box(3, 2, 3, 13, 10, 6), Block.box(3, 2, 10, 13, 10, 13),
            Block.box(3, 2, 6, 6, 10, 10), Block.box(10, 2, 6, 13, 10, 10));

    public GeyserNozzleBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(PART, Part.LIP));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PART);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(PART)) {
            case MOUND -> Shapes.block();
            case THROAT -> THROAT_SHAPE;
            case LIP -> LIP_SHAPE;
        };
    }

    /** The part a nozzle block takes from what stands over and under it. */
    public static Part partFor(boolean nozzleAbove, boolean nozzleBelow) {
        if (!nozzleAbove) return Part.LIP;
        return nozzleBelow ? Part.THROAT : Part.MOUND;
    }

    private Part partAt(LevelAccessor level, BlockPos pos) {
        return partFor(level.getBlockState(pos.above()).is(this), level.getBlockState(pos.below()).is(this));
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        return defaultBlockState().setValue(PART,
                partFor(level.getBlockState(pos.above()).is(this), level.getBlockState(pos.below()).is(this)));
    }

    @Override
    public BlockState updateShape(BlockState state, Direction dir, BlockState other, LevelAccessor level, BlockPos pos,
                                  BlockPos otherPos) {
        if (dir.getAxis() != Direction.Axis.Y) return state;
        return state.setValue(PART, partAt(level, pos));
    }

    /** What the client does with a lip it sees (ClientGeysers); nothing on a server. */
    public static volatile java.util.function.BiConsumer<Level, BlockPos> lipSeen = (level, pos) -> {};

    /** Puts a lip it has not met yet among the ones its client plays, as a player placing one would want. */
    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (state.getValue(PART) == Part.LIP) lipSeen.accept(level, pos);
    }

    @Override
    public boolean isRandomlyTicking(BlockState state) {
        return false;
    }
}
