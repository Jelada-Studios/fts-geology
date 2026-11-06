package com.jeladastudios.ftsgeology.eruption;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

/**
 * A plug over an erupting geyser's vent is thrown out, as the pressure of a real one would: whatever stops its throat
 * a few blocks under open air -- a block a player set over the hole, gravel fallen in, the last of the ground over a
 * vent still boring up -- flies up out of it as falling blocks and lands round about.
 *
 * <p>The blocks are let go from the open air over the plug, not from inside the throat, and each is thrown out
 * sideways as well as up. Nothing slows its sideways run but the air, so a thrown block never comes back down the
 * column it left: it lands a few blocks off, on the cone or the flat, and the vent stays open.</p>
 *
 * <p>Not thrown: bedrock and anything that cannot be broken, a turbine (which is meant to sit on the vent), a block
 * with contents (a chest), the halves of a door or a bed, and a plug thicker than {@link #MOST} blocks, which is rock,
 * not a plug: a vent bores through that as before.</p>
 */
public final class VentPlug {

    private VentPlug() {}

    /** The thickest plug thrown out whole, blocks. */
    public static final int MOST = 6;

    /** Upward speed of a thrown block, blocks a tick, for the smallest class; each class over it adds {@link #UP_PER_CLASS}. */
    static final double UP = 0.85, UP_PER_CLASS = 0.25, UP_SPREAD = 0.3;

    /** Sideways speed of a thrown block, blocks a tick: enough to land it several blocks off the vent. */
    static final double SIDE = 0.12, SIDE_SPREAD = 0.12;

    /**
     * The plug over {@code below}: the solid cells from the one over it up to the first open one, if there are at most
     * {@link #MOST} of them and every one can be thrown. Null when there is nothing to throw.
     */
    public static BlockPos[] plugOver(ServerLevel level, BlockPos below) {
        BlockPos[] cells = new BlockPos[MOST];
        int n = 0;
        BlockPos p = below.above();
        while (n <= MOST) {
            BlockState s = level.getBlockState(p);
            // Grass, snow and the like over the hole are no plug: the water goes through them.
            if (s.isAir() || !s.getFluidState().isEmpty() || s.canBeReplaced()) break;
            if (n == MOST || !throwable(level, p, s)) return null;
            cells[n++] = p;
            p = p.above();
        }
        if (n == 0) return null;
        return java.util.Arrays.copyOf(cells, n);
    }

    /** Whether this block may be thrown out of a vent. */
    static boolean throwable(ServerLevel level, BlockPos p, BlockState s) {
        if (s.is(Blocks.BEDROCK) || s.getDestroySpeed(level, p) < 0) return false;
        if (s.hasBlockEntity()) return false;
        if (s.is(ModBlocks.GEOTHERMAL_TURBINE.get())) return false;
        return !s.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) && !s.hasProperty(BlockStateProperties.BED_PART);
    }

    /**
     * Throws the plug out: each block is taken out of its cell and let go over the plug's top, upward and sideways.
     *
     * @param size the geyser's class (GeyserClass), for how high
     * @return the first open cell over where the plug was
     */
    public static BlockPos launch(ServerLevel level, BlockPos[] plug, int size) {
        RandomSource rng = level.getRandom();
        BlockPos top = plug[plug.length - 1].above();
        double x = top.getX() + 0.5, z = top.getZ() + 0.5;
        for (int i = plug.length - 1; i >= 0; i--) {
            BlockPos p = plug[i];
            BlockState s = level.getBlockState(p);
            FallingBlockEntity block = FallingBlockEntity.fall(level, p, s);
            // From the open air over the plug, stacked as they stood, so none starts inside the throat.
            block.setPos(x, top.getY() + 0.05 + (plug.length - 1 - i) * 1.05, z);
            double angle = rng.nextDouble() * Mth.TWO_PI;
            double side = SIDE + rng.nextDouble() * SIDE_SPREAD;
            double up = UP + UP_PER_CLASS * Mth.clamp(size, 0, 2) + rng.nextDouble() * UP_SPREAD;
            block.setDeltaMovement(new Vec3(Math.cos(angle) * side, up, Math.sin(angle) * side));
            block.time = 1;              // already falling: it drops back as an item if it cannot land as a block
            block.hurtMarked = true;
        }
        level.playSound(null, x, top.getY(), z, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS,
                0.5f + 0.15f * plug.length, 1.2f + rng.nextFloat() * 0.2f);
        level.sendParticles(ParticleTypes.CLOUD, x, top.getY() + 0.2, z, 10 + 4 * plug.length, 0.35, 0.4, 0.35, 0.08);
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, x, top.getY() + 0.1, z, 6, 0.3, 0.2, 0.3, 0.04);
        return top;
    }

    /** Whether erupting geysers throw their plugs (server setting). */
    public static boolean enabled() {
        return GeyserConfig.VENT_LAUNCHES_PLUGS.get();
    }
}
