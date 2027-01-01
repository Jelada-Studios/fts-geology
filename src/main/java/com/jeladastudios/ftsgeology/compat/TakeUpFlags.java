// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat;

import net.minecraft.world.level.block.Block;

/**
 * The flags a block is set with to take water up for good (FlowingFluidsRivers.takeUpFlags has the story): the quiet
 * pair, and the piston's own flag with a finite-water mod, which then leaves the water to whoever set the block. On
 * its own so the sum can be tested without the game.
 */
public final class TakeUpFlags {
    private TakeUpFlags() {}

    /** What the mod writes its blocks with: told to the players, the neighbours' shapes left as they are. */
    public static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    public static int of(boolean finite) {
        return finite ? QUIET | Block.UPDATE_MOVE_BY_PISTON : QUIET;
    }
}
