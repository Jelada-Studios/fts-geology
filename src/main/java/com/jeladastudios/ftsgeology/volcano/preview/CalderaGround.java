// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.network.CalderaGroundPacket;
import com.jeladastudios.ftsgeology.network.ModNetwork;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.RawGround;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * The lie of the land round a caldera preview, coarse, for the clients to hide its bombs' smoke behind hills with.
 *
 * <p>The bombs' puffs are drawn after the level, and only the terrain the game itself has drawn hides them: with
 * Distant Horizons the far hills are its own and stand in no depth the puffs are tested against, and a shader pack may
 * hand the late pass a depth of its own, so a trail kilometres off was seen through the ridge in front of it before the
 * eruption itself was. So the client is told the ground, and tests each puff's line of sight against it (and against
 * the loaded chunks' own heights near by), whatever draws the terrain.</p>
 *
 * <p>The ground goes in two squares round the vent: a near one ({@link #CELLS} by {@link #CELLS} heights
 * {@link #CELL} blocks apart, six kilometres across), where the bombs come down and the hills that hide them matter
 * most, and a far one ({@link #FAR_CELLS} by {@link #FAR_CELLS}, {@link #FAR_CELL} apart, eighteen kilometres across),
 * so a viewer as far off as a trail is still drawn has the ridges between them and the vent too. The far square's
 * heights inside the near one are only the near one's, blended: the client reads the near square there.</p>
 *
 * <p>The heights are the terrain's own, worked out from the generator without any chunk: in the mod's worlds the
 * ground's broad shape ({@link RawGround#coarseAt}, which leaves out the valleys' cut, so a valley floor reads as the
 * blunt ground over it; in the relief world, where the ground's tile is already built, that tile's own height), in
 * any other the generator's base height, the call the preview's start makes for an unloaded vent. The sea's surface
 * where the ground is under it.</p>
 *
 * <p>They are worked out on a worker of the game's own (the generator's base height builds a column of noise, some
 * tenths of a millisecond each, and tens of thousands of them would have taken minutes a little at a time on the
 * server's thread, past the main blast), nearest the vent first, and each square is sent to everyone in the dimension
 * when a quarter of it is known (the ground round the vent, where the bombs fall) and again when it is whole, and to
 * anyone who comes in after. Should the worker fail, the rest is worked out on the server's thread instead, never
 * more than {@link #BUDGET_NANOS} a tick.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class CalderaGround {

    /** The near square: heights a side, and blocks between them. */
    public static final int CELLS = 96, CELL = 64;
    /** The far square: heights a side, and blocks between them. */
    public static final int FAR_CELLS = 160, FAR_CELL = 112;
    /** A height not worked out yet, as the packet carries it. */
    public static final short UNKNOWN = Short.MIN_VALUE;
    /** The most a tick spends on the heights where the worker failed, nanoseconds: a thirtieth of a tick. */
    private static final long BUDGET_NANOS = 1_500_000L;

    /** The near square's heights in the order they are worked out, nearest the vent first; and the far square's. */
    private static final int[] ORDER = ringOrder(CELLS), FAR_ORDER = ringOrder(FAR_CELLS);

    /** One square of heights, worked out in its ring order. */
    private static final class Layer {
        final int index, cells, cell;
        final int[] order;
        final short[] heights;
        /** How many of the heights, in ring order, are known. Written by whoever works them out. */
        volatile int next;
        /** How many were known when it was last sent. */
        int sentAt;

        Layer(int index, int cells, int cell, int[] order) {
            this.index = index;
            this.cells = cells;
            this.cell = cell;
            this.order = order;
            this.heights = new short[cells * cells];
            Arrays.fill(heights, UNKNOWN);
        }

        boolean done() {
            return next >= heights.length;
        }

        /** Whether it has more to send: a quarter known since nothing was sent, or the whole of it since a part was. */
        boolean due() {
            int n = next;
            return n > sentAt && (n >= heights.length || sentAt == 0 && n >= heights.length / 4);
        }
    }

    /**
     * A volcano's cone the eruption stands on (a Plinian one's): the ground the coarse squares are read from is the
     * land before the cone was laid over it, so the cone is added: from its top round the crater down to its base at
     * its reach, straight. Blocks.
     */
    public record Cone(int x, int z, int top, int base, int crater, int reach) {
        /** The cone's height at a column, as a heightmap has it; Integer.MIN_VALUE off it. */
        int at(int px, int pz) {
            double r = Math.hypot(px - x, pz - z);
            if (r >= reach) return Integer.MIN_VALUE;
            double t = Math.max(0, Math.min(1, (r - crater) / Math.max(1.0, reach - crater)));
            // Steep under its summit and spreading out low at its foot, as a stratovolcano's flanks are (a straight
            // slope stood far over the real flank half way down, the current floating over it).
            return (int) Math.floor(base + (top - base) * Math.pow(1 - t, 2.6)) + 1;
        }
    }

    /**
     * The real ground round a vent where it is loaded, read on the server thread as the eruption begins: a square of
     * heights {@code cell} blocks apart, {@code n} a side, centred on the vent (Integer.MIN_VALUE where not loaded).
     * Cone, crater and valleys as they are; the coarse squares take it over the land's heights where it has one.
     */
    public record Patch(int ox, int oz, int cell, int n, int[] heights) {
        public static Patch read(ServerLevel level, int ox, int oz, int cell, int n) {
            int[] h = new int[n * n];
            for (int j = 0; j < n; j++) {
                for (int i = 0; i < n; i++) {
                    int x = ox + (i - n / 2) * cell, z = oz + (j - n / 2) * cell;
                    // Only a chunk loaded whole: one still loading is not waited for (its read held the tick up).
                    var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                    h[j * n + i] = chunk != null
                            ? chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1 : Integer.MIN_VALUE;
                }
            }
            return new Patch(ox, oz, cell, n, h);
        }

        /** Each height lowered to at most {@code cap}'s for its column (Integer.MAX_VALUE: no cap there). */
        public void lowerTo(java.util.function.IntBinaryOperator cap) {
            for (int j = 0; j < n; j++) {
                for (int i = 0; i < n; i++) {
                    int k = j * n + i;
                    if (heights[k] == Integer.MIN_VALUE) continue;
                    int c = cap.applyAsInt(ox + (i - n / 2) * cell, oz + (j - n / 2) * cell);
                    if (c != Integer.MAX_VALUE) heights[k] = Math.min(heights[k], c);
                }
            }
        }

        /** The height at a column (the nearest point of the square), Integer.MIN_VALUE where none is known. */
        int at(int x, int z) {
            int i = Math.round((x - ox) / (float) cell) + n / 2, j = Math.round((z - oz) / (float) cell) + n / 2;
            if (i < 0 || j < 0 || i >= n || j >= n) return Integer.MIN_VALUE;
            return heights[j * n + i];
        }

        /**
         * The highest known height within {@code reach} blocks of a column, Integer.MIN_VALUE where none is known: a
         * coarse square's height for its cell. Its nearest point alone, blended with the next a cell off, cut under a
         * steep, rounded summit by tens of blocks, and the current drawn on it was buried in the mountain.
         */
        int highest(int x, int z, int reach) {
            int best = Integer.MIN_VALUE;
            for (int dz = -reach; dz <= reach; dz += cell) {
                for (int dx = -reach; dx <= reach; dx += cell) best = Math.max(best, at(x + dx, z + dz));
            }
            return best;
        }
    }

    /** The patches of real ground for the eruptions about to begin, by their seed. */
    private static final Map<Long, Patch> PATCHES = new java.util.concurrent.ConcurrentHashMap<>();

    /** A world closed: the cones and patches not taken are let go. */
    public static void forgetGiven() {
        CONES.clear();
        PATCHES.clear();
    }

    /** The real ground round the vent of the eruption of this seed, for its ground. */
    public static void patch(long seed, Patch patch) {
        if (patch != null) PATCHES.put(seed, patch);
    }

    /** Cones for the eruptions about to begin, by their seed (CalderaPreview.beginPlinian sets one before begin). */
    private static final Map<Long, Cone> CONES = new java.util.concurrent.ConcurrentHashMap<>();

    /** The cone under the eruption of this seed, for its ground. */
    public static void cone(long seed, Cone cone) {
        if (cone != null) CONES.put(seed, cone);
    }

    private static final class Job {
        final long seed;
        final int ox, oz, sea;
        final boolean own, relief;
        final ChunkGenerator generator;
        final RandomState random;
        final ServerLevel level;
        final Layer near = new Layer(0, CELLS, CELL, ORDER), far = new Layer(1, FAR_CELLS, FAR_CELL, FAR_ORDER);
        /** The near square once whole, for the far one's heights inside it. */
        volatile CalderaSight.Grid nearGrid;
        volatile boolean cancelled, working, failed;

        /** The cone the eruption stands on, and the real ground round its vent, if given for its seed. */
        final Cone cone;
        final Patch patch;

        Job(ServerLevel level, long seed, BlockPos origin) {
            // Taken, not read: a later eruption of the same seed (another kind at the same place) gets none of them.
            this.cone = CONES.remove(seed);
            this.patch = PATCHES.remove(seed);
            this.level = level;
            this.seed = seed;
            this.ox = origin.getX();
            this.oz = origin.getZ();
            this.sea = level.getSeaLevel();
            this.own = Level.OVERWORLD.equals(level.dimension()) && GeologyWorld.isOwn(level) && RawGround.ready();
            this.relief = own && RawGround.relief();
            this.generator = level.getChunkSource().getGenerator();
            this.random = level.getChunkSource().randomState();
        }

        boolean done() {
            return far.done();
        }

        /**
         * Works out heights, the near square's then the far one's, until done, cancelled or past {@code until}.
         *
         * @return false if it stopped for the clock
         */
        boolean fill(long until) {
            for (Layer layer : new Layer[] {near, far}) {
                while (!layer.done()) {
                    if (cancelled) return true;
                    if (until != Long.MAX_VALUE && System.nanoTime() > until) return false;
                    int k = layer.order[layer.next];
                    int i = k % layer.cells, j = k / layer.cells;
                    int x = column(ox, i, layer.cells, layer.cell), z = column(oz, j, layer.cells, layer.cell);
                    double h = Double.NaN;
                    CalderaSight.Grid inner = layer == far ? nearGrid : null;
                    // Well inside the near square the far one's heights are never read: the near one's, blended.
                    if (inner != null && Math.max(Math.abs(x - ox), Math.abs(z - oz))
                            < (CELLS - 1) / 2.0 * CELL - 2.0 * FAR_CELL) {
                        h = inner.at(x, z);
                    }
                    if (Double.isNaN(h)) h = height(x, z);
                    layer.heights[k] = (short) Math.max(UNKNOWN + 1, Math.min(Short.MAX_VALUE, Math.round(h)));
                    layer.next = layer.next + 1;
                }
                if (layer == near && nearGrid == null) {
                    nearGrid = new CalderaSight.Grid(ox, oz, near.cells, near.cell, near.heights);
                }
            }
            return true;
        }

        /** The ground's top at a column, as a heightmap has it (the first block of air over it), or the sea's. */
        private int height(int x, int z) {
            // The real ground round the vent, read as it began, where it was loaded.
            if (patch != null) {
                int real = patch.highest(x, z, 32);
                if (real != Integer.MIN_VALUE) return Math.max(real, sea);
            }
            double g = Double.NaN;
            if (own) {
                if (relief) g = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.groundIfTiled(x, z);
                if (Double.isNaN(g)) g = RawGround.coarseAt(x, z);
            }
            int top = Double.isNaN(g)
                    ? generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, random)
                    : (int) Math.floor(g) + 1;
            // The volcano's cone over the land it was laid on.
            if (cone != null) top = Math.max(top, cone.at(x, z));
            return Math.max(top, sea);
        }

        CalderaGroundPacket packet(Layer layer) {
            return new CalderaGroundPacket(seed, layer.index, ox, oz, layer.cells, layer.cell, layer.heights.clone());
        }
    }

    private static final Map<ServerLevel, Job> JOBS = new HashMap<>();

    private CalderaGround() {}

    /** The x or z of a height's column: {@code origin} the vent's, {@code i} the height's index along that side. */
    public static int column(int origin, int i, int cells, int cell) {
        return origin + (int) Math.round((i - (cells - 1) / 2.0) * cell);
    }

    /** A square's heights, row by row, in the order of their distance from its middle, nearest first. */
    public static int[] ringOrder(int cells) {
        double c = (cells - 1) / 2.0;
        Integer[] k = new Integer[cells * cells];
        for (int n = 0; n < k.length; n++) k[n] = n;
        Arrays.sort(k, (a, b) -> {
            double da = sq(a % cells - c) + sq(a / cells - c), db = sq(b % cells - c) + sq(b / cells - c);
            return da != db ? Double.compare(da, db) : Integer.compare(a, b);
        });
        int[] out = new int[k.length];
        for (int n = 0; n < k.length; n++) out[n] = k[n];
        return out;
    }

    private static double sq(double v) {
        return v * v;
    }

    /** A preview has started at {@code origin}: its ground is worked out, or sent again where it is already known. */
    public static void begin(ServerLevel level, long seed, BlockPos origin) {
        Job job = JOBS.get(level);
        if (job != null && job.seed == seed && job.ox == origin.getX() && job.oz == origin.getZ()) {
            for (ServerPlayer player : level.players()) sendKnown(player, job);
            return;
        }
        forget(level);
        Job fresh = new Job(level, seed, origin);
        JOBS.put(level, fresh);
        start(fresh);
    }

    private static void start(Job job) {
        job.working = true;
        try {
            Util.backgroundExecutor().execute(() -> {
                try {
                    job.fill(Long.MAX_VALUE);
                } catch (Throwable e) {
                    job.failed = true;
                    GeysersMod.LOGGER.warn("Caldera preview ground: the worker failed, going on on the server thread", e);
                } finally {
                    job.working = false;
                }
            });
        } catch (Throwable e) {
            job.working = false;
            job.failed = true;
        }
    }

    public static void forget(ServerLevel level) {
        Job job = JOBS.remove(level);
        if (job != null) job.cancelled = true;
    }

    /** A player came into the level while a preview runs: the ground, as much of it as is worked out yet. */
    public static void sync(ServerPlayer player) {
        Job job = JOBS.get(player.serverLevel());
        if (job != null) sendKnown(player, job);
    }

    private static void sendKnown(ServerPlayer player, Job job) {
        for (Layer layer : new Layer[] {job.near, job.far}) {
            if (layer.sentAt > 0) send(player, job.packet(layer));
        }
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel)) return;
        long t0 = System.nanoTime();
        try {
            tick(event);
        } finally {
            com.jeladastudios.ftsgeology.util.ServerReport.add(com.jeladastudios.ftsgeology.util.ServerReport.Part.SCENES, t0);
        }
    }

    private static void tick(TickEvent.LevelTickEvent event) {
        if (!(event.level instanceof ServerLevel level)) return;
        Job job = JOBS.get(level);
        if (job == null) return;
        // The worker gave up: the rest a little at a time here.
        if (job.failed && !job.working && !job.done()) {
            try {
                job.fill(System.nanoTime() + BUDGET_NANOS);
            } catch (Throwable e) {
                GeysersMod.LOGGER.warn("Caldera preview ground: given up", e);
                JOBS.remove(level);
                return;
            }
        }
        for (Layer layer : new Layer[] {job.near, job.far}) {
            if (!layer.due()) continue;
            layer.sentAt = layer.next;
            CalderaGroundPacket packet = job.packet(layer);
            for (ServerPlayer player : level.players()) send(player, packet);
        }
    }

    private static void send(ServerPlayer player, CalderaGroundPacket packet) {
        ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) forget(level);
    }
}
