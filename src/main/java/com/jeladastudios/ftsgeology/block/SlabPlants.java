// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.block;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DeadBushBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.FlowerBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.TallFlowerBlock;
import net.minecraft.world.level.block.TallGrassBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Plants on the grass slab: the flowers, the short and tall grass, the ferns and the two-block flowers live on the
 * relief world's grass half step (ModBlocks.GRASS_SLAB), as on the grass block beside it. Over its lower half they are
 * drawn half a block down, standing on the slab's top and not over the air above it; the upper and the double slab end
 * level with a full block, so over them a plant stands where it always does.
 *
 * <p>The slab does not join the game's dirt tag: that would let saplings, sugar cane, bamboo and every mod's crop that
 * asks for dirt take root on it too. Instead the plant's own test of its ground (BushBlock.mayPlaceOn, which Forge's
 * canSustainPlant asks as well) takes the slab for these plants alone ({@link #rides}). A sapling is left out on
 * purpose: its tree would grow out of a trunk standing half a block over the slab.</p>
 *
 * <p>Half a block down: the block's own offset, the one the game shifts a flower by to the side, gets half a block
 * down where the plant stands on the low slab (both halves of a tall one), so the model, its outline and anything that
 * asks for the offset (the game's block renderer, Embeddium's, a shader pack's) see the same place. A plant with no
 * offset of its own is said to have one (BlockStateBase.hasOffsetFunction), since Embeddium asks that first.</p>
 *
 * <p>A dead bush lives on the sand slabs in the same way: they are in the game's own tag of what it may stand on, and it
 * is drawn down onto them here. Left on the sand under a step it stood in a square hole.</p>
 */
public final class SlabPlants {

    private SlabPlants() {}

    /** How far a plant on the low slab is drawn down, in blocks: the slab's own height. */
    public static final double DROP = 0.5;

    /** The plants that live on a slab: on the grass one flowers, grass and ferns, short and tall, and the tall flowers; on the sand ones the dead bush. */
    public static boolean rides(Block b) {
        return b instanceof FlowerBlock || b instanceof TallGrassBlock || b instanceof TallFlowerBlock
                || b instanceof DeadBushBlock || b.getClass() == DoublePlantBlock.class;
    }

    /** Whether a plant lives on this slab: a dead bush on sand alone, every other on grass alone. */
    public static boolean takes(BlockState slab, Block plant) {
        return rides(plant) && (plant instanceof DeadBushBlock ? sandSlab(slab) : grassSlab(slab));
    }

    /** The slabs of loose sand, whichever half they fill. */
    public static boolean sandSlab(BlockState s) {
        return s.getBlock() == ModBlocks.SAND_SLAB.get() || s.getBlock() == ModBlocks.RED_SAND_SLAB.get();
    }

    /** The grass slab, whichever half it fills: the ground the plants take root on and bone meal's walk goes over. */
    public static boolean grassSlab(BlockState s) {
        return s.getBlock() == ModBlocks.GRASS_SLAB.get();
    }

    /** The lower half of a grass or a sand slab: the one the plants stand on half a block down. */
    public static boolean lowSlab(BlockState s) {
        return (grassSlab(s) || sandSlab(s)) && halfDown(s.getValue(SlabBlock.TYPE));
    }

    /** Whether a slab's top lies half a block down: the lower half alone. Pure, for the test. */
    static boolean halfDown(SlabType half) {
        return half == SlabType.BOTTOM;
    }

    /**
     * The ground bone meal's walk goes on over (GrassSlabBlock.performBonemeal, and the grass block's own through
     * GrassBonemealSlabMixin): a grass block, or a grass slab of any half. Pure, for the test.
     */
    static boolean grassGround(boolean grassBlock, boolean grassSlab) {
        return grassBlock || grassSlab;
    }

    /**
     * How far down a plant is drawn: {@link #DROP} where it stands on the low slab, the upper half of a tall one by
     * the slab under its lower half, otherwise nothing.
     */
    static double drop(boolean upperHalf, boolean slabBelow, boolean slabTwoBelow) {
        return (upperHalf ? slabTwoBelow : slabBelow) ? -DROP : 0.0;
    }

    /** The plant's offset with the slab's half block taken off, for the mixin on BlockStateBase.getOffset. */
    public static Vec3 lowered(BlockState state, BlockGetter level, BlockPos pos, Vec3 offset) {
        if (level == null || pos == null) return offset;
        boolean upper = state.getBlock() instanceof DoublePlantBlock
                && state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER;
        boolean below = !upper && lowSlab(level.getBlockState(pos.below()));
        boolean twoBelow = upper && lowSlab(level.getBlockState(pos.below(2)));
        double dy = drop(upper, below, twoBelow);
        return dy == 0.0 ? offset : offset.add(0.0, dy, 0.0);
    }

    /**
     * The plant's outline and what a player aims at, let down with it, for the mixin on BlockStateBase.getShape: grass,
     * ferns and the tall plants have a shape of their own that asks no offset. A flower's does ask it, and is down already.
     */
    public static VoxelShape outline(BlockState state, BlockGetter level, BlockPos pos, VoxelShape shape) {
        // The game asks every block's shape in an empty world as it starts, before the mod's own blocks are there to ask for.
        if (level == net.minecraft.world.level.EmptyBlockGetter.INSTANCE || state.getBlock() instanceof FlowerBlock) return shape;
        double dy = lowered(state, level, pos, Vec3.ZERO).y;
        return dy == 0.0 ? shape : shape.move(0.0, dy, 0.0);
    }
}
