// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.util.Loaded;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Trees an eruption's blast or its current knocks down. They used to vanish, or stand as bare poles: a blast lays a
 * forest flat, every trunk pointing away from it (Mount St Helens, 1980: the trees of 600 square kilometres felled in a
 * fan, stripped of their bark and branches). A trunk is taken off its stump and laid along the ground the way the blast
 * went, bare, following the ground as far as it lies even.
 *
 * <p>Only a plain standing trunk is laid down: a column of one kind of log, upright, on the ground. Anything else (a
 * tree of another mod's own blocks, a post of a building) is left to the caller's older rule.</p>
 */
public final class FelledTrees {

    private FelledTrees() {}

    /** The tallest trunk taken as one tree, the longest it lies on the ground, and the shortest worth laying down. */
    static final int TALLEST = 38, LONGEST = 14, SHORTEST = 3;
    /** The most logs of a crown's boughs taken away with their trunk. */
    static final int BOUGHS = 48;

    /**
     * Which of the four ways a trunk falls that stands {@code dx}, {@code dz} from the blast: away from it, by the share
     * of each axis in that bearing, so that at forty-five degrees half the trunks fall each way and a stand reads as a
     * fan round the blast rather than as four quarters. {@code roll} is a number from 0 to 1.
     */
    static Direction away(double dx, double dz, double roll) {
        double ax = Math.abs(dx), az = Math.abs(dz);
        if (ax + az < 1e-9) return Direction.EAST;
        return roll < ax / (ax + az) ? (dx >= 0 ? Direction.EAST : Direction.WEST) : (dz >= 0 ? Direction.SOUTH : Direction.NORTH);
    }

    /** How many logs of a trunk {@code height} tall lie on the ground: all but its stump, up to the longest. */
    static int lying(int height) {
        return height < SHORTEST ? 0 : Math.min(LONGEST, height - 1);
    }

    /** Whether a block is an upright log of a tree's trunk. */
    public static boolean standing(BlockState s) {
        return s.is(BlockTags.LOGS) && s.hasProperty(RotatedPillarBlock.AXIS) && s.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y;
    }

    /** Whether a block is a log this class laid down: on its side, its bark gone. */
    public static boolean lain(BlockState s) {
        return s.is(BlockTags.LOGS) && s.hasProperty(RotatedPillarBlock.AXIS) && s.getValue(RotatedPillarBlock.AXIS) != Direction.Axis.Y
                && BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath().startsWith("stripped_");
    }

    /**
     * Fells the trunk {@code log} is part of, away from the blast at {@code fromX}, {@code fromZ}.
     *
     * @return how many logs were laid on the ground; 0 where this is no plain standing trunk, and nothing was changed
     */
    public static int fell(ServerLevel level, BlockPos log, double fromX, double fromZ, RandomSource rng) {
        BlockState trunk = level.getBlockState(log);
        if (!standing(trunk)) return 0;
        Block kind = trunk.getBlock();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos().set(log);
        int base = log.getY(), top = log.getY();
        while (base - 1 > level.getMinBuildHeight() && same(level.getBlockState(m.setY(base - 1)), kind)) base--;
        while (top - base < TALLEST && same(level.getBlockState(m.setY(top + 1)), kind)) top++;
        // Taller than any tree taken as one: left to the caller's older rule, or its top would hang over its stump.
        if (same(level.getBlockState(m.setY(top + 1)), kind)) return 0;
        BlockState under = level.getBlockState(m.setY(base - 1));
        if (!under.getFluidState().isEmpty() || !com.jeladastudios.ftsgeology.quake.ShakingDamage.ground(under)) return 0;
        int n = lying(top - base + 1);
        if (n == 0) return 0;
        // A post somebody set up is no tree, whatever it stands on.
        for (int y = base; y <= top; y++) if (built(level, m.setY(y))) return 0;

        // The trunk off its stump, and the boughs it held.
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int y = base + 1; y <= top; y++) level.setBlock(m.setY(y), air, Block.UPDATE_CLIENTS);
        boughs(level, log.getX(), Math.max(base + 2, top - 4), top + 2, log.getZ(), air);

        Direction way = away(log.getX() + 0.5 - fromX, log.getZ() + 0.5 - fromZ, rng.nextDouble());
        BlockState lain = bare(trunk).setValue(RotatedPillarBlock.AXIS, way.getAxis());
        int laid = 0, y = base;
        for (int i = 1; i <= n; i++) {
            int x = log.getX() + way.getStepX() * i, z = log.getZ() + way.getStepZ() * i;
            // Never into a chunk that is not loaded: asking for its blocks would load it on the spot.
            if (!Loaded.chunk(level, x >> 4, z >> 4)) break;
            int at = rest(level, m, x, y, z);
            if (at == Integer.MIN_VALUE) break;
            level.setBlock(m.set(x, at, z), lain, Block.UPDATE_CLIENTS);
            y = at;
            laid++;
        }
        return laid;
    }

    private static boolean same(BlockState s, Block kind) {
        return s.is(kind) && standing(s);
    }

    /**
     * Where a log comes to rest in a column, next to one lying at {@code y}: on the ground a block up, level or a block
     * down, in a cell that is open or holds only leaves or plants; MIN_VALUE where the ground steps further than that,
     * which is where a fallen trunk breaks off.
     */
    private static int rest(ServerLevel level, BlockPos.MutableBlockPos m, int x, int y, int z) {
        for (int at = y + 1; at >= y - 1; at--) {
            if (!open(level.getBlockState(m.set(x, at, z)))) continue;
            BlockState on = level.getBlockState(m.set(x, at - 1, z));
            if (open(on) || !on.getFluidState().isEmpty()) continue;
            return at;
        }
        return Integer.MIN_VALUE;
    }

    private static boolean open(BlockState s) {
        return s.isAir() || s.is(BlockTags.LEAVES) || s.canBeReplaced() && s.getFluidState().isEmpty();
    }

    /** The logs of a crown round the trunk, which would hang in the air once it is gone: taken away, a few blocks out. */
    private static void boughs(ServerLevel level, int x, int from, int to, int z, BlockState air) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int gone = 0;
        for (int y = from; y <= to && gone < BOUGHS; y++) {
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    if (!Loaded.chunk(level, (x + dx) >> 4, (z + dz) >> 4)) continue;
                    BlockState s = level.getBlockState(m.set(x + dx, y, z + dz));
                    // A bough lies on its side; an upright log beside this one is another trunk, or this tree's other quarter.
                    if (!s.is(BlockTags.LOGS) || standing(s)) continue;
                    // A beam of a house beside the tree is no bough: what a player placed, and what stands where the
                    // world built something, stays.
                    if (built(level, m)) continue;
                    level.setBlock(m, air, Block.UPDATE_CLIENTS);
                    gone++;
                }
            }
        }
    }

    /** Whether a log is somebody's: a player placed it, or it stands inside a piece of a structure the world built. */
    static boolean built(ServerLevel level, BlockPos p) {
        if (com.jeladastudios.ftsgeology.quake.PlayerBuilt.contains(level, p)) return true;
        net.minecraft.world.level.StructureManager structures = level.structureManager();
        // Most chunks hold no structure at all: asked first, it is one look at the chunk.
        if (!structures.hasAnyStructureAt(p)) return false;
        for (net.minecraft.world.level.levelgen.structure.Structure s : structures.getAllStructuresAt(p).keySet()) {
            if (structures.getStructureWithPieceAt(p, s).isValid()) return true;
        }
        return false;
    }

    /** The log with its bark blown off, where its wood has such a block; the log itself where it has none. */
    static BlockState bare(BlockState log) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(log.getBlock());
        if (id.getPath().startsWith("stripped_")) return log;
        Block stripped = BuiltInRegistries.BLOCK.getOptional(new ResourceLocation(id.getNamespace(), "stripped_" + id.getPath())).orElse(null);
        if (stripped == null || !stripped.defaultBlockState().hasProperty(RotatedPillarBlock.AXIS)) return log;
        return stripped.defaultBlockState();
    }
}
