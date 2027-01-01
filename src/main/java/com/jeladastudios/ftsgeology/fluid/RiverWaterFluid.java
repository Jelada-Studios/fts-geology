// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.fluid;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fluids.ForgeFlowingFluid;

import javax.annotation.Nonnull;

/**
 * River water, which stands still.
 *
 * <p>Every block of it is a source and none of them spreads: the tick does nothing and nothing may be spread into.
 * That is the whole point. A still fluid can hold a different level in every column, so a river's surface can come
 * down a valley a block at a time instead of being cut into flat pools with a rock bar between them, and a mod that
 * moves water about finds nothing here to move.</p>
 *
 * <p>The one exception is the water a river lets out through a bank taken away ({@code RiverSpill}): that is the
 * falling form marked {@link #RUN}, and it runs as vanilla's water does, fed by the still river beside it, falling and
 * thinning a level a block until it can go no further. The falling form hung down a step's face at generation is not
 * marked and stands like the rest.</p>
 */
public abstract class RiverWaterFluid extends ForgeFlowingFluid {

    /**
     * Which way the river runs here: 0 still (a lake, a mouth, a pool), 1 to 8 the eight compass ways, a quarter turn
     * of a right angle apart. The water still never moves; this only tells the renderer which way to run the
     * surface's texture and tells whatever swims or floats in it which way it is carried.
     */
    public static final IntegerProperty FLOW = IntegerProperty.create("flow", 0, 8);

    /**
     * Whether a block of the falling form runs: the river's water let out through an opened bank, which spreads, falls
     * and thins by vanilla's rules. Only the falling form carries it; a curtain hung down a step at generation, and
     * every still block of a river, has it off.
     */
    public static final BooleanProperty RUN = BooleanProperty.create("run");

    /** Whether this block of a river's water runs as vanilla's water does (see {@link #RUN}). */
    public static boolean running(FluidState state) {
        return state.hasProperty(RUN) && state.getValue(RUN);
    }

    /** How hard the current carries a player: a gentle drift, not the push of a waterfall. */
    private static final double CURRENT = 0.5;

    /**
     * The push for each block a second a registered hydraulics says the water runs. Vanilla adds 0.014 of the push a
     * tick to a player in water, and a player there keeps 0.8 of the speed a tick: one lying still drifts at
     * 0.014 / 0.2 = 0.07 blocks a tick, 1.4 a second, for each unit of push. The water's speed over 1.4 carries a player
     * at the water's speed. Whatever else floats (an item, a boat, a fish) is pushed by the way of the push alone.
     */
    private static final double PUSH_PER_SPEED = 1.0 / 1.4;

    /** Slower than this, blocks a second, a registered hydraulics' water stands. */
    public static final double STILL = 0.05;

    protected RiverWaterFluid(Properties properties) {
        super(properties);
    }

    @Override
    protected void createFluidStateDefinition(@Nonnull StateDefinition.Builder<Fluid, FluidState> builder) {
        super.createFluidStateDefinition(builder);
        builder.add(FLOW);
    }

    /** The way numbered {@code flow} as a unit vector in x and z, or zero for still water. */
    public static Vec3 way(int flow) {
        if (flow <= 0) return Vec3.ZERO;
        double a = (flow - 1) * Math.PI / 4.0;
        return new Vec3(Math.cos(a), 0.0, Math.sin(a));
    }

    /** The way nearest the direction {@code (dx, dz)}, 1 to 8, or 0 where there is none. */
    public static int wayOf(double dx, double dz) {
        if (dx * dx + dz * dz < 1e-6) return 0;
        double a = Math.atan2(dz, dx);
        int k = (int) Math.round(a / (Math.PI / 4.0));
        return Math.floorMod(k, 8) + 1;
    }

    @Override
    @Nonnull
    protected BlockState createLegacyBlock(@Nonnull FluidState state) {
        return super.createLegacyBlock(state).setValue(FLOW, state.getValue(FLOW)).setValue(RUN, running(state));
    }

    /** The running form vanilla's spreading makes: whatever a river lets out runs. */
    @Override
    @Nonnull
    public FluidState getFlowing(int level, boolean falling) {
        return super.getFlowing(level, falling).setValue(RUN, true);
    }

    /** On the client, near the player: the foam and the leaves and twigs the river carries (see {@link RiverLife}). */
    @Override
    protected void animateTick(@Nonnull Level level, @Nonnull BlockPos pos, @Nonnull FluidState state,
                               @Nonnull net.minecraft.util.RandomSource random) {
        RiverLife.animate(level, pos, state, random);
    }

    /**
     * Nothing to do for the river itself: the generator decided where its water is and it stays there. Only the water
     * let out through a bank ({@link #RUN}) ticks, and that as vanilla's water does.
     */
    @Override
    public void tick(@Nonnull Level level, @Nonnull BlockPos pos, @Nonnull FluidState state) {
        if (running(state)) super.tick(level, pos, state);
    }

    @Override
    protected void spread(@Nonnull Level level, @Nonnull BlockPos pos, @Nonnull FluidState state) {
        if (running(state)) super.spread(level, pos, state);
    }

    /** Only the running form spreads, and only as vanilla's water would; the river's still water is never spread into. */
    @Override
    protected boolean canSpreadTo(@Nonnull BlockGetter level, @Nonnull BlockPos from, @Nonnull BlockState fromState,
                                  @Nonnull Direction direction, @Nonnull BlockPos to, @Nonnull BlockState toState,
                                  @Nonnull FluidState toFluid, @Nonnull Fluid fluid) {
        return this instanceof Flowing && super.canSpreadTo(level, from, fromState, direction, to, toState, toFluid, fluid);
    }

    @Override
    protected boolean canConvertToSource(@Nonnull Level level) {
        return false;
    }

    /**
     * The way the river runs, if it runs: the surface is drawn with the flowing texture moving that way and a swimmer
     * or a boat is carried gently along. Still water has none. Water falling down a step runs downwards as well, as
     * vanilla's does.
     */
    @Override
    @Nonnull
    public Vec3 getFlow(@Nonnull BlockGetter level, @Nonnull BlockPos pos, @Nonnull FluidState state) {
        // Water let out through a bank runs the way vanilla's running water does, downhill from block to block.
        if (running(state)) return super.getFlow(level, pos, state);
        // A mod that runs the rivers' water itself knows how it really runs (see HydraulicsHooks).
        Vec3 real = com.jeladastudios.ftsgeology.hydrology.HydraulicsHooks.flow(level, pos, state);
        if (real != null) return real.scale(PUSH_PER_SPEED);
        Vec3 run = way(state.getValue(FLOW));
        if (state.hasProperty(FALLING) && state.getValue(FALLING)) return run.add(0.0, -6.0, 0.0).normalize();
        return run.scale(CURRENT);
    }

    /**
     * Which way the river runs at a block, 0 (still) to 8 as {@link #FLOW} numbers them: by a registered hydraulics'
     * flow where one runs the water (standing under {@link #STILL}), else the block's own.
     */
    public static int runningWay(BlockGetter level, BlockPos pos, FluidState state) {
        Vec3 real = com.jeladastudios.ftsgeology.hydrology.HydraulicsHooks.flow(level, pos, state);
        if (real != null) return real.horizontalDistanceSqr() > STILL * STILL ? wayOf(real.x, real.z) : 0;
        return state.hasProperty(FLOW) ? state.getValue(FLOW) : 0;
    }

    /**
     * Water counts as the same fluid. A river runs into the sea, and the sea would otherwise spend its evenings
     * trying to flow into a river that is already full.
     */
    @Override
    public boolean isSame(@Nonnull Fluid fluid) {
        return fluid == this || fluid == Fluids.WATER || fluid == Fluids.FLOWING_WATER
                || fluid instanceof RiverWaterFluid;
    }

    /**
     * Whether a river's water meets other water here, for the renderers: the two are drawn as one body, with no face
     * between them. Any water counts, either way round: plain water's side against the river is not drawn already,
     * since the river takes water for its own ({@link #isSame}), but another mod's water (Streams Reflowing's) was
     * drawn as a sheet of glass wherever it met a river.
     */
    public static boolean seamless(Fluid self, Fluid next) {
        if (self instanceof RiverWaterFluid) return next == Fluids.WATER || next == Fluids.FLOWING_WATER || next.is(FluidTags.WATER);
        return next instanceof RiverWaterFluid && self.is(FluidTags.WATER);
    }

    /**
     * The height a water's surface takes at its corners from a neighbour across the seam with the river's water, as
     * from its own: the renderers took the river's for no water at all and brought the sea's surface down to nothing at
     * every corner on the seam, a groove along the edge of a river's water out in the sea with the floor showing through
     * it. NaN where the neighbour is not across that seam, for the renderer's own reckoning.
     */
    public static float seamHeight(net.minecraft.world.level.BlockAndTintGetter level, Fluid fluid, BlockPos pos, FluidState next) {
        if (next.isEmpty() || fluid.isSame(next.getType()) || !seamless(fluid, next.getType())) return Float.NaN;
        Fluid above = level.getFluidState(pos.above()).getType();
        if (next.getType().isSame(above) || seamless(next.getType(), above)) return 1.0f;
        if (next.getType() instanceof RiverWaterFluid) {
            float h = com.jeladastudios.ftsgeology.hydrology.HydraulicsHooks.surface(level, pos, next);
            if (!Float.isNaN(h)) return h;
        }
        return next.getOwnHeight();
    }

    /**
     * Whether a fluid is a third mod's water: in the water tag, but neither plain water nor the river's. Streams
     * Reflowing's own water is one.
     */
    public static boolean foreignWater(FluidState f) {
        if (f.isEmpty() || !f.is(FluidTags.WATER)) return false;
        Fluid t = f.getType();
        return t != Fluids.WATER && t != Fluids.FLOWING_WATER && !(t instanceof RiverWaterFluid);
    }

    /** The full block. */
    public static class Source extends RiverWaterFluid {
        public Source(Properties properties) {
            super(properties);
        }

        @Override
        public int getAmount(@Nonnull FluidState state) {
            return 8;
        }

        @Override
        public boolean isSource(@Nonnull FluidState state) {
            return true;
        }
    }

    /**
     * The falling form: laid down the face of a step in a river so the step reads as a little fall of water, and, marked
     * {@link #RUN}, the water a river lets out through an opened bank.
     */
    public static class Flowing extends RiverWaterFluid {
        public Flowing(Properties properties) {
            super(properties);
        }

        @Override
        protected void createFluidStateDefinition(@Nonnull StateDefinition.Builder<Fluid, FluidState> builder) {
            super.createFluidStateDefinition(builder);
            builder.add(LEVEL, RUN);
        }

        @Override
        public int getAmount(@Nonnull FluidState state) {
            return state.getValue(LEVEL);
        }

        @Override
        public boolean isSource(@Nonnull FluidState state) {
            return false;
        }
    }
}
