// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.block.SlabPlants;
import com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.jeladastudios.ftsgeology.worldgen.RiftSteps;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.Map;
import java.util.concurrent.atomic.LongAdder;

/**
 * The land's own half steps ({@link SurfaceSlabs}, RiftSteps) out of the way of what the running world builds on that
 * land. The steps are laid with the chunk; a spring, a geyser, a terrace, a basin's crust, a fissure or a small cone
 * comes after them, and each of them read the slab first as the ground, a block too high, and then as somebody's build,
 * not to be touched: a pool was cut off straight along a step's edge, its rim had gaps, and pieces of crust stood by
 * themselves in the grass.
 *
 * <p>So those builders ask for the ground through {@link #bareY}, which answers the block a natural step lies on, and
 * take the step off ({@link #bare}, {@link #clear}, {@link #disc}) where they are about to write. Grass under a grass
 * step, which had turned to dirt, is grass again; a flower, grass or a fern on the step comes down onto the ground, and
 * anything else that could only stand there goes.</p>
 *
 * <p>A step is the land's own only when it is a bottom slab of the very surface it lies on, no player is known to have
 * placed it ({@link PlayerBuilt}), nothing made or placed stands on it, no water stands over it and no structure
 * stands on the column or close to it ({@link SurfaceSlabs#builtAt}: none was laid there, so a slab in a village's house
 * is the village's). Everything else is as it was: this class
 * never makes a build easier to write over. Only in a running world that has the steps ({@link SurfaceSlabs#on}); while
 * a chunk is being generated, and in worlds without the steps, every method here answers what {@link TerrainProbe} does.</p>
 */
public final class StepClear {

    private StepClear() {}

    /** No neighbour shape updates, as the builders that call this write. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private static final LongAdder TAKEN = new LongAdder(), DISCS = new LongAdder(), NANOS = new LongAdder();

    /** For the cost readout. */
    public static String summary() {
        return "natural half steps taken off under springs, geysers and the like: " + TAKEN.sum()
                + " (" + DISCS.sum() + " footprints looked over in " + NANOS.sum() / 1_000_000 + " ms)";
    }

    /**
     * Whether the block at {@code y} is one of the land's own half steps, free to be taken off. Cheap where it is not a
     * slab, which is nearly always: one block read.
     */
    public static boolean stepAt(LevelReader reader, int x, int y, int z) {
        if (y == Integer.MIN_VALUE || !(reader instanceof ServerLevel level)) return false;
        BlockPos p = new BlockPos(x, y, z);
        BlockState s = level.getBlockState(p);
        // One the water filled is a step still: what matters is that no water stands over it.
        if (!(s.getBlock() instanceof SlabBlock) || !SurfaceSlabs.on()) return false;
        if (!RiftSteps.isStep(s, level.getBlockState(p.below())) || PlayerBuilt.contains(level, p)) return false;
        BlockPos up = p.above();
        BlockState over = level.getBlockState(up);
        if (!over.isAir()) {
            if (!over.getFluidState().isEmpty() || over.hasBlockEntity() || EruptionHandler.isWorked(over)) return false;
            if (PlayerBuilt.contains(level, up) && !TerrainProbe.isVegetation(over)) return false;
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        return chunk != null && !SurfaceSlabs.builtAt(level, chunk, x, z);
    }

    /**
     * {@link TerrainProbe#groundY}, but where the top of the column is one of the land's own half steps, the ground under
     * it. Reads only.
     */
    public static int bareY(LevelReader level, int x, int z) {
        int g = TerrainProbe.groundY(level, x, z);
        return stepAt(level, x, g, z) ? g - 1 : g;
    }

    /** {@link #bareY}, with the step taken off. For a builder that goes on to build on the column. */
    public static int bare(LevelReader level, int x, int z) {
        int g = TerrainProbe.groundY(level, x, z);
        if (!stepAt(level, x, g, z)) return g;
        take((ServerLevel) level, x, g, z);
        return g - 1;
    }

    /**
     * {@link #bareY} for a geyser's cone going up: its own last half step, sinter on sinter, is the cone's, and is built
     * on. Reads only: a column the cone lays nothing on keeps its step, and one it does build on has it taken by
     * {@link #off} first.
     */
    public static int bareUnderCone(LevelReader level, int x, int z) {
        int g = TerrainProbe.groundY(level, x, z);
        if (g != Integer.MIN_VALUE && level.getBlockState(new BlockPos(x, g, z)).is(ModBlocks.SINTER_SLAB.get())) return g;
        return stepAt(level, x, g, z) ? g - 1 : g;
    }

    /** Takes the step off a column whose bare ground ({@link #bareY}) is at {@code g}, if one lies there. */
    public static void off(LevelReader level, int x, int g, int z) {
        if (g != Integer.MIN_VALUE && stepAt(level, x, g + 1, z)) take((ServerLevel) level, x, g + 1, z);
    }

    /** {@link TerrainProbe#clearVegetation} for a column whose ground came from {@link #bareY}: its step goes first. */
    public static void clear(net.minecraft.world.level.LevelAccessor level, int x, int g, int z, int height) {
        off(level, x, g, z);
        TerrainProbe.clearVegetation(level, x, g, z, height);
    }

    /** {@link TerrainProbe#clearGroundCover} for a column whose ground came from {@link #bareY}: its step goes first. */
    public static void cover(net.minecraft.world.level.LevelAccessor level, int x, int g, int z, int height) {
        off(level, x, g, z);
        TerrainProbe.clearGroundCover(level, x, g, z, height);
    }

    /**
     * Takes the land's own steps off every loaded column within {@code r} blocks: the footprint of something about to be
     * built, out to the ring it reads its level from and the edge of what it lays. Inside a {@link LiftedSteps} those it
     * builds nothing on come back when it stands.
     *
     * @return how many were taken
     */
    public static int disc(ServerLevel level, int x, int z, int r) {
        if (!SurfaceSlabs.on()) return 0;
        long t0 = System.nanoTime();
        int taken = 0;
        // A wood's mossy stones (FOREST_FLOOR) lie on the ground as the steps do, and go with them.
        boolean floor = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.FOREST_FLOOR);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz > r * r || !Loaded.at(level, x + dx, z + dz)) continue;
                int g = TerrainProbe.groundY(level, x + dx, z + dz);
                if (floor) g = com.jeladastudios.ftsgeology.worldgen.tree.ForestFloor.unstone(level, x + dx, g, z + dz);
                boolean step = stepAt(level, x + dx, g, z + dz);
                if (step) {
                    take(level, x + dx, g, z + dz);
                    taken++;
                }
                LiftedSteps.column(level, x + dx, step ? g - 1 : g, z + dz);
            }
        }
        DISCS.increment();
        NANOS.add(System.nanoTime() - t0);
        return taken;
    }

    /**
     * What a pool made before its ground was cleared left of the land's own half steps: those on the ground still, those
     * whose ground it had turned to its own rock under them, and those standing in its water. A step in the open goes; one
     * under water on firm ground becomes the full block of its ground, and so does earth's or grass's buried under
     * the rim. Nothing a player is known to have placed, and nothing by a structure. For the mending of old pools.
     *
     * @param write whether to take them away, or only to count them
     * @return how many there are, or were
     */
    public static int leftovers(ServerLevel level, int x, int z, int r, int fromY, int toY, boolean write) {
        if (!SurfaceSlabs.on()) return 0;
        long t0 = System.nanoTime();
        int n = 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz > r * r) continue;
                LevelChunk chunk = level.getChunkSource().getChunkNow(x + dx >> 4, z + dz >> 4);
                if (chunk == null || SurfaceSlabs.builtAt(level, chunk, x + dx, z + dz)) continue;
                for (int y = toY; y >= fromY; y--) {
                    BlockState s = chunk.getBlockState(m.set(x + dx, y, z + dz));
                    if (!(s.getBlock() instanceof SlabBlock)) continue;
                    BlockState ground = groundOf(s);
                    if (ground == null || PlayerBuilt.contains(level, m)) continue;
                    BlockState over = chunk.getBlockState(m.set(x + dx, y + 1, z + dz));
                    boolean wet = !over.getFluidState().isEmpty() && over.getBlock() instanceof LiquidBlock;
                    if (!wet && !over.isAir() && !TerrainProbe.isVegetation(over)) {
                        // Buried under the rim: out of sight, and not counted; but the pool built again may dig down to it.
                        if (write && ground.is(Blocks.DIRT)) level.setBlock(new BlockPos(x + dx, y, z + dz), ground, FLAGS);
                        continue;
                    }
                    n++;
                    if (!write) continue;
                    BlockPos p = new BlockPos(x + dx, y, z + dz);
                    if (stepAt(level, p.getX(), y, p.getZ())) {
                        take(level, p.getX(), y, p.getZ());
                        continue;
                    }
                    BlockState under = chunk.getBlockState(p.below());
                    TAKEN.increment();
                    SurfaceSlabs.forget(level, p);
                    if (wet) {
                        level.setBlock(p, under.getFluidState().isEmpty() ? ground : over, FLAGS);
                    } else {
                        level.setBlock(p, Blocks.AIR.defaultBlockState(), FLAGS);
                        if (!over.isAir()) TerrainProbe.dropUnheldAbove(level, p, FlowingFluidsRivers.airFlags(over));
                    }
                }
            }
        }
        DISCS.increment();
        NANOS.add(System.nanoTime() - t0);
        return n;
    }

    /** The full block a step of this slab was laid on, earth for the grass's and the earth's; null where it is no step's slab. */
    private static BlockState groundOf(BlockState slab) {
        if (slab.getValue(SlabBlock.TYPE) != SlabType.BOTTOM) return null;
        if (slab.is(ModBlocks.GRASS_SLAB.get()) || slab.is(ModBlocks.DIRT_SLAB.get()) || slab.is(ModBlocks.COARSE_DIRT_SLAB.get())) {
            return Blocks.DIRT.defaultBlockState();
        }
        // The flanks' dark lavas share one slab; the block it is cut from stands for all three.
        if (slab.is(Blocks.BLACKSTONE_SLAB)) return Blocks.BLACKSTONE.defaultBlockState();
        for (Map.Entry<Block, BlockState> e : SurfaceSlabs.allSteps().entrySet()) {
            if (e.getValue().is(slab.getBlock())) return e.getKey().defaultBlockState();
        }
        return null;
    }

    /** Takes one step off, and brings what grew on it down. */
    private static void take(ServerLevel level, int x, int y, int z) {
        BlockState[] was = LiftedSteps.writing(level) ? LiftedSteps.read(level, x, y, z) : null;
        boolean placed = was != null && PlayerBuilt.contains(level, new BlockPos(x, y + 1, z));
        takeOff(level, x, y, z);
        if (was != null) LiftedSteps.took(level, x, y, z, was, placed);
    }

    private static void takeOff(ServerLevel level, int x, int y, int z) {
        BlockPos p = new BlockPos(x, y, z), under = p.below(), up = p.above();
        BlockState slab = level.getBlockState(p), plant = level.getBlockState(up);
        // The slab was the ground's grass: the earth it lay on has it back.
        if (slab.is(ModBlocks.GRASS_SLAB.get()) && level.getBlockState(under).is(Blocks.DIRT)) {
            level.setBlock(under, Blocks.GRASS_BLOCK.defaultBlockState(), FLAGS);
        }
        TAKEN.increment();
        if (!slab.getFluidState().isEmpty()) SurfaceSlabs.forget(level, p);
        if (plant.isAir()) {
            level.setBlock(p, Blocks.AIR.defaultBlockState(), FLAGS);
            return;
        }
        boolean tall = plant.getBlock() instanceof DoublePlantBlock;
        BlockState head = tall ? level.getBlockState(up.above()) : null;
        boolean whole = !tall || plant.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.LOWER
                && head.is(plant.getBlock()) && head.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER;
        if (SlabPlants.rides(plant.getBlock()) && whole && plant.canSurvive(level, p)) {
            boolean placed = PlayerBuilt.contains(level, up);
            level.setBlock(p, plant, FLAGS);
            level.setBlock(up, tall ? head : Blocks.AIR.defaultBlockState(), FLAGS);
            if (tall) level.setBlock(up.above(), Blocks.AIR.defaultBlockState(), FLAGS);
            if (placed) PlayerBuilt.move(level, up.asLong(), p);
            return;
        }
        level.setBlock(p, Blocks.AIR.defaultBlockState(), FLAGS);
        TerrainProbe.dropUnheldAbove(level, p, FlowingFluidsRivers.airFlags(plant));
    }
}
