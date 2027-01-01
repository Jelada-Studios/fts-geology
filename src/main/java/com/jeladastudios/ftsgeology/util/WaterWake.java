// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;

/**
 * Water told to run after a block beside it was written straight into its chunk. Such a write leaves out the level's
 * round of updates, which is what makes it cheap enough for a quake or a summit blown off, and with them goes the one
 * thing water waits for: a hole opened beside a lake kept the lake standing round it in walls, and water that had run
 * into the hole hung there for good once the lake it came from was cut away.
 *
 * <p>Water is told by its fluid's tag, never by its block, so another mod's fresh, salt and river water is woken like the
 * game's own. Only chunks in memory are looked at, and nothing is changed here: the water's own tick does the rest, in
 * its own time.</p>
 */
public final class WaterWake {

    private WaterWake() {}

    /** The sides a hole's water comes in from: never from under it. */
    private static final Direction[] INTO = {Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};

    /** After {@code written} was put at {@code at}: water laid there runs on, water round a hole made there runs in. */
    public static void after(ServerLevel level, BlockPos at, BlockState written) {
        if (!written.getFluidState().isEmpty()) wake(level, at, written.getFluidState());
        else if (written.isAir()) round(level, at);
    }

    /** Wakes the water over a place and at its four sides. */
    private static void round(ServerLevel level, BlockPos at) {
        BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
        LevelChunk own = level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4);
        for (Direction d : INTO) {
            n.setWithOffset(at, d);
            LevelChunk chunk = n.getX() >> 4 == at.getX() >> 4 && n.getZ() >> 4 == at.getZ() >> 4 ? own
                    : level.getChunkSource().getChunkNow(n.getX() >> 4, n.getZ() >> 4);
            if (chunk != null) wake(level, n, chunk.getFluidState(n));
        }
    }

    /** Has the water at a place look round itself at its next tick; anything but water is left alone. */
    public static void wake(ServerLevel level, BlockPos at, FluidState fluid) {
        if (fluid.is(FluidTags.WATER)) level.scheduleTick(at.immutable(), fluid.getType(), fluid.getType().getTickDelay(level));
    }
}
