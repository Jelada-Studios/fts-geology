// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.block;

import com.jeladastudios.ftsgeology.worldgen.tree.LeafHues;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Leaves of one of the big trees: the game's own leaves in every way -- they rot far from a log, burn, are cut with
 * shears -- with one of the game's textures and a colour of their own, worked out from the place ({@link LeafHues}).
 */
public class TreeLeavesBlock extends LeavesBlock {

    public final LeafHues.Leaves kind;

    public TreeLeavesBlock(LeafHues.Leaves kind, Properties properties) {
        super(properties);
        this.kind = kind;
    }

    @Override
    public boolean isFlammable(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return true;
    }

    @Override
    public int getFlammability(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return 60;
    }

    @Override
    public int getFireSpreadSpeed(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return 30;
    }
}
