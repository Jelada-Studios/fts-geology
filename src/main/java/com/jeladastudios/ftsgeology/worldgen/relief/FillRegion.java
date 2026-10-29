package com.jeladastudios.ftsgeology.worldgen.relief;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkPyramid;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.material.FluidState;

import java.util.function.Predicate;

/**
 * One chunk of the relief world as a world generation region, for the mod's own underground work to run in the fill's
 * task rather than on the single queue the feature step shares with the whole world.
 *
 * <p>The chunk's own blocks are its own. Its neighbours are not there yet, and they are read as the relief world lays
 * every column, ground to its top and the sea over it: what they hold before anything is decorated, which is what the
 * work saw of a neighbour not yet decorated before. Nothing is written past the chunk's edge; a neighbour does its own
 * share when it is filled. A neighbour asked for as a chunk is one not yet generated at all, so work that waits for a
 * decorated neighbour goes on waiting.</p>
 */
final class FillRegion extends WorldGenRegion {

    private final ChunkAccess chunk;
    private final ChunkPos pos;
    private final ServerLevel level;
    private final BlockState stone, water;
    private ChunkAccess elsewhere;

    /**
     * The feature step with nothing written past the chunk's own edge: 1.20's region was made with a write radius of
     * none; 1.21's takes it from a generation step, so the feature step is copied with that one thing changed.
     */
    private static final ChunkStep OWN_CHUNK_ONLY;

    static {
        ChunkStep features = ChunkPyramid.GENERATION_PYRAMID.getStepTo(ChunkStatus.FEATURES);
        OWN_CHUNK_ONLY = new ChunkStep(features.targetStatus(), features.directDependencies(),
                features.accumulatedDependencies(), 0, features.task());
    }

    /**
     * The one chunk the region holds, as 1.21's region wants it: in a cache of chunk holders. Nothing reads it through
     * the cache here, every lookup of a chunk being this region's own.
     */
    private static StaticCache2D<GenerationChunkHolder> only(ChunkAccess chunk) {
        GenerationChunkHolder holder = new GenerationChunkHolder(chunk.getPos()) {
            @Override
            public int getTicketLevel() {
                return 0;
            }

            @Override
            public int getQueueLevel() {
                return 0;
            }
        };
        return StaticCache2D.create(chunk.getPos().x, chunk.getPos().z, 0, (x, z) -> holder);
    }

    FillRegion(ServerLevel level, ChunkAccess chunk, BlockState stone, BlockState water) {
        super(level, only(chunk), OWN_CHUNK_ONLY, chunk);
        this.chunk = chunk;
        this.pos = chunk.getPos();
        this.level = level;
        this.stone = stone;
        this.water = water;
    }

    private boolean mine(int x, int z) {
        return (x >> 4) == pos.x && (z >> 4) == pos.z;
    }

    private BlockState laid(BlockPos at) {
        int y = at.getY(), top = ReliefChunkGenerator.top(at.getX(), at.getZ());
        return y <= top ? stone : y < ReliefGround.SEA ? water : Blocks.AIR.defaultBlockState();
    }

    @Override
    public BlockState getBlockState(BlockPos at) {
        return mine(at.getX(), at.getZ()) ? chunk.getBlockState(at) : laid(at);
    }

    @Override
    public FluidState getFluidState(BlockPos at) {
        return mine(at.getX(), at.getZ()) ? chunk.getFluidState(at) : laid(at).getFluidState();
    }

    @Override
    public boolean isStateAtPosition(BlockPos at, Predicate<BlockState> test) {
        return test.test(getBlockState(at));
    }

    @Override
    public BlockEntity getBlockEntity(BlockPos at) {
        return mine(at.getX(), at.getZ()) ? super.getBlockEntity(at) : null;
    }

    @Override
    public boolean setBlock(BlockPos at, BlockState state, int flags, int recursion) {
        return mine(at.getX(), at.getZ()) && super.setBlock(at, state, flags, recursion);
    }

    @Override
    public boolean removeBlock(BlockPos at, boolean moving) {
        return mine(at.getX(), at.getZ()) && super.removeBlock(at, moving);
    }

    @Override
    public boolean destroyBlock(BlockPos at, boolean drop, Entity by, int recursion) {
        return mine(at.getX(), at.getZ()) && super.destroyBlock(at, drop, by, recursion);
    }

    @Override
    public int getHeight(Heightmap.Types type, int x, int z) {
        if (mine(x, z)) return super.getHeight(type, x, z);
        int top = ReliefChunkGenerator.top(x, z);
        boolean wet = type == Heightmap.Types.WORLD_SURFACE || type == Heightmap.Types.WORLD_SURFACE_WG
                || type == Heightmap.Types.MOTION_BLOCKING || type == Heightmap.Types.MOTION_BLOCKING_NO_LEAVES;
        return (wet ? Math.max(top, ReliefGround.SEA - 1) : top) + 1;
    }

    @Override
    public ChunkAccess getChunk(int x, int z, ChunkStatus status, boolean required) {
        if (x == pos.x && z == pos.z) return chunk;
        if (!required) return null;
        if (elsewhere == null) {
            elsewhere = new ProtoChunk(new ChunkPos(x, z), UpgradeData.EMPTY, chunk,
                    level.registryAccess().registryOrThrow(Registries.BIOME), null);
        }
        return elsewhere;
    }

    // These two as well: a mod may take them over in every region (Canary reads its own array of the region's chunks,
    // which here holds one, and throws for any other), and the neighbours are asked for through them.
    @Override
    public ChunkAccess getChunk(int x, int z) {
        return getChunk(x, z, ChunkStatus.EMPTY, true);
    }

    @Override
    public ChunkAccess getChunk(BlockPos at) {
        return getChunk(at.getX() >> 4, at.getZ() >> 4);
    }

    @Override
    public boolean hasChunk(int x, int z) {
        return x == pos.x && z == pos.z;
    }
}
