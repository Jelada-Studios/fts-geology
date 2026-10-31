package com.jeladastudios.ftsgeology.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;

/**
 * The dark skin of lava that has just set, warm enough to show at night. What an eruption leaves on a flank goes cold
 * and turns to basalt in about a day of the game. The courses a live volcano is built with keep their glow: those are
 * how it shows from afar that it is live, and nothing but an eruption lays a crust that ages.
 */
public class CoolingCrustBlock extends Block {

    /** Whether this crust goes cold. */
    public static final net.minecraft.world.level.block.state.properties.BooleanProperty AGES =
            net.minecraft.world.level.block.state.properties.BooleanProperty.create("ages");
    /** One random tick in this many turns it to basalt: at the default tick speed a block gets one every minute or so. */
    private static final int COLD_AFTER = 20;

    public CoolingCrustBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(AGES, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AGES);
    }

    @Override
    public boolean isRandomlyTicking(BlockState state) {
        return state.getValue(AGES);
    }

    @Override
    public void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (random.nextInt(COLD_AFTER) == 0) {
            level.setBlock(pos, com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, pos, Blocks.BASALT.defaultBlockState()), Block.UPDATE_CLIENTS);
        }
    }
}
