// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Travertine rim: the white dam of a live terrace pool (TravertineTerraces), its top level with the water behind it.
 * Where it stands over a drop with its pool's water at its back, the overflow beads and runs down its open face: the
 * client draws that from the blocks it has, with no word from the server. A dry terrace's dam is plain travertine.
 */
public class TravertineRimBlock extends Block {

    public TravertineRimBlock(Properties properties) {
        super(properties);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource r) {
        if (r.nextInt(3) != 0) return;
        boolean wet = level.getFluidState(pos.above()).is(FluidTags.WATER);
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (wet) break;
            wet = level.getFluidState(pos.relative(d)).is(FluidTags.WATER);
        }
        if (!wet) return;
        Direction d = Direction.from2DDataValue(r.nextInt(4));
        BlockPos out = pos.relative(d);
        if (!level.getBlockState(out).isAir()) return;
        // Only over a drop: a face down to a lower pool's water or to the slope, not a flat beside the pool.
        BlockPos under = out.below();
        BlockState u = level.getBlockState(under);
        if (u.getFluidState().isEmpty() && u.isFaceSturdy(level, under, Direction.UP)) return;
        double along = (r.nextDouble() - 0.5) * 0.9;
        double x = pos.getX() + 0.5 + d.getStepX() * 0.53 + (d.getStepX() == 0 ? along : 0);
        double z = pos.getZ() + 0.5 + d.getStepZ() * 0.53 + (d.getStepZ() == 0 ? along : 0);
        if (r.nextInt(3) == 0) {
            level.addParticle(ParticleTypes.DRIPPING_WATER, x, pos.getY() + 0.1 + r.nextDouble() * 0.7, z, 0, 0, 0);
        } else {
            level.addParticle(ParticleTypes.FALLING_WATER, x, pos.getY() + 0.95, z, 0, 0, 0);
        }
    }
}
