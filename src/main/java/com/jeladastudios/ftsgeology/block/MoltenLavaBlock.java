// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Molten lava as the new flow model writes it (round 306, plan step 3): a layer of one to eight eighths of a block, as
 * snow or {@link BasaltLayerBlock} lies, in one of three stages of its skin.
 *
 * <ul>
 * <li><b>Stage 0, open.</b> Incandescent lava with no skin, drawn as a fluid with vanilla's lava sprites (see
 *     below). Light 15. Nobody walks on an open channel: the collision is an eighth under the top, so a foot sinks into
 *     it, and inside it slows, hurts and sets on fire as vanilla lava does. Mobs see it as lava.</li>
 * <li><b>Stage 1, crusted.</b> A dark skin with glowing cracks, drawn with vanilla's {@code magma}. Light 10. It holds
 *     a person, as the crust on a pahoehoe sheet does, and burns the feet like a magma block unless one creeps.</li>
 * <li><b>Stage 2, hot crust.</b> A thick old skin, drawn with the mod's cooling crust texture. Light 7. Solid, and
 *     it burns the feet as the crusted stage does (round 375): a crust a few decimetres thick over molten lava is still
 *     some 400 C at its face.</li>
 * </ul>
 *
 * <p><b>A crust over lava (round 375).</b> Under either crust the model's lava is still molten and still runs, as lava
 * runs on under the skin of a pahoehoe sheet or in a tube. Broken by a player, a crust opens on the lava under it: the
 * block turns to open lava of the same depth, with a spurt of lava, and the flow writes it again as it will. A thin
 * crust spits now and then from its cracks (a lava pop and a wisp of smoke), a thick one only smokes.</p>
 *
 * <p><b>Open lava is a fluid (round 391).</b> An open block hands out a fluid state,
 * {@link com.jeladastudios.ftsgeology.fluid.MoltenLavaFluid} at the level of its layers, and is drawn by the game's
 * fluid renderer alone, as vanilla lava is: side faces in the flowing texture, the corners eased between columns.
 * The fluid never flows by itself: it is moved only by the flow model ({@code volcano.LavaFlows}), which writes and
 * rewrites the block as the model's lava thickens, crusts and freezes. The block is no liquid block, so vanilla's
 * rules for lava meeting water never run on it. It is not replaceable and cannot be waterlogged, so neither vanilla
 * water nor Flowing Fluids washes it away or moves into it. It drops nothing, and no bucket takes it.</p>
 *
 * <p><b>Orphans.</b> It ticks at random only to find out whether a flow still owns it. One that no flow owns -- the
 * server was stopped in the middle of a flow, which the prototype does not save, or the flow was dropped -- sets on its
 * next random tick: a full block into an ageing {@link CoolingCrustBlock} of basalt, a partial one into as many
 * {@link BasaltLayerBlock} layers, so its shape stays as it was. At the default tick speed that is a minute or so
 * after the flow is gone, at the edge of the melt; in the midst of it three times that (round 422), so that it goes cold
 * from its edges in as it would have with its flow.</p>
 */
public class MoltenLavaBlock extends Block {

    public static final IntegerProperty LAYERS = BlockStateProperties.LAYERS;   // 1..8
    /** 0 open, 1 crusted, 2 hot crust. */
    public static final IntegerProperty STAGE = IntegerProperty.create("stage", 0, 2);
    public static final int OPEN = 0, CRUSTED = 1, HOT_CRUST = 2;

    /** Light by stage: open lava, a crust with glowing cracks, an old crust (plan step 3). */
    public static int light(BlockState s) {
        int stage = s.getValue(STAGE);
        return stage == OPEN ? 15 : stage == CRUSTED ? 10 : 7;
    }

    /**
     * Whether a block is melt (round 416): the model's molten lava, open or under either crust, or the game's own lava.
     * What falls on it is swallowed: ash, a bomb and snow are never left lying on a lava lake. Asked by its fluid alone,
     * a crusted plate of a lake read as rock, and ash settled on it.
     */
    public static boolean melt(BlockState s) {
        return s.getBlock() instanceof MoltenLavaBlock || s.getFluidState().is(net.minecraft.tags.FluidTags.LAVA);
    }

    /**
     * Who answers whether a flow owns a column: set by the flow driver, so this block needs nothing from the volcano
     * package. Until it is set every molten block counts as owned and none sets on its own.
     */
    public interface Owner {
        boolean owns(ServerLevel level, int x, int z);

        /**
         * A player has taken a molten block away at a column (round 385): the flow that owns it writes the column again
         * as its model has it, after the hold its stage writes wait, so that the hole fills as lava round it would and
         * the blocks and the client's drawn surface agree again.
         */
        default void broken(ServerLevel level, int x, int z) {}

        /** The rock under the glowing crust an orphan sets into, where it is not basalt (round 422: a sea island's mix). */
        default CoolingCrustBlock.Rock rock(ServerLevel level, int x, int z) {
            return CoolingCrustBlock.Rock.BASALT;
        }
    }

    private static volatile Owner owner = (level, x, z) -> true;

    public static void setOwner(Owner o) {
        owner = o;
    }

    private static final VoxelShape[] SHAPES = new VoxelShape[9];
    static {
        SHAPES[0] = Shapes.empty();
        for (int i = 1; i <= 8; i++) SHAPES[i] = Block.box(0.0D, 0.0D, 0.0D, 16.0D, i * 2.0D, 16.0D);
    }

    public MoltenLavaBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(LAYERS, 1).setValue(STAGE, OPEN));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(LAYERS, STAGE);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPES[state.getValue(LAYERS)];
    }

    /** Open lava is not walked on: the foot goes an eighth into it. A crust holds. */
    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        int layers = state.getValue(LAYERS);
        return SHAPES[state.getValue(STAGE) == OPEN ? layers - 1 : layers];
    }

    @Override
    public VoxelShape getBlockSupportShape(BlockState state, BlockGetter level, BlockPos pos) {
        return SHAPES[state.getValue(LAYERS)];
    }

    @Override
    public VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPES[state.getValue(LAYERS)];
    }

    @Override
    public boolean useShapeForLightOcclusion(BlockState state) {
        return true;
    }

    @Override
    public float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return state.getValue(LAYERS) == 8 ? 0.2F : 1.0F;
    }

    /**
     * Inside open lava: vanilla lava's burn and fire. The drag is lava's own: the open block's fluid has vanilla lava's
     * fluid type, so the game moves whoever wades in it as in lava (round 391; a mud-like drag of its own before).
     */
    @Override
    public void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        if (state.getValue(STAGE) != OPEN) {
            // A thin crust (round 399, Y3): the game hands its hot floor to the block under a layer whose top is less
            // than a fifth of a block up, so a sheep on the eighth-thick margin of a flow never burned. Whoever stands
            // on the layer's top is inside its cell, so the burn is given here too; the hurt timer keeps it to one.
            if (com.jeladastudios.ftsgeology.volcano.lava.LavaHeat.standsOnTop(entity.getY(), pos.getY(), state.getValue(LAYERS))) {
                hotFloor(level, entity);
            }
            return;
        }
        entity.lavaHurt();
    }

    /** A magma block's hot floor, spared by creeping and by frost walker boots. */
    private static void hotFloor(Level level, Entity entity) {
        if (!entity.isSteppingCarefully() && entity instanceof LivingEntity living
                && !EnchantmentHelper.hasFrostWalker(living)) {
            entity.hurt(level.damageSources().hotFloor(), 1.0F);
        }
    }

    /**
     * Open lava is a fluid (round 391, {@link com.jeladastudios.ftsgeology.fluid.MoltenLavaFluid}): its level is the
     * block's layers. The crusts have none: they are drawn and walked on as blocks.
     */
    @Override
    public FluidState getFluidState(BlockState state) {
        return state.getValue(STAGE) == OPEN ? com.jeladastudios.ftsgeology.fluid.MoltenLavaFluid.of(state.getValue(LAYERS))
                : Fluids.EMPTY.defaultFluidState();
    }

    /** Open lava is drawn by the fluid renderer alone, as vanilla lava is; a crust by its model. */
    @Override
    public RenderShape getRenderShape(BlockState state) {
        return state.getValue(STAGE) == OPEN ? RenderShape.INVISIBLE : RenderShape.MODEL;
    }

    /**
     * Open lava hides no face, of its own fluid or of what stands beside it: the fluid renderer would take a full
     * block's shape for a wall over its own faces and draw nothing. A crust hides what its layers cover.
     */
    @Override
    public VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return state.getValue(STAGE) == OPEN ? Shapes.empty() : SHAPES[state.getValue(LAYERS)];
    }

    /** On a crust, either stage: a magma block's hot floor, spared by creeping and by frost walker boots. */
    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (state.getValue(STAGE) != OPEN) hotFloor(level, entity);
        super.stepOn(level, pos, state, entity);
    }

    @Override
    public BlockPathTypes getBlockPathType(BlockState state, BlockGetter level, BlockPos pos, Mob mob) {
        int stage = state.getValue(STAGE);
        return stage == OPEN ? BlockPathTypes.LAVA : BlockPathTypes.DAMAGE_FIRE;
    }

    @Override
    public BlockPathTypes getAdjacentBlockPathType(BlockState state, BlockGetter level, BlockPos pos, Mob mob,
                                                   BlockPathTypes originalType) {
        return BlockPathTypes.DANGER_FIRE;
    }

    @Override
    public boolean isPathfindable(BlockState state, BlockGetter level, BlockPos pos, PathComputationType type) {
        return false;
    }

    /**
     * A crust broken by a player opens on the lava under it (see the class comment; round 394, T9): the skin, an eighth,
     * goes with the break, and only the molten lava under it shows, in its own eighths: the rest of the broken block,
     * opened, and a molten block under it opened as well. A crust of one eighth over nothing molten leaves nothing. No
     * more lava comes out than lay under the crust: a quarter crust over thin lava never gives a full block. Open lava
     * itself is taken away as any block is.
     */
    @Override
    public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, net.minecraft.world.entity.player.Player player,
                                       boolean willHarvest, net.minecraft.world.level.material.FluidState fluid) {
        // A crust opens on its melt in creative too (round 399, the owner's L5: a crater lake's crust broken in
        // creative let no lava out, the column was written again as crust).
        if (state.getValue(STAGE) == OPEN) {
            // To air, not to the block's fluid (round 406): the open lava hands out a fluid for its look, and vanilla
            // puts a broken block's fluid in its place, which was the same block again, so it could not be broken.
            playerWillDestroy(level, pos, state, player);
            boolean gone = level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),
                    level.isClientSide ? Block.UPDATE_ALL_IMMEDIATE : Block.UPDATE_ALL);
            if (gone && level instanceof ServerLevel sl) owner.broken(sl, pos.getX(), pos.getZ());
            return gone;
        }
        if (level instanceof ServerLevel sl) breakCrust(sl, pos, state);
        return false;
    }

    /**
     * Breaks a crust as a player does (round 394, T9): returns the molten eighths that lay under the skin and the
     * eighths of open lava it let out, which are the same; both 0 for a block that is no crust.
     */
    public static int[] breakCrust(ServerLevel level, BlockPos pos, BlockState state) {
        if (!(state.getBlock() instanceof MoltenLavaBlock) || state.getValue(STAGE) == OPEN) return new int[]{0, 0};
        // A crust is the skin of molten lava, however thin it is drawn: under a one-eighth crust the melt wells up
        // into the hole as one eighth of open lava, never bare ground.
        int rest = Math.max(1, state.getValue(LAYERS) - SKIN_EIGHTHS);
        int under = rest;
        level.setBlock(pos, state.setValue(STAGE, OPEN).setValue(LAYERS, rest), Block.UPDATE_ALL);
        BlockPos below = pos.below();
        BlockState b = level.getBlockState(below);
        if (b.getBlock() instanceof MoltenLavaBlock && b.getValue(STAGE) != OPEN) {
            under += b.getValue(LAYERS);
            level.setBlock(below, b.setValue(STAGE, OPEN), Block.UPDATE_ALL);
        }
        level.playSound(null, pos, net.minecraft.sounds.SoundEvents.LAVA_POP, net.minecraft.sounds.SoundSource.BLOCKS,
                1.0F, 0.8F + level.random.nextFloat() * 0.3F);
        double top = pos.getY() + rest / 8.0;
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.LAVA, pos.getX() + 0.5, top, pos.getZ() + 0.5,
                6, 0.25, 0.05, 0.25, 0.0);
        return new int[]{under, under};
    }

    /** The skin a broken crust loses, eighths. */
    public static final int SKIN_EIGHTHS = 1;

    /** A crust's cracks: a lava pop now and then from a thin one, smoke from either. Client only, as magma's bubbles. */
    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        int stage = state.getValue(STAGE);
        if (stage == OPEN) return;
        double top = pos.getY() + state.getValue(LAYERS) / 8.0 + 0.02;
        if (!level.getBlockState(pos.above()).isAir()) return;
        double x = pos.getX() + random.nextDouble(), z = pos.getZ() + random.nextDouble();
        if (stage == CRUSTED && random.nextInt(60) == 0) {
            level.addParticle(net.minecraft.core.particles.ParticleTypes.LAVA, x, top, z, 0.0, 0.0, 0.0);
        }
        if (random.nextInt(stage == CRUSTED ? 12 : 30) == 0) {
            level.addParticle(net.minecraft.core.particles.ParticleTypes.SMOKE, x, top, z, 0.0, 0.02, 0.0);
        }
    }

    @Override
    public boolean isRandomlyTicking(BlockState state) {
        return true;
    }

    /** The orphan rule (see the class comment). */
    @Override
    public void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (owner.owns(level, pos.getX(), pos.getZ())) return;
        if (random.nextInt(3) != 0 && amidMelt(level, pos)) return;
        level.setBlock(pos, orphanRock(level, pos, state), Block.UPDATE_CLIENTS);
    }

    /** Whether molten lava stands on all four sides of a block, level with it or over it; a side not in memory is none. */
    private static boolean amidMelt(ServerLevel level, BlockPos pos) {
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockPos side = pos.relative(d);
            if (!level.isLoaded(side)) return false;
            if (!(level.getBlockState(side).getBlock() instanceof MoltenLavaBlock)
                    && !(level.getBlockState(side.above()).getBlock() instanceof MoltenLavaBlock)) return false;
        }
        return true;
    }

    /** What an orphaned molten block sets into: an ageing basalt crust when it is whole, basalt layers when not. */
    public static BlockState orphanRock(ServerLevel level, BlockPos pos, BlockState state) {
        int layers = state.getValue(LAYERS);
        if (layers >= 8) {
            return com.jeladastudios.ftsgeology.registry.ModBlocks.COOLING_LAVA_CRUST.get().defaultBlockState()
                    .setValue(CoolingCrustBlock.AGES, true).setValue(CoolingCrustBlock.ROCK, owner.rock(level, pos.getX(), pos.getZ()));
        }
        return com.jeladastudios.ftsgeology.registry.ModBlocks.BASALT_LAYER.get().defaultBlockState()
                .setValue(BasaltLayerBlock.LAYERS, layers);
    }
}
