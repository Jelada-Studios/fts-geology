// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.mojang.datafixers.util.Either;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.blending.Blender;

import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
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
    /** How long a thread of the pool waits for work before it ends: the pool is empty when no chunk is being made. */
    private static final long KEEP_ALIVE_SECONDS = 30;
    /**
     * The pool's threads: a little below normal priority, so the server's own thread and the client's are served
     * first on a machine short of cores, and gone again half a minute after the last chunk was decorated.
     */
    private static final ExecutorService POOL = pool(Math.max(2, Runtime.getRuntime().availableProcessors() - 2));

    private static ExecutorService pool(int threads) {
        ThreadPoolExecutor p = new ThreadPoolExecutor(threads, threads, KEEP_ALIVE_SECONDS, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), r -> {
                    Thread t = new Thread(r, "FTsGeology features " + THREADS.incrementAndGet());
                    t.setDaemon(true);
                    t.setPriority(Thread.NORM_PRIORITY - 1);
                    return t;
                });
        p.allowCoreThreadTimeOut(true);
        return p;
    }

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

    /**
     * The mod ids C2ME has on Forge: its Forge build names itself twice. With it in the game AUTO stays off: C2ME already
     * spreads the world's generation over the cores, and features of other mods that keep state of their own in static
     * fields -- written for vanilla's one chunk at a time -- were then run from two schedulers at once.
     */
    private static final String[] C2ME_IDS = {"c2me", "c2meforge"};
    private static volatile Boolean c2me;

    /** Whether this world's features go side by side. */
    public static boolean on(ChunkGenerator generator) {
        if (!(generator instanceof ReliefChunkGenerator) || !Relief.active()) return false;
        return switch (com.jeladastudios.ftsgeology.config.GeyserConfig.RELIEF_PARALLEL_FEATURES.get()) {
            case ON -> true;
            case OFF -> false;
            case AUTO -> autoOn(Runtime.getRuntime().availableProcessors(), c2meLoaded());
        };
    }

    /** AUTO's answer: cores to spare, and C2ME not in the game. */
    static boolean autoOn(int processors, boolean c2meLoaded) {
        return !c2meLoaded && processors >= AUTO_THREADS;
    }

    private static boolean c2meLoaded() {
        Boolean known = c2me;
        if (known == null) {
            boolean found = false;
            net.minecraftforge.fml.ModList mods = net.minecraftforge.fml.ModList.get();
            if (mods != null) {
                for (String id : C2ME_IDS) found |= mods.isLoaded(id);
            }
            c2me = known = found;
        }
        return known;
    }

    /**
     * The feature step for the chunk in the middle of {@code neighbours}, as vanilla's does it, on the pool; null where it
     * is vanilla's to do (a chunk already past the step).
     */
    public static CompletableFuture<Either<ChunkAccess, ChunkHolder.ChunkLoadingFailure>> run(ServerLevel level,
            ChunkGenerator generator, ThreadedLevelLightEngine light, List<ChunkAccess> neighbours) {
        ChunkAccess chunk = neighbours.get(neighbours.size() / 2);
        if (!(chunk instanceof ProtoChunk proto) || chunk.getStatus().isOrAfter(ChunkStatus.FEATURES)) return null;
        return CompletableFuture.supplyAsync(() -> {
            int[] held = lock(chunk.getPos().x, chunk.getPos().z);
            try {
                Heightmap.primeHeightmaps(chunk, POST);
                WorldGenRegion region = new WorldGenRegion(level, neighbours, ChunkStatus.FEATURES, 1);
                generator.applyBiomeDecoration(region, chunk, level.structureManager().forWorldGenRegion(region));
                Blender.generateBorderTicks(region, chunk);
                proto.setStatus(ChunkStatus.FEATURES);
            } catch (Throwable t) {
                // Vanilla's report of a chunk that failed is made round its own step, which this left: without a word here
                // the chunk was only never finished, and the game stopped somewhere else later on.
                com.jeladastudios.ftsgeology.util.GenerationFailures.tell("features side by side", chunk.getPos(), t);
                throw t;
            } finally {
                unlock(held);
            }
            return Either.<ChunkAccess, ChunkHolder.ChunkLoadingFailure>left(chunk);
        }, POOL);
    }

    /** For the stall report: the chunks being decorated and those waiting for a thread. */
    public static String state() {
        if (!(POOL instanceof ThreadPoolExecutor p)) return "?";
        return p.getActiveCount() + " at work, " + p.getQueue().size() + " waiting";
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
