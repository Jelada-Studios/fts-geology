// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.common.Tags;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkDataEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The water in the ground: how wet the soil is and where the groundwater stands, across the overworld, a little at a
 * time.
 *
 * <p>Each chunk keeps sixteen cells, four blocks a side, and each cell a small bucket model of the ground: a thin top
 * layer that wets in a shower and dries in the sun, the root zone under it that plants draw on, deep soil under that,
 * water standing on the surface, and how far the groundwater stands over or under the level {@link WaterTable} gives
 * the place. Rain soaks into the top as fast as the soil takes it -- sand quickly, clay slowly -- and the rest stands
 * and runs off; each layer drains into the one under it faster the wetter it is, and the deep soil into the
 * groundwater, which rises for it and sinks back over weeks; the sun and the plants take water back out of the top
 * and the root zone, fast in a hot biome and hardly at all in a cold one, and a shallow water table wets the root
 * zone from below. Built-over ground keeps what it had.</p>
 *
 * <p>The ground's time runs slower than the sky's: a game day is a week of it, so a shower wets the top for half a
 * day, a dry spell takes the root zone three or four days, and the groundwater answers over weeks. Loaded chunks are
 * looked at every ten seconds, within a small share of the tick; a chunk loaded again after a while catches up on
 * the time it was away, with the rain the place gets on average. What is kept goes into the chunk's own save.</p>
 *
 * <p>On its own it changes no block. With {@code soilWaterTint} the grass over drying ground is drawn towards straw,
 * and over soaked ground or a high water table a deeper green (the colour is sent to the players watching the chunk);
 * with {@code soilWaterChangesGround} farmland over wet soil stays moist, grass dies back in a long drought and
 * standing water turns hollows to mud.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class SoilWater {

    private SoilWater() {}

    /** The ground's hours in a game tick: a game day is a week. */
    static final double HOURS_PER_TICK = 7.0 * 24.0 / 24000.0;
    /** Ticks between looks at a loaded chunk, the longest step taken at once, and the most steps a catch-up takes. */
    static final int EVERY = 200;
    static final double STEP_HOURS = 6.0;
    static final int MOST_STEPS = 400;
    /** Steps of average weather a cell never looked at is settled with, and their length: a month of the ground's time. */
    static final int SPIN_UP = 40;
    static final double SPIN_UP_HOURS = 18.0;
    /** Rain, in millimetres an hour of the ground's time, and the share of the time it rains on average. */
    static final double RAIN = 1.2, STORM = 3.0, RAINY_SHARE = 0.2;
    /** How long water standing on the ground takes to run off, and the groundwater to settle back, in hours. */
    static final double RUNOFF_HOURS = 6.0, SETTLE_HOURS = 60.0 * 24.0;
    /** Millimetres of water that raise the groundwater a block: a fifth of the rock is pore that drains. */
    static final double MM_PER_BLOCK = 200.0;

    private static final String TAG = "fts_soil_water";
    private static final int VERSION = 2;

    /**
     * What the ground is at a cell, for how it holds and passes water. The layers are the top two centimetres, the
     * root zone to sixty and the deep soil to a metre eighty; their capacities are the water they hold soaked, in mm.
     * Field capacity is the share a soil keeps once it has drained, the wilting point the share plants cannot draw
     * out of it; the rates are in mm an hour.
     */
    public enum Soil {
        SAND(8, 240, 480, 0.38, 0.12, 30, 8, 0.25),
        LOAM(9, 270, 540, 0.67, 0.26, 10, 2, 1.0),
        CLAY(10, 300, 600, 0.80, 0.50, 3, 0.4, 0.7),
        ROCK(2, 20, 60, 0.30, 0.10, 1.5, 0.6, 0.1),
        /** Open water: the cell is its lake or river, soaked through. */
        WATER(0, 0, 0, 1, 0, 0, 0, 0),
        /** Built over, or not ground at all: left as it was. */
        NONE(0, 0, 0, 1, 0, 0, 0, 0);

        final double top, root, deep, fieldCapacity, wilting, infiltration, conductivity, plants;

        Soil(double top, double root, double deep, double fieldCapacity, double wilting, double infiltration,
             double conductivity, double plants) {
            this.top = top;
            this.root = root;
            this.deep = deep;
            this.fieldCapacity = fieldCapacity;
            this.wilting = wilting;
            this.infiltration = infiltration;
            this.conductivity = conductivity;
            this.plants = plants;
        }

        /** How much of the water plants can use a soil wet to this share holds: 0 at the wilting point, 1 drained. */
        public double available(double saturation) {
            return fieldCapacity <= wilting ? 0 : Mth.clamp((saturation - wilting) / (fieldCapacity - wilting), 0.0, 1.0);
        }

        public boolean ground() {
            return this != WATER && this != NONE;
        }
    }

    /** One chunk's cells. The arrays are by cell, {@code (lz / 4) * 4 + lx / 4}; water in millimetres. */
    static final class Cells {
        final float[] top = new float[16], root = new float[16], deep = new float[16], pond = new float[16];
        /** Blocks the groundwater stands over (or, below zero, under) the water table's own level. */
        final float[] table = new float[16];
        /** The game time of the last look, or -1 before the first. */
        long last = -1L;
        /** Blocks from the ground to the water table's own level under the chunk's middle, or -1 not known yet. */
        int depth = -1;
        /** Unloaded: its data goes with the save that follows, and then it is let go. */
        boolean leaving;
        /** How dry the grass looks in each cell, 0 to 15, as last sent to the players watching the chunk. */
        final byte[] tint = new byte[16];
        /** Hours of the ground's time the root zone has been at its wilting point, and the ground has stood in water. */
        final float[] dry = new float[16], soak = new float[16];
        /**
         * Columns of each cell, bit {@code (z & 3) * 4 + (x & 3)}, whose grass died back here, and that went to mud here:
         * only these grow back and dry out again.
         */
        final short[] bare = new short[16], mud = new short[16];
        /** What plants could use of the root zone's water at the last look, 0 to 1. Not kept. */
        final float[] usable = new float[16];
        /** The soil each cell was last taken for, or -1 before: a change settles the cell again (see advance). */
        final byte[] kind = new byte[16];
        /** Blocks the wells round the chunk have lowered its water table by, at the last look. Not kept. */
        float lowered;
        /** Water standing on the ground, by column: the share of it that has soaked in so far. Not kept. */
        final it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap soaking = new it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap();
        /** How wet each cell's top looked, as last sent to the players watching the chunk (see SoilWetPacket). */
        final byte[] wet = new byte[16];
        /** Whether {@link #depth} was worked out with some of the ground round it not loaded: asked again, not kept. */
        boolean rough;
        /** Blocks of water standing over each cell's middle as it first stood, or -1 before: the load its ground grew up under. */
        final byte[] load = new byte[16];
        /** The ground's height at each cell's middle when its load was taken: ground built up or dug out takes it again. */
        final int[] loadGround = new int[16];
        /** When water first stood two blocks and more over each cell's load, or 0: the rise has to hold. Not kept. */
        final long[] riseSince = new long[16];
        /** How likely a puddle is on each cell now, eased down as it dries (see Puddles). Not kept. */
        final float[] puddle = new float[16];
        /** Millimetres run off the chunk's cells at the last look, all of them together, and the blocks of water gathered
         * in its hollow from what ran off (see HollowPonds). Not kept. */
        float runoff, gathered;
        /** The same by cell, for the rivers' forcing (see RiverForcing). Not kept. */
        final float[] cellRunoff = new float[16];
        /** How much each cell has settled, in blocks, and how many whole blocks each column has gone down (see Subsidence). */
        final float[] compacted = new float[16];
        final byte[] settled = new byte[256];
        /** The deepest the wells have drawn the water down under the chunk, in blocks: what its clay has settled to. */
        float deepest;
        /** How salt each cell's soil is, 0 to 1: from fields watered with the sea's water (see {@link #drink}). */
        final float[] salt = new float[16];

        Cells() {
            java.util.Arrays.fill(usable, 1f);
            java.util.Arrays.fill(kind, (byte) -1);
            java.util.Arrays.fill(load, (byte) -1);
            java.util.Arrays.fill(loadGround, Integer.MIN_VALUE);
        }
    }

    /**
     * A reading of one cell. Water in millimetres; saturations from 0 to 1; the share of the root zone's water plants
     * can use, from 0 at the wilting point to 1 drained; table blocks over its own level.
     */
    public record Reading(Soil soil, double top, double root, double deep, double pond, double topSat, double rootSat,
                          double deepSat, double rootAvailable, double table, int depth, double hoursSinceLook,
                          int grassDryness, double droughtHours) {}

    /** Cells by overworld chunk. */
    private static final Map<Long, Cells> CELLS = new ConcurrentHashMap<>();
    /** Loaded overworld chunks, looked at in turn. */
    private static final LongLinkedOpenHashSet QUEUE = new LongLinkedOpenHashSet();
    private static long looks, steps, nanos, soaking, soaked;

    private static boolean enabled(Level level) {
        return GeyserConfig.SOIL_WATER.get() && Level.OVERWORLD.equals(level.dimension()) && !TfcCompat.active();
    }

    private static long key(Level level, int cx, int cz) {
        return ChunkPos.asLong(cx, cz);
    }

    // === Chunks coming and going ===========================================

    @SubscribeEvent
    public static void onChunkData(ChunkDataEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !enabled(level)) return;
        CompoundTag tag = event.getData().getCompound(TAG);
        int v = tag.getInt("v");
        if (v != 1 && v != VERSION) return;
        int[] w = tag.getIntArray("w");
        if (v == 1 ? w.length != 80 : w.length != 144 && w.length != 160) return;
        Cells c = new Cells();
        for (int i = 0; i < 16; i++) {
            c.top[i] = w[i] / 10f;
            c.root[i] = w[16 + i] / 10f;
            c.deep[i] = w[32 + i] / 10f;
            c.pond[i] = w[48 + i] / 10f;
            c.table[i] = w[64 + i] / 100f;
            if (v == 1) continue;
            c.dry[i] = w[80 + i] / 10f;
            c.soak[i] = w[96 + i] / 10f;
            c.bare[i] = (short) w[112 + i];
            c.mud[i] = (short) w[128 + i];
            if (w.length == 160) c.kind[i] = (byte) w[144 + i];
        }
        c.last = tag.getLong("t");
        c.depth = tag.getInt("d");
        byte[] l = tag.getByteArray("l");
        if (l.length == 16) System.arraycopy(l, 0, c.load, 0, 16);
        int[] lg = tag.getIntArray("lg");
        if (lg.length == 16) System.arraycopy(lg, 0, c.loadGround, 0, 16);
        int[] cp = tag.getIntArray("cp");
        if (cp.length == 16) for (int i = 0; i < 16; i++) c.compacted[i] = cp[i] / 1000f;
        byte[] st = tag.getByteArray("st");
        if (st.length == 256) System.arraycopy(st, 0, c.settled, 0, 256);
        c.deepest = tag.getFloat("dl");
        byte[] sa = tag.getByteArray("sa");
        if (sa.length == 16) for (int i = 0; i < 16; i++) c.salt[i] = sa[i] / 100f;
        ChunkPos p = event.getChunk().getPos();
        CELLS.put(key(level, p.x, p.z), c);
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getChunk() instanceof LevelChunk chunk)
                || !enabled(level)) {
            return;
        }
        ChunkPos p = chunk.getPos();
        Cells c = CELLS.get(key(level, p.x, p.z));
        if (c != null) c.leaving = false;
        synchronized (QUEUE) {
            QUEUE.add(p.toLong());
        }
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getChunk() instanceof LevelChunk chunk)
                || !enabled(level)) {
            return;
        }
        ChunkPos p = chunk.getPos();
        synchronized (QUEUE) {
            QUEUE.remove(p.toLong());
        }
        RiverForcing.forget(p.toLong());
        Cells c = CELLS.get(key(level, p.x, p.z));
        if (c == null) return;
        // The chunk is saved straight after this, but only if it counts as changed; the water has.
        c.leaving = true;
        chunk.setUnsaved(true);
    }

    @SubscribeEvent
    public static void onChunkSave(ChunkDataEvent.Save event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !enabled(level)) return;
        ChunkPos p = event.getChunk().getPos();
        long k = key(level, p.x, p.z);
        Cells c = CELLS.get(k);
        if (c == null) return;
        if (c.last < 0) {
            if (c.leaving) CELLS.remove(k);
            return;
        }
        int[] w = new int[160];
        for (int i = 0; i < 16; i++) {
            w[i] = Math.round(c.top[i] * 10);
            w[16 + i] = Math.round(c.root[i] * 10);
            w[32 + i] = Math.round(c.deep[i] * 10);
            w[48 + i] = Math.round(c.pond[i] * 10);
            w[64 + i] = Math.round(c.table[i] * 100);
            w[80 + i] = Math.round(c.dry[i] * 10);
            w[96 + i] = Math.round(c.soak[i] * 10);
            w[112 + i] = c.bare[i];
            w[128 + i] = c.mud[i];
            w[144 + i] = c.kind[i];
        }
        CompoundTag tag = new CompoundTag();
        tag.putInt("v", VERSION);
        tag.putLong("t", c.last);
        tag.putInt("d", c.rough ? -1 : c.depth);
        tag.putIntArray("w", w);
        tag.putByteArray("l", c.load.clone());
        tag.putIntArray("lg", c.loadGround.clone());
        byte[] sa = new byte[16];
        boolean salty = false;
        for (int i = 0; i < 16; i++) {
            sa[i] = (byte) Math.round(c.salt[i] * 100);
            salty |= sa[i] != 0;
        }
        if (salty) tag.putByteArray("sa", sa);
        if (c.deepest > 0) {
            int[] cp = new int[16];
            for (int i = 0; i < 16; i++) cp[i] = Math.round(c.compacted[i] * 1000);
            tag.putIntArray("cp", cp);
            tag.putByteArray("st", c.settled.clone());
            tag.putFloat("dl", c.deepest);
        }
        event.getData().put(TAG, tag);
        if (c.leaving) CELLS.remove(k);
    }

    /** The server is going down: every loaded chunk is saved, the water with it. */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        ServerLevel level = event.getServer().overworld();
        if (level == null || !enabled(level)) return;
        long[] keys;
        synchronized (QUEUE) {
            keys = QUEUE.toLongArray();
        }
        for (long k : keys) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(k), ChunkPos.getZ(k));
            if (chunk != null) chunk.setUnsaved(true);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        if (looks > 0) com.jeladastudios.ftsgeology.util.Diagnostics.info("{}", summary());
        CELLS.clear();
        unowned = new java.util.HashSet<>();
        RiverForcing.clear();
        synchronized (QUEUE) {
            QUEUE.clear();
        }
        looks = steps = nanos = soaking = soaked = 0;
    }

    // === Looking in turn ==================================================

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null) return;
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        if (level == null || !enabled(level)) return;
        com.jeladastudios.ftsgeology.util.TickBudget.open(server.getTickCount());
        long started = System.nanoTime();
        long deadline = started + com.jeladastudios.ftsgeology.util.TickBudget.slice(0.05);
        long now = level.getGameTime();
        if (now % SWEEP_EVERY == 0) sweep(level);
        int tries, looked = 0;
        // A chunk is looked at every EVERY ticks, so a tick needs to go through only a share of them: twice what that
        // takes, so a chunk is never long overdue.
        synchronized (QUEUE) {
            tries = Math.min(QUEUE.size(), 1 + 2 * QUEUE.size() / EVERY);
        }
        // One chunk a tick whatever the budget says: with the budget spent by others, as it is while a world first
        // loads, nothing else would ever be looked at.
        while (tries-- > 0 && (looked == 0 || System.nanoTime() < deadline)) {
            long k;
            synchronized (QUEUE) {
                if (QUEUE.isEmpty()) return;
                k = QUEUE.removeFirstLong();
                QUEUE.add(k);
            }
            int cx = ChunkPos.getX(k), cz = ChunkPos.getZ(k);
            long key = key(level, cx, cz);
            Cells c = CELLS.get(key);
            if (c != null && now - c.last < EVERY) continue;
            LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
            if (chunk == null) continue;
            // Not while a neighbour is missing: a puddle or a pond laid at the chunk's edge tells the block beside it,
            // and a neighbour not loaded was then loaded, or made, on the spot, on the server thread. Under a
            // pre-generator's front (Chunky) that was every chunk at its edge: the server stood waiting on chunk after
            // chunk, and the chunks so held piled up in memory (round 260).
            if (!neighboursLoaded(level, cx, cz)) continue;
            if (c == null) {
                c = new Cells();
                CELLS.put(key, c);
            }
            look(level, chunk, c, now, deadline);
            looked++;
        }
        nanos += System.nanoTime() - started;
    }

    /** Ticks between the looks for cells whose chunk has gone. */
    private static final int SWEEP_EVERY = 6000;
    /** Cells with no loaded chunk at the last such look. */
    private static java.util.Set<Long> unowned = new java.util.HashSet<>();

    /**
     * Lets go of the cells of chunks read from disk that never came to be loaded in full, at the edge of what the
     * players see, and have gone again: no unload is told of for them, and they were kept until the server stopped.
     * What they held is on disk as it was read. One still in the game's hands is kept, however long it waits there.
     */
    private static void sweep(ServerLevel level) {
        java.util.Set<Long> now = new java.util.HashSet<>();
        for (long k : CELLS.keySet()) {
            synchronized (QUEUE) {
                if (QUEUE.contains(k)) continue;
            }
            ChunkPos cp = new ChunkPos(k);
            if (level.getChunkSource().getChunkNow(cp.x, cp.z) != null) continue;
            if (!unowned.contains(k)) now.add(k);
            // The game's own answer for a chunk it holds nothing of.
            else if ("null".equals(level.getChunkSource().getChunkDebugData(cp))) CELLS.remove(k);
            else now.add(k);
        }
        unowned = now;
    }

    /** Whether the eight chunks round one are loaded (asked without loading any). */
    private static boolean neighboursLoaded(ServerLevel level, int cx, int cz) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if ((dx != 0 || dz != 0) && level.getChunkSource().getChunkNow(cx + dx, cz + dz) == null) return false;
            }
        }
        return true;
    }

    /** Brings a chunk's cells up to now: the weather since the last look, or the average of it for a long gap. */
    private static void look(ServerLevel level, LevelChunk chunk, Cells c, long now, long deadline) {
        ChunkPos p = chunk.getPos();
        if (c.depth < 0 || c.rough) {
            int table = WaterTable.tableYBefore(level, p.getMiddleBlockX(), p.getMiddleBlockZ(), deadline);
            if (table != Integer.MIN_VALUE) {
                c.rough = WaterTable.lastIncomplete();
                int ground = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, 8, 8);
                c.depth = Math.max(0, ground - table);
            }
        }
        boolean first = c.last < 0;
        double hours = first ? 0 : (now - c.last) * HOURS_PER_TICK;
        boolean away = hours > EVERY * HOURS_PER_TICK * 3;          // not looked at for a while: unloaded
        // The rain over this chunk, where the storms are (see Storms); the world's one weather where they are off.
        float sky = com.jeladastudios.ftsgeology.weather.Storms.intensityAt(level, chunk.getPos().getMiddleBlockX(), chunk.getPos().getMiddleBlockZ());
        advance(level, chunk, c, first, hours, away, sky, level.isDay());
        c.last = now;
        looks++;
        sendWet(chunk, c);
        loads(level, chunk, c);
        Subsidence.look(level, chunk, c, hours);
        Puddles.update(level, chunk, c, sky, first || away ? 0 : hours);
        HollowPonds.look(level, chunk, c, first || away ? 0 : hours, c.runoff);
        RiverForcing.publish(level, chunk, c, first || away ? 0 : hours, sky, level.isDay());
        c.runoff = 0;
        java.util.Arrays.fill(c.cellRunoff, 0f);
        // Away, the place had its average weather, rain and all: no drought or flood is carried over it.
        showGround(level, chunk, c, first || away ? -1 : hours);
    }

    /**
     * Takes a chunk's cells {@code hours} on through the weather given, or through the place's average weather when
     * {@code away}; a chunk's {@code first} look settles them to that average.
     */
    private static void advance(ServerLevel level, LevelChunk chunk, Cells c, boolean first, double hours, boolean away,
                                float sky, boolean day) {
        ChunkPos p = chunk.getPos();
        boolean raining = sky >= com.jeladastudios.ftsgeology.weather.Storms.WET;
        // The rain a place gets on average, by its climate (weather.RainClimate): as the storms are formed for it, a
        // thousand-millimetre year the old average. It was the same everywhere, a dry steppe's as a rainforest's.
        double average = averageRain(level, p.getMiddleBlockX(), p.getMiddleBlockZ());
        double now = rainRate(sky);
        c.lowered = (float) Aquifer.drawdown(level, p.getMiddleBlockX() + 0.5, p.getMiddleBlockZ() + 0.5);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 16; i++) {
            int x = p.getMinBlockX() + (i & 3) * 4 + 2, z = p.getMinBlockZ() + (i >> 2) * 4 + 2;
            int g = ground(level, x, z);
            if (g == Integer.MIN_VALUE) continue;
            Soil soil = cellSoil(chunk, x, g, z);
            if (soil == Soil.WATER) {
                c.top[i] = c.root[i] = c.deep[i] = 0;
                c.pond[i] = 0;
                c.table[i] = 0;
                // Kept as water, so ground that comes out of it later (a pond filled in, a lake drained) is settled
                // as ground: left as it was, it read bone dry.
                c.kind[i] = (byte) Soil.WATER.ordinal();
                continue;
            }
            if (!soil.ground()) continue;
            // From the chunk itself: the level's blended lookup reads the chunk next door at the cell by the edge, which
            // need not be loaded.
            Holder<Biome> biome = chunk.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(g + 1), QuartPos.fromBlock(z));
            double pet = evaporation(biome.value());
            // A mulch keeps the sun off the soil: what it takes out of the ground under one is about half.
            BlockState surface = chunk.getBlockState(m.set(x, g, z));
            if (surface.is(SoilBlocks.MULCH)) pet *= 0.5;
            // Grass draws on the soil under it as grass does anywhere: a soil's own share is for its bare ground, and grass
            // on sand, taken for bare sand, outlasted every drought.
            double plants = SoilBlocks.deadOf(surface, chunk.getBlockState(m.set(x, g - 1, z))) != null
                    ? Math.max(soil.plants, 0.9) : soil.plants;
            // Snow counts as the rain it melts into: a tundra's ground is wet, not a desert's.
            boolean rains = biome.value().hasPrecipitation();
            // Ground that has changed what it is (grass dug to stone, or a cell once taken for rock by a boulder at its
            // middle) is settled again to what its new soil holds: its old water, in the old soil's measure, read wrong.
            byte k = (byte) soil.ordinal();
            boolean changed = c.kind[i] >= 0 && c.kind[i] != k;
            c.kind[i] = k;
            if (first || changed) {
                spinUp(c, i, soil, pet, rains ? average : 0, plants);
                c.usable[i] = (float) soil.available(sat(c.root[i], soil.root));
                continue;
            }
            double left = hours;
            int n = 0;
            while (left > 1e-6 && n++ < MOST_STEPS) {
                double h = Math.min(left, STEP_HOURS);
                // Away, the weather is what the place gets on average; here, what the sky is doing now.
                double rain = !rains ? 0 : away ? average : now;
                double petNow = away ? pet : pet * (day ? 1.9 : 0.1) * (raining ? 0.3 : 1.0);
                step(c, i, soil, h, rain, petNow, plants);
                if (c.salt[i] > 0) c.salt[i] *= (float) Math.exp(-rain * h / LEACH_MM);
                left -= h;
                steps++;
            }
            // Longer away than the steps reach: what is left of the gap has settled the ground to its average.
            if (left > 1e-6) spinUp(c, i, soil, pet, rains ? average : 0, plants);
            c.usable[i] = (float) soil.available(sat(c.root[i], soil.root));
        }
    }

    /**
     * Runs the loaded chunks within {@code radius} chunks of a column on through {@code days} game days of dry weather
     * or of steady rain, a week of the ground's time each, as if watched all the while: what a drought or a wet spell
     * does, seen without waiting for it. Returns how many chunks it ran.
     */
    public static int fastForward(ServerLevel level, int x, int z, int radius, int days, boolean wet) {
        if (!enabled(level)) return 0;
        long now = level.getGameTime();
        int n = 0;
        for (int cx = (x >> 4) - radius; cx <= (x >> 4) + radius; cx++) {
            for (int cz = (z >> 4) - radius; cz <= (z >> 4) + radius; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                Cells c = CELLS.computeIfAbsent(key(level, cx, cz), k -> new Cells());
                if (c.last < 0) look(level, chunk, c, now, Long.MAX_VALUE);
                for (int d = 0; d < days; d++) {
                    // Half the week in daylight and half in the dark, as the sky would give it.
                    advance(level, chunk, c, false, 84, false, wet ? LIGHT_RAIN : 0f, true);
                    advance(level, chunk, c, false, 84, false, wet ? LIGHT_RAIN : 0f, false);
                    showGround(level, chunk, c, 168);
                }
                c.last = now;
                n++;
            }
        }
        return n;
    }

    // === What it does to the ground (soilWaterChangesGround) ===============

    /**
     * How the grass over a cell looks, -15 to 15: from 1 to 15 drier, green while the root zone holds half of what plants
     * can use, then paler, straw once it is nearly all gone -- from about the third dry day in temperate loam to the
     * seventh; from -1 to -15 lusher, where the groundwater stands within a few blocks of the ground ({@code below},
     * blocks, or negative where not known) or the root zone is soaked. Ground over a high water table stays green in a
     * drought while the ridges round it brown.
     */
    static byte tintOf(Soil soil, float root, double below) {
        if (soil != Soil.LOAM && soil != Soil.CLAY && soil != Soil.SAND) return 0;
        double usable = soil.available(sat(root, soil.root));
        double near = below < 0 ? 0 : Mth.clamp((LUSH_DEPTH - below) / LUSH_DEPTH, 0.0, 1.0);
        double soaked = Mth.clamp((usable - 0.85) / 0.15, 0.0, 1.0);
        double lush = Math.max(near, soaked);
        if (lush > 0 && usable >= 0.45) return (byte) -Math.round(lush * 15);
        double t = Mth.clamp((0.45 - usable) / 0.35, 0.0, 1.0);
        return (byte) Math.round(Math.max(0, t - near) * 15);
    }

    /** Blocks from the ground down to the groundwater within which the grass over it is drawn lusher. */
    static final double LUSH_DEPTH = 3.0;

    /** Blocks from the ground down to the groundwater under a cell, or -1 where not known yet. */
    private static double groundwaterBelow(Cells c, int i) {
        return c.depth < 0 ? -1 : Math.max(0, c.depth - (c.table[i] - c.lowered));
    }

    /** Farmland over soil this wet stays moist, as a rain-fed field does. */
    private static final double MOIST_FIELD = 0.6;

    /** What plants can use of the root zone under which the grass is dying back, and how long it takes, in hours. */
    static final double DIEBACK = 0.05, DIEBACK_HOURS = 6 * 168;
    /** What plants can use of the root zone over which grass that died back grows again. */
    static final double REGROW = 0.4;
    /**
     * Millimetres of standing water that soak the ground, and the hours it takes to turn it to mud: two game days of
     * standing water, a wet spell's and not a shower's.
     */
    static final double PUDDLE = 2.0, MUD_HOURS = 2 * 168;
    /** Hours of standing water counted past {@link #MUD_HOURS}: the count runs down from there before mud dries. */
    static final double SOAK_SPARE = 168;
    /** Share of a cell's columns that change in a game day, dying back, growing again, going to mud and drying out. */
    private static final double DIE_A_DAY = 0.35, GROW_A_DAY = 0.2, MUD_A_DAY = 0.25, DRY_A_DAY = 0.3;

    /**
     * The grass's colour to the players watching the chunk, when it has changed; moist fields over wet soil; and, with
     * {@code hours} of the sky's own weather since the last look (negative for none: the chunk was away, or new), the
     * grass dying back over a long drought and growing again after it, and the ground going to mud under standing water
     * and drying out again.
     */
    private static void showGround(ServerLevel level, LevelChunk chunk, Cells c, double hours) {
        boolean tint = GeyserConfig.SOIL_WATER_TINT.get(), ground = GeyserConfig.SOIL_WATER_GROUND.get();
        if (!tint && !ground) return;
        ChunkPos p = chunk.getPos();
        boolean changed = false;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        it.unimi.dsi.fastutil.longs.LongSet placed = null;
        for (int i = 0; i < 16; i++) {
            int x0 = p.getMinBlockX() + (i & 3) * 4, z0 = p.getMinBlockZ() + (i >> 2) * 4;
            int g = ground(level, x0 + 2, z0 + 2);
            Soil soil = g == Integer.MIN_VALUE ? Soil.NONE
                    : cellSoil(chunk, x0 + 2, g, z0 + 2);
            byte t = tint ? tintOf(soil, c.root[i], groundwaterBelow(c, i)) : 0;
            if (t != c.tint[i]) {
                c.tint[i] = t;
                changed = true;
            }
            // The grass's colour alone: the ground itself is left as it is (soilWaterChangesGround).
            if (!ground) continue;
            if (hours < 0) {
                c.dry[i] = 0;
                c.soak[i] = 0;
            } else if (soil.ground()) {
                double usable = c.usable[i];
                c.dry[i] = (float) (usable < DIEBACK ? c.dry[i] + hours : Math.max(0, c.dry[i] - 2 * hours));
                // Counted up no further than a game day past what makes mud: a hollow under water for a season kept
                // every hour of it, and its mud stayed mud for as long again once the water was gone, through a drought.
                c.soak[i] = (float) (c.pond[i] > PUDDLE ? Math.min(MUD_HOURS + SOAK_SPARE, c.soak[i] + hours)
                        : Math.max(0, c.soak[i] - hours));
                // It dies while the drought still holds: once the rain is back no more of it goes, though the count
                // of dry hours takes a while to run down.
                boolean dies = c.dry[i] > DIEBACK_HOURS && usable < DIEBACK;
                boolean grows = c.bare[i] != 0 && c.dry[i] == 0 && usable > REGROW;
                boolean muds = c.soak[i] > MUD_HOURS && (soil == Soil.LOAM || soil == Soil.CLAY);
                // Mud dries from the top: once no water stands on it and the sun has dried its surface, whatever the
                // roots below still get from groundwater near the surface (which kept a pit over it mud for good).
                boolean dries = c.mud[i] != 0 && c.soak[i] == 0 && (usable < 0.5 || sat(c.top[i], soil.top) < 0.3);
                if (dies || grows || muds || dries) {
                    if (placed == null) placed = com.jeladastudios.ftsgeology.quake.PlayerBuilt.inChunk(level, p.x, p.z);
                    double day = Math.min(1.0, hours / 168.0);
                    if (dies) c.bare[i] |= change(level, chunk, x0, z0, placed, DIE_A_DAY * day, Change.DIE, c.bare[i]);
                    if (grows) c.bare[i] &= (short) ~change(level, chunk, x0, z0, placed, GROW_A_DAY * day, Change.GROW, c.bare[i]);
                    if (muds) c.mud[i] |= change(level, chunk, x0, z0, placed, MUD_A_DAY * day, Change.MUD, c.mud[i]);
                    if (dries) c.mud[i] &= (short) ~change(level, chunk, x0, z0, placed, DRY_A_DAY * day, Change.DRY, c.mud[i]);
                }
            }
            if (!soil.ground() || soil.available(sat(c.root[i], soil.root)) < MOIST_FIELD) continue;
            for (int dx = 0; dx < 4; dx++) {
                for (int dz = 0; dz < 4; dz++) {
                    int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, (x0 + dx) & 15, (z0 + dz) & 15);
                    for (int y = top; y >= top - 1; y--) {
                        BlockState s = chunk.getBlockState(m.set(x0 + dx, y, z0 + dz));
                        if (!SoilBlocks.farmland(s)) continue;
                        if (s.getValue(net.minecraft.world.level.block.FarmBlock.MOISTURE) < 7) {
                            level.setBlock(m.immutable(), s.setValue(net.minecraft.world.level.block.FarmBlock.MOISTURE, 7), 2);
                        }
                        break;
                    }
                }
            }
        }
        if (ground && hours > 0) soakIn(level, chunk, c, hours);
        else if (!ground) c.soaking.clear();
        if (changed) {
            com.jeladastudios.ftsgeology.network.ModNetwork.CHANNEL.send(
                    net.minecraftforge.network.PacketDistributor.TRACKING_CHUNK.with(() -> chunk),
                    new com.jeladastudios.ftsgeology.network.SoilTintPacket(p.x, p.z, c.tint.clone()));
        }
    }

    /**
     * Most water, in blocks' worth, a body standing on the ground may hold and still soak away, and most blocks it may
     * spread over: Flowing Fluids spreads a bucket poured on flat ground into a film of shallow water many blocks wide.
     */
    static final double SOAK_MOST = 16;
    static final int SOAK_SPREAD = 128;
    /** Share of what soaks in that goes on down to the aquifer: what the roots and the sun do not take back. */
    static final double RECHARGE_SHARE = 0.5;

    /**
     * Water standing on the soil soaks into it, as fast as the soil takes water: a bucket poured on sand is gone in a
     * few minutes, on loam in ten or so, on clay only after most of an hour, as a clay-lined pond holds its water. Only
     * a small body, a block deep, on ground that is not soaked through: a lake stands on ground the groundwater keeps
     * full, a river is the mod's own water, the sea is salt. What soaks in wets the cell's soil, and so the fields in
     * it, and half of it goes on down to the groundwater, filling in the cone of a well drawing nearby. The body goes
     * all at once when its water has all soaked in, or the game's endless water would only fill it again.
     */
    private static void soakIn(ServerLevel level, LevelChunk chunk, Cells c, double hours) {
        ChunkPos p = chunk.getPos();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        it.unimi.dsi.fastutil.longs.LongOpenHashSet seen = null, alive = null;
        double recharged = 0;
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                // Water on top is where the surface stands over the solid ground; elsewhere nothing to look at.
                int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz);      // the top block, a chunk's own measure
                if (top <= chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, lx, lz)) continue;
                int x = p.getMinBlockX() + lx, z = p.getMinBlockZ() + lz;
                if (seen != null && seen.contains(BlockPos.asLong(x, top, z))) continue;
                net.minecraft.world.level.material.FluidState f = chunk.getFluidState(m.set(x, top, z));
                if (!f.is(net.minecraft.world.level.material.Fluids.WATER) && !f.is(net.minecraft.world.level.material.Fluids.FLOWING_WATER)) continue;
                Soil soil = soilOf(chunk.getBlockState(m.set(x, top - 1, z)), Blocks.AIR.defaultBlockState());
                if (soil != Soil.LOAM && soil != Soil.SAND && soil != Soil.CLAY) continue;
                int i = ((lz >> 2) << 2) | (lx >> 2);
                if (soakedThrough(c, i, soil)) continue;
                if (SeaWater.salty(level, m.set(x, top, z), f)) continue;
                if (seen == null) {
                    seen = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
                    alive = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
                }
                // A pond or a lake at a glance, before following it: the water round it, all taken as seen.
                if (crowded(level, x, top, z, seen)) continue;
                java.util.List<BlockPos> body = body(level, x, top, z, seen);
                if (body == null) continue;
                soaking++;
                // The body's water: every level of it where Flowing Fluids keeps water finite, only its sources where
                // the game's endless water runs off them and back. It soaks in over all the ground it wets, each block
                // at its own soil's pace, and goes when all of it is in.
                boolean finite = finite();
                double volume = 0, rate = 0;
                long key = Long.MAX_VALUE;
                for (BlockPos b : body) {
                    net.minecraft.world.level.material.FluidState bf = level.getFluidState(b);
                    volume += finite ? bf.getAmount() / 8.0 : bf.isSource() ? 1 : 0;
                    Soil under = soilOf(level.getBlockState(b.below()), Blocks.AIR.defaultBlockState());
                    if (under.ground() && under != Soil.ROCK) rate += under.infiltration / 1000.0;
                    key = Math.min(key, b.asLong());
                }
                if (volume <= 0 || rate <= 0) continue;
                float had = c.soaking.get(key);
                double now = Math.min(volume, had + rate * hours), share = (now - had) / (rate * hours);
                alive.add(key);
                c.soaking.put(key, (float) now);
                if (now > had) {
                    for (BlockPos b : body) {
                        Soil under = soilOf(level.getBlockState(b.below()), Blocks.AIR.defaultBlockState());
                        if (!under.ground() || under == Soil.ROCK) continue;
                        wet(c, cell(b.getX(), b.getZ()), under, under.infiltration * hours * share / 16.0,
                                b.getX() >> 4 == p.x && b.getZ() >> 4 == p.z);
                    }
                    recharged += (now - had) * RECHARGE_SHARE;
                }
                if (now < volume - 1e-6) continue;
                soaked++;
                for (BlockPos b : body) level.setBlock(b, Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_ALL);
                c.soaking.remove(key);
                alive.remove(key);
            }
        }
        // What soaked on elsewhere is forgotten once its water is gone.
        if (alive == null) {
            c.soaking.clear();
        } else {
            final it.unimi.dsi.fastutil.longs.LongOpenHashSet keep = alive;
            c.soaking.keySet().removeIf((java.util.function.LongPredicate) k -> !keep.contains(k));
        }
        if (recharged > 0) Aquifer.recharge(level, p.getMiddleBlockX(), p.getMiddleBlockZ(), recharged);
    }

    /** Whether water is finite, every level of it real water, as Flowing Fluids makes it; the game's own runs off its sources. */
    private static boolean finite() {
        return net.minecraftforge.fml.ModList.get().isLoaded("flowing_fluids");
    }

    /** A cell whose ground takes no more: the groundwater up at the surface, or every layer full. */
    private static boolean soakedThrough(Cells c, int i, Soil soil) {
        if (c.depth >= 0 && c.table[i] - c.lowered >= c.depth) return true;
        return sat(c.top[i], soil.top) > 0.98 && sat(c.root[i], soil.root) > 0.98 && sat(c.deep[i], soil.deep) > 0.98;
    }

    /** Millimetres over a cell soaking into its ground: the top first, what it cannot hold down into the roots and on. */
    private static void wet(Cells c, int i, Soil soil, double mm, boolean here) {
        if (!here) return;      // a body across a chunk's edge: the cell next door is that chunk's to wet
        double into = Math.min(mm, soil.top - c.top[i]);
        c.top[i] += (float) Math.max(0, into);
        mm -= Math.max(0, into);
        into = Math.min(mm, soil.root - c.root[i]);
        c.root[i] += (float) Math.max(0, into);
        mm -= Math.max(0, into);
        c.deep[i] = (float) Math.min(soil.deep, c.deep[i] + Math.max(0, mm));
    }

    /**
     * Whether there is more water at this level within two blocks than a small body holds, in blocks' worth: then it is
     * a pond or a lake, and the water looked at here is taken as seen, so a lake is not followed again from each column.
     */
    private static boolean crowded(ServerLevel level, int x, int y, int z, it.unimi.dsi.fastutil.longs.LongOpenHashSet seen) {
        double n = 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, x + dx, z + dz)) continue;
                net.minecraft.world.level.material.FluidState f = level.getFluidState(m.set(x + dx, y, z + dz));
                n += finite() ? f.getAmount() / 8.0 : f.isSource() ? 1 : 0;
            }
        }
        if (n <= 12) return false;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) seen.add(BlockPos.asLong(x + dx, y, z + dz));
        }
        return true;
    }

    /**
     * The water blocks at one level touching this one, if they hold little ({@link #SOAK_MOST}) and are a block deep;
     * null for a bigger body, a deeper one, or one reaching into a chunk not loaded.
     */
    private static java.util.List<BlockPos> body(ServerLevel level, int x, int y, int z, it.unimi.dsi.fastutil.longs.LongOpenHashSet seen) {
        java.util.List<BlockPos> out = new java.util.ArrayList<>();
        java.util.ArrayDeque<BlockPos> todo = new java.util.ArrayDeque<>();
        BlockPos start = new BlockPos(x, y, z);
        // Its own record of where it has been: the columns taken as seen round a lake would cut a pond into scraps
        // small enough to soak away one by one.
        it.unimi.dsi.fastutil.longs.LongOpenHashSet visited = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        todo.add(start);
        visited.add(start.asLong());
        boolean ok = true, finite = finite();
        double volume = 0;
        while (!todo.isEmpty()) {
            BlockPos b = todo.poll();
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, b)) {
                ok = false;
                continue;
            }
            net.minecraft.world.level.material.FluidState f = level.getFluidState(b);
            if (!f.is(net.minecraft.world.level.material.Fluids.WATER) && !f.is(net.minecraft.world.level.material.Fluids.FLOWING_WATER)) continue;
            out.add(b);
            volume += finite ? f.getAmount() / 8.0 : f.isSource() ? 1 : 0;
            if (volume > SOAK_MOST || out.size() > SOAK_SPREAD || !level.getFluidState(b.below()).isEmpty() || !level.getFluidState(b.above()).isEmpty()) ok = false;
            if (!ok) continue;
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                BlockPos n = b.relative(d);
                if (visited.add(n.asLong())) todo.add(n);
            }
        }
        seen.addAll(visited);
        return ok && !out.isEmpty() ? out : null;
    }

    /** Ticks water has to stand over a cell's load before the roof under it is looked at. */
    private static final long RISE_HOLDS = 6000;

    /**
     * The water standing over each cell's middle, against what stood there when the cell was first seen: water brought
     * since, and staying, weighs on any cave under it; and in karst, the wells' cone drawing the water down out of a
     * cave takes away what held its roof up. Either is handed to {@link com.jeladastudios.ftsgeology.quake.RoofLoad}.
     */
    private static void loads(ServerLevel level, LevelChunk chunk, Cells c) {
        if (!GeyserConfig.WATER_LOAD_COLLAPSE.get()) return;
        ChunkPos p = chunk.getPos();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        boolean drawn = c.lowered >= 2 && c.depth >= 0;
        int naturalTable = drawn ? chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, 8, 8) - c.depth : 0;
        for (int i = 0; i < 16; i++) {
            int x = p.getMinBlockX() + (i & 3) * 4 + 2, z = p.getMinBlockZ() + (i >> 2) * 4 + 2;
            int g = ground(level, x, z);
            if (g == Integer.MIN_VALUE) continue;
            int depth = 0;
            while (depth < 32 && chunk.getFluidState(m.set(x, g + 1 + depth, z)).is(net.minecraft.tags.FluidTags.WATER)) depth++;
            // First seen, or the ground itself built up or dug out since: the water now is the load it stands under.
            if (c.load[i] < 0 || Math.abs(g - c.loadGround[i]) > 1) {
                c.load[i] = (byte) depth;
                c.loadGround[i] = g;
                continue;
            }
            // A rise that holds, not water passing: a flood going by, another mod's water still finding its level.
            if (depth >= c.load[i] + 2) {
                long now = level.getGameTime();
                if (c.riseSince[i] == 0) c.riseSince[i] = now;
                else if (now - c.riseSince[i] >= RISE_HOLDS) com.jeladastudios.ftsgeology.quake.RoofLoad.consider(level, x, z, depth - c.load[i], 0);
            } else {
                c.riseSince[i] = 0;
            }
            if (drawn) com.jeladastudios.ftsgeology.quake.RoofLoad.drawnDown(level, x, z, naturalTable, c.lowered);
        }
    }

    /** How wet each cell's top is, to the players watching the chunk, when it has changed; see {@link #wetOf}. */
    private static void sendWet(LevelChunk chunk, Cells c) {
        boolean changed = false;
        for (int i = 0; i < 16; i++) {
            byte b = wetOf(c, i);
            if (b != c.wet[i]) {
                c.wet[i] = b;
                changed = true;
            }
        }
        if (!changed) return;
        ChunkPos p = chunk.getPos();
        com.jeladastudios.ftsgeology.network.ModNetwork.CHANNEL.send(
                net.minecraftforge.network.PacketDistributor.TRACKING_CHUNK.with(() -> chunk),
                new com.jeladastudios.ftsgeology.network.SoilWetPacket(p.x, p.z, c.wet.clone()));
    }

    /**
     * A cell's top as puddles need it (see {@code SoilWetPacket}): how wet, 0 to 15, in bits 0-3; the soil, 1 sand,
     * 2 loam, 3 clay, in bits 4-5; water standing on it in bit 6.
     */
    static byte wetOf(Cells c, int i) {
        if (c.kind[i] < 0) return 0;
        Soil s = Soil.values()[c.kind[i]];
        int kind = s == Soil.SAND ? 1 : s == Soil.LOAM ? 2 : s == Soil.CLAY ? 3 : 0;
        int wet = s.top > 0 ? (int) Math.round(sat(c.top[i], s.top) * 15) : 0;
        return (byte) (wet | kind << 4 | (c.pond[i] > PUDDLE ? 64 : 0));
    }

    /** A player starts watching a chunk: how wet its ground is, and how dry its grass looks if it looks dry at all. */
    @SubscribeEvent
    public static void onWatch(net.minecraftforge.event.level.ChunkWatchEvent.Watch event) {
        ServerLevel level = event.getLevel();
        if (!enabled(level)) return;
        ChunkPos p = event.getPos();
        Cells c = CELLS.get(key(level, p.x, p.z));
        if (c == null) return;
        if (c.last >= 0) {
            com.jeladastudios.ftsgeology.network.ModNetwork.CHANNEL.send(
                    net.minecraftforge.network.PacketDistributor.PLAYER.with(event::getPlayer),
                    new com.jeladastudios.ftsgeology.network.SoilWetPacket(p.x, p.z, c.wet.clone()));
        }
        if (!GeyserConfig.SOIL_WATER_TINT.get()) return;
        boolean any = false;
        for (byte b : c.tint) any |= b != 0;
        if (!any) return;
        com.jeladastudios.ftsgeology.network.ModNetwork.CHANNEL.send(
                net.minecraftforge.network.PacketDistributor.PLAYER.with(event::getPlayer),
                new com.jeladastudios.ftsgeology.network.SoilTintPacket(p.x, p.z, c.tint.clone()));
    }

    private enum Change { DIE, GROW, MUD, DRY }

    /**
     * Changes each column of the four by four cell at {@code x0, z0}, with the chance {@code share}: grass dies back to
     * its soil, and grows again over the soil it died back from ({@code marked}); the ground in the cell's hollows
     * goes to mud, and mud made so dries out ({@code marked}). What a player placed is left, and so is grass watered
     * from within four blocks. Returns the bits of the columns done with: changed, or no longer what was made there.
     */
    private static short change(ServerLevel level, LevelChunk chunk, int x0, int z0, it.unimi.dsi.fastutil.longs.LongSet placed,
                                double share, Change what, short marked) {
        boolean undo = what == Change.GROW || what == Change.DRY;
        short done = 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int b = 0; b < 16; b++) {
            boolean mine = (marked & (1 << b)) != 0;
            // Grass that spread back over ground the drought killed dies again at once while the drought lasts: other
            // mods spread grass their own way (Immersive Weathering's growths), past the check that stops the game's.
            boolean again = what == Change.DIE && mine;
            if (!again && (undo != mine || level.random.nextDouble() >= share)) continue;
            int x = x0 + (b & 3), z = z0 + (b >> 2);
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15);
            m.set(x, y, z);
            BlockState s = chunk.getBlockState(m);
            // Snow lying on the ground is not the ground: taken for it, a column that died back under a snowfall was
            // let go as no longer what was made there, and never grew back.
            if (s.is(Blocks.SNOW)) {
                m.move(net.minecraft.core.Direction.DOWN);
                y--;
                s = chunk.getBlockState(m);
            }
            if (placed.contains(m.asLong())) continue;
            BlockState to = switch (what) {
                case DIE -> {
                    // Grass first, the costly look for water beside it only then: a dying cell's columns are all gone
                    // over on every look.
                    BlockState dead = SoilBlocks.deadOf(s, chunk.getBlockState(m.below()));
                    yield dead == null || watered(level, x, y, z) ? null : dead;
                }
                case GROW -> {
                    BlockState over = chunk.getBlockState(m.above());
                    yield over.isAir() || over.canBeReplaced() || over.is(Blocks.DEAD_BUSH) ? SoilBlocks.grassOf(s, chunk.getBlockState(m.below())) : null;
                }
                case MUD -> s.is(SoilBlocks.TURNS_TO_MUD) && hollow(level, x, y, z) ? Blocks.MUD.defaultBlockState() : null;
                case DRY -> s.is(Blocks.MUD) ? SoilBlocks.driedMud() : null;
            };
            if (to == null) {
                // Made here, but no longer what was made: something else has had it since.
                if (mine && !(what == Change.GROW ? SoilBlocks.grassOf(s, chunk.getBlockState(m.below())) != null : s.is(Blocks.MUD))) done |= (short) (1 << b);
                continue;
            }
            if (what == Change.DIE) witherOver(level, chunk, m.above());
            // Grass growing back under snow is the snowy grass the game would draw there.
            if (to.hasProperty(net.minecraft.world.level.block.SnowyDirtBlock.SNOWY)) {
                to = to.setValue(net.minecraft.world.level.block.SnowyDirtBlock.SNOWY, chunk.getBlockState(m.above()).is(Blocks.SNOW));
            }
            level.setBlock(m.immutable(), to, net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
            done |= (short) (1 << b);
        }
        return done;
    }

    /**
     * Whether a column's ground lies in a hollow water gathers in: none of the four beside it lower, two or more higher.
     * Flat ground has none, and stays as it is however long it stands wet; what goes to mud is the dip in it.
     */
    private static boolean hollow(ServerLevel level, int x, int y, int z) {
        int higher = 0;
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            int nx = x + d.getStepX(), nz = z + d.getStepZ();
            LevelChunk c = level.getChunkSource().getChunkNow(nx >> 4, nz >> 4);
            if (c == null) return false;
            int ny = c.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, nx & 15, nz & 15);
            if (ny < y) return false;
            if (ny > y) higher++;
        }
        return higher >= 2;
    }

    /** Water within four blocks of a column's ground, a level over or under it: a bank or a watered lawn. */
    private static boolean watered(ServerLevel level, int x, int y, int z) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, x + dx, z + dz)) continue;
                for (int dy = -1; dy <= 1; dy++) {
                    if (level.getFluidState(m.set(x + dx, y + dy, z + dz)).is(net.minecraft.tags.FluidTags.WATER)) return true;
                }
            }
        }
        return false;
    }

    /** The grass growing over ground that dies back dies with it; now and then a dead bush is left. */
    private static void witherOver(ServerLevel level, LevelChunk chunk, BlockPos over) {
        BlockState s = chunk.getBlockState(over);
        if (s.is(Blocks.TALL_GRASS) || s.is(Blocks.LARGE_FERN)) {
            level.setBlock(over.above(), Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
            level.setBlock(over, Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        } else if (s.is(Blocks.GRASS) || s.is(Blocks.FERN)) {
            level.setBlock(over, level.random.nextInt(10) == 0 ? Blocks.DEAD_BUSH.defaultBlockState()
                    : Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
    }

    private static int cell(int x, int z) {
        return ((z & 15) >> 2) * 4 + ((x & 15) >> 2);
    }

    /** Whether this ground is in a drought, with the ground changing on: grass does not spread onto it. */
    /**
     * A flood has stood on this ground and gone (see {@link Floods}): natural soil that holds water turns to mud, and
     * dries back as the mud of a hollow does, once its top has dried. Only with {@code soilWaterChangesGround}; the rest
     * of the time a flood leaves the ground as it found it. Nothing a player placed is touched.
     */
    public static boolean floodMud(ServerLevel level, BlockPos ground) {
        if (!GeyserConfig.SOIL_WATER_GROUND.get() || !enabled(level)) return false;
        BlockState s = level.getBlockState(ground);
        if (!s.is(SoilBlocks.TURNS_TO_MUD) || com.jeladastudios.ftsgeology.eruption.EruptionHandler.isPlayerPlaced(s)) return false;
        if (com.jeladastudios.ftsgeology.quake.PlayerBuilt.contains(level, ground)) return false;
        Cells c = CELLS.get(key(level, ground.getX() >> 4, ground.getZ() >> 4));
        if (c == null) return false;
        level.setBlock(ground, Blocks.MUD.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_ALL);
        int i = ((ground.getZ() & 15) >> 2) * 4 + ((ground.getX() & 15) >> 2);
        c.mud[i] |= (short) (1 << ((ground.getZ() & 3) * 4 + (ground.getX() & 3)));
        return true;
    }

    public static boolean parched(net.minecraft.world.level.LevelReader level, BlockPos pos) {
        if (!(level instanceof ServerLevel sl) || !GeyserConfig.SOIL_WATER_GROUND.get() || !enabled(sl)) return false;
        Cells c = CELLS.get(key(sl, pos.getX() >> 4, pos.getZ() >> 4));
        return c != null && c.dry[cell(pos.getX(), pos.getZ())] > 0;
    }

    /** What plants can use of the root zone under which a dry field's crop stops growing, and slows towards. */
    static final double CROP_THIRST = 0.3;

    /** Millimetres of rain that wash a salt soil down to a third of its salt (e-fold). */
    static final double LEACH_MM = 150;
    /** Salt a field takes each time it drinks the sea's water, and loses each time it drinks fresh. */
    private static final float SALT_A_DRINK = 0.01f, FRESH_A_DRINK = 0.0025f;

    /**
     * A field drinking at its random tick (see {@code FarmlandSaltMixin}): watered from the sea, the salt stays in its
     * soil when the water goes, and the crops on it grow less and less; watered fresh, a little of it is washed out. Rain
     * washes it out too, a wet game day most of it.
     */
    public static void drink(net.minecraft.world.level.LevelReader reader, BlockPos pos, boolean salty) {
        if (!(reader instanceof ServerLevel level) || !enabled(level)) return;
        Cells c = CELLS.get(key(level, pos.getX() >> 4, pos.getZ() >> 4));
        if (c == null) return;
        int i = cell(pos.getX(), pos.getZ());
        if (salty) c.salt[i] = Math.min(1f, c.salt[i] + SALT_A_DRINK);
        else if (c.salt[i] > 0) c.salt[i] = Math.max(0f, c.salt[i] - FRESH_A_DRINK);
    }

    /** How salt the soil is at a column, 0 to 1. */
    public static float saltAt(ServerLevel level, int x, int z) {
        Cells c = CELLS.get(key(level, x >> 4, z >> 4));
        return c == null ? 0f : c.salt[cell(x, z)];
    }

    /**
     * A crop on a dry field grows slower as the root zone dries, and not at all at the wilting point. A watered field,
     * by water beside it or by rain on it, is moist and grows as ever. A crop on salt soil grows the less the salter it
     * is, however it is watered.
     */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOW)
    public static void onCropGrow(net.minecraftforge.event.level.BlockEvent.CropGrowEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !enabled(level)) return;
        BlockPos pos = event.getPos();
        BlockState field = level.getBlockState(pos.below());
        if (!SoilBlocks.farmland(field)) return;
        Cells c = CELLS.get(key(level, pos.getX() >> 4, pos.getZ() >> 4));
        if (c == null) return;
        float salt = c.salt[cell(pos.getX(), pos.getZ())];
        if (salt > 0 && SeaWater.on() && level.random.nextFloat() < salt) {
            event.setResult(net.minecraftforge.eventbus.api.Event.Result.DENY);
            return;
        }
        if (!GeyserConfig.SOIL_WATER_GROUND.get() || field.getValue(net.minecraft.world.level.block.FarmBlock.MOISTURE) >= 7) {
            return;
        }
        if (c.last < 0) return;
        double deny = thirst(c, pos);
        if (deny > 0 && level.random.nextDouble() < deny) event.setResult(net.minecraftforge.eventbus.api.Event.Result.DENY);
    }

    /** How often a dry root zone refuses a crop's growth, 0 to 1: none from CROP_THIRST of usable water up. */
    private static double thirst(Cells c, BlockPos pos) {
        return Mth.clamp((CROP_THIRST - c.usable[cell(pos.getX(), pos.getZ())]) / CROP_THIRST, 0.0, 1.0);
    }

    /**
     * The share of its growths the field lets a plant at {@code pos} keep, 0 to 1, as onCropGrow refuses them: the
     * field is the block under {@code pos}, so pass the plant's lowest block. 1 off tilled ground, where the soil's
     * water is not kept, or for a column never looked at; less for salt (with sea water on) and for a dry root zone
     * (with the ground's water on, under farmland not fully moist). For a plant that grows without asking the crop
     * event. Server thread.
     */
    public static double letThrough(ServerLevel level, BlockPos pos) {
        if (!enabled(level)) return 1.0;
        BlockState field = level.getBlockState(pos.below());
        if (!SoilBlocks.farmland(field)) return 1.0;
        Cells c = CELLS.get(key(level, pos.getX() >> 4, pos.getZ() >> 4));
        if (c == null) return 1.0;
        float salt = c.salt[cell(pos.getX(), pos.getZ())];
        double through = salt > 0 && SeaWater.on() ? 1.0 - salt : 1.0;
        if (GeyserConfig.SOIL_WATER_GROUND.get() && field.getValue(net.minecraft.world.level.block.FarmBlock.MOISTURE) < 7
                && c.last >= 0) {
            through *= 1.0 - thirst(c, pos);
        }
        return Mth.clamp(through, 0.0, 1.0);
    }

    /** A cell never looked at: the ground as the place's weather keeps it, a few weeks of it on average. */
    private static void spinUp(Cells c, int i, Soil soil, double pet, double average, double plants) {
        double wet = Mth.clamp(average / Math.max(pet, 0.01), 0.0, 1.0);
        double kept = soil.wilting + (soil.fieldCapacity - soil.wilting) * (0.2 + 0.8 * wet);
        c.top[i] = (float) (soil.top * kept * 0.8);
        c.root[i] = (float) (soil.root * kept);
        c.deep[i] = (float) (soil.deep * soil.fieldCapacity * (0.7 + 0.3 * wet));
        c.pond[i] = 0;
        for (int k = 0; k < SPIN_UP; k++) step(c, i, soil, SPIN_UP_HOURS, average, pet, plants);
    }

    /** How hard a light rain is, on the storms' scale: halfway to a storm, a light rain's average. */
    static final float LIGHT_RAIN = (com.jeladastudios.ftsgeology.weather.Storms.WET + com.jeladastudios.ftsgeology.weather.Storms.HEAVY) / 2;

    /** The rain a place gets on average, mm an hour: a thousand-millimetre year the old figure, others by their climate. */
    static double averageRain(ServerLevel level, int x, int z) {
        return RAIN * RAINY_SHARE * com.jeladastudios.ftsgeology.weather.RainClimate.share(level, x, z);
    }

    /**
     * Rain on the ground, mm an hour, by how hard it is raining here (weather.Storms): from a drizzle at the first of
     * the rain to a downpour in the heart of a storm, a light rain's and a storm's averages what they were. It was a
     * light rain's whatever fell, and a storm's anywhere past the storms' threshold.
     */
    static double rainRate(float sky) {
        float wet = com.jeladastudios.ftsgeology.weather.Storms.WET, heavy = com.jeladastudios.ftsgeology.weather.Storms.HEAVY;
        if (sky < wet) return 0.0;
        if (sky < heavy) return RAIN * (0.5 + (sky - wet) / (heavy - wet));
        return STORM * (0.75 + 0.5 * (sky - heavy) / (1.0 - heavy));
    }

    /**
     * One step of the ground's water over {@code h} hours, with {@code rain} and the evaporation the air asks for in
     * millimetres an hour.
     */
    static void step(Cells c, int i, Soil s, double h, double rain, double pet, double plants) {
        double top = c.top[i], root = c.root[i], deep = c.deep[i], pond = c.pond[i], table = c.table[i];
        // Rain on the ground, and what it takes in: all of it up to what the soil passes in the time.
        pond += rain * h;
        double in = Math.min(pond, s.infiltration * h);
        pond -= in;
        top += in;
        // Each layer wetter than it drains to passes water down, faster the wetter; what it cannot hold goes on.
        double down = Math.min(top, s.conductivity * h * drains(sat(top, s.top), s)) + Math.max(0, top - s.top);
        top -= down;
        root += down;
        down = Math.min(root, s.conductivity * h * drains(sat(root, s.root), s)) + Math.max(0, root - s.root);
        root -= down;
        deep += down;
        double recharge = Math.min(deep, 0.5 * s.conductivity * h * drains(sat(deep, s.deep), s))
                + Math.max(0, deep - s.deep);
        deep -= recharge;
        // Groundwater up at the surface takes no more: what would have gone down stands on the ground instead.
        int depth = Math.max(0, c.depth);
        if (c.depth >= 0 && table - c.lowered >= depth) {
            pond += recharge;
            recharge = 0;
        }
        table += (float) (recharge / MM_PER_BLOCK);
        // The sun and the plants take it back: standing water first, then the top, slower as it dries, then the roots,
        // freely until half of what plants can use is gone and less and less after.
        double want = pet * h;
        double e = Math.min(pond, want);
        pond -= e;
        want -= e;
        double t = sat(top, s.top);
        e = Math.min(top, want * t * t);
        top -= e;
        want -= e;
        double stress = Mth.clamp(s.available(sat(root, s.root)) / 0.5, 0.0, 1.0);
        e = Math.min(root, want * plants * stress);
        root -= e;
        // Standing water runs off towards the rivers, and into the hollows on its way (HollowPonds).
        double off = pond * (1.0 - Math.exp(-h / RUNOFF_HOURS));
        pond -= off;
        c.runoff += (float) off;
        c.cellRunoff[i] += (float) off;
        // The groundwater settles back to its level over weeks; near the surface it wets the roots from below.
        table *= Math.exp(-h / SETTLE_HOURS);
        if (c.depth >= 0) {
            // A well's cone lowers the water under the roots as much as a dry year does.
            double under = depth - table + c.lowered;
            if (under < 3) {
                double rise = Math.min(s.root * s.fieldCapacity - root, 0.3 * h * (1 - Math.max(0, under) / 3.0));
                if (rise > 0) {
                    root += rise;
                    table -= (float) (rise / MM_PER_BLOCK);
                }
            }
        }
        c.top[i] = (float) Mth.clamp(top, 0, s.top);
        c.root[i] = (float) Mth.clamp(root, 0, s.root);
        c.deep[i] = (float) Mth.clamp(deep, 0, s.deep);
        c.pond[i] = (float) Math.max(0, pond);
        c.table[i] = (float) Mth.clamp(table, -32, Math.max(0, depth) + 1);
    }

    private static double sat(double water, double cap) {
        return cap <= 0 ? 0 : Mth.clamp(water / cap, 0.0, 1.0);
    }

    /** How freely a layer this wet drains, 0 at field capacity and under, 1 soaked. */
    private static double drains(double saturation, Soil s) {
        if (saturation <= s.fieldCapacity) return 0;
        double x = (saturation - s.fieldCapacity) / (1 - s.fieldCapacity);
        return x * x;
    }

    /**
     * What the air takes out of wet ground, mm an hour on average: under a millimetre a day where it is cold, four in
     * a temperate summer, eight in a hot desert.
     */
    static double evaporation(Biome biome) {
        double t = biome.getBaseTemperature();
        return Mth.clamp(0.8 + 3.5 * t, 0.2, 8.0) / 24.0;
    }

    /** The ground of a column, under its plants, trees, snow and any water on it; a roof counts, and is no soil. */
    private static int ground(ServerLevel level, int x, int z) {
        return com.jeladastudios.ftsgeology.worldgen.TerrainProbe.groundY(level, x, z);
    }

    /**
     * The ground a cell stands on, for how it holds water: its middle column's, unless that is bare rock standing out of
     * what is mostly soil -- an outcrop -- when it is the soil most of its sixteen columns show. Taken from the middle
     * column alone, a boulder in a meadow made the whole cell rock: its water gone in hours, its grass dying at the
     * first dry spell.
     */
    static Soil cellSoil(LevelChunk chunk, int x, int g, int z) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        Soil middle = soilUnder(chunk, m, x, g, z);
        if (middle != Soil.ROCK) return middle;
        int[] n = new int[Soil.values().length];
        int x0 = x & ~3, z0 = z & ~3;
        for (int dx = 0; dx < 4; dx++) {
            for (int dz = 0; dz < 4; dz++) {
                int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (x0 + dx) & 15, (z0 + dz) & 15);
                n[soilUnder(chunk, m, x0 + dx, y, z0 + dz).ordinal()]++;
            }
        }
        Soil best = Soil.ROCK;
        for (Soil s : new Soil[]{Soil.LOAM, Soil.SAND, Soil.CLAY}) if (n[s.ordinal()] > n[best.ordinal()]) best = s;
        return best;
    }

    /**
     * The soil of a column whose top block is at {@code y}: a slope's half step ({@code SurfaceSlabs}) is the ground it lies
     * on, waterlogged or not. Read as itself it was no ground at all, and a cell with a step at its middle dropped out of
     * the drought, the mud and the runoff: a square of green on a browned hillside.
     */
    private static Soil soilUnder(LevelChunk chunk, BlockPos.MutableBlockPos m, int x, int y, int z) {
        BlockState top = chunk.getBlockState(m.set(x, y, z)), over = chunk.getBlockState(m.set(x, y + 1, z));
        if (top.getBlock() instanceof net.minecraft.world.level.block.SlabBlock) {
            BlockState below = chunk.getBlockState(m.set(x, y - 1, z));
            if (com.jeladastudios.ftsgeology.worldgen.relief.SurfaceSlabs.isStep(top, below)) top = below;
        }
        return soilOf(top, over);
    }

    /** The ground a cell stands on, by its top block; what lies over it, if it is a fluid, makes it water. */
    /**
     * The soil a block of ground is, for a reader that has found the ground itself: under a house, say, where the
     * ordinary reading would take the roof for the top of the column. Sand, loam, clay, rock or water; NONE for anything
     * that is not ground.
     */
    public static Soil soilOfGround(BlockState ground) {
        return soilOf(ground, Blocks.AIR.defaultBlockState());
    }

    static Soil soilOf(BlockState top, BlockState over) {
        if (!top.getFluidState().isEmpty() || !over.getFluidState().isEmpty()) return Soil.WATER;
        // Other mods' soils first: their earthen clay and sandy dirt are in the game's dirt, and would be taken for loam.
        if (top.is(SoilBlocks.CLAY_SOIL)) return Soil.CLAY;
        if (top.is(SoilBlocks.SANDY_SOIL)) return Soil.SAND;
        if (top.is(SoilBlocks.FARMLAND)) return Soil.LOAM;
        if (top.is(BlockTags.SAND) || top.is(Tags.Blocks.GRAVEL) || top.is(Tags.Blocks.SANDSTONE)) return Soil.SAND;
        if (top.is(Blocks.CLAY) || top.is(Blocks.MUD) || top.is(Blocks.MUDDY_MANGROVE_ROOTS)
                || top.is(BlockTags.TERRACOTTA)) {
            return Soil.CLAY;
        }
        if (top.is(BlockTags.DIRT) || top.is(Blocks.FARMLAND) || top.is(Blocks.DIRT_PATH) || top.is(Blocks.SNOW_BLOCK)
                || top.is(Blocks.POWDER_SNOW)) {
            return Soil.LOAM;
        }
        if (top.is(BlockTags.BASE_STONE_OVERWORLD) || top.is(Tags.Blocks.STONE) || top.is(Blocks.CALCITE)
                || top.is(Blocks.BASALT) || top.is(Blocks.SMOOTH_BASALT) || top.is(Blocks.BLACKSTONE)
                || top.is(BlockTags.ICE)) {
            return Soil.ROCK;
        }
        return Soil.NONE;
    }

    // === Reading ==========================================================

    /** The cell a column is in, as last looked at, or null where nothing is kept (not loaded, or not looked at). */
    /**
     * How much of a chunk's ground is soaked: the share of its cells with water standing on them or the roots full, which
     * rain can no longer soak into and runs off. -1 where it is not known.
     */
    static double soaked(ServerLevel level, int cx, int cz) {
        Cells c = CELLS.get(key(level, cx, cz));
        if (c == null || c.last < 0) return -1;
        int n = 0, wet = 0;
        for (int i = 0; i < 16; i++) {
            if (c.kind[i] < 0) continue;
            Soil s = Soil.values()[c.kind[i]];
            if (!s.ground()) continue;
            n++;
            if (c.pond[i] > PUDDLE || sat(c.root[i], s.root) >= 0.9) wet++;
        }
        return n == 0 ? -1 : wet / (double) n;
    }

    public static Reading at(ServerLevel level, int x, int z) {
        if (!enabled(level)) return null;
        Cells c = CELLS.get(key(level, x >> 4, z >> 4));
        if (c == null || c.last < 0) return null;
        int i = ((z & 15) >> 2) * 4 + ((x & 15) >> 2);
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        Soil soil = Soil.NONE;
        if (chunk != null) {
            int cx = (x & ~3) + 2, cz = (z & ~3) + 2;
            int g = ground(level, cx, cz);
            if (g != Integer.MIN_VALUE) {
                soil = cellSoil(chunk, cx, g, cz);
            }
        }
        double hours = (level.getGameTime() - c.last) * HOURS_PER_TICK;
        double rootSat = sat(c.root[i], soil.root);
        return new Reading(soil, c.top[i], c.root[i], c.deep[i], c.pond[i], sat(c.top[i], soil.top), rootSat,
                sat(c.deep[i], soil.deep), soil.available(rootSat), c.table[i], c.depth, hours, c.tint[i], c.dry[i]);
    }

    /**
     * How strongly the water in the ground feeds a spring or a geyser here against its usual: 1 in an ordinary time, up to
     * 2 after weeks of rain have raised the water in the ground and filled the deep soil, down towards 0 in a long
     * drought, whose dry roots tell that no water has come down for weeks. 1 where nothing is kept.
     */
    public static double springFlow(ServerLevel level, int x, int z) {
        // The water comes from the ground round the spring, not the rock of its own mound: the soil within some forty
        // blocks of it, taken together.
        double sum = 0;
        int n = 0;
        for (int i = 0; i < 9; i++) {
            double a = i * Math.PI / 4;
            int r = i == 8 ? 0 : 36;
            Reading w = at(level, x + (int) (Math.cos(a) * r), z + (int) (Math.sin(a) * r));
            if (w == null || !w.soil().ground() || w.soil().deep <= 0) continue;
            sum += 1.0 + w.table() / 2.0 + (w.deepSat() - 0.7) * 1.5 + (w.rootSat() - 0.5) * 0.5;
            n++;
        }
        return n == 0 ? 1.0 : Mth.clamp(sum / n, 0.0, 2.0);
    }

    /**
     * How far the ground of the cell at a column has settled over the clay the wells drew down (see Subsidence): {blocks
     * so far, whole blocks laid down, the deepest drawdown yet}; null where the cell is not kept.
     */
    public static double[] settling(ServerLevel level, int x, int z) {
        if (!enabled(level)) return null;
        Cells c = CELLS.get(key(level, x >> 4, z >> 4));
        if (c == null || c.last < 0) return null;
        int i = ((z & 15) >> 2) * 4 + ((x & 15) >> 2);
        return new double[]{c.compacted[i], c.settled[(z & 15) * 16 + (x & 15)], c.deepest};
    }

    public static String summary() {
        return String.format(java.util.Locale.ROOT, "soil water: %d chunks kept, %d looks, %d steps, %.1f ms in all, %.3f ms a look; %d soakings of standing water, %d bodies soaked away",
                CELLS.size(), looks, steps, nanos / 1e6, looks == 0 ? 0.0 : nanos / 1e6 / looks, soaking, soaked);
    }
}
