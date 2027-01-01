// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.fluid.RiverWaterFluid;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

import java.util.Locale;

/**
 * A river let out through its bank. The rivers' water stands still (see {@link RiverWaterFluid}): it is laid at its
 * river's level and never runs. When a block beside it is taken away -- a bank dug through, blown open, or dropped
 * by a quake -- the river runs into the gap the way water runs out of a hole in a bank in vanilla: its running form
 * ({@link RiverWaterFluid#RUN}) is put into the gap at the full running level, and from there vanilla's own rules take
 * it, fed from the still river beside it: it falls where it can, runs downhill, and thins a level a block over flat
 * ground until it can go no further; a hollow beside the river takes a sheet of it over its floor, not a pool to the
 * river's level. It keeps coming as long as the gap is open, and goes when the gap is closed. A hole under the bed,
 * or in the river itself where a block put into it was broken, closes with its own still water at once.
 *
 * <p>Ordinary water used to be given into the gap and kept full from the river. With Flowing Fluids, whose water is
 * counted, that water ran off and was topped up without end: a spring of plain water beside every opened bank,
 * running over the river's own surface and, with a mod that wears the banks away, opening the bank further as it
 * went. The river's own water laid still into the gap, lowest first, came to the same: it filled whatever lay within
 * reach, the air over a lower river's surface among it. The running form is left alone by Flowing Fluids (see
 * {@code FlowingFluidsRivers}) and by the river's upkeep ({@code RiverRepair}). Plain water that comes onto a river's
 * surface from anywhere is taken away ({@link #absorb}): the river and it do not mix. Nothing happens where the water
 * is taken out on purpose without a block update (the mod's own reservoirs and floods).</p>
 */
public final class RiverSpill {

    private RiverSpill() {}

    private static long opened, refilled, curtains, absorbed;

    /** A block next to a river's water at {@code pos} changed, at {@code from}. */
    public static void consider(ServerLevel level, BlockPos pos, BlockPos from) {
        if (!GeyserConfig.RIVER_SPILLS.get() || HydraulicsHooks.active(level)) return;
        if (from.getY() > pos.getY() || Math.abs(from.getX() - pos.getX()) + Math.abs(from.getY() - pos.getY()) + Math.abs(from.getZ() - pos.getZ()) != 1) return;
        // The blocks round both are read below: at the edge of the loaded ground one of them can lie in a chunk still
        // on its way in, and reading it would make the server thread wait for that chunk to be built.
        if (!com.jeladastudios.ftsgeology.util.Loaded.around(level, pos) || !com.jeladastudios.ftsgeology.util.Loaded.around(level, from)) return;
        // Where an eruption boiled the rivers off, none is let out again.
        if (com.jeladastudios.ftsgeology.volcano.preview.CalderaBoil.boiled(level, pos.getX(), pos.getZ())) return;
        FluidState here = level.getFluidState(pos);
        if (here.getType() instanceof RiverWaterFluid && !here.isSource() && !RiverWaterFluid.running(here)
                && from.getY() < pos.getY()) {
            curtainHole(level, pos, from);
            return;
        }
        if (!(here.getType() instanceof RiverWaterFluid) || !here.isSource()) return;
        // Only a river lets water out: a block of its water standing alone, pushed up out of the channel on top of
        // something put into it, is no river, and kept a spring of water running off it without end.
        if (!inRiver(level, pos)) return;
        BlockState s = level.getBlockState(from);
        if (!s.isAir()) return;
        if (from.getY() < pos.getY()) {
            // A hole under the bed is filled by the river itself, with its own still water.
            level.setBlock(from, here.createLegacyBlock(), Block.UPDATE_ALL);
            opened++;
            return;
        }
        // A stream's fall into a crack (CRACK_FALLS): air between its water is the crack, and takes no still water.
        if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackGap(from.getX(), from.getZ(), RiverNetwork.at(from.getX(), from.getZ()))) return;
        if (inChannel(level, from)) {
            // Not a gap in the bank but a hole in the river itself, where a block put into it was taken out: the river's
            // own still water closes it.
            level.setBlock(from, here.createLegacyBlock(), Block.UPDATE_ALL);
            refilled++;
            return;
        }
        // A gap just opened in the bank: the river runs into it. The running form at the full running level, as a
        // vanilla source would give the block beside it; placed with its neighbours told, it is given its first tick
        // by its block and runs on from there by vanilla's rules, the still river beside it feeding it.
        FluidState run = ((FlowingFluid) here.getType()).getFlowing(7, false);
        level.setBlock(from, run.createLegacyBlock(), Block.UPDATE_ALL);
        opened++;
    }

    /** The most blocks of a fall's curtain laid again at once under a gap: the tallest curtain the generator hangs. */
    static final int CURTAIN_MOST = 48;

    /**
     * A gap opened in the falling water hung down a step or a fall (the falling form that does not run): a block a player
     * put into the curtain and took out again, or the curtain under it gone. Water falls on through it: the curtain's own
     * block is laid in the gap and on down through whatever is open under it, as far as the tallest curtain reaches, so
     * the fall comes down whole again. Laid without its neighbours told, so nothing else is set moving by it; it is the
     * river's own water, which Flowing Fluids leaves alone.
     */
    private static void curtainHole(ServerLevel level, BlockPos pos, BlockPos from) {
        if (from.getX() != pos.getX() || from.getZ() != pos.getZ()) return;
        BlockState fall = level.getBlockState(pos);
        BlockPos.MutableBlockPos at = from.mutable();
        int laid = 0;
        while (laid < CURTAIN_MOST && level.getBlockState(at).isAir()) {
            level.setBlock(at, fall, Block.UPDATE_CLIENTS);
            laid++;
            at.move(Direction.DOWN);
        }
        if (laid > 0) curtains++;
    }

    /**
     * Plain water that came onto a river's surface -- poured from a bucket, run there by another mod's counted water,
     * rained into a hollow over it -- is taken away: the river takes no water from outside, and the two, lying one on
     * the other, were drawn as two waters. Only the block straight over a river's water: beside it, at the sea or in a
     * stream running in, plain water is its own and stays.
     */
    public static void absorb(ServerLevel level, BlockPos pos, BlockPos from) {
        if (from.getY() != pos.getY() + 1 || from.getX() != pos.getX() || from.getZ() != pos.getZ()) return;
        BlockState s = level.getBlockState(from);
        if (!(s.getBlock() instanceof LiquidBlock)) return;
        FluidState f = s.getFluidState();
        if (f.getType() != Fluids.WATER && f.getType() != Fluids.FLOWING_WATER) return;
        if (!(level.getFluidState(pos).getType() instanceof RiverWaterFluid)) return;
        level.setBlock(from, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        absorbed++;
    }

    /** Whether the rivers' water at a block is part of a river: more of it beside it at the same height. */
    static boolean inRiver(net.minecraft.world.level.LevelReader level, BlockPos pos) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (level.getFluidState(pos.relative(d)).getType() instanceof RiverWaterFluid) return true;
        }
        return false;
    }

    /**
     * Whether an empty block beside a river's water lies inside the river's channel rather than in its bank: the
     * river's water under it, or on two of its sides at its height.
     */
    static boolean inChannel(net.minecraft.world.level.LevelReader level, BlockPos pos) {
        if (level.getFluidState(pos.below()).getType() instanceof RiverWaterFluid) return true;
        int sides = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (level.getFluidState(pos.relative(d)).getType() instanceof RiverWaterFluid && ++sides >= 2) return true;
        }
        return false;
    }

    public static String summary() {
        return String.format(Locale.ROOT, "river spills: %d gaps the rivers ran out through, %d holes in a river closed, %d gaps in falling water closed, %d blocks of plain water taken off the rivers",
                opened, refilled, curtains, absorbed);
    }

    public static boolean any() {
        return opened + refilled + curtains + absorbed > 0;
    }

    public static void clear() {
        opened = refilled = curtains = absorbed = 0;
    }
}
