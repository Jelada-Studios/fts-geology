// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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
 * <p>Rock, the geyser's own blocks, bedrock, unbreakable blocks, blocks with contents and multipart
 * blocks are never thrown. Neither is a cover thicker than {@link #MOST}; the existing water-phase
 * boring rules still decide what the vent may drill through.</p>
 */
public final class VentPlug {

    private VentPlug() {}

    /** The thickest plug thrown out whole, blocks. */
    public static final int MOST = PlugRules.MOST;

    /** Upward speed of a thrown block, blocks a tick, for the smallest class; each class over it adds {@link #UP_PER_CLASS}. */
    static final double UP = 0.85, UP_PER_CLASS = 0.25, UP_SPREAD = 0.3;

    /** Sideways speed of a thrown block, blocks a tick: enough to land it several blocks off the vent. */
    static final double SIDE = 0.12, SIDE_SPREAD = 0.12;

    /**
     * A cover within three cells of the mouth, including leaves and a cover separated by air or
     * water. The entire bounded column is validated first, so a chest or rock above a loose block
     * cannot be lost as part of a partial throw.
     */
    public static BlockPos[] plugOver(ServerLevel level, BlockPos below) {
        int[] offsets = PlugRules.column(dy -> {
            BlockPos p = below.above(dy);
            if (level.isOutsideBuildHeight(p)) return PlugRules.EMPTY;
            BlockState state = level.getBlockState(p);
            return PlugRules.kind(state.isAir(), state.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock,
                    !throwable(level, p, state));
        });
        if (offsets.length == 0) return null;
        BlockPos[] cells = new BlockPos[offsets.length];
        for (int i = 0; i < offsets.length; i++) cells[i] = below.above(offsets[i]);
        return cells;
    }

    /** Cover is a block, not a heightmap category; waterlogged leaves are still leaves. */
    public static boolean hasCover(net.minecraft.world.level.Level level, BlockPos mouth) {
        for (int dy = 1; dy <= PlugRules.REACH; dy++) {
            BlockState state = level.getBlockState(mouth.above(dy));
            if (!state.isAir() && !(state.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock)) return true;
        }
        return false;
    }

    /** Whether this block may be thrown out of a vent. */
    static boolean throwable(ServerLevel level, BlockPos p, BlockState s) {
        if (s.is(Blocks.BEDROCK) || s.getDestroySpeed(level, p) < 0 || s.hasBlockEntity()) return false;
        if (s.is(ModBlocks.GEOTHERMAL_TURBINE.get()) || s.is(ModBlocks.GEYSER_CORE.get())
                || s.is(ModBlocks.GEYSER_CHAMBER.get()) || s.is(ModBlocks.GEYSER_IGNITER.get())
                || s.is(ModBlocks.GEYSER_NOZZLE.get()) || s.is(ModBlocks.SINTER.get())
                || com.jeladastudios.ftsgeology.worldgen.relief.LiftedSteps.isGround(s) || s.is(ModBlocks.SINTER_CRUST.get())
                || s.is(ModBlocks.TRAVERTINE_RIM.get()) || s.is(ModBlocks.STEAM_VENT.get())) return false;
        // Rock is the ground's own and stays where it is, unless a player laid it there to stop the vent: a cobble
        // or obsidian lid is thrown like any other plug (the plug test of round 222 relied on it).
        if (com.jeladastudios.ftsgeology.quake.PlayerBuilt.contains(level, p)) {
            return !s.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) && !s.hasProperty(BlockStateProperties.BED_PART);
        }
        if (s.is(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD)
                || s.is(net.minecraft.tags.BlockTags.BASE_STONE_NETHER)
                || s.is(net.minecraftforge.common.Tags.Blocks.STONE)
                || s.is(net.minecraftforge.common.Tags.Blocks.COBBLESTONE)
                || s.is(net.minecraftforge.common.Tags.Blocks.SANDSTONE)
                || s.is(net.minecraftforge.common.Tags.Blocks.ORES)
                || s.is(Blocks.CALCITE) || s.is(Blocks.TUFF) || s.is(Blocks.OBSIDIAN)
                || s.is(Blocks.CRYING_OBSIDIAN) || s.is(Blocks.MAGMA_BLOCK) || s.is(ModBlocks.TRAVERTINE.get())
                || com.jeladastudios.ftsgeology.worldgen.OreBodyBlocks.is(s)) return false;
        var id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock());
        if (EruptionHandler.modOreByName(id.getNamespace(), id.getPath())) return false;
        return !s.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) && !s.hasProperty(BlockStateProperties.BED_PART);
    }

    /**
     * Throws the plug out: each block is taken out of its cell and let go over the plug's top, upward and sideways.
     *
     * @param size the geyser's class (GeyserClass), for how high
     * @return the first open cell over where the plug was
     */
    public static BlockPos launch(ServerLevel level, BlockPos[] plug, int size) {
        return launch(level, plug, size, 1.0);
    }

    /** A weak steam throw uses the same cover rules and never adds a second damage source. */
    public static BlockPos launch(ServerLevel level, BlockPos[] plug, int size, double strength) {
        BlockPos top = plug[plug.length - 1].above();
        if (!enabled() || strength <= 0) return top;
        strength = Math.min(1.0, strength);
        for (BlockPos p : plug) {
            if (!throwable(level, p, level.getBlockState(p))) return top;
        }
        liftRiders(level, plug, size, strength);
        RandomSource rng = level.getRandom();
        double x = top.getX() + 0.5, z = top.getZ() + 0.5;
        for (int i = plug.length - 1; i >= 0; i--) {
            BlockPos p = plug[i];
            BlockState s = level.getBlockState(p);
            FallingBlockEntity block = FallingBlockEntity.fall(level, p, s);
            // From the open air over the plug, stacked as they stood, so none starts inside the throat.
            block.setPos(x, top.getY() + 0.05 + (plug.length - 1 - i) * 1.05, z);
            double angle = rng.nextDouble() * Mth.TWO_PI;
            double side = (SIDE + rng.nextDouble() * SIDE_SPREAD) * strength;
            double up = (UP + UP_PER_CLASS * Mth.clamp(size, 0, 2) + rng.nextDouble() * UP_SPREAD) * strength;
            block.setDeltaMovement(new Vec3(Math.cos(angle) * side, up, Math.sin(angle) * side));
            block.time = 1;              // already falling: it drops back as an item if it cannot land as a block
            block.hurtMarked = true;
        }
        level.playSound(null, x, top.getY(), z, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS,
                (float) ((0.5 + 0.15 * plug.length) * strength), 1.2f + rng.nextFloat() * 0.2f);
        level.sendParticles(ParticleTypes.CLOUD, x, top.getY() + 0.2, z, 10 + 4 * plug.length, 0.35, 0.4, 0.35, 0.08);
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, x, top.getY() + 0.1, z, 6, 0.3, 0.2, 0.3, 0.04);
        return top;
    }

    /** Lift feet that rested on any thrown cell, including slabs and a lower cell beside a gap. */
    private static void liftRiders(ServerLevel level, BlockPos[] plug, int size, double strength) {
        BlockPos bottom = plug[0], top = plug[plug.length - 1];
        var box = new net.minecraft.world.phys.AABB(bottom.getX(), bottom.getY(), bottom.getZ(),
                top.getX() + 1, top.getY() + 1.2, top.getZ() + 1);
        int magnitude = size <= 0 ? 5 : size == 1 ? 8 : 13;
        double speed = PlugRules.livingSpeed(magnitude, GeyserConfig.ONSET_LAUNCH_VELOCITY.get(), strength);
        for (var rider : level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, box,
                entity -> entity.isAlive() && !entity.isSpectator())) {
            for (BlockPos p : plug) {
                var shape = level.getBlockState(p).getCollisionShape(level, p);
                if (shape.isEmpty()) continue;
                double surface = p.getY() + shape.max(net.minecraft.core.Direction.Axis.Y);
                if (Math.abs(rider.getY() - surface) > 0.2) continue;
                Vec3 v = rider.getDeltaMovement();
                rider.setDeltaMovement(v.x, Math.min(PlugRules.MAX_LIVING_SPEED, Math.max(v.y, speed)), v.z);
                rider.hurtMarked = true;
                rider.fallDistance = 0;
                break;
            }
        }
    }

    /** Whether erupting geysers throw their plugs (server setting). */
    public static boolean enabled() {
        return GeyserConfig.VENT_LAUNCHES_PLUGS.get();
    }
}
