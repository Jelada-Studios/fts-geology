// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.toml.TomlFormat;
import com.electronwill.nightconfig.toml.TomlParser;
import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.tectonics.TectonicMap;
import com.jeladastudios.ftsgeology.volcano.VolcanoBuilder;
import com.jeladastudios.ftsgeology.volcano.VolcanoField;
import com.jeladastudios.ftsgeology.worldgen.terrain.DemLibrary;
import com.jeladastudios.ftsgeology.worldgen.terrain.LandmarkSites;
import com.jeladastudios.ftsgeology.worldgen.terrain.SearchThread;
import com.jeladastudios.ftsgeology.worldgen.terrain.SiteWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A relief world that is not made yet, for the map on the world creation screen (round 416): the generator set up from
 * the seed, the chosen climate and the screen's own registries, exactly as a server's opening sets it up
 * ({@link TerrainContext#openPreview}), and asked for its ground, biomes, plates, rivers and volcanoes. No level, no
 * chunk and no server is made, and what it answers is what the world will have, since it is the same code.
 *
 * <p>The generator's tables are the game's only ones (one world at a time), so there is one preview at a time and never
 * one beside a running server. They are opened and let go on a thread of its own, one after another: a preview closes
 * only once each of its workers has stopped, and a server about to start waits for that ({@link #onServerAboutToStart}),
 * so nothing worked out for one seed can be left in another's tables. Its workers run at the lowest priority on half the
 * machine's cores.</p>
 *
 * <p>The generator is a copy of the screen's, written out and read back as a saved world's is. The screen's own is the one
 * the world will be made with, and a biome source keeps what it has been asked (and what TerraBlender has set in it).</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class ReliefPreview {

    /** What a preview is of. {@code access} has every layer's registries, {@code generator} is the screen's (copied). */
    public record Setup(RegistryAccess access, ChunkGenerator generator, int bottom, int height, long seed, boolean structures,
                        double biomeSize, double temperatureOffset) {}

    /**
     * SKETCH: set up, and the search for the named mountains' and Yellowstone's places still on, which every full reading
     * of the ground waits for; only {@link #sketch} can be asked.
     */
    public enum State { OPENING, SKETCH, READY, FAILED, CLOSED }

    /** Parts of the map that may fail, over as many as have come out, before the whole of it is given up. */
    private static final int FAILURES = 20;
    /** How many of them are written to the log with all they have to say. */
    private static final int TOLD = 3;

    /** A named place of the world: "yellowstone", "everest", "k2" or "matterhorn". */
    public record Place(String name, int x, int z) {}

    /** A place fit to start at: the column, the ground's height there and its biome. */
    public record Spot(int x, int y, int z, Holder<Biome> biome) {}

    /** How far from where the player clicked a fit place is looked for, blocks. */
    private static final int LOOK = 3000;
    /** How long the rivers and volcanoes round a picked place are waited for, milliseconds. */
    private static final long ASK_MS = 6_000;

    /** Opens and closes previews, one after another. */
    private static final ExecutorService CONTROL = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FTs Geology start map");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    private static ReliefPreview current;

    private final Setup setup;
    private final ThreadPoolExecutor pool;
    private volatile State state = State.OPENING;
    /** Whether it failed because the game had no memory left for it. */
    private volatile boolean outOfMemory;
    /** How many pieces of work have failed, and how many have come out. */
    private final java.util.concurrent.atomic.AtomicInteger failures = new java.util.concurrent.atomic.AtomicInteger(),
            successes = new java.util.concurrent.atomic.AtomicInteger();
    private volatile boolean closed;
    /** The thread that sets the preview up, called off with it. */
    private volatile SearchThread setting;
    private volatile SiteWorld world;
    /** Whether a slow question about a picked place is being answered. */
    private final AtomicBoolean asking = new AtomicBoolean();
    private volatile List<Place> places = List.of();
    /** How long the setting up took, ms, for the log. */
    private volatile long openedIn;
    /** Set once the tables have been filled in for this preview, so they have to be let go. */
    private volatile boolean opened;

    private ReliefPreview(Setup setup) {
        this.setup = setup;
        int threads = Math.max(1, Math.min(6, Runtime.getRuntime().availableProcessors() / 2));
        AtomicLong n = new AtomicLong();
        this.pool = new ThreadPoolExecutor(threads, threads, 1, TimeUnit.SECONDS, new PriorityBlockingQueue<>(), r -> {
            Thread t = new Thread(r, "FTs Geology start map " + n.incrementAndGet());
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
    }

    /** Begins a preview, any other closed first; it is ready a little later ({@link #state}). Any thread. */
    public static ReliefPreview open(Setup setup) {
        ReliefPreview p = new ReliefPreview(setup);
        synchronized (CONTROL) {
            if (current != null) current.close();
            current = p;
        }
        CONTROL.execute(p::begin);
        return p;
    }

    /** Lets the preview go: its work stops at the next step, and its tables are emptied once it has. Does not wait. */
    public void close() {
        if (closed) return;
        closed = true;
        if (state != State.FAILED) state = State.CLOSED;
        SearchThread t = setting;
        if (t != null) t.callOff();
        pool.getQueue().clear();
        // Only where the tables are this preview's: with a server running none ever is, and its world must not hear this.
        if (opened) TerrainContext.callOffPreview(true);
        CONTROL.execute(this::end);
    }

    /**
     * Gives the whole map up: the screen says so, and its tables are let go at once, since a map that ran out of memory
     * would otherwise leave none for the world the player goes on to make.
     */
    private void fail(Throwable e) {
        if (closed || state == State.FAILED) return;
        outOfMemory = memory(e);
        state = State.FAILED;
        if (outOfMemory) {
            Runtime r = Runtime.getRuntime();
            GeysersMod.LOGGER.error("Start map: out of memory, {} of {} MB in use; the map of seed {} is given up, the world can still be made",
                    (r.totalMemory() - r.freeMemory()) >> 20, r.maxMemory() >> 20, setup.seed());
        } else {
            GeysersMod.LOGGER.error("Start map: the map of seed {} could not be drawn; the world can still be made", setup.seed(), e);
        }
        close();
    }

    /** Whether an error is the game's memory running out, itself or in the wrapping another thread handed it on in. */
    static boolean memory(Throwable e) {
        for (int i = 0; e != null && i < 16; i++, e = e.getCause()) if (e instanceof OutOfMemoryError) return true;
        return false;
    }

    /** Whether so many parts of a map have failed that nothing will come of it. */
    static boolean hopeless(int failures, int successes) {
        return failures >= FAILURES && failures > successes;
    }

    /** A server is about to open its own world in the same tables: any preview is let go first, and waited for. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        synchronized (CONTROL) {
            if (current == null) return;
            current.close();
            current = null;
        }
        long t0 = System.nanoTime();
        try {
            CONTROL.submit(() -> {}).get();
            GeysersMod.LOGGER.info("Start map: the new world waited {} ms for it to close", (System.nanoTime() - t0) / 1_000_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException e) {
            GeysersMod.LOGGER.warn("Start map: did not close cleanly ({})", e.toString());
        }
    }

    /**
     * On a thread made for it: the generator remembers the last tile or point a thread asked for, and a thread that
     * served another seed's preview would carry that over.
     */
    private void begin() {
        // Not at the lowest priority as the drawing is: it is one thread, and the player waits for it.
        SearchThread t = new SearchThread(this::setUp, "FTs Geology start map setup");
        setting = t;
        if (closed) return;
        t.start();
        try {
            t.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void setUp() {
        if (closed) return;
        if (ServerLifecycleHooks.getCurrentServer() != null) {
            fail(new IllegalStateException("a world is still open"));
            return;
        }
        long t0 = System.nanoTime();
        try {
            config();
            ChunkGenerator own = copy(setup.access(), setup.generator());
            if (!(own instanceof ReliefChunkGenerator relief)) throw new IllegalStateException("not the relief generator: " + own.getClass().getName());
            opened = true;
            SiteWorld w = TerrainContext.openPreview(setup.access(), relief, LevelHeightAccessor.create(setup.bottom(), setup.height()),
                    setup.seed(), setup.structures(), setup.biomeSize(), setup.temperatureOffset());
            ServerThreadGround.mapping(true);
            world = w;
            if (!closed) state = State.SKETCH;
            GeysersMod.LOGGER.info("Start map: seed {} open for a sketch in {} ms", setup.seed(), (System.nanoTime() - t0) / 1_000_000);
            List<Place> named = new ArrayList<>();
            ReliefYellowstone.Site y = ReliefYellowstone.site();
            if (y != null) named.add(new Place("yellowstone", y.x(), y.z()));
            for (LandmarkSites.Site m : LandmarkSites.all(setup.seed(), TerrainContext.params())) {
                named.add(new Place(DemLibrary.LANDMARKS[m.which()], m.x(), m.z()));
            }
            places = List.copyOf(named);
            openedIn = (System.nanoTime() - t0) / 1_000_000;
            if (!closed) state = State.READY;
            GeysersMod.LOGGER.info("Start map: seed {} set up in {} ms, {} named places", setup.seed(), openedIn, named.size());
        } catch (java.util.concurrent.CancellationException | VolcanoField.GivenUp e) {
            GeysersMod.LOGGER.info("Start map: seed {} called off", setup.seed());
        } catch (RuntimeException | Error e) {
            // Called off under one of its helpers, which hand it on in a wrapping of their own.
            fail(e);
        }
    }

    private void end() {
        pool.shutdown();
        pool.getQueue().clear();
        try {
            // For as long as it takes: a worker still reading the tables while they are emptied, or while the next world
            // fills them, is the one thing that must not happen. The longest single step is a second or two.
            while (!pool.awaitTermination(10, TimeUnit.SECONDS)) GeysersMod.LOGGER.warn("Start map: still waiting for its workers");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        TerrainContext.callOffPreview(false);
        if (!opened) return;
        opened = false;
        ServerThreadGround.mapping(false);
        TerrainContext.closePreview();
        world = null;
        GeysersMod.LOGGER.info("Start map: closed");
    }

    /**
     * The server config as a new world would get it: the game's defaultconfigs/fts_geology.toml, or the mod's own values.
     * No world is open, so none is loaded; the next world that opens loads its own over it.
     */
    private static void config() {
        if (GeyserConfig.SPEC.isLoaded()) return;
        CommentedConfig c = TomlFormat.newConfig();
        Path file = FMLPaths.GAMEDIR.get().resolve("defaultconfigs").resolve("fts_geology.toml");
        try {
            if (Files.isRegularFile(file)) c = new TomlParser().parse(Files.readString(file, StandardCharsets.UTF_8));
        } catch (Exception e) {
            GeysersMod.LOGGER.warn("Start map: {} could not be read ({}); the mod's own values are taken", file, e.toString());
            c = TomlFormat.newConfig();
        }
        GeyserConfig.SPEC.correct(c);
        GeyserConfig.SPEC.acceptConfig(c);
    }

    /** The generator written out and read back, as a world's is from its level data; its climate list its own too. */
    private static ChunkGenerator copy(RegistryAccess access, ChunkGenerator generator) {
        RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, access);
        Tag written = ChunkGenerator.CODEC.encodeStart(ops, generator).getOrThrow(false, e -> {});
        ChunkGenerator read = ChunkGenerator.CODEC.parse(ops, written).getOrThrow(false, e -> {});
        return net.minecraftforge.fml.ModList.get().isLoaded("terrablender") ? ownList(access, read, written) : read;
    }

    /**
     * With TerraBlender: it marks the climate's list of biomes as set up for a seed, and a list named by its preset is the
     * registry's, shared by every world. The map gets a list of its own, or the world would be made with the map's
     * regions.
     */
    private static ChunkGenerator ownList(RegistryAccess access, ChunkGenerator read, Tag written) {
        try {
            if (!(read instanceof ReliefChunkGenerator relief)
                    || !(relief.getBiomeSource() instanceof com.jeladastudios.ftsgeology.worldgen.terrain.GeologyBiomeSource ours)
                    || !(ours.parent() instanceof net.minecraft.world.level.biome.MultiNoiseBiomeSource)) return read;
            String preset = ((CompoundTag) written).getCompound("biome_source").getCompound("parent").getString("preset");
            if (preset.isEmpty()) return read;
            var list = access.registryOrThrow(net.minecraft.core.registries.Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                    .get(new net.minecraft.resources.ResourceLocation(preset));
            if (list == null) return read;
            var own = net.minecraft.world.level.biome.MultiNoiseBiomeSource.createFromList(
                    new Climate.ParameterList<>(list.parameters().values()));
            return new ReliefChunkGenerator(ours.withParent(own), relief.generatorSettings());
        } catch (RuntimeException e) {
            GeysersMod.LOGGER.warn("Start map: the climate's list could not be copied ({})", e.toString());
            return read;
        }
    }

    // === What the screen asks ==============================================

    public State state() {
        return state;
    }

    /** Whether a failed preview had too little memory. */
    public boolean outOfMemory() {
        return outOfMemory;
    }

    public boolean closed() {
        return closed;
    }

    public List<Place> places() {
        return places;
    }

    private record Job(long order, Runnable work, ReliefPreview of) implements Runnable, Comparable<Job> {
        @Override
        public void run() {
            if (of.closed) return;
            try {
                work.run();
                of.successes.incrementAndGet();
            } catch (VolcanoField.GivenUp e) {
                // Closed in the middle of a cell.
            } catch (RuntimeException | Error e) {
                if (of.closed) return;
                int n = of.failures.incrementAndGet();
                if (memory(e) || hopeless(n, of.successes.get())) of.fail(e);
                else if (n <= TOLD) GeysersMod.LOGGER.error("Start map: a part of the map failed", e);
            }
        }

        @Override
        public int compareTo(Job o) {
            return Long.compare(order, o.order);
        }
    }

    /** Leaves a piece of work to the preview's own threads, the lowest {@code order} first. */
    public void work(long order, Runnable work) {
        if (closed || state != State.READY && state != State.SKETCH) return;
        try {
            pool.execute(new Job(order, work, this));
        } catch (java.util.concurrent.RejectedExecutionException e) {
            // Closed meanwhile.
        }
    }

    /** Takes back the work not begun yet: the view has moved, and the screen orders it anew. */
    public void drop() {
        pool.getQueue().clear();
    }

    /** How many pieces of work are done at once. */
    public int threads() {
        return pool.getMaximumPoolSize();
    }

    /** The broad ground at a column with none of the named mountains on it, nor Yellowstone: ready before they are found. */
    public double sketch(int x, int z) {
        return ReliefYellowstone.without(() -> ReliefGround.sketchAt(x, z));
    }

    /** The broad ground at a column, no valley in it: a few microseconds. */
    public double coarse(int x, int z) {
        return ReliefGround.coarseAt(x, z);
    }

    /** The ground at a column with its valleys: the first column of each 256-block square costs some fifteen milliseconds. */
    public double exact(int x, int z) {
        return ReliefGround.exactAt(x, z);
    }

    /** The biome on ground this high, as the climate and the plates give it, no shore's or river's refinement in it. */
    public Holder<Biome> biome(int x, int z, double ground) {
        return biome(x, z, ground, false);
    }

    /**
     * The same; {@code close} where the map reads the finished ground anyway ({@link #exact}): the biomes laid by the
     * landform, a river's plain, a swamp, are then the world's own to the block, and not told from the broad shape.
     */
    public Holder<Biome> biome(int x, int z, double ground, boolean close) {
        int y = (int) Math.floor(Math.max(ground, ReliefGround.SEA)) + 1;
        return ServerThreadGround.onMap(close, () -> world.generator().getBiomeSource().getNoiseBiome(QuartPos.fromBlock(x),
                QuartPos.fromBlock(y), QuartPos.fromBlock(z), world.random().sampler()));
    }

    /** The plate at a column, its nearest boundary and how far that is. */
    public PlateSample plate(int x, int z) {
        return TectonicMap.sampleCached(world, x, z);
    }

    /** The river or lake nearest a column, if one is near; the first question of a 512-block square takes up to a second. */
    public RiverNetwork.At river(int x, int z) {
        return RiverNetwork.at(x, z);
    }

    public boolean rivers() {
        return RiverNetwork.ready();
    }

    /** The edge of the squares large volcanoes are sited by, blocks: at most one to a square. */
    public int volcanoCell() {
        return VolcanoField.cell();
    }

    /** The large volcano of one of those squares, or null: up to a few seconds. */
    public VolcanoField.Site volcano(int cx, int cz) {
        return VolcanoField.siteOf(world, cx, cz, new VolcanoField.Watch() {
            @Override
            public boolean stopped() {
                return closed;
            }

            @Override
            public void ring(int done, int of) {}

            @Override
            public void pace() {
                if (closed) throw new VolcanoField.GivenUp();
            }
        });
    }

    /** The ground with a large volcano's mountain on it. */
    public double withVolcano(VolcanoField.Site site, int x, int z, double ground) {
        int g = (int) Math.floor(ground), top = VolcanoBuilder.mapTop(world, site, x, z, ground);
        return top == g ? ground : top + 0.5;
    }

    /**
     * The column nearest a point where a player can start: dry, level ground with no river or lake at it and out of every
     * large volcano's reach. The rules are the other start places' ({@link ReliefStartPlace}), but for the height: who
     * points at a high plateau means it. Null where none lies within {@value #LOOK} blocks. Takes from a moment to several
     * seconds; on the preview's own threads only. The first question about the rivers of a far country can take most of a
     * minute: past {@value #ASK_MS} ms such a question is left open, and the new world, which has to work the same rivers
     * out round its spawn, asks it again ({@link ReliefStartPlace#picked}).
     */
    public Spot fit(int x, int z) {
        int sea = ReliefGround.SEA;
        long until = 0;
        for (int r = 0, step = 16; r <= LOOK; r += step) {
            step = r < 128 ? 16 : r < 512 ? 32 : 64;
            int n = r == 0 ? 1 : Math.max(8, (int) Math.round(2 * Math.PI * r / step));
            for (int k = 0; k < n; k++) {
                if (closed) return null;
                double a = 2 * Math.PI * k / n;
                int px = x + (int) Math.round(Math.cos(a) * r), pz = z + (int) Math.round(Math.sin(a) * r);
                // The broad ground first: out at sea nothing else is worth asking.
                if (ReliefGround.coarseAt(px, pz) < sea - 2 || !ReliefSpawn.dry(px, pz, sea, Integer.MAX_VALUE)) continue;
                if (until == 0) until = System.nanoTime() + ASK_MS * 1_000_000L;
                if (yes(() -> ReliefStartPlace.wet(px, pz) || nearVolcano(px, pz), until)) continue;
                int top = ReliefChunkGenerator.top(px, pz);
                return new Spot(px, top + 1, pz, world.generator().getBiomeSource().getNoiseBiome(QuartPos.fromBlock(px),
                        QuartPos.fromBlock(top + 1), QuartPos.fromBlock(pz), world.random().sampler()));
            }
        }
        return null;
    }

    /** The answer to a slow question, or false where it is not there by then: it runs on beside, one at a time. */
    private boolean yes(java.util.function.BooleanSupplier question, long until) {
        if (System.nanoTime() > until || !asking.compareAndSet(false, true)) return false;
        java.util.concurrent.CompletableFuture<Boolean> answer = new java.util.concurrent.CompletableFuture<>();
        // Taken by whichever comes first, the thread that answers or the one that gives up on it: a question still in the
        // queue may be taken back with the rest when the view moves.
        AtomicBoolean begun = new AtomicBoolean();
        try {
            pool.execute(new Job(Long.MIN_VALUE, () -> {
                if (!begun.compareAndSet(false, true)) return;
                try {
                    answer.complete(question.getAsBoolean());
                } finally {
                    asking.set(false);
                    answer.complete(false);
                }
            }, this));
        } catch (java.util.concurrent.RejectedExecutionException e) {
            asking.set(false);
            return false;
        }
        try {
            return answer.get(Math.max(1, until - System.nanoTime()), TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            GeysersMod.LOGGER.info("Start map: the rivers and volcanoes there are left for the new world to ask about");
        }
        if (begun.compareAndSet(false, true)) asking.set(false);
        return false;
    }

    private boolean nearVolcano(int x, int z) {
        int size = VolcanoField.cell(), cx = Math.floorDiv(x, size), cz = Math.floorDiv(z, size);
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                if (VolcanoField.tooFar(cx + i, cz + j, x, z, StartPlace.PAST_REACH)) continue;
                VolcanoField.Site s = volcano(cx + i, cz + j);
                if (s != null && Math.hypot(x - s.x(), z - s.z()) < s.reach() + StartPlace.PAST_REACH) return true;
            }
        }
        return false;
    }
}
