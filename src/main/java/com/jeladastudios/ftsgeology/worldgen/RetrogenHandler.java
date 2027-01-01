// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.util.TickBudget;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.event.level.ChunkDataEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import static com.jeladastudios.ftsgeology.worldgen.SurfaceFeatures.*;
import static com.jeladastudios.ftsgeology.worldgen.HotSpringSites.*;

/**
 * Queues geology for chunks as they load, including chunks from before the mod was installed, and
 * works through the queue on the server tick.
 *
 * <p>Each processed chunk is stamped in its saved NBT and read back into {@link #PROCESSED} on load,
 * so a chunk gets its surface features once. Deep work stays below
 * {@link GeyserConfig#RETROGEN_MAX_Y} and never replaces player blocks.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class RetrogenHandler {

    private RetrogenHandler() {}

    public static final String TAG_KEY = "geyser_system_generated";

    /**
     * Version of the deep geology algorithm, stamped apart from the permanent surface stamp. Bumping
     * it regenerates deep structure in visited chunks, and only that, never a second geyser or volcano.
     */
    public static final int DEEP_VERSION = 2;

    public static final String DEEP_TAG = "fts_deep_version";

    /** How far above the original ground a vent may reach: the height of its calcite chimney. */
    static final int SURFACE_CHIMNEY_HEIGHT = 2;

    /** A chunk of a dimension (its id, or "unknown"), so equal coordinates in two dimensions never collide. */
    record Key(Object dimension, long chunk) {}

    /**
     * Chunks marked done, for every chunk ever visited while the server runs: packed longs by dimension, since a string
     * for each came to hundreds of megabytes on a server left running. Any thread.
     */
    static final class Marks {
        private final java.util.Map<Object, it.unimi.dsi.fastutil.longs.LongOpenHashSet> by = new java.util.HashMap<>();

        synchronized boolean contains(Key k) {
            var s = by.get(k.dimension());
            return s != null && s.contains(k.chunk());
        }

        synchronized void add(Key k) {
            by.computeIfAbsent(k.dimension(), d -> new it.unimi.dsi.fastutil.longs.LongOpenHashSet()).add(k.chunk());
        }

        synchronized void remove(Key k) {
            var s = by.get(k.dimension());
            if (s != null) s.remove(k.chunk());
        }

        synchronized void clear() {
            by.clear();
        }
    }

    /** Chunks already processed. */
    static final Marks PROCESSED = new Marks();

    /** Chunks whose deep geology is already at {@link #DEEP_VERSION}. */
    static final Marks DEEP_CURRENT = new Marks();

    /** Chunks whose ground was painted while they generated; see {@link GeologySurfaceFeature}. */
    static final Marks PAINT_CURRENT = new Marks();

    public static final String PAINT_TAG = "fts_surface_painted";

    /**
     * Forgets every chunk: the server is going down, and the next may be another world. The keys name the dimension
     * but not the world, so a second world opened in the same game found the first one's chunks already done and left
     * its own without their springs and deep rock.
     */
    public static void clear() {
        PROCESSED.clear();
        DEEP_CURRENT.clear();
        PAINT_CURRENT.clear();
        QUEUE.clear();
        WAITING.clear();
        AWAY.clear();
    }

    // === NBT stamp read/write ==============================================

    @SubscribeEvent
    public static void onChunkSave(ChunkDataEvent.Save event) {
        Key key = keyOf(event.getLevel(), event.getChunk());
        if (PROCESSED.contains(key)) {
            event.getData().putBoolean(TAG_KEY, true);
        }
        if (DEEP_CURRENT.contains(key)) {
            event.getData().putInt(DEEP_TAG, DEEP_VERSION);
        }
        if (PAINT_CURRENT.contains(key)) {
            event.getData().putBoolean(PAINT_TAG, true);
        }
    }

    @SubscribeEvent
    public static void onChunkDataLoad(ChunkDataEvent.Load event) {
        Key key = keyOf(event.getLevel(), event.getChunk());
        if (event.getData().getBoolean(TAG_KEY)) {
            PROCESSED.add(key);
        }
        if (event.getData().getInt(DEEP_TAG) >= DEEP_VERSION) {
            DEEP_CURRENT.add(key);
        }
        if (event.getData().getBoolean(PAINT_TAG)) {
            PAINT_CURRENT.add(key);
        }
    }

    // === Retrogen trigger ===================================================

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getChunk() instanceof LevelChunk chunk)) return;

        // Any earthquake deformation that was waiting on this chunk lands now. Chunk-local and
        // cheap, so it is safe to do inline. Before the retrogen gate: a quake's far ends are owed
        // whether or not old chunks get geology.
        com.jeladastudios.ftsgeology.quake.PendingEdits.onChunkLoaded(level, chunk.getPos());
        com.jeladastudios.ftsgeology.quake.Weathering.onChunkLoaded(level, chunk.getPos());
        com.jeladastudios.ftsgeology.quake.CaveCollapse.onChunkLoaded(level, chunk.getPos());
        if (!GeyserConfig.RETROGEN_ENABLED.get()) return;

        Key key = keyOf(level, chunk);
        // Made just now, so it has had no surface pass: a mark still held is of a chunk that stood here before and was
        // deleted while the server ran.
        if (event.isNewChunk()) PROCESSED.remove(key);
        boolean surfaceDone = PROCESSED.contains(key);
        boolean deepDone = DEEP_CURRENT.contains(key);
        if (surfaceDone && deepDone) return;   // fully up to date

        // Queued, not run now: features write outside their chunk, and doing that inside a load event
        // loads neighbours and cascades during world creation. A chunk with its surface features but
        // stale deep geology is queued deep-only.
        if (!surfaceDone) GiantPools.warm(level, chunk.getPos());
        QUEUE.add(new QueuedChunk(level.dimension(), chunk.getPos(), surfaceDone));
    }

    /**
     * One chunk waiting for its geology, held until the world is running and calm.
     *
     * <p>{@code column} and {@code deep} carry a deep pass that ran out of time part way through the
     * chunk, so it picks up where it stopped instead of starting again.</p>
     */
    record QueuedChunk(ResourceKey<Level> dimension, ChunkPos pos, boolean deepOnly,
                               int column, DeepStructure.Report deep) {
        QueuedChunk(ResourceKey<Level> dimension, ChunkPos pos, boolean deepOnly) {
            this(dimension, pos, deepOnly, 0, null);
        }
    }

    static final java.util.concurrent.ConcurrentLinkedQueue<QueuedChunk> QUEUE =
            new java.util.concurrent.ConcurrentLinkedQueue<>();

    /**
     * Chunks whose springs and geysers wait for the ground round them to load, looked over every
     * {@link #WAIT_TICKS} rather than every tick. At the edge of the loaded ground a ring of chunks waits for as long as
     * the player stays, and cycling it through the queue every tick cost the server thread more than the rest of
     * retrogen together. Server thread only.
     */
    static final List<QueuedChunk> WAITING = new ArrayList<>();
    private static final int WAIT_TICKS = 40;

    /**
     * Chunks whose turn came while they were not to be had, by the tick it came. Such a chunk has not always gone: the
     * ticket that brings in the ground round a teleported player runs out before the player's own tickets have come, and
     * land a player walks away from stays in memory a while. It comes back then without a load event, which is what
     * queues a chunk, and the chunks a player had teleported to stood without their springs and geysers till they were
     * loaded another day. Looked at every {@link #WAIT_TICKS}, and forgotten once the chunk is unloaded.
     */
    private static final java.util.Map<Key, Away> AWAY = new java.util.concurrent.ConcurrentHashMap<>();
    /** How long a chunk no longer in memory is looked for, ticks: it was unloaded before its turn came. */
    private static final int AWAY_TICKS = 1200;

    private record Away(QueuedChunk chunk, int since) {}

    /** A chunk not to be had now: remembered for the catch-up, and queued again if it is back before it is unloaded. */
    private static void away(ServerLevel level, QueuedChunk q) {
        SurfaceCatchUp.remember(level, q);
        AWAY.putIfAbsent(new Key(q.dimension(), q.pos().toLong()), new Away(q, level.getServer().getTickCount()));
    }

    /** An unloaded chunk queues itself when it is loaded again. */
    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) AWAY.remove(keyOf(level, event.getChunk()));
    }

    /** Queues the chunks that are back ({@link #AWAY}). */
    private static void back(net.minecraft.server.MinecraftServer server) {
        for (java.util.Iterator<Away> it = AWAY.values().iterator(); it.hasNext(); ) {
            Away a = it.next();
            ServerLevel level = server.getLevel(a.chunk().dimension());
            ChunkPos cp = a.chunk().pos();
            if (level == null) {
                it.remove();
            } else if (level.getChunkSource().getChunkNow(cp.x, cp.z) != null) {
                QUEUE.add(a.chunk());
                it.remove();
            } else if (server.getTickCount() - a.since() > AWAY_TICKS
                    && level.getChunkSource().getChunkForLighting(cp.x, cp.z) == null) {
                it.remove();
            }
        }
    }

    /** How many queued chunks are inspected before picking the one to work on. */
    static final int CANDIDATES = 32;

    /** Rolling counters so the log can say whether the queue is keeping up. */
    static int doneSinceReport;
    static int blocksSinceReport;
    static int reportTimer;
    /** Longest single deep pass since the last report: what one chunk actually cost the tick. */
    static long longestStepNanos;
    /** Chunks that got their deep geology at generation. Bumped from world generation threads. */
    static final java.util.concurrent.atomic.AtomicInteger GENERATED =
            new java.util.concurrent.atomic.AtomicInteger();
    /** And the blocks those chunks were given, so a world that never reaches a boundary shows as 0. */
    static final java.util.concurrent.atomic.AtomicLong GENERATED_BLOCKS =
            new java.util.concurrent.atomic.AtomicLong();
    /** How many of those were ore. */
    static final java.util.concurrent.atomic.AtomicLong GENERATED_ORE =
            new java.util.concurrent.atomic.AtomicLong();
    /** Chunks whose ground was painted at generation. */
    static final java.util.concurrent.atomic.AtomicInteger PAINTED =
            new java.util.concurrent.atomic.AtomicInteger();
    /** Nanoseconds in the whole surface pass since the last report, to set the parts against. */
    static long surfaceNanos;

    /**
     * Chunks around a queued chunk that must be loaded before its springs and geysers are built: a
     * stage 4 pool, its bands, halo and runoff reach about 56 blocks from a centre inside the chunk.
     */
    static final int SURFACE_REACH = 4;
    /** How far round a chunk its springs and vents ask about the large volcanoes, in blocks. */
    private static final int VOLCANO_REACH = SURFACE_REACH * 16 + 16;

    /** True when every chunk in the box is loaded. Corners first, since they are the likeliest missing. */
    static boolean areaLoaded(ServerLevel level, int minCx, int minCz, int maxCx, int maxCz) {
        if (!com.jeladastudios.ftsgeology.util.Loaded.chunk(level, minCx, minCz) || !com.jeladastudios.ftsgeology.util.Loaded.chunk(level, maxCx, maxCz)
                || !com.jeladastudios.ftsgeology.util.Loaded.chunk(level, minCx, maxCz) || !com.jeladastudios.ftsgeology.util.Loaded.chunk(level, maxCx, minCz)) return false;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (!com.jeladastudios.ftsgeology.util.Loaded.chunk(level, cx, cz)) return false;
            }
        }
        return true;
    }

    /**
     * Generates queued chunks a few at a time. Server tick events do not fire while the spawn area
     * is being prepared, so this naturally holds everything back until world creation has finished.
     */
    @SubscribeEvent
    public static void onServerTick(net.minecraftforge.event.TickEvent.ServerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) return;
        if (event.getServer() == null) return;
        // Retrogen places features by the river network, so it waits for a square rather than read it as empty.
        long t0 = System.nanoTime();
        com.jeladastudios.ftsgeology.hydrology.RiverNetwork.mayWait(() -> retrogenTick(event));
        com.jeladastudios.ftsgeology.util.ServerReport.add(com.jeladastudios.ftsgeology.util.ServerReport.Part.RETROGEN, t0);
    }

    private static void retrogenTick(net.minecraftforge.event.TickEvent.ServerTickEvent event) {

        // One budget for the whole mod; these shares are small so the earthquake handler still gets
        // its turn. See TickBudget.
        TickBudget.open(event.getServer().getTickCount());

        // Volcanoes under construction first, as steps against a wall-clock deadline.
        com.jeladastudios.ftsgeology.volcano.VolcanoJob.drain(event.getServer(),
                TickBudget.slice(0.2));
        // What they and the summits' blasts changed, drawn again in the far view a few chunks a tick.
        com.jeladastudios.ftsgeology.compat.dh.DhRefreshQueue.tick(event.getServer());

        // A volcano under construction slows chunk geology rather than stopping it, so the queue
        // cannot grow without bound.
        int budget = GeyserConfig.RETROGEN_CHUNKS_PER_TICK.get();
        if (com.jeladastudios.ftsgeology.volcano.VolcanoJob.busy()) budget = Math.max(1, budget / 2);

        if (event.getServer().getTickCount() % WAIT_TICKS == 0) {
            if (!AWAY.isEmpty()) back(event.getServer());
            if (!WAITING.isEmpty()) release(event.getServer());
        }

        if (!QUEUE.isEmpty()) {
            // A wall-clock brake as well as a chunk count, so the count above is a permission rather
            // than a promise: whichever runs out first stops the tick.
            long deadline = System.nanoTime() + TickBudget.slice(0.3);
            // Chunks in a quiet zone, held aside until the loop ends so the same one is not pulled
            // again this tick.
            List<QueuedChunk> deferred = new ArrayList<>();
            for (int i = 0; i < budget && System.nanoTime() < deadline; i++) {
                QueuedChunk q = pollNearest(event.getServer());
                if (q == null) break;
                ServerLevel level = event.getServer().getLevel(q.dimension());
                if (level == null) continue;
                LevelChunk chunk = level.getChunkSource().getChunkNow(q.pos().x, q.pos().z);
                if (chunk == null) { away(level, q); continue; }

                // Ground a quake is still moving: held until it is still, since a chunk gets one
                // surface pass ever.
                if (com.jeladastudios.ftsgeology.quake.QuakeQuiet.isQuiet(
                        level, q.pos().getMiddleBlockX(), q.pos().getMiddleBlockZ())) {
                    deferred.add(q);
                    continue;
                }

                Key key = keyOf(level, chunk);
                if (DEEP_CURRENT.contains(key) && (q.deepOnly() || PROCESSED.contains(key))) continue;
                boolean finished = true;
                try {
                    // Deep geology first; a chunk generated with the mod already has it from GeologyFeature.
                    if (!DEEP_CURRENT.contains(key)) {
                        DeepStructure.Report deep = q.deep() != null ? q.deep() : new DeepStructure.Report();
                        long started = System.nanoTime();
                        // In the mod's own world type the rock went down with the ground, as in GeologyFeature.
                        int next = DeepStructure.DONE;
                        try {
                            if (!com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.isOwn(level)) {
                                next = DeepStructure.generate(level, q.pos(), deep, q.column(), deadline);
                            }
                        } catch (RuntimeException e) {
                            GeysersMod.LOGGER.warn("Geology of chunk {} went on without its deep rock: {}", q.pos(), e.toString());
                        }
                        if (next < DeepStructure.DONE) {
                            longestStepNanos = Math.max(longestStepNanos, System.nanoTime() - started);
                            // Out of time part way through: held with its place kept, resumed next tick.
                            deferred.add(new QueuedChunk(q.dimension(), q.pos(), q.deepOnly(), next, deep));
                            finished = false;
                            continue;
                        }
                        RandomSource rng = RandomSource.create(
                                level.getSeed() ^ (((long) q.pos().x) << 32 | (q.pos().z & 0xFFFFFFFFL)));
                        // Each by itself: one that fails costs neither the other nor the surface pass after them.
                        part(q.pos(), "sea ridge", () -> OceanicRidge.generate(level, q.pos(), rng));
                        int[] laid = new int[1];
                        part(q.pos(), "ores", () -> laid[0] = OreGenesis.generate(level, q.pos()));
                        int ore = laid[0];
                        // Timed together with the last slice of the deep pass, because that is when it runs.
                        longestStepNanos = Math.max(longestStepNanos, System.nanoTime() - started);
                        blocksSinceReport += deep.blocks + ore;
                    }
                    // A retrofit gets the deep pass only: nothing that could put a second geyser or
                    // volcano next to one that is already there.
                    if (!q.deepOnly() && !PROCESSED.contains(key)) {
                        if (SurfaceCatchUp.manages(level, q.pos())) {
                            DEEP_CURRENT.add(key);
                            deferred.add(new QueuedChunk(q.dimension(), q.pos(), false));
                            finished = false;
                            continue;
                        }
                        // Springs and geysers read and write past the chunk, which would load an unloaded
                        // neighbour on this thread. Held until the ground around it is in, and the large volcanoes'
                        // cells round it: worked out here they would stand on the server thread's blunt ground; and
                        // in the relief world the ground tiles its springs' water table reads (WaterTable.groundReady),
                        // and the river squares round it.
                        ChunkPos cp = q.pos();
                        if (!areaLoaded(level, cp.x - SURFACE_REACH, cp.z - SURFACE_REACH,
                                cp.x + SURFACE_REACH, cp.z + SURFACE_REACH)
                                || !com.jeladastudios.ftsgeology.volcano.VolcanoField.readyAround(level,
                                        cp.getMiddleBlockX(), cp.getMiddleBlockZ(), VOLCANO_REACH)
                                || !com.jeladastudios.ftsgeology.hydrology.WaterTable.groundReady(level,
                                        cp.getMinBlockX() + 8, cp.getMinBlockZ() + 8)
                                // And the river squares its springs and basin read, made in the background first.
                                || !com.jeladastudios.ftsgeology.hydrology.RiverNetwork.squaresReady(
                                        cp.getMiddleBlockX(), cp.getMiddleBlockZ())
                                // And the giant pools' places its springs keep off.
                                || !GiantPools.warm(level, cp)) {
                            DEEP_CURRENT.add(key);
                            WAITING.add(new QueuedChunk(q.dimension(), cp, false));
                            finished = false;
                            continue;
                        }
                        long started = System.nanoTime();
                        // Nothing of the old sea floor's is put on an island born out of the sea there (round 409).
                        if (!com.jeladastudios.ftsgeology.volcano.island.SeaIslands.covers(level, cp)) {
                            blocksSinceReport += generateInChunk(level, chunk);
                        }
                        surfaceNanos += System.nanoTime() - started;
                    }
                    doneSinceReport++;
                } catch (Exception e) {
                    GeysersMod.LOGGER.warn("Geology retrogen failed for chunk {}: {}", q.pos(), e.toString());
                } finally {
                    if (finished) {
                        if (!q.deepOnly()) {
                            PROCESSED.add(key);
                            SurfaceCatchUp.completed(level, q.pos());
                        }
                        DEEP_CURRENT.add(key);
                    }
                    chunk.setUnsaved(true);
                }
            }
            QUEUE.addAll(deferred);     // back in the queue, but not before this tick is done
        }

        // Logged, so a structure that did not generate can be told from one that is hard to find.
        if (++reportTimer >= 200) {
            reportTimer = 0;
            int generated = GENERATED.getAndSet(0);
            if (doneSinceReport > 0 || generated > 0 || !QUEUE.isEmpty() || !WAITING.isEmpty()) {
                // The longest step is the number that matters with a mod hooking every block change:
                // it has to stay inside retrogen's slice now that a chunk can stop part way through.
                com.jeladastudios.ftsgeology.util.Diagnostics.info("retrogen: {} chunks in the last 10s, {} blocks placed, {} still queued, "
                                + "longest step {} ms; {} chunks got their deep geology at generation ({} blocks, {} of them ore), "
                                + "{} their ground paint; {} groundwater noise columns so far",
                        doneSinceReport, blocksSinceReport, QUEUE.size() + WAITING.size(), ms(longestStepNanos), generated,
                        GENERATED_BLOCKS.getAndSet(0) + GENERATED_ORE.get(), GENERATED_ORE.getAndSet(0),
                        PAINTED.getAndSet(0),
                        com.jeladastudios.ftsgeology.hydrology.WaterTable.noiseColumns());
            }
            if (surfaceNanos > 0) {
                long[] p = SurfaceFeatures.PART_NANOS;
                com.jeladastudios.ftsgeology.util.Diagnostics.info("retrogen surface pass, ms: suitability {}, signs {}, basin {}, soil {}, "
                                + "springs {}, volcanoes {}, geysers {}; springs expected {}",
                        ms(p[0]), ms(p[1]), ms(p[2]), ms(p[3]), ms(p[4]), ms(p[5]),
                        ms(surfaceNanos - p[0] - p[1] - p[2] - p[3] - p[4] - p[5]),
                        String.format(java.util.Locale.ROOT, "%.2f", SurfaceFeatures.EXPECTED_SPRINGS.sumThenReset()));
                java.util.Arrays.fill(p, 0L);
                surfaceNanos = 0;
            }
            doneSinceReport = 0;
            blocksSinceReport = 0;
            longestStepNanos = 0;
        }
    }

    /**
     * Puts back in the queue the waiting chunks whose ground has loaded round them, and sets aside the ones no longer
     * loaded ({@link #AWAY}).
     */
    private static void release(net.minecraft.server.MinecraftServer server) {
        for (java.util.Iterator<QueuedChunk> it = WAITING.iterator(); it.hasNext(); ) {
            QueuedChunk q = it.next();
            ServerLevel level = server.getLevel(q.dimension());
            ChunkPos cp = q.pos();
            if (level == null || level.getChunkSource().getChunkNow(cp.x, cp.z) == null) {
                if (level != null) away(level, q);
                it.remove();
            } else if (areaLoaded(level, cp.x - SURFACE_REACH, cp.z - SURFACE_REACH, cp.x + SURFACE_REACH, cp.z + SURFACE_REACH)
                    && com.jeladastudios.ftsgeology.volcano.VolcanoField.readyAround(level, cp.getMiddleBlockX(), cp.getMiddleBlockZ(), VOLCANO_REACH)
                    && com.jeladastudios.ftsgeology.hydrology.WaterTable.groundReady(level, cp.getMinBlockX() + 8, cp.getMinBlockZ() + 8)
                    && GiantPools.warm(level, cp)) {
                QUEUE.add(q);
                it.remove();
            }
        }
    }

    /**
     * Takes the queued chunk nearest a player, dropping any that are no longer loaded. Nearest first,
     * so a player who moves on is not left waiting behind an old backlog.
     */
    static QueuedChunk pollNearest(net.minecraft.server.MinecraftServer server) {
        QueuedChunk best = null;
        double bestDist = Double.MAX_VALUE;
        java.util.List<QueuedChunk> parked = new ArrayList<>(CANDIDATES);

        for (int i = 0; i < CANDIDATES; i++) {
            QueuedChunk q = QUEUE.poll();
            if (q == null) break;
            ServerLevel level = server.getLevel(q.dimension());
            // Not loaded any more: out of the queue, where cycling it forever is what let the backlog grow without
            // bound. It is queued again when it comes back (AWAY).
            if (level == null || level.getChunkSource().getChunkNow(q.pos().x, q.pos().z) == null) {
                if (level != null) away(level, q);
                continue;
            }

            double d = distanceToNearestPlayer(level, q.pos());
            // The first valid candidate is taken unconditionally: with nobody online every distance
            // is MAX_VALUE, and a strict comparison would never pick one.
            if (best == null || d < bestDist) {
                if (best != null) parked.add(best);
                bestDist = d;
                best = q;
            } else {
                parked.add(q);
            }
        }
        QUEUE.addAll(parked);
        return best;
    }

    static double distanceToNearestPlayer(ServerLevel level, ChunkPos cp) {
        double bx = cp.getMinBlockX() + 8, bz = cp.getMinBlockZ() + 8;
        double best = Double.MAX_VALUE;
        for (net.minecraft.server.level.ServerPlayer p : level.players()) {
            double dx = p.getX() - bx, dz = p.getZ() - bz;
            best = Math.min(best, dx * dx + dz * dz);
        }
        return best;
    }

    /**
     * Builds a dimension-qualified key. {@code getLevel()} on chunk events is
     * {@link org.jetbrains.annotations.Nullable}; when present it is a {@link Level} whose
     * dimension we fold in. The load event of a half-made chunk carries none, though its save did: the world is then
     * asked of the chunk itself, or its stamps were filed under no dimension and its geology was laid a second time.
     */
    static Key keyOf(LevelAccessor levelAccess, ChunkAccess chunk) {
        Object heights = levelAccess == null && chunk instanceof com.jeladastudios.ftsgeology.mixin.ChunkHeightAccessor own
                ? own.fts_geology$heights() : null;
        return key(levelAccess, heights, chunk.getPos().toLong());
    }

    /** The key of a chunk by the level its event names, or by what the chunk was made with where it names none. */
    static Key key(Object level, Object heights, long chunk) {
        return new Key(level instanceof Level l ? l.dimension() : heights instanceof Level h ? h.dimension() : "unknown", chunk);
    }

    /**
     * Records that a chunk got its deep geology while it was being generated, so retrogen never goes
     * over it a second time. Called from world generation threads, which the sets are safe for.
     */
    public static void markDeepCurrent(ResourceKey<Level> dimension, ChunkPos pos, int blocks, int ore) {
        DEEP_CURRENT.add(new Key(dimension, pos.toLong()));
        GENERATED.incrementAndGet();
        GENERATED_BLOCKS.addAndGet(blocks);
        GENERATED_ORE.addAndGet(ore);
    }

    /** Whether a chunk's deep geology went in as it generated. */
    public static boolean deepCurrent(ResourceKey<Level> dimension, ChunkPos pos) {
        return DEEP_CURRENT.contains(new Key(dimension, pos.toLong()));
    }

    /** Records that a chunk's ground was painted while it generated, so retrogen leaves the painting out. */
    public static void markPaintCurrent(ResourceKey<Level> dimension, ChunkPos pos) {
        PAINT_CURRENT.add(new Key(dimension, pos.toLong()));
        PAINTED.incrementAndGet();
    }

    /**
     * Runs one part of a chunk's geology, so that where it fails (another mod's hook on a block set, say) the parts
     * after it are still laid. A chunk is stamped once and gets no second go, so what a failure took with it was lost
     * for good. Any thread.
     */
    static void part(ChunkPos cp, String name, Runnable work) {
        try {
            work.run();
        } catch (RuntimeException e) {
            GeysersMod.LOGGER.warn("Geology of chunk {} went on without its {}: {}", cp, name, e.toString());
        }
    }

    /** The six blocks a block touches. */
    private static final net.minecraft.core.Direction[] SIDES = net.minecraft.core.Direction.values();

    /**
     * Whether a block of rock is part of something built, asked only of ground that was there before (a running level):
     * a player put it there, or a worked block or one with contents touches it. The walls of a room dug before the mod
     * came are plain stone, and rock and ore laid into old chunks were set into them. Bare walls of a cave touch neither.
     */
    static boolean builtRound(LevelAccessor at, net.minecraft.core.BlockPos p) {
        if (!(at instanceof ServerLevel level)) return false;
        if (com.jeladastudios.ftsgeology.quake.PlayerBuilt.contains(level, p)) return true;
        for (net.minecraft.core.Direction d : SIDES) {
            net.minecraft.core.BlockPos q = p.relative(d);
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, q)) continue;
            net.minecraft.world.level.block.state.BlockState s = level.getBlockState(q);
            if (s.hasBlockEntity() || com.jeladastudios.ftsgeology.eruption.EruptionHandler.isWorked(s)) return true;
        }
        return false;
    }

    private static String ms(long nanos) {
        return String.format(java.util.Locale.ROOT, "%.2f", nanos / 1e6);
    }
}
