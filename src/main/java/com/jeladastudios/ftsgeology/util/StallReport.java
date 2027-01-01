// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.hydrology.DrainageLattice;
import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.volcano.VolcanoField;
import com.jeladastudios.ftsgeology.worldgen.relief.ParallelFeatures;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround;
import net.minecraft.Util;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLPaths;
import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.CompletionException;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Writes every thread's stack to a file when the game stands still: when the server thread stops finishing ticks for a
 * while, when players wait for chunks and none is made though the ticks go on, and when the saving of a world that is being
 * closed does not come to an end.
 *
 * <p>A hang in a large pack otherwise leaves only a frozen game behind. The stacks show what the server
 * was waiting on and who holds it; before them stand the memory in use and what the generator had under way. Reads nothing
 * from the world but whether the chunks round the players are there, once in five seconds, and writes only that one file,
 * from a thread of its own that nothing waits for.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class StallReport {

    private StallReport() {}

    private static final int STACK_DEPTH = 60;

    private static volatile long lastTick = System.nanoTime();
    private static volatile Thread watcher;
    /** Whether a server is up and ticking, so that a late tick means it is held up. */
    private static volatile boolean ticking;
    /** Since when the server has been closing its world, or 0. */
    private static volatile long closing;
    /** How long chunks had been missing round a player, for the watcher to write about; 0 for nothing to write. */
    private static volatile long chunksLate;
    /** The chunks the server has finished, counted on its own thread. */
    private static volatile long finished;
    private static final ChunkWait CHUNKS = new ChunkWait();
    /** Reports written since the server started: the first begins the file anew, and there are never more than a few. */
    private static int reports;
    private static final int MOST_REPORTS = 5;

    /** How long no chunk may come while a player waits for one, and how long a world may take to close: seconds at the least. */
    static final int CHUNKS_SECONDS = 60, CLOSING_SECONDS = 60;
    /** How often the chunks round the players are looked for, ticks, and how far out, chunks. */
    private static final int LOOK_EVERY = 100, LOOK_OUT = 9;
    /** From when on a tick counts as held up, and for how long the far view stands back for it at the most. */
    private static final long HELD_UP = 400_000_000L, PATIENCE = 15_000_000_000L;

    /**
     * Holds a far view worker back while the server thread stands in a tick, waiting for the ground of a country nobody has
     * been to: a dozen of them at a time took the processors the wait was for. Called between two pieces of work, where the
     * worker holds nothing another thread waits for. A game that is paused, a server that is not up, and one that has been
     * gone for longer than {@link #PATIENCE} hold nobody back.
     */
    public static void giveWay() {
        while (ticking) {
            long late = System.nanoTime() - lastTick;
            if (late < HELD_UP || late > PATIENCE || paused()) return;
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        long now = System.nanoTime();
        lastTick = now;
        if (watcher == null || !ticking || event.getServer().getTickCount() % LOOK_EVERY != 0) return;
        long made = finished + com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator.chunksMade();
        long late = CHUNKS.look(now, made, () -> chunkMissing(event.getServer()),
                Math.max(CHUNKS_SECONDS, GeyserConfig.STALL_REPORT_SECONDS.get()) * 1_000_000_000L);
        if (late > 0) chunksLate = late;
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel) finished++;
    }

    /** Whether a player stands near a chunk that is not there. On the server's thread; loads nothing and waits for nothing. */
    private static boolean chunkMissing(MinecraftServer server) {
        // One short of the edge: the outermost ring comes and goes with the player's step.
        int out = Math.min(LOOK_OUT, server.getPlayerList().getViewDistance() - 1);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            ServerLevel level = p.serverLevel();
            if (p.isSpectator() && !level.getGameRules().getBoolean(GameRules.RULE_SPECTATORSGENERATECHUNKS)) continue;
            int cx = p.chunkPosition().x, cz = p.chunkPosition().z;
            for (int dx = -out; dx <= out; dx++) {
                for (int dz = -out; dz <= out; dz++) {
                    try {
                        if (level.getChunkSource().getChunkNow(cx + dx, cz + dz) == null) return true;
                    } catch (CompletionException e) {
                        // One that failed says so to whoever asks for it.
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Tells when players have waited so long for chunks with none made at all. One report until one is made again. */
    static final class ChunkWait {
        /** Looks further apart than this had no ticks between them (a paused game, a server held up): counted from anew. */
        static final long GAP = 20_000_000_000L;
        private long since, last, made = -1;
        private boolean told, looked;

        /**
         * How long chunks have been waited for, once that is {@code limit} or more and was not told yet, else 0;
         * {@code missing} is asked only where none was made since the last look.
         */
        long look(long now, long madeNow, BooleanSupplier missing, long limit) {
            boolean gap = !looked || now - last > GAP;
            looked = true;
            last = now;
            if (madeNow != made || gap || !missing.getAsBoolean()) {
                made = madeNow;
                since = now;
                told = false;
                return 0;
            }
            if (told || now - since < limit) return 0;
            told = true;
            return now - since;
        }

        void clear() {
            since = last = 0;
            made = -1;
            told = looked = false;
        }
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        stop();
        ticking = true;
        closing = 0;
        chunksLate = 0;
        reports = 0;
        CHUNKS.clear();
        GenerationFailures.clear();
        int seconds = GeyserConfig.STALL_REPORT_SECONDS.get();
        if (seconds <= 0) return;
        MinecraftServer server = event.getServer();
        lastTick = System.nanoTime();
        Thread t = new Thread(() -> watch(server, seconds * 1_000_000_000L), "FTsGeology stall watch");
        t.setDaemon(true);
        watcher = t;
        t.start();
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        ticking = false;
        // The watcher stays: a chunk that is never finished keeps the world from being saved for as long.
        closing = System.nanoTime();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        ticking = false;
        stop();
    }

    private static void stop() {
        Thread t = watcher;
        watcher = null;
        if (t != null) t.interrupt();
    }

    private static void watch(MinecraftServer server, long limit) {
        boolean reported = false, closingTold = false;
        while (watcher == Thread.currentThread()) {
            try {
                Thread.sleep(5000);
            } catch (InterruptedException e) {
                return;
            }
            try {
                long begun = closing, now = System.nanoTime();
                if (begun != 0) {
                    if (!closingTold && now - begun >= CLOSING_SECONDS * 1_000_000_000L) {
                        closingTold = true;
                        long s = (now - begun) / 1_000_000_000L;
                        write(server, "The world has been closing for " + s + " s and is not saved yet");
                    }
                    continue;
                }
                long late = chunksLate;
                if (late != 0) {
                    chunksLate = 0;
                    write(server, "Players have waited for chunks for " + late / 1_000_000_000L
                            + " s and not one was made, though the server ticks");
                }
                long quiet = now - lastTick;
                if (quiet < limit) {
                    reported = false;
                } else if (!reported && server.isRunning() && !paused()) {
                    // Once per stall: the stacks at the start of it are the useful ones.
                    reported = true;
                    write(server, "The server thread has not finished a tick for " + quiet / 1_000_000_000L + " s");
                }
            } catch (Throwable t) {
                // A full heap, most likely: the watch goes on, and what can still be said is.
                GeysersMod.LOGGER.warn("The stall report could not be written: {}", t.toString());
            }
        }
    }

    /** A paused single player game stops ticking on purpose. */
    private static boolean paused() {
        return FMLEnvironment.dist.isClient() && com.jeladastudios.ftsgeology.client.ClientPause.isPaused();
    }

    private static void write(MinecraftServer server, String what) {
        if (reports >= MOST_REPORTS) return;
        ThreadMXBean mx = ManagementFactory.getThreadMXBean();
        StringBuilder out = new StringBuilder(1 << 16);
        out.append(what).append(".\n").append(LocalDateTime.now().withNano(0)).append(", FT's Geology ")
                .append(ModList.get().getModContainerById(GeysersMod.MODID)
                        .map(c -> c.getModInfo().getVersion().toString()).orElse("?"));
        if (TestBuild.name() != null) out.append(", test build ").append(TestBuild.name());
        out.append("\n\n");
        memory(out);
        part(out, "Generator", () -> "river squares " + RiverNetwork.pending() + ", ground: " + ReliefGround.pending()
                + ", volcanoes: " + VolcanoField.pending() + ", helpers out " + IdleHands.out() + ", waits given up "
                + DrainageLattice.waitedOutCount());
        part(out, "Features side by side", ParallelFeatures::state);
        part(out, "Background workers", () -> Util.backgroundExecutor().toString());
        for (ServerLevel level : server.getAllLevels()) {
            part(out, level.dimension().location().toString(), () -> level.getChunkSource().gatherStats() + ", tasks waiting "
                    + level.getChunkSource().getPendingTasksCount() + ", players " + level.players().size());
        }
        out.append("Chunks that failed: ").append(GenerationFailures.count())
                .append(", helpers that failed: ").append(GenerationFailures.helpers()).append('\n');
        for (String f : GenerationFailures.last()) out.append("    ").append(f).append('\n');
        out.append('\n');
        long[] deadlocked = mx.findDeadlockedThreads();
        out.append("Deadlocked thread ids: ").append(deadlocked == null ? "none" : Arrays.toString(deadlocked))
                .append("\n\n");
        long serverId = server.getRunningThread().getId();
        ThreadInfo[] infos = mx.dumpAllThreads(true, true);
        // The server thread first, then the rest by name.
        Arrays.sort(infos, Comparator.comparing((ThreadInfo i) -> i.getThreadId() != serverId)
                .thenComparing(ThreadInfo::getThreadName));
        for (ThreadInfo info : infos) {
            out.append('"').append(info.getThreadName()).append("\" id=").append(info.getThreadId())
                    .append(' ').append(info.getThreadState());
            if (info.getLockName() != null) out.append(" on ").append(info.getLockName());
            if (info.getLockOwnerName() != null) out.append(" held by \"").append(info.getLockOwnerName()).append('"');
            out.append('\n');
            StackTraceElement[] stack = info.getStackTrace();
            for (int i = 0; i < Math.min(stack.length, STACK_DEPTH); i++) out.append("    at ").append(stack[i]).append('\n');
            if (stack.length > STACK_DEPTH) out.append("    ...\n");
            out.append('\n');
        }
        Path file = FMLPaths.GAMEDIR.get().resolve("logs").resolve("fts_geology_stall.txt");
        try {
            Files.createDirectories(file.getParent());
            if (reports == 0) {
                Files.writeString(file, out);
            } else {
                Files.writeString(file, "\n==========\n\n" + out, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
            reports++;
            GeysersMod.LOGGER.warn("{}; thread stacks written to {}", what, file);
        } catch (IOException e) {
            GeysersMod.LOGGER.warn("{}; could not write {}: {}", what, file, e.toString());
        }
    }

    private static void memory(StringBuilder out) {
        Runtime r = Runtime.getRuntime();
        out.append("Memory: ").append(r.totalMemory() - r.freeMemory() >> 20).append(" MB used, ")
                .append(r.totalMemory() >> 20).append(" MB taken, ").append(r.maxMemory() >> 20).append(" MB at the most");
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            out.append("; ").append(gc.getName()).append(' ').append(gc.getCollectionCount()).append(" times, ")
                    .append(gc.getCollectionTime()).append(" ms");
        }
        out.append('\n');
    }

    /** One line of what stands in a queue, read from outside while others work on it: what cannot be read is said so. */
    private static void part(StringBuilder out, String name, Supplier<String> what) {
        String said;
        try {
            said = what.get();
        } catch (RuntimeException e) {
            said = "not to be read (" + e + ")";
        }
        out.append(name).append(": ").append(said).append('\n');
    }
}
