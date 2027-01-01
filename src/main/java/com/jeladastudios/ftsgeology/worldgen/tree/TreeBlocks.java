// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.tree;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.worldgen.tree.TreeShape.Species;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;

/** The blocks a big tree is made of: the game's own woods, and leaves with the game's textures in colours of their own. */
public final class TreeBlocks {

    private TreeBlocks() {}

    /** The leaves of each species: the plane's and the baobab's are the game's own, which take the biome's colour. */
    public static Block leaves(Species s) {
        return switch (s) {
            case CEDAR -> ModBlocks.CEDAR_LEAVES.get();
            case SEQUOIA -> ModBlocks.SEQUOIA_LEAVES.get();
            case PLANE -> Blocks.OAK_LEAVES;
            case STONE_PINE -> ModBlocks.STONE_PINE_LEAVES.get();
            case BAOBAB -> Blocks.ACACIA_LEAVES;
            case LARCH -> ModBlocks.LARCH_LEAVES.get();
            case ASPEN -> ModBlocks.ASPEN_LEAVES.get();
            case MAPLE -> ModBlocks.MAPLE_LEAVES.get();
        };
    }

    /** The bark: wood with bark all round, so a bough shows no cut end. */
    private static Block wood(Species s) {
        return switch (s) {
            case CEDAR, LARCH -> Blocks.SPRUCE_WOOD;
            case SEQUOIA -> Blocks.MANGROVE_WOOD;
            case PLANE, MAPLE -> Blocks.OAK_WOOD;
            case STONE_PINE -> Blocks.JUNGLE_WOOD;
            case BAOBAB -> Blocks.ACACIA_WOOD;
            case ASPEN -> Blocks.BIRCH_WOOD;
        };
    }

    /** The upright log inside a thick trunk, and a slim tree's stem. */
    private static Block log(Species s) {
        return switch (s) {
            case CEDAR, LARCH -> Blocks.SPRUCE_LOG;
            case SEQUOIA -> Blocks.MANGROVE_LOG;
            case PLANE, MAPLE -> Blocks.OAK_LOG;
            case STONE_PINE -> Blocks.JUNGLE_LOG;
            case BAOBAB -> Blocks.ACACIA_LOG;
            case ASPEN -> Blocks.BIRCH_LOG;
        };
    }

    private static final BlockState[][] STATES = new BlockState[Species.values().length][];

    /** The block of a {@link TreeShape} part; {@code distance} is a leaf's to its log, 0 for wood. */
    public static BlockState state(Species s, byte part, int distance) {
        BlockState[] own = STATES[s.ordinal()];
        if (own == null) STATES[s.ordinal()] = own = make(s);
        return part == TreeShape.LEAF ? own[7 + distance] : own[part];
    }

    private static BlockState[] make(Species s) {
        BlockState[] b = new BlockState[7 + TreeShape.LEAF_STEPS + 1];
        // The slim trees are made of plain logs, which stack with the felling and the crafting a player expects.
        Block wood = s.autumn() ? log(s) : wood(s);
        b[TreeShape.WOOD_Y] = wood.defaultBlockState();
        b[TreeShape.WOOD_X] = wood(s).defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
        b[TreeShape.WOOD_Z] = wood(s).defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z);
        b[TreeShape.PALE] = Blocks.BIRCH_WOOD.defaultBlockState();
        b[TreeShape.CORE] = log(s).defaultBlockState();
        for (int d = 1; d <= TreeShape.LEAF_STEPS; d++) {
            b[7 + d] = leaves(s).defaultBlockState().setValue(LeavesBlock.DISTANCE, d).setValue(LeavesBlock.PERSISTENT, false);
        }
        return b;
    }
}
