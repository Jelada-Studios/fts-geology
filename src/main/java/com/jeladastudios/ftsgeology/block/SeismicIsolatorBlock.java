// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.block;

import com.jeladastudios.ftsgeology.quake.Isolation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A seismic isolator: a lead-cored rubber bearing between steel plates, set under a building so the ground can shake
 * without shaking it. Each one carries the five by five patch round it from its own height up; see
 * {@link Isolation} for what that keeps from a quake. The block only tells the level where it stands.
 */
public class SeismicIsolatorBlock extends Block {

    public SeismicIsolatorBlock(Properties props) {
        super(props);
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (level instanceof ServerLevel sl && !old.is(this)) Isolation.placed(sl, pos);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (level instanceof ServerLevel sl && !now.is(this)) Isolation.removed(sl, pos);
        super.onRemove(state, level, pos, now, moving);
    }
}
