// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.util.TickBudget;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Finishes surface work that a pre-generator unloaded before its neighbours were ready. One window
 * for the whole server keeps the cost independent of dimension count. Reads use Minecraft's own IO
 * worker, never a new thread, and are polled rather than joined before completion.
 *
 * <p>A region ticket also requests lower statuses outside its FULL square. Every chunk throughout
 * that propagation halo is therefore checked for a saved FULL status before adding a ticket. An
 * incomplete border is retained for a later run. No request is made to generate missing ground.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class SurfaceCatchUp {
    private SurfaceCatchUp() {}
    private static final int REACH = RetrogenHandler.SURFACE_REACH;
    private static final int CHECK_REACH = REACH + ChunkStatus.maxDistance() + 1;
    private static final int TIMEOUT = 1200;
    private static final TicketType<Long> TICKET = TicketType.create("fts_surface_catchup", Long::compareTo, TIMEOUT);
    private static Job active;
    private static int quietTicks, nextCheck;
    private static Object chunkyApi;
    private static java.lang.reflect.Method chunkyRunning;
    private static final java.util.concurrent.ConcurrentLinkedQueue<String> completedWorlds = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static final java.util.concurrent.atomic.AtomicReference<Throwable> callbackError = new java.util.concurrent.atomic.AtomicReference<>();
    private static boolean chunkyFailed;
    private static volatile Object callbackSession;
    private static int lastDone;
    /**
     * Levels an automatic run went through without finishing a chunk, with how many it left: not started by itself
     * again till that count changes (chunks at a pre-generation's edge wait on neighbours that may never come).
     */
    private static final Map<net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level>, Integer> STUCK = new java.util.HashMap<>();
    private static boolean autoStarted;
    private static int lastSkipped;

    private static Store store(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(Store::load, Store::new, "fts_surface_catchup");
    }

    /** Records only unfinished surfaces; a full queue leaves the usual visit-time fallback intact. */
    static void remember(ServerLevel level, RetrogenHandler.QueuedChunk q) {
        long key = q.pos().toLong();
        if (q.deepOnly() || RetrogenHandler.PROCESSED.contains(new RetrogenHandler.Key(level.dimension(), key))) return;
        Store data = store(level);
        if (data.pending.add(key)) data.setDirty();
        else if (!data.pending.contains(key) && !data.overflow) {
            data.overflow = true;
            data.setDirty();
            GeysersMod.LOGGER.warn("Surface catch-up queue full in {}; further chunks wait for a visit", level.dimension().location());
        }
    }

    static void completed(ServerLevel level, ChunkPos pos) {
        Store data = store(level);
        if (data.pending.remove(pos.toLong())) data.setDirty();
    }

    private static boolean nearPlayer(ServerLevel level, ChunkPos pos) {
        int distance = level.getServer().getPlayerList().getSimulationDistance();
        for (var player : level.players()) {
            ChunkPos at = player.chunkPosition();
            if (Math.abs((long) at.x - pos.x) <= distance && Math.abs((long) at.z - pos.z) <= distance) return true;
        }
        return false;
    }

    /** Ticket-loaded background chunks must not start extra surface passes through the normal queue. */
    static boolean manages(ServerLevel level, ChunkPos pos) {
        return active != null && active.level == level && !nearPlayer(level, pos);
    }

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        com.jeladastudios.ftsgeology.command.CommandAccess.register(event.getDispatcher(), Commands.literal("geology").requires(com.jeladastudios.ftsgeology.command.CommandAccess::op).then(Commands.literal("surface")
                .requires(com.jeladastudios.ftsgeology.command.CommandAccess::op).then(Commands.literal("catchup")
                        .executes(context -> start(context.getSource()))
                        .then(Commands.literal("status").executes(context -> status(context.getSource())))
                        .then(Commands.literal("stop").executes(context -> stop(context.getSource()))))));
    }

    private static int start(CommandSourceStack source) {
        for (ServerLevel l : source.getServer().getAllLevels()) {
            Store d = store(l);
            d.stopped = false;
            d.setDirty();
        }
        STUCK.clear();
        autoStarted = false;
        if (active == null && GeyserConfig.RETROGEN_ENABLED.get()) {
            active = new Job(source.getLevel());
            lastDone = lastSkipped = 0;
        }
        return status(source);
    }

    private static int stop(CommandSourceStack source) {
        for (ServerLevel l : source.getServer().getAllLevels()) {
            Store d = store(l);
            d.stopped = true;
            d.setDirty();
        }
        finish();
        return status(source);
    }

    private static int status(CommandSourceStack source) {
        ServerLevel level = active == null ? source.getLevel() : active.level;
        Store data = store(level);
        source.sendSuccess(() -> Component.translatable("command.fts_geology.surface.catchup.status",
                Component.translatable("command.fts_geology.surface.catchup." + (active == null ? "idle" : "running")),
                level.dimension().location(), active == null ? lastDone : active.done,
                data.pending.size(), active == null ? lastSkipped : active.skipped,
                data.overflow ? SurfaceQueue.LIMIT : 0), false);
        source.sendSuccess(() -> Component.translatable("command.fts_geology.surface.catchup.auto",
                GeyserConfig.SURFACE_CATCHUP_AUTO.get(), chunkyApi != null,
                Component.translatable("command.fts_geology.surface.catchup.reason." + reason(level).name().toLowerCase(java.util.Locale.ROOT))), false);
        return 1;
    }

    /** Bind only public API signatures; callbacks never read world state off the server thread. */
    @SubscribeEvent
    public static void started(ServerStartedEvent event) {
        quietTicks = nextCheck = 0;
        chunkyApi = null;
        chunkyRunning = null;
        chunkyFailed = false;
        callbackError.set(null);
        completedWorlds.clear();
        Object session = new Object();
        STUCK.clear();
        autoStarted = false;
        callbackSession = session;
        try {
            Class<?> provider = Class.forName("org.popcraft.chunky.ChunkyProvider");
            Object chunky = provider.getMethod("get").invoke(null);
            chunkyApi = chunky.getClass().getMethod("getApi").invoke(chunky);
            Class<?> api = Class.forName("org.popcraft.chunky.api.ChunkyAPI");
            chunkyRunning = api.getMethod("isRunning", String.class);
            var world = Class.forName("org.popcraft.chunky.api.event.task.GenerationCompleteEvent").getMethod("world");
            api.getMethod("onGenerationComplete", java.util.function.Consumer.class).invoke(chunkyApi,
                    (java.util.function.Consumer<Object>) finished -> {
                        if (callbackSession != session) return;
                        try { completedWorlds.add((String) world.invoke(finished)); }
                        catch (ReflectiveOperationException | LinkageError | RuntimeException e) { callbackError.compareAndSet(null, e); }
                    });
            GeysersMod.LOGGER.info("Surface catch-up: Chunky API found");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            disableChunky(e);
        }
    }

    private static void disableChunky(Throwable e) {
        if (!chunkyFailed) GeysersMod.LOGGER.info("Surface catch-up: without Chunky binding ({})", e.getClass().getSimpleName());
        chunkyFailed = true;
        chunkyApi = null;
        chunkyRunning = null;
    }

    private static boolean chunkyBusy(net.minecraft.server.MinecraftServer server) {
        if (chunkyApi == null) return false;
        try {
            for (ServerLevel level : server.getAllLevels()) {
                String id = level.dimension().location().toString();
                if ((boolean) chunkyRunning.invoke(chunkyApi, id)
                        || (boolean) chunkyRunning.invoke(chunkyApi, level.dimension().location().getPath())) return true;
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) { disableChunky(e); }
        return false;
    }

    private static SurfaceAuto.Reason reason(ServerLevel level) {
        return SurfaceAuto.reason(GeyserConfig.SURFACE_CATCHUP_AUTO.get() && GeyserConfig.RETROGEN_ENABLED.get(),
                store(level).pending.size(), active != null, quietTicks, chunkyBusy(level.getServer()), store(level).stopped);
    }

    private static void auto(net.minecraft.server.MinecraftServer server) {
        Throwable failure = callbackError.getAndSet(null);
        if (failure != null) disableChunky(failure);
        quietTicks = server.getAverageTickTime() < 30 ? Math.min(600, quietTicks + 1) : 0;
        boolean completed = !completedWorlds.isEmpty();
        if (!completed && server.getTickCount() < nextCheck) return;
        nextCheck = server.getTickCount() + 600;
        java.util.Set<String> worlds = new java.util.HashSet<>();
        for (String world; (world = completedWorlds.poll()) != null;) worlds.add(world);
        for (ServerLevel level : server.getAllLevels()) {
            if (completed && !worlds.contains(level.dimension().location().toString())
                    && !worlds.contains(level.dimension().location().getPath())) continue;
            if (reason(level) != SurfaceAuto.Reason.READY) continue;
            Integer stuck = STUCK.get(level.dimension());
            if (stuck != null && stuck == store(level).pending.size()) continue;
            active = new Job(level);
            autoStarted = true;
            lastDone = lastSkipped = 0;
            GeysersMod.LOGGER.info("surface catch-up: {} chunks, started by itself ({})", store(level).pending.size(), level.dimension().location());
            break;
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        auto(event.getServer());
        if (active == null) return;
        Job job = active;
        int tick = event.getServer().getTickCount();
        if (job.held != null && nearPlayer(job.level, job.held)) job.release();
        // Release on timeout or player arrival even without headroom. A paused job holds no ticket.
        if (!GeyserConfig.RETROGEN_ENABLED.get()) { finish(); return; }
        if (job.target != null && (tick - job.started >= (job.target.equals(job.held) ? TIMEOUT - 20 : 6000) || nearPlayer(job.level, job.target))) {
            job.skip();
        }
        if (event.getServer().getAverageTickTime() > 35.0F) { job.release(); return; }
        TickBudget.open(tick);
        long slice = TickBudget.slice(0.15);
        if (slice <= 0) return;
        long deadline = System.nanoTime() + slice;
        try {
            com.jeladastudios.ftsgeology.hydrology.RiverNetwork.mayWait(() -> job.step(deadline, tick));
        } catch (Exception e) {
            GeysersMod.LOGGER.warn("Surface catch-up stopped: {}", e.toString());
            finish();
        }
        if (active != null && tick % 200 == 0) job.report();
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        finish();
        // Save in-memory waits too, before the server flushes its dimension data on shutdown.
        for (var q : RetrogenHandler.QUEUE) {
            ServerLevel level = event.getServer().getLevel(q.dimension());
            if (level != null) remember(level, q);
        }
        for (var q : RetrogenHandler.WAITING) {
            ServerLevel level = event.getServer().getLevel(q.dimension());
            if (level != null) remember(level, q);
        }
        lastDone = lastSkipped = quietTicks = nextCheck = 0;
        callbackSession = null;
        chunkyApi = null;
        completedWorlds.clear();
        STUCK.clear();
        autoStarted = false;
        FULL_SEEN.clear();
        NOT_FULL.clear();
        cacheDim = null;
    }

    private static void finish() {
        if (active == null) return;
        active.release();
        active.report();
        if (autoStarted && active.done == 0) STUCK.put(active.level.dimension(), active.data.pending.size());
        else STUCK.remove(active.level.dimension());
        autoStarted = false;
        lastDone = active.done;
        lastSkipped = active.skipped;
        active = null;
    }

    /** Chunks seen saved FULL, kept across runs (the most recently used 16,384). */
    private static final Map<Long, Boolean> FULL_SEEN = new LinkedHashMap<>(8192, 0.75F, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, Boolean> entry) { return size() > 16_384; }
    };
    /** Chunks read as not FULL, with the server tick they were read: not read again for {@link #NOT_FULL_TICKS}. */
    private static final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap NOT_FULL = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
    private static final int NOT_FULL_TICKS = 6000;
    /** The dimension the two caches are of. */
    private static net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> cacheDim;
    /** The window's four corners and four edge middles, as multiples of its reach. */
    private static final int[][] PROBES = {{-1, -1}, {1, -1}, {-1, 1}, {1, 1}, {0, -1}, {0, 1}, {-1, 0}, {1, 0}};

    private static final class Job {
        final ServerLevel level;
        final Store data;
        final long began = System.nanoTime();
        // Neighbouring row windows reuse disk checks, and so does the next run (round 267): FULL_SEEN.
        final Map<Long, Boolean> full = FULL_SEEN;
        /** How many of the window's corners and edge middles have been looked at, before the rest of it. */
        int probed;
        Long cursor;
        ChunkPos target;
        ChunkPos held;
        int started, checked, done, skipped;
        CompletableFuture<Optional<CompoundTag>> reading;

        Job(ServerLevel level) {
            this.level = level;
            data = store(level);
            // What was not FULL may be by now (a pre-generator ran, a player went by): read again in each run, or a run
            // started on fresh ground turned every target down at once and was marked stuck.
            NOT_FULL.clear();
            // The caches hold one dimension's chunks.
            if (!level.dimension().equals(cacheDim)) {
                FULL_SEEN.clear();
                NOT_FULL.clear();
                cacheDim = level.dimension();
            }
        }

        void release() {
            if (held != null) {
                level.getChunkSource().removeRegionTicket(TICKET, held, REACH, held.toLong());
                held = null;
            }
        }

        void skip() { skipped++; release(); target = null; reading = null; probed = 0; }

        void step(long deadline, int tick) {
            if (target == null) {
                Long next = data.pending.after(cursor);
                if (next == null) { finish(); return; }
                cursor = next;
                target = new ChunkPos(next);
                started = tick;
                checked = 0;
                probed = 0;
                if (nearPlayer(level, target)) { skip(); return; }
            }
            int width = CHECK_REACH * 2 + 1;
            // The window's corners and edge middles first: a chunk at the edge of the ground made so far has one of them
            // missing, and was turned down only after reading most of a row of it (round 267). A chunk read as not FULL
            // is remembered a while (NOT_FULL), across runs, so a run started again does not read it again.
            while (probed < PROBES.length) {
                int[] o = PROBES[probed];
                ChunkPos pos = new ChunkPos(target.x + o[0] * CHECK_REACH, target.z + o[1] * CHECK_REACH);
                Boolean present = present(pos, tick);
                if (present == null) return;
                if (!present) { skip(); return; }
                probed++;
            }
            // At most eight IO submissions per tick, with only one outstanding read.
            for (int scans = 0, reads = 0; checked < width * width && scans < 256 && reads < 8
                    && System.nanoTime() < deadline; scans++) {
                ChunkPos pos = new ChunkPos(target.x + checked % width - CHECK_REACH,
                        target.z + checked / width - CHECK_REACH);
                if (!full.containsKey(pos.toLong()) && reading == null) reads++;
                Boolean present = present(pos, tick);
                if (present == null) return;
                if (!present) { skip(); return; }
                checked++;
            }
            if (checked < width * width || System.nanoTime() >= deadline) return;
            if (held == null || !held.equals(target)) {
                // Add before dropping the previous window, retaining their shared loaded chunks.
                level.getChunkSource().addRegionTicket(TICKET, target, REACH, target.toLong());
                release();
                held = target;
                started = tick;
            }
            if (!RetrogenHandler.areaLoaded(level, target.x - REACH, target.z - REACH, target.x + REACH, target.z + REACH)) return;
            var chunk = level.getChunkSource().getChunkNow(target.x, target.z);
            RetrogenHandler.Key key = RetrogenHandler.keyOf(level, chunk);
            if (!RetrogenHandler.PROCESSED.contains(key)) {
                // Deep work belongs to the normal incremental queue, which still runs under our window.
                if (!RetrogenHandler.DEEP_CURRENT.contains(key)) return;
                if (com.jeladastudios.ftsgeology.quake.QuakeQuiet.isQuiet(level, target.getMiddleBlockX(), target.getMiddleBlockZ())) return;
                if (!com.jeladastudios.ftsgeology.volcano.VolcanoField.readyAround(level,
                        target.getMiddleBlockX(), target.getMiddleBlockZ(), REACH * 16 + 16)
                        || !com.jeladastudios.ftsgeology.hydrology.WaterTable.groundReady(level,
                        target.getMiddleBlockX(), target.getMiddleBlockZ())) return;
                if (System.nanoTime() >= deadline) return;
                // The existing surface pass is indivisible. Never start a second one in this tick.
                // By itself: one chunk that fails is done with, and the run goes on to the next.
                RetrogenHandler.part(target, "last surface parts", () -> SurfaceFeatures.generateInChunk(level, chunk));
                RetrogenHandler.PROCESSED.add(key);
                chunk.setUnsaved(true);
            }
            completed(level, target);
            done++;
            target = null;
        }

        /**
         * Whether a chunk is saved FULL: from the caches, or read from disk (one read outstanding); null while it is
         * being read.
         */
        Boolean present(ChunkPos pos, int tick) {
            long k = pos.toLong();
            if (full.containsKey(k)) return Boolean.TRUE;
            if (NOT_FULL.containsKey(k) && tick - NOT_FULL.get(k) < NOT_FULL_TICKS) return Boolean.FALSE;
            if (reading == null) reading = level.getChunkSource().chunkMap.read(pos);
            if (!reading.isDone()) return null;
            Optional<CompoundTag> tag;
            try {
                tag = reading.join();
            } catch (java.util.concurrent.CompletionException | java.util.concurrent.CancellationException e) {
                // A damaged chunk: what waits beside it is passed over, and the run goes on. It used to end here, at the
                // same chunk each time.
                GeysersMod.LOGGER.warn("Surface catch-up cannot read chunk {} of {}: {}", pos, level.dimension().location(), e.toString());
                tag = Optional.empty();
            }
            reading = null;
            boolean is = tag.isPresent() && "minecraft:full".equals(tag.get().getString("Status"));
            if (is) {
                full.put(k, true);
                NOT_FULL.remove(k);
            } else {
                if (NOT_FULL.size() > 16_384) NOT_FULL.clear();
                NOT_FULL.put(k, tick);
            }
            return is;
        }

        /** In the log at INFO only when a chunk was done since, or every ten minutes; else in the verbose log. */
        int reportedDone = -1;
        long reportedAt;

        void report() {
            double seconds = Math.max(0.001, (System.nanoTime() - began) / 1.0e9);
            String line = String.format(java.util.Locale.ROOT, "Surface catch-up %s: %d done, %d left, %d deferred, %.2f chunks/s",
                    level.dimension().location(), done, data.pending.size(), skipped, done / seconds);
            long now = System.nanoTime();
            if (done != reportedDone || now - reportedAt > 600_000_000_000L) {
                reportedDone = done;
                reportedAt = now;
                GeysersMod.LOGGER.info(line);
            } else {
                com.jeladastudios.ftsgeology.util.Diagnostics.info(line);
            }
        }
    }

    private static final class Store extends SavedData {
        final SurfaceQueue pending = new SurfaceQueue();
        boolean overflow, stopped;
        static Store load(CompoundTag tag) {
            Store data = new Store();
            for (long key : tag.getLongArray("chunks")) data.pending.add(key);
            data.overflow = tag.getBoolean("overflow");
            data.stopped = tag.getBoolean("stoppedByHand");
            return data;
        }
        @Override public CompoundTag save(CompoundTag tag) {
            tag.putLongArray("chunks", pending.snapshot());
            tag.putBoolean("overflow", overflow);
            tag.putBoolean("stoppedByHand", stopped);
            return tag;
        }
    }
}
