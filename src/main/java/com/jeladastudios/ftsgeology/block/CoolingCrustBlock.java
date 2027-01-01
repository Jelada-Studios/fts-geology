// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.util.StringRepresentable;

/**
 * The dark skin of lava that has just set, warm enough to show at night. What an eruption leaves on a flank goes cold
 * and turns to basalt in a few days of the game ({@code lavaCrustColdDays}, sooner under the lava timelapse). The courses a live volcano is built with keep their glow: those are
 * how it shows from afar that it is live, and nothing but an eruption lays a crust that ages.
 *
 * <p>An ageing crust knows the rock it goes cold into ({@link #ROCK}, round 306): basalt by default, which is all it
 * ever was, smooth basalt on a pahoehoe sheet and blackstone on the rubbly top of an aa flow, as the lava flow model
 * leaves them. A crust saved before the property existed reads the default and goes cold into basalt as before.</p>
 */
public class CoolingCrustBlock extends Block {

    /** Whether this crust goes cold. */
    public static final net.minecraft.world.level.block.state.properties.BooleanProperty AGES =
            net.minecraft.world.level.block.state.properties.BooleanProperty.create("ages");
    /** The rock an ageing crust turns into. */
    public static final EnumProperty<Rock> ROCK = EnumProperty.create("rock", Rock.class);

    /** What a crust goes cold into. */
    public enum Rock implements StringRepresentable {
        BASALT("basalt"), SMOOTH_BASALT("smooth_basalt"), BLACKSTONE("blackstone");

        private final String name;

        Rock(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }

        /** The rock's own block, before any translation for TFC. */
        public BlockState state() {
            return switch (this) {
                case BASALT -> Blocks.BASALT.defaultBlockState();
                case SMOOTH_BASALT -> Blocks.SMOOTH_BASALT.defaultBlockState();
                case BLACKSTONE -> Blocks.BLACKSTONE.defaultBlockState();
            };
        }
    }

    /**
     * The lava timelapse factor in force ({@code /geology lava timelapse}, round 394): a set flow's crust goes cold
     * that many times sooner, as its lava ran that many times faster.
     */
    public static volatile int lapse = 1;

    public CoolingCrustBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(AGES, false).setValue(ROCK, Rock.BASALT));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AGES, ROCK);
    }

    /** Hot crust is as burning ground to a mob, as the molten lava's own crust is (round 406): herds walked over it. */
    @Override
    public net.minecraft.world.level.pathfinder.BlockPathTypes getBlockPathType(BlockState state,
            net.minecraft.world.level.BlockGetter level, BlockPos pos, net.minecraft.world.entity.Mob mob) {
        return state.getValue(AGES) ? net.minecraft.world.level.pathfinder.BlockPathTypes.DAMAGE_FIRE : null;
    }

    @Override
    public net.minecraft.world.level.pathfinder.BlockPathTypes getAdjacentBlockPathType(BlockState state,
            net.minecraft.world.level.BlockGetter level, BlockPos pos, net.minecraft.world.entity.Mob mob,
            net.minecraft.world.level.pathfinder.BlockPathTypes originalType) {
        return state.getValue(AGES) ? net.minecraft.world.level.pathfinder.BlockPathTypes.DANGER_FIRE : null;
    }

    /**
     * A glowing crust burns what walks on it, as a magma block does (round 394, T10): spared by creeping and by frost
     * walker boots. Only a crust that ages (a set flow's): a volcano's lasting courses are walked on as before.
     */
    @Override
    public void stepOn(net.minecraft.world.level.Level level, BlockPos pos, BlockState state, net.minecraft.world.entity.Entity entity) {
        if (state.getValue(AGES) && !entity.isSteppingCarefully() && entity instanceof net.minecraft.world.entity.LivingEntity living
                && !net.minecraft.world.item.enchantment.EnchantmentHelper.hasFrostWalker(living)) {
            entity.hurt(level.damageSources().hotFloor(), 1.0F);
        }
        super.stepOn(level, pos, state, entity);
    }

    @Override
    public boolean isRandomlyTicking(BlockState state) {
        return state.getValue(AGES);
    }

    @Override
    public void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        double days = com.jeladastudios.ftsgeology.config.GeyserConfig.LAVA_CRUST_COLD_DAYS.get();
        int speed = level.getGameRules().getInt(net.minecraft.world.level.GameRules.RULE_RANDOMTICKING);
        if (random.nextDouble() < com.jeladastudios.ftsgeology.volcano.lava.CrustAge.coldChance(days, speed, lapse)) {
            level.setBlock(pos, com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, pos, state.getValue(ROCK).state()), Block.UPDATE_CLIENTS);
        }
    }
}
