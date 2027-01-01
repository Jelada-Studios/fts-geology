// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.fluid;

import com.jeladastudios.ftsgeology.block.MoltenLavaBlock;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.registry.ModFluids;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.fluids.FluidType;

/**
 * The lava of the flow model as a fluid (round 391): what an open {@link MoltenLavaBlock} hands out as its fluid
 * state, so that the game's own fluid renderer draws it, as it draws vanilla lava, with vanilla's lava sprites: side
 * faces with the flowing texture, corner heights eased between the columns, the flowing texture turned the way the
 * surface falls. The level is the block's layers, one to eight eighths of a block.
 *
 * <p>It is a fluid only to be drawn and waded in. It never moves by itself: it has no tick of its own, nothing can
 * replace it, it is never a source, so neither a bucket nor a pump takes it, and its block is no
 * {@code LiquidBlock}, so vanilla's rules for lava meeting water (obsidian, cobblestone, stone) never run on it: where
 * it meets water the flow model sets it into a rind of rock itself ({@code LavaTouch}). Only the flow model
 * ({@code volcano.LavaFlows}) writes, raises, lowers and takes it away, by writing the block. It is not in the
 * {@code minecraft:lava} tag, so other mods that go by the tag do not take it for vanilla lava and spread it; its
 * fluid type is vanilla lava's (see {@link #getFluidType}), so what wades in it burns as in lava.</p>
 */
public class MoltenLavaFluid extends Fluid {

    /** Eighths of a block, as the block's layers. */
    public static final IntegerProperty LEVEL = BlockStateProperties.LEVEL_FLOWING;

    private static final VoxelShape[] SHAPES = new VoxelShape[10];
    static {
        for (int i = 1; i <= 8; i++) SHAPES[i] = Shapes.box(0.0, 0.0, 0.0, 1.0, i / 8.0, 1.0);
        SHAPES[9] = Shapes.block();
    }

    public MoltenLavaFluid() {
        registerDefaultState(stateDefinition.any().setValue(LEVEL, 8));
    }

    @Override
    protected void createFluidStateDefinition(StateDefinition.Builder<Fluid, FluidState> b) {
        b.add(LEVEL);
    }

    /** The fluid state of an open molten block of {@code layers} eighths. */
    public static FluidState of(int layers) {
        return ModFluids.MOLTEN_LAVA.get().defaultFluidState().setValue(LEVEL, Math.max(1, Math.min(8, layers)));
    }

    /**
     * Vanilla lava's own type. Forge decides whether a creature is in lava by comparing the type by identity
     * ({@code Entity.isInLava}), so with this type whatever wades in the flow burns, slows and sees through lava's
     * fog as in vanilla lava, and the fluid renderer takes lava's own still and flowing sprites. The fluid tags are a
     * separate matter: it is in none of them.
     */
    @Override
    public FluidType getFluidType() {
        return ForgeMod.LAVA_TYPE.get();
    }

    @Override
    public Item getBucket() {
        return Items.AIR;
    }

    /** Never: nothing flows into it or washes it away, water included. */
    @Override
    protected boolean canBeReplacedWith(FluidState state, BlockGetter level, BlockPos pos, Fluid fluid, Direction dir) {
        return false;
    }

    /**
     * The way the surface falls, for the flowing texture and for what wades in it: the difference of heights to the
     * four sides, as vanilla's flowing fluids work it out. A side with no lava and room in it (a drop, or the open edge of
     * the sheet) counts as lower by the whole height, or by what the lava below it lacks.
     *
     * <p>Since round 394 (round 2, T5) it looks along each side up to {@link FlowFall#REACH} blocks, past lava standing as
     * high as its own, to the first change ({@link FlowFall#drop}): on a tread of a staircase, or down the middle of a
     * channel of even depth, the neighbours stand as high, so the texture stood still there and moved only at the lip
     * of each step. Now it runs down the whole flow, weaker the further off the fall it follows.</p>
     */
    @Override
    protected Vec3 getFlow(BlockGetter level, BlockPos pos, FluidState state) {
        double dx = 0.0, dz = 0.0;
        boolean slice = !(level instanceof LevelReader) && FlowFall.slice(level.getClass().getName());
        float own = getOwnHeight(state);
        BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
        int[] kind = new int[FlowFall.REACH];
        float[] h = new float[FlowFall.REACH];
        for (Direction d : Direction.Plane.HORIZONTAL) {
            int k = 0;
            for (; k < FlowFall.REACH; k++) {
                n.setWithOffset(pos, d.getStepX() * (k + 1), 0, d.getStepZ() * (k + 1));
                if (slice && outside(pos, n)) {
                    kind[k++] = FlowFall.SHUT;
                    break;
                }
                FluidState nf = level.getFluidState(n);
                if (nf.getType().isSame(this)) {
                    kind[k] = FlowFall.SAME;
                    h[k] = nf.getOwnHeight();
                    if (Math.abs(own - h[k]) > 1.0E-3F) {
                        k++;
                        break;
                    }
                } else if (nf.isEmpty() && !level.getBlockState(n).blocksMotion()) {
                    FluidState below = level.getFluidState(n.move(Direction.DOWN));
                    kind[k] = FlowFall.OPEN;
                    h[k] = below.getType().isSame(this) ? below.getOwnHeight() : 0.0F;
                    k++;
                    break;
                } else {
                    kind[k] = FlowFall.SHUT;
                    k++;
                    break;
                }
            }
            float drop = FlowFall.drop(own, kind, h, k);
            dx += d.getStepX() * drop;
            dz += d.getStepZ() * drop;
        }
        Vec3 near = flowOf(dx, dz);
        return near != Vec3.ZERO ? near : edgeFlow(level, pos, n, slice);
    }

    /**
     * Where the near look finds no fall (out on a wide flat sheet, or a bump or dip of one eighth with lava all round),
     * the way toward the sheet's nearest open edge ({@link FlowFall#edge}, round 395 reserve Y2): along each side it
     * walks over lava of any height, up to {@link FlowFall#FAR} blocks, to the first place that is not lava. Only these
     * places walk so far; on a slope the near look always finds its fall.
     */
    private Vec3 edgeFlow(BlockGetter level, BlockPos pos, BlockPos.MutableBlockPos n, boolean slice) {
        double dx = 0.0, dz = 0.0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            int at = -1, kind = FlowFall.SHUT;
            for (int k = 0; k < FlowFall.FAR; k++) {
                n.setWithOffset(pos, d.getStepX() * (k + 1), 0, d.getStepZ() * (k + 1));
                if (slice && outside(pos, n)) break;
                FluidState nf = level.getFluidState(n);
                if (nf.getType().isSame(this)) continue;
                at = k;
                kind = nf.isEmpty() && !level.getBlockState(n).blocksMotion() ? FlowFall.OPEN : FlowFall.SHUT;
                break;
            }
            float pull = FlowFall.edge(at, kind);
            dx += d.getStepX() * pull;
            dz += d.getStepZ() * pull;
        }
        return flowOf(dx, dz);
    }

    /** Whether a render mod's copy of {@code pos}'s section does not hold {@code n} ({@link FlowFall#inSlice}). */
    private static boolean outside(BlockPos pos, BlockPos n) {
        return !FlowFall.inSlice(pos.getX(), n.getX()) || !FlowFall.inSlice(pos.getZ(), n.getZ());
    }

    /** The unit way of a fall of {@code dx, dz}, or none where it is too small to tell. */
    static Vec3 flowOf(double dx, double dz) {
        double l = Math.sqrt(dx * dx + dz * dz);
        return l < 1.0E-3 ? Vec3.ZERO : new Vec3(dx / l, 0.0, dz / l);
    }

    @Override
    public int getTickDelay(LevelReader level) {
        return 30;
    }

    @Override
    protected float getExplosionResistance() {
        return 100.0F;
    }

    @Override
    public float getHeight(FluidState state, BlockGetter level, BlockPos pos) {
        return isSame(level.getFluidState(pos.above()).getType()) ? 1.0F : getOwnHeight(state);
    }

    /** Its eighths: a whole block at eight, as the block's own shape is (vanilla's fluids stand at eight ninths). */
    @Override
    public float getOwnHeight(FluidState state) {
        return height(state.getValue(LEVEL));
    }

    /** The height of a level of {@code eighths}, in blocks. */
    static float height(int eighths) {
        return Math.max(1, Math.min(8, eighths)) / 8.0F;
    }

    @Override
    protected BlockState createLegacyBlock(FluidState state) {
        return ModBlocks.MOLTEN_LAVA.get().defaultBlockState().setValue(MoltenLavaBlock.LAYERS, state.getValue(LEVEL))
                .setValue(MoltenLavaBlock.STAGE, MoltenLavaBlock.OPEN);
    }

    /** Never a source: no bucket, pump or sponge takes lava out of a flow. */
    @Override
    public boolean isSource(FluidState state) {
        return false;
    }

    @Override
    public int getAmount(FluidState state) {
        return state.getValue(LEVEL);
    }

    @Override
    public VoxelShape getShape(FluidState state, BlockGetter level, BlockPos pos) {
        return getHeight(state, level, pos) >= 1.0F ? SHAPES[9] : SHAPES[state.getValue(LEVEL)];
    }

    /** Vanilla lava's pops and murmur over an open top, on the client. */
    @Override
    protected void animateTick(Level level, BlockPos pos, FluidState state, RandomSource random) {
        BlockPos above = pos.above();
        BlockState up = level.getBlockState(above);
        if (!up.isAir() || up.isSolidRender(level, above)) return;
        double top = pos.getY() + getOwnHeight(state);
        if (random.nextInt(100) == 0) {
            double x = pos.getX() + random.nextDouble(), z = pos.getZ() + random.nextDouble();
            level.addParticle(ParticleTypes.LAVA, x, top, z, 0.0, 0.0, 0.0);
            level.playLocalSound(x, top, z, SoundEvents.LAVA_POP, SoundSource.BLOCKS,
                    0.2F + random.nextFloat() * 0.2F, 0.9F + random.nextFloat() * 0.15F, false);
        }
        if (random.nextInt(200) == 0) {
            level.playLocalSound(pos.getX() + 0.5, top, pos.getZ() + 0.5, SoundEvents.LAVA_AMBIENT, SoundSource.BLOCKS,
                    0.2F + random.nextFloat() * 0.2F, 0.9F + random.nextFloat() * 0.15F, false);
        }
    }
}
