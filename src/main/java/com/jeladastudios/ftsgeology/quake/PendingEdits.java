package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.tectonics.FaultType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Keeps a rupture alive across chunks nobody has loaded yet. The rupture itself (type, size, path) is
 * stored rather than its edits, since planning has to read terrain; it is replanned when a chunk it
 * crosses loads. A chunk that goes away while its ground is moving keeps the rest of its edits instead.
 * The load event only flags the chunk; planning and writes run from the tick loop. All of it is kept with the world:
 * a rupture lost at a restart left its valley cut off for good at the edge of what had been loaded.
 */
public final class PendingEdits {

    private PendingEdits() {}

    /** One earthquake still waiting to express itself on chunks that were not loaded at the time. */
    private record PendingRupture(FaultType type, double magnitude, double depthMetres,
                                  long seed, boolean mayBreakBuilds,
                                  BlockPos epicentre, List<QuakePlanner.TracePoint> trace, RiverShield shield) {}

    /** dimension + chunk -> ruptures that still have to be applied there. */
    private static final Map<String, List<PendingRupture>> WAITING = new ConcurrentHashMap<>();

    /**
     * dimension + chunk -> the edits of a running rupture still to be written there, in order: the chunk went away
     * while its ground was moving. Its edits were worked out from the ground as it was, and nothing changes in a chunk
     * nobody has loaded, so they are written as they are when it comes back.
     */
    private static final Map<String, List<QuakePlanner.Edit>> EDITS = new ConcurrentHashMap<>();

    /** Chunks that have loaded and are waiting for the tick loop to replay their deformation. */
    private record ReadyChunk(ResourceKey<Level> dimension, ChunkPos pos, int tries) {
        ReadyChunk(ResourceKey<Level> dimension, ChunkPos pos) {
            this(dimension, pos, 0);
        }
    }

    /**
     * How many ticks a chunk that has loaded is waited for. The load event comes before the chunk can be read: asked on
     * that same tick it was not there yet, and it was taken for gone and stood unmoved in a square until loaded again.
     */
    private static final int READY_TRIES = 200;

    private static final ConcurrentLinkedQueue<ReadyChunk> READY = new ConcurrentLinkedQueue<>();

    private static String key(ResourceKey<Level> dim, int chunkX, int chunkZ) {
        return dim.location() + "@" + chunkX + ":" + chunkZ;
    }

    /**
     * Registers a rupture against every chunk its corridor crosses that is not loaded right now.
     * Loaded chunks are handled immediately by {@link Earthquake} and are not queued.
     */
    public static Map<Long, List<QuakePlanner.TracePoint>> register(ServerLevel level, BlockPos epicentre, FaultType type,
                                double magnitude, double depthMetres, long seed,
                                boolean mayBreakBuilds, List<QuakePlanner.TracePoint> trace, RiverShield shield) {
        Map<Long, List<QuakePlanner.TracePoint>> byChunk = segmentsByChunk(type, magnitude, trace);
        // The corridor's chunks in memory now: the snapshot reads these, and parks any that leave before it gets there.
        Map<Long, List<QuakePlanner.TracePoint>> loaded = new HashMap<>();
        for (Map.Entry<Long, List<QuakePlanner.TracePoint>> e : byChunk.entrySet()) {
            if (level.getChunkSource().getChunkNow(ChunkPos.getX(e.getKey()), ChunkPos.getZ(e.getKey())) != null) {
                loaded.put(e.getKey(), e.getValue());
            }
        }
        int limit = GeyserConfig.QUAKE_PENDING_LIMIT.get();
        if (limit <= 0) return loaded;

        int registered = 0;
        for (Map.Entry<Long, List<QuakePlanner.TracePoint>> e : byChunk.entrySet()) {
            int cx = ChunkPos.getX(e.getKey());
            int cz = ChunkPos.getZ(e.getKey());
            if (loaded.containsKey(e.getKey())) continue;   // handled already
            if (WAITING.size() >= limit) break;
            WAITING.computeIfAbsent(key(level.dimension(), cx, cz), k -> new ArrayList<>())
                    .add(new PendingRupture(type, magnitude, depthMetres, seed, mayBreakBuilds,
                            epicentre, e.getValue(), shield));
            registered++;
        }
        if (registered > 0) changed(level);
        com.jeladastudios.ftsgeology.util.Diagnostics.info(
                "quake register: {} chunks parked ({} corridor chunks total)", registered, byChunk.size());
        return loaded;
    }

    /**
     * Every chunk of the corridor, each with the whole trace: the planner's full corridor, not the slipped core, or the
     * rupture would stop at the loaded edge. Chunks found by lines square across the trace missed the outside of every
     * bend, which stood still in square blocks; and planned from the stretches near them alone, ground off the end of a
     * stretch took its distance to the fault from that end, in rings.
     */
    public static Map<Long, List<QuakePlanner.TracePoint>> segmentsByChunk(FaultType type, double magnitude,
                                                                          List<QuakePlanner.TracePoint> trace) {
        int band = QuakePlanner.deformationHalfWidth(type, magnitude) + 2;
        List<QuakePlanner.TracePoint> whole = List.copyOf(trace);
        Map<Long, List<QuakePlanner.TracePoint>> byChunk = new HashMap<>();
        for (QuakePlanner.TracePoint tp : whole) {
            int reach = band + 16;
            for (int cx = (tp.x() - reach) >> 4; cx <= (tp.x() + reach) >> 4; cx++) {
                for (int cz = (tp.z() - reach) >> 4; cz <= (tp.z() + reach) >> 4; cz++) {
                    double dx = Math.max(0, Math.max((cx << 4) - tp.x(), tp.x() - (cx << 4) - 15));
                    double dz = Math.max(0, Math.max((cz << 4) - tp.z(), tp.z() - (cz << 4) - 15));
                    if (dx * dx + dz * dz <= (double) reach * reach) byChunk.put(ChunkPos.asLong(cx, cz), whole);
                }
            }
        }
        return byChunk;
    }

    /**
     * Parks one chunk of a rupture whose ground went away while it was being read, before anything was written
     * there, so the rupture is planned there when it comes back instead of being lost. Once per chunk and rupture.
     */
    public static void park(ServerLevel level, int cx, int cz, BlockPos epicentre, FaultType type,
                            double magnitude, double depthMetres, long seed, boolean mayBreakBuilds,
                            List<QuakePlanner.TracePoint> segment, RiverShield shield) {
        int limit = GeyserConfig.QUAKE_PENDING_LIMIT.get();
        if (limit <= 0 || segment == null || segment.isEmpty()) return;
        List<PendingRupture> here = WAITING.computeIfAbsent(key(level.dimension(), cx, cz), k -> new ArrayList<>());
        for (PendingRupture r : here) {
            if (r.seed() == seed) return;
        }
        if (WAITING.size() > limit) return;
        here.add(new PendingRupture(type, magnitude, depthMetres, seed, mayBreakBuilds, epicentre, segment, shield));
        changed(level);
    }

    /** A server going down with a quake not moving yet: the chunks that were to move at once wait for it, as the rest do. */
    public static void parkAll(ServerLevel level, BlockPos epicentre, FaultType type, double magnitude, double depthMetres,
                               long seed, boolean mayBreakBuilds, List<QuakePlanner.TracePoint> trace, RiverShield shield,
                               Set<Long> chunks) {
        List<QuakePlanner.TracePoint> whole = List.copyOf(trace);
        for (long ck : chunks) {
            park(level, ChunkPos.getX(ck), ChunkPos.getZ(ck), epicentre, type, magnitude, depthMetres, seed, mayBreakBuilds, whole, shield);
        }
    }

    /** Whether any chunk's ground is waiting to be written this moment. */
    /**
     * Whether a rupture or a running rupture's edits still wait to be written in a chunk within {@code radius} blocks of
     * here: a spring rebuilt over such ground had it moved under its new rim once the chunk's turn came.
     */
    public static boolean pendingNear(ServerLevel level, int x, int z, int radius) {
        if (WAITING.isEmpty() && EDITS.isEmpty()) return false;
        for (int cx = (x - radius) >> 4; cx <= (x + radius) >> 4; cx++) {
            for (int cz = (z - radius) >> 4; cz <= (z + radius) >> 4; cz++) {
                String k = key(level.dimension(), cx, cz);
                if (WAITING.containsKey(k) || EDITS.containsKey(k)) return true;
            }
        }
        return false;
    }

    public static boolean writing() {
        return !READY.isEmpty();
    }

    /** Whether a parked chunk of a rupture inside these chunk bounds (inclusive) is waiting to be written. */
    public static boolean writingNear(ResourceKey<Level> dim, int cx0, int cz0, int cx1, int cz1) {
        for (ReadyChunk rc : READY) {
            if (!rc.dimension().equals(dim)) continue;
            ChunkPos p = rc.pos();
            if (p.x >= cx0 && p.x <= cx1 && p.z >= cz0 && p.z <= cz1) return true;
        }
        return false;
    }

    /** A quake called off before its ground moved anywhere: its far chunks are not to move on their own. */
    public static void forget(MinecraftServer server, long seed) {
        WAITING.values().removeIf(l -> {
            l.removeIf(r -> r.seed() == seed);
            return l.isEmpty();
        });
        for (ServerLevel level : server.getAllLevels()) changed(level);
    }

    /** A rupture stopped where it was: the edits kept for its chunks that went away are dropped, never written. */
    public static void dropParked(ServerLevel level, it.unimi.dsi.fastutil.longs.LongSet chunks) {
        for (long ck : chunks) EDITS.remove(key(level.dimension(), ChunkPos.getX(ck), ChunkPos.getZ(ck)));
        changed(level);
    }

    /** Keeps one edit of a running rupture for its chunk, which went away before it was written. */
    public static void parkEdit(ServerLevel level, QuakePlanner.Edit e) {
        EDITS.computeIfAbsent(key(level.dimension(), e.pos().getX() >> 4, e.pos().getZ() >> 4),
                k -> java.util.Collections.synchronizedList(new ArrayList<>())).add(e);
        changed(level);
    }

    /** A rupture has written all it could: its waiting chunks that are loaded again have the rest written now. */
    public static void release(ServerLevel level, it.unimi.dsi.fastutil.longs.LongSet chunks) {
        for (long ck : chunks) {
            int cx = ChunkPos.getX(ck), cz = ChunkPos.getZ(ck);
            if (level.getChunkSource().getChunkNow(cx, cz) != null) READY.add(new ReadyChunk(level.dimension(), new ChunkPos(cx, cz)));
        }
    }

    /**
     * Notes that a chunk carrying parked deformation has loaded. Deliberately does NOT touch the
     * world - see the class note on why writing blocks from the chunk-load event is unsafe.
     */
    public static void onChunkLoaded(ServerLevel level, ChunkPos cp) {
        String key = key(level.dimension(), cp.x, cp.z);
        if (!WAITING.containsKey(key) && !EDITS.containsKey(key)) return;
        READY.add(new ReadyChunk(level.dimension(), cp));
    }

    /**
     * Replays parked ruptures for chunks that have loaded, on the server thread and inside a time
     * budget. However many chunks arrive at once, the tick never blows out: whatever is left simply
     * waits for the next one.
     */
    public static void drain(MinecraftServer server, long budgetNanos) {
        if (server.getTickCount() % LOOK_EVERY == 0 && READY.isEmpty() && !(WAITING.isEmpty() && EDITS.isEmpty())) flagLoaded(server);
        long deadline = System.nanoTime() + budgetNanos;
        List<ReadyChunk> later = null;
        while (System.nanoTime() < deadline) {
            ReadyChunk rc = READY.poll();
            if (rc == null) break;
            ServerLevel level = server.getLevel(rc.dimension());
            if (level == null) continue;
            ChunkPos cp = rc.pos();
            // Never force a load: if it went away again, its deformation waits for the next visit. And not till its
            // rupture knows its rivers, which it asks a worker.
            if (level.getChunkSource().getChunkNow(cp.x, cp.z) == null || !shieldsReady(level, cp)) {
                if (rc.tries() < READY_TRIES) {
                    if (later == null) later = new ArrayList<>();
                    later.add(new ReadyChunk(rc.dimension(), cp, rc.tries() + 1));
                }
                continue;
            }
            applyFor(level, cp);
        }
        if (later != null) READY.addAll(later);
    }

    private static boolean shieldsReady(ServerLevel level, ChunkPos cp) {
        List<PendingRupture> here = WAITING.get(key(level.dimension(), cp.x, cp.z));
        if (here == null) return true;
        for (PendingRupture r : here) {
            if (r.shield() != null && !r.shield().ready()) return false;
        }
        return true;
    }

    /**
     * Plans and applies the parked ruptures for one loaded chunk. The snapshot is taken now, so it
     * sees real terrain; only edits landing inside this chunk are kept, and neighbouring chunks get
     * theirs when they load in turn.
     */
    private static void applyFor(ServerLevel level, ChunkPos cp) {
        // Everything written here is weathered afterwards, exactly as a live rupture's corridor is:
        // a replayed chunk left as written keeps its trees and vines standing over the cut.
        List<QuakePlanner.Edit> applied = new ArrayList<>();
        // What a running rupture had still to write here when the chunk went away, first and as it was.
        List<QuakePlanner.Edit> left = EDITS.remove(key(level.dimension(), cp.x, cp.z));
        if (left != null) {
            synchronized (left) {
                for (QuakePlanner.Edit e : left) {
                    QuakeWrites.set(level, e.pos(), com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, e.pos(), e.state()));
                    applied.add(e);
                }
            }
        }
        List<PendingRupture> ruptures = WAITING.remove(key(level.dimension(), cp.x, cp.z));
        if (ruptures == null) ruptures = List.of();
        for (PendingRupture r : ruptures) {
            try {
                QuakePlanner.Snapshot snap = QuakePlanner.snapshot(level, r.trace(), r.type(),
                        r.magnitude(), cp);
                snap.shield = r.shield();
                QuakePlanner.Plan plan = QuakePlanner.plan(snap, r.trace(), r.epicentre(), r.type(),
                        r.magnitude(), r.depthMetres(), new Random(r.seed()), r.mayBreakBuilds(), cp);
                // What stood on this chunk's moved ground comes down too.
                long[] wreck = java.util.Arrays.stream(plan.wrecked())
                        .filter(k -> (BlockPos.getX(k) >> 4) == cp.x && (BlockPos.getZ(k) >> 4) == cp.z).toArray();
                Collapse.wreckColumns(level, wreck, 100);
                for (QuakePlanner.Edit e : plan.edits()) {
                    if ((e.pos().getX() >> 4) != cp.x || (e.pos().getZ() >> 4) != cp.z) continue;
                    QuakeWrites.set(level, e.pos(), com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, e.pos(), e.state()));
                    applied.add(e);
                }
            } catch (Exception ex) {
                com.jeladastudios.ftsgeology.GeysersMod.LOGGER.warn(
                        "quake replay failed for chunk {}: {}", cp, ex.toString());
            }
        }
        if (left != null || !ruptures.isEmpty()) changed(level);
        if (!applied.isEmpty()) Weathering.enqueue(level, applied);
    }

    // === Kept with the world ================================================

    private static final String DATA = "fts_geology_quake_parked";

    private static void changed(ServerLevel level) {
        store(level).setDirty();
    }

    private static Store store(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(t -> Store.load(level, t), () -> new Store(level.dimension()), DATA);
    }

    /** Brings back what each level kept, and flags what is already in memory: its load event came before this. */
    public static void restore(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) store(level);
        flagLoaded(server);
    }

    /** How often what is waiting is checked against what is loaded, in ticks. */
    private static final int LOOK_EVERY = 100;

    /**
     * A chunk at the edge of what a player has in view loads a good while before it can be read, and its one event may
     * be long past by then: what is waiting and has come within reach is looked for now and then.
     */
    private static void flagLoaded(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            String prefix = level.dimension().location() + "@";
            Set<String> keys = new HashSet<>(WAITING.keySet());
            keys.addAll(EDITS.keySet());
            for (String k : keys) {
                if (!k.startsWith(prefix)) continue;
                int colon = k.lastIndexOf(':');
                int cx = Integer.parseInt(k.substring(prefix.length(), colon)), cz = Integer.parseInt(k.substring(colon + 1));
                if (level.getChunkSource().getChunkNow(cx, cz) != null) READY.add(new ReadyChunk(level.dimension(), new ChunkPos(cx, cz)));
            }
        }
    }

    /** What one level has waiting. The maps are the working copy; this writes them out and reads them back. */
    private static final class Store extends SavedData {
        private final ResourceKey<Level> dimension;

        Store(ResourceKey<Level> dimension) {
            this.dimension = dimension;
        }

        static Store load(ServerLevel level, CompoundTag tag) {
            Store s = new Store(level.dimension());
            var blocks = level.holderLookup(Registries.BLOCK);
            for (Tag t : tag.getList("ruptures", Tag.TAG_COMPOUND)) {
                CompoundTag r = (CompoundTag) t;
                int[] xs = r.getIntArray("x"), zs = r.getIntArray("z");
                long[] sx = r.getLongArray("sx"), sz = r.getLongArray("sz"), slip = r.getLongArray("slip");
                List<QuakePlanner.TracePoint> trace = new ArrayList<>(xs.length);
                for (int i = 0; i < xs.length; i++) {
                    trace.add(new QuakePlanner.TracePoint(xs[i], zs[i], Double.longBitsToDouble(sx[i]),
                            Double.longBitsToDouble(sz[i]), Double.longBitsToDouble(slip[i])));
                }
                FaultType type;
                try {
                    type = FaultType.valueOf(r.getString("type"));
                } catch (IllegalArgumentException e) {
                    continue;
                }
                PendingRupture p = new PendingRupture(type, r.getDouble("m"), r.getDouble("depth"), r.getLong("seed"),
                        r.getBoolean("breaks"), BlockPos.of(r.getLong("at")), List.copyOf(trace),
                        RiverShield.survey(level, trace, type, r.getDouble("m")));
                for (long ck : r.getLongArray("chunks")) {
                    WAITING.computeIfAbsent(key(level.dimension(), ChunkPos.getX(ck), ChunkPos.getZ(ck)), k -> new ArrayList<>()).add(p);
                }
            }
            for (Tag t : tag.getList("edits", Tag.TAG_COMPOUND)) {
                CompoundTag c = (CompoundTag) t;
                ListTag palette = c.getList("palette", Tag.TAG_COMPOUND);
                BlockState[] states = new BlockState[palette.size()];
                for (int i = 0; i < states.length; i++) states[i] = NbtUtils.readBlockState(blocks, palette.getCompound(i));
                long[] at = c.getLongArray("at");
                int[] which = c.getIntArray("which");
                byte[] carried = c.getByteArray("carried");
                List<QuakePlanner.Edit> list = java.util.Collections.synchronizedList(new ArrayList<>(at.length));
                for (int i = 0; i < at.length; i++) list.add(new QuakePlanner.Edit(BlockPos.of(at[i]), states[which[i]], carried[i] != 0));
                EDITS.put(key(level.dimension(), c.getInt("cx"), c.getInt("cz")), list);
            }
            return s;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            String prefix = dimension.location() + "@";
            Map<Long, PendingRupture> ruptures = new HashMap<>();
            Map<Long, List<Long>> chunks = new HashMap<>();
            for (Map.Entry<String, List<PendingRupture>> e : WAITING.entrySet()) {
                if (!e.getKey().startsWith(prefix)) continue;
                long ck = chunkOf(e.getKey(), prefix);
                for (PendingRupture r : e.getValue()) {
                    ruptures.put(r.seed(), r);
                    chunks.computeIfAbsent(r.seed(), k -> new ArrayList<>()).add(ck);
                }
            }
            ListTag saved = new ListTag();
            for (PendingRupture r : ruptures.values()) {
                CompoundTag c = new CompoundTag();
                c.putString("type", r.type().name());
                c.putDouble("m", r.magnitude());
                c.putDouble("depth", r.depthMetres());
                c.putLong("seed", r.seed());
                c.putBoolean("breaks", r.mayBreakBuilds());
                c.putLong("at", r.epicentre().asLong());
                int n = r.trace().size();
                int[] xs = new int[n], zs = new int[n];
                long[] sx = new long[n], sz = new long[n], slip = new long[n];
                for (int i = 0; i < n; i++) {
                    QuakePlanner.TracePoint p = r.trace().get(i);
                    xs[i] = p.x();
                    zs[i] = p.z();
                    sx[i] = Double.doubleToLongBits(p.strikeX());
                    sz[i] = Double.doubleToLongBits(p.strikeZ());
                    slip[i] = Double.doubleToLongBits(p.slip());
                }
                c.putIntArray("x", xs);
                c.putIntArray("z", zs);
                c.putLongArray("sx", sx);
                c.putLongArray("sz", sz);
                c.putLongArray("slip", slip);
                c.putLongArray("chunks", chunks.get(r.seed()).stream().mapToLong(Long::longValue).toArray());
                saved.add(c);
            }
            tag.put("ruptures", saved);
            ListTag edits = new ListTag();
            for (Map.Entry<String, List<QuakePlanner.Edit>> e : EDITS.entrySet()) {
                if (!e.getKey().startsWith(prefix)) continue;
                long ck = chunkOf(e.getKey(), prefix);
                CompoundTag c = new CompoundTag();
                c.putInt("cx", ChunkPos.getX(ck));
                c.putInt("cz", ChunkPos.getZ(ck));
                Map<BlockState, Integer> index = new HashMap<>();
                ListTag palette = new ListTag();
                synchronized (e.getValue()) {
                    int n = e.getValue().size();
                    long[] at = new long[n];
                    int[] which = new int[n];
                    byte[] carried = new byte[n];
                    for (int i = 0; i < n; i++) {
                        QuakePlanner.Edit q = e.getValue().get(i);
                        at[i] = q.pos().asLong();
                        which[i] = index.computeIfAbsent(q.state(), st -> {
                            palette.add(NbtUtils.writeBlockState(st));
                            return palette.size() - 1;
                        });
                        carried[i] = (byte) (q.carried() ? 1 : 0);
                    }
                    c.putLongArray("at", at);
                    c.putIntArray("which", which);
                    c.putByteArray("carried", carried);
                }
                c.put("palette", palette);
                edits.add(c);
            }
            tag.put("edits", edits);
            return tag;
        }

        private static long chunkOf(String key, String prefix) {
            int colon = key.lastIndexOf(':');
            return ChunkPos.asLong(Integer.parseInt(key.substring(prefix.length(), colon)), Integer.parseInt(key.substring(colon + 1)));
        }
    }

    /** Drops everything; called when a server stops, and by the cancel command. */
    public static void clear() {
        WAITING.clear();
        EDITS.clear();
        READY.clear();
    }
}
