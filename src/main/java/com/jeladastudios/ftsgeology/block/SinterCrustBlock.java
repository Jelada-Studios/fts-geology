// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.block;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.eruption.SteamScald;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.registry.ModParticles;
import com.jeladastudios.ftsgeology.registry.ModSounds;
import com.jeladastudios.ftsgeology.worldgen.relief.HotCrust;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/**
 * Sinter crust. Most of it is what it always was, the cracked pale floor of old geothermal ground. On Yellowstone's
 * hot ground the world also lays it {@link #THIN}: a shell a block thick over a pocket of scalding water or boiling mud
 * (HotCrust), which gives way under whoever crosses it without care, as the crust at Norris has under people. One who
 * treads carefully (sneaks) is safe on it; one who runs, jumps down onto it or is heavy goes through sooner, and the
 * pieces next to a break may follow it. A wisp of steam off it now and then is the only warning.
 *
 * <p>Nothing here scans or ticks by itself: the crust is asked only by what steps or falls on it, and a break only
 * schedules the pieces beside it. A crust a player places is never thin.</p>
 */
public class SinterCrustBlock extends Block {

    public static final BooleanProperty THIN = BooleanProperty.create("thin");

    public SinterCrustBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(THIN, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(THIN);
    }

    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        super.stepOn(level, pos, state, entity);
        if (!state.getValue(THIN) || !(level instanceof ServerLevel server) || !(entity instanceof LivingEntity living)) return;
        if (!GeyserConfig.HOT_CRUST_BREAKS.get() || weightless(entity)) return;
        boolean careful = entity.isSteppingCarefully();
        if (careful) {
            // It creaks under a careful foot, and holds.
            if (level.random.nextInt(30) == 0) {
                level.playSound(null, pos, SoundEvents.CALCITE_STEP, SoundSource.BLOCKS, 0.5f, 0.5f);
            }
            return;
        }
        double unrest = com.jeladastudios.ftsgeology.volcano.preview.YellowstoneUnrest.progressAt(server, pos);
        double chance = HotCrust.breakChance(GeyserConfig.HOT_CRUST_CHANCE.get(), entity.getBbWidth() * entity.getBbHeight() / 1.08,
                entity.isSprinting(), false, unrest);
        if (level.random.nextDouble() < chance) collapse(server, pos, living);
    }

    @Override
    public void fallOn(Level level, BlockState state, BlockPos pos, Entity entity, float fallDistance) {
        if (state.getValue(THIN) && fallDistance >= 1.0f && level instanceof ServerLevel server
                && entity instanceof LivingEntity living && GeyserConfig.HOT_CRUST_BREAKS.get() && !weightless(entity)) {
            collapse(server, pos, living);
        }
        super.fallOn(level, state, pos, entity, fallDistance);
    }

    /** One the crust does not give way under: a player building in creative, or looking on as a spectator. */
    private static boolean weightless(Entity entity) {
        return entity instanceof net.minecraft.world.entity.player.Player player && (player.getAbilities().instabuild || player.isSpectator());
    }

    /** A piece beside a break, a few ticks on: half of them follow it. */
    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (state.getValue(THIN) && random.nextBoolean()) collapse(level, pos, null);
    }

    /**
     * The crust at {@code pos} gives way: gone, with a hiss and a burst of steam; whoever was on it is scalded by what
     * lies under, and the thin pieces next to it are looked at again in a moment.
     */
    private static void collapse(ServerLevel level, BlockPos pos, LivingEntity on) {
        level.destroyBlock(pos, false);
        level.playSound(null, pos, ModSounds.POOL_BOIL.get(), SoundSource.BLOCKS, 0.9f, 0.9f + level.random.nextFloat() * 0.2f);
        level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.6f, 0.8f + level.random.nextFloat() * 0.3f);
        level.sendParticles(ParticleTypes.CLOUD, pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5, 12, 0.3, 0.2, 0.3, 0.03);
        if (on != null) {
            BlockState under = level.getBlockState(pos.below());
            if (!under.getFluidState().isEmpty() || under.is(Blocks.MUD) || under.is(ModBlocks.MUD_POT.get())) {
                SteamScald.hurt(level, on, 2.0f);
            }
        }
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos next = pos.relative(d);
            BlockState s = level.getBlockState(next);
            if (s.getBlock() instanceof SinterCrustBlock && s.getValue(THIN)) {
                level.scheduleTick(next, s.getBlock(), 4 + level.random.nextInt(7));
            }
        }
    }

    /** Thin crust breathes a little steam, where it lies open to the air: the one sign of what is under it. */
    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!state.getValue(THIN) || random.nextInt(40) != 0 || !level.getBlockState(pos.above()).isAir()) return;
        level.addParticle(ModParticles.GEYSER_MIST.get(), pos.getX() + 0.2 + random.nextDouble() * 0.6, pos.getY() + 1.05,
                pos.getZ() + 0.2 + random.nextDouble() * 0.6, 0.0, 0.02 + random.nextDouble() * 0.02, 0.0);
    }
}
