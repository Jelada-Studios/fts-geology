package com.jeladastudios.ftsgeology.worldgen.relief;

import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.chunk.status.WorldGenContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.blending.Blender;

import java.util.EnumSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The feature step of the relief world, side by side, on machines with cores to spare ({@link Mode}).
 *
 * <p>Vanilla decorates one chunk at a time for the whole world: its feature step runs on the single queue every other
 * step is handed out from, because a chunk's features write into the chunks round it. Measured, that queue was all
 * that held the relief world back: with the features left out it generated more than twice as fast, and asking for
 * more chunks at once changed nothing. Here a chunk's features run on a pool of their own, holding the chunk and the
 * eight round it -- every chunk they may write to -- so two chunks are decorated at once only where they cannot touch.
 * What a chunk's features do is vanilla's, step for step.</p>
 */
public final class ParallelFeatures {

    private ParallelFeatures() {}

    private static final int STRIPES = 4096;
    private static final ReentrantLock[] LOCKS = new ReentrantLock[STRIPES];

    static {
        for (int i = 0; i < STRIPES; i++) LOCKS[i] = new ReentrantLock();
    }

    private static final AtomicInteger THREADS = new AtomicInteger();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(
            Math.max(2, Runtime.getRuntime().availableProcessors() - 2), r -> {
                Thread t = new Thread(r, "FTsGeology features " + THREADS.incrementAndGet());
                t.setDaemon(true);
                return t;
            });

    private static final EnumSet<Heightmap.Types> POST = EnumSet.of(Heightmap.Types.MOTION_BLOCKING,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Heightmap.Types.OCEAN_FLOOR, Heightmap.Types.WORLD_SURFACE);

    /** When the features go side by side: with cores to spare, always, or never. */
    public enum Mode { AUTO, ON, OFF }

    /**
     * The fewest processor threads with which AUTO goes side by side. A relief chunk wants about a thirtieth of a second of
     * work in all, so keeping up with the one queue already takes some six cores; under that the machine is the limit
     * either way and nothing is gained.
     */
    private static final int AUTO_THREADS = 12;

    /** Whether this world's features go side by side. */
    public static boolean on(ChunkGenerator generator) {
        if (!(generator instanceof ReliefChunkGenerator) || !Relief.active()) return false;
        return switch (com.jeladastudios.ftsgeology.config.GeyserConfig.RELIEF_PARALLEL_FEATURES.get()) {
            case ON -> true;
            case OFF -> false;
            case AUTO -> Runtime.getRuntime().availableProcessors() >= AUTO_THREADS;
        };
    }

    /**
     * The feature step for {@code chunk}, the middle of {@code cache}, as vanilla's does it, on the pool; null where it
     * is vanilla's to do (a chunk already past the step). On 1.21 the step is vanilla's {@code ChunkStatusTasks
     * .generateFeatures}, its region made from the step's cache of chunk holders and the step itself (its write radius,
     * one chunk, as 1.20's region was given), and the chunk's status is set by the step that called it as well.
     */
    public static CompletableFuture<ChunkAccess> run(WorldGenContext context, ChunkStep step,
            StaticCache2D<GenerationChunkHolder> cache, ChunkAccess chunk) {
        if (!(chunk instanceof ProtoChunk proto) || chunk.getPersistedStatus().isOrAfter(ChunkStatus.FEATURES)) return null;
        ServerLevel level = context.level();
        ChunkGenerator generator = context.generator();
        return CompletableFuture.supplyAsync(() -> {
            int[] held = lock(chunk.getPos().x, chunk.getPos().z);
            try {
                Heightmap.primeHeightmaps(chunk, POST);
                WorldGenRegion region = new WorldGenRegion(level, cache, step, chunk);
                generator.applyBiomeDecoration(region, chunk, level.structureManager().forWorldGenRegion(region));
                Blender.generateBorderTicks(region, chunk);
                proto.setPersistedStatus(ChunkStatus.FEATURES);
            } finally {
                unlock(held);
            }
            return chunk;
        }, POOL);
    }

    /** The locks of a chunk and the eight round it, taken in one order so two takers never wait on each other. */
    private static int[] lock(int cx, int cz) {
        int[] s = new int[9];
        int n = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int k = stripe(cx + dx, cz + dz);
                boolean seen = false;
                for (int i = 0; i < n; i++) seen |= s[i] == k;
                if (!seen) s[n++] = k;
            }
        }
        int[] held = java.util.Arrays.copyOf(s, n);
        java.util.Arrays.sort(held);
        for (int k : held) LOCKS[k].lock();
        return held;
    }

    private static void unlock(int[] held) {
        for (int i = held.length - 1; i >= 0; i--) LOCKS[held[i]].unlock();
    }

    private static int stripe(int x, int z) {
        long h = (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL);
        return (int) ((h ^ (h >>> 29)) & (STRIPES - 1));
    }
}
