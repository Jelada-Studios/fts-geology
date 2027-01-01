// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.visitors.CollectFields;
import net.minecraft.nbt.visitors.FieldSelector;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * The villages in the way of the caldera's current that no player is near (calderaFarVillages): a player watching
 * from a few kilometres off sees them swallowed, but the server has not loaded them, and without this they stood
 * unchanged until someone went there. As the scene begins, the places a village could start are worked out from the
 * world's own placement grid for the village structures (some two hundred over the current's reach); each is looked up
 * in its saved chunk, off the server thread, for a village start and the boxes of its pieces. Only land already made
 * and saved whole is used: nothing is ever generated for this. As the current's front comes near a village, its
 * chunks are held loaded a few at a time (each with the ring round it, so that nothing written there reaches into
 * land not loaded), handed to the current to burn, raze and bury as it passes, and their creatures with them; then
 * Distant Horizons is asked to draw them again (DhChunkRefresh) and they are let go. A village or two at once,
 * paced by the tick, so the server pays some half a second a village over a minute or so.
 */
public final class CalderaVillages {

    private CalderaVillages() {}

    private static final TicketType<Long> TICKET = TicketType.create("fts_geology_far_village", Long::compareTo, 400);
    /** Saved chunks asked about at once, and village chunks given their tickets in a tick. */
    private static final int SCANS = 8, TICKETS_PER_TICK = 6;
    /** Villages held loaded at once. */
    private static final int HELD = 2;
    /**
     * Ticks a village is held after it is done, for Distant Horizons to read it; how often its tickets are renewed (by
     * the game's clock, well inside their 400-tick life); and the longest it may take to load before it is given up.
     */
    private static final int AFTER = 200, RENEW = 100, LOAD_AT_MOST = 1200;
    /** Each village's tickets its own: two villages holding the same chunk do not take it from each other. */
    private static long serials;
    /** How far ahead of the front a village is loaded, as a share of the current's size. */
    private static final double AHEAD = 0.03;

    private enum Stage { CHECKING, WAITING, LOADING, HELD, LETTING_GO, DONE }

    private static final class Village {
        final String id;
        final long serial = ++serials;
        /** The chunk its start is kept in, held too so the game can tell its pieces; 0 once it cannot be. */
        long start;
        final LongOpenHashSet chunks = new LongOpenHashSet();
        /** Where each of its chunks lies in the current at its full reach (its middle). */
        final it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap at = new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap();
        /** The village's chunks with the ring round them: what is asked about and, if all is whole, held loaded. */
        final LongOpenHashSet hold = new LongOpenHashSet();
        double near = Double.MAX_VALUE, far = 0;
        int asked, answered;
        boolean whole = true;
        Stage stage = Stage.CHECKING;
        long since;
        LongArrayList ticketed = new LongArrayList();

        Village(String id) {
            this.id = id;
        }
    }

    private static final class State {
        final LongArrayList candidates = new LongArrayList();
        int next;
        int inFlight;
        boolean started;
        final ConcurrentLinkedQueue<Object[]> answers = new ConcurrentLinkedQueue<>();
        final LongOpenHashSet seenStarts = new LongOpenHashSet();
        final List<Village> villages = new ArrayList<>();
        /** Chunks asked about for a village's soundness, and which village asked. */
        final Long2ObjectOpenHashMap<List<Village>> askedBy = new Long2ObjectOpenHashMap<>();
        final it.unimi.dsi.fastutil.longs.LongArrayList statusQueue = new it.unimi.dsi.fastutil.longs.LongArrayList();
        int found, razed, dropped;
    }

    private static final Map<CalderaPreviewPacket, State> STATES = new HashMap<>();

    static void forgetAll() {
        STATES.clear();
    }

    /** Whether a saved chunk's status is the whole one: only such land is held loaded, so none is ever generated. */
    private static boolean whole(String status) {
        return net.minecraft.world.level.chunk.ChunkStatus.byName(status) == net.minecraft.world.level.chunk.ChunkStatus.FULL;
    }

    /** A scene let go: every chunk still held is let go too. */
    static void forget(ServerLevel level, CalderaPreviewPacket scene) {
        State state = STATES.remove(scene);
        if (state == null || level == null) return;
        for (Village v : state.villages) release(level, v);
    }

    /** What the far villages came to, for the log as the scene ends. */
    static String summary(CalderaPreviewPacket scene) {
        State state = STATES.get(scene);
        if (state == null) return "no far villages looked for";
        return String.format(java.util.Locale.ROOT, "far villages: %d places looked at, %d villages found in the way, %d razed, %d left (not saved whole)",
                state.candidates.size(), state.found, state.razed, state.dropped);
    }

    static void tick(ServerLevel level, CalderaPreviewPacket scene) {
        if (!GeyserConfig.CALDERA_FAR_VILLAGES.get()) return;
        State state = STATES.computeIfAbsent(scene, s -> new State());
        double ox = scene.origin().getX() + 0.5, oz = scene.origin().getZ() + 0.5;
        if (!state.started) {
            state.started = true;
            candidates(level, scene, ox, oz, state);
        }
        // Answers from the saved chunks, read on the storage's own thread.
        for (Object[] a; (a = state.answers.poll()) != null; ) {
            state.inFlight--;
            answer(level, scene, state, (Long) a[0], (Tag) a[1], (Boolean) a[2], ox, oz);
        }
        // More questions: first where villages could start, then whether a found one's land is saved whole.
        while (state.inFlight < SCANS && (state.next < state.candidates.size() || !state.statusQueue.isEmpty())) {
            if (!state.statusQueue.isEmpty()) {
                ask(level, state, state.statusQueue.removeLong(state.statusQueue.size() - 1), true);
            } else {
                ask(level, state, state.candidates.getLong(state.next++), false);
            }
        }
        double front = CalderaTimeline.at(level.getGameTime() - scene.startTick()).front();
        long now = level.getGameTime();
        int held = 0, tickets = level.getServer().getAverageTickTime() > 40 ? (now % 5 == 0 ? 1 : 0) : TICKETS_PER_TICK;
        for (Village v : state.villages) if (v.stage == Stage.LOADING || v.stage == Stage.HELD) held++;
        for (Village v : state.villages) {
            // Tickets kept alive by the game's clock, however long a stage takes.
            if (now % RENEW == 0 && !v.ticketed.isEmpty()) renew(level, v);
            switch (v.stage) {
                case WAITING -> {
                    // Ahead of the front, a village or two at a time.
                    if (held < HELD && front >= v.near / CalderaFallout.BURN - AHEAD) {
                        v.stage = Stage.LOADING;
                        v.since = now;
                        held++;
                    }
                }
                case LOADING -> {
                    for (long key : v.hold) {
                        if (tickets <= 0) break;
                        if (v.ticketed.contains(key)) continue;
                        level.getChunkSource().addRegionTicket(TICKET, new ChunkPos(key), 0, v.serial);
                        v.ticketed.add(key);
                        tickets--;
                    }
                    // A server too slow to load it before the front is past: given up, its slot for the next.
                    if (now - v.since > LOAD_AT_MOST) {
                        release(level, v);
                        v.stage = Stage.DONE;
                        state.dropped++;
                        continue;
                    }
                    if (v.ticketed.size() == v.hold.size() && loaded(level, v)) {
                        for (long key : v.chunks) CalderaFallout.adopt(scene, key);
                        v.stage = Stage.HELD;
                        v.since = now;
                    }
                }
                case HELD -> {
                    // Done once the front is past all of it and the current has nothing left to do there: a chunk it
                    // buries is waited for until it is swept; one at its burnt edge only is not held for the rest of
                    // the half hour.
                    boolean through = front >= Math.min(1, (v.far + 0.02) / CalderaFallout.BEHIND);
                    boolean busy = false;
                    for (long key : v.chunks) {
                        if (v.at.get(key) <= CalderaFallout.BEHIND && CalderaFallout.pending(scene, key)) {
                            busy = true;
                            break;
                        }
                    }
                    if (through && !busy) {
                        for (long key : v.chunks) {
                            LevelChunk c = level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key));
                            if (c != null) com.jeladastudios.ftsgeology.compat.dh.DhChunkRefresh.refresh(level, c);
                        }
                        v.stage = Stage.LETTING_GO;
                        v.since = now;
                        state.razed++;
                        int bedded = 0, whole = 0;
                        for (long key : v.chunks) {
                            int n = CalderaFallout.bedded(scene, key);
                            bedded += n;
                            if (n == 256) whole++;
                        }
                        GeysersMod.LOGGER.info("Caldera eruption: far village {} at {} burnt as the current passed ({} chunks, {} bedded whole, {} columns bedded, held {} s)",
                                v.id, centre(v), v.chunks.size(), whole, bedded, (now - v.since) / 20);
                    }
                }
                case LETTING_GO -> {
                    if (now - v.since >= AFTER) {
                        release(level, v);
                        v.stage = Stage.DONE;
                    }
                }
                default -> { }
            }
        }
    }

    /** Where a village could start, inside the current's reach: from the placement grid of each village structure set. */
    private static void candidates(ServerLevel level, CalderaPreviewPacket scene, double ox, double oz, State state) {
        var gen = level.getChunkSource().getGeneratorState();
        long seed = gen.getLevelSeed();
        double reach = Math.max(CalderaTimeline.FRONT_X, CalderaTimeline.FRONT_Z) + 64;
        LongOpenHashSet out = new LongOpenHashSet();
        for (Holder<StructureSet> set : gen.possibleStructureSets()) {
            boolean village = false;
            for (StructureSet.StructureSelectionEntry e : set.value().structures()) {
                if (e.structure().is(StructureTags.VILLAGE)) village = true;
            }
            if (!village || !(set.value().placement() instanceof RandomSpreadStructurePlacement spread)) continue;
            int spacing = spread.spacing();
            int minX = Math.floorDiv((int) Math.floor(ox - reach) >> 4, spacing), maxX = Math.floorDiv((int) Math.ceil(ox + reach) >> 4, spacing);
            int minZ = Math.floorDiv((int) Math.floor(oz - reach) >> 4, spacing), maxZ = Math.floorDiv((int) Math.ceil(oz + reach) >> 4, spacing);
            for (int i = minX; i <= maxX; i++) {
                for (int j = minZ; j <= maxZ; j++) {
                    ChunkPos c = spread.getPotentialStructureChunk(seed, i * spacing, j * spacing);
                    // A village's pieces reach some eight chunks from its start: those just past the edge may still touch.
                    double e = CalderaFallout.inCurrent(c.getMiddleBlockX() - ox, c.getMiddleBlockZ() - oz, 1, scene.turn());
                    if (e > CalderaFallout.BURN + 0.05) continue;
                    if (!spread.isStructureChunk(gen, c.x, c.z)) continue;
                    out.add(c.toLong());
                }
            }
        }
        state.candidates.addAll(out);
        GeysersMod.LOGGER.info("Caldera eruption: {} places a village could stand in the current's way, looked up in the saved land", out.size());
    }

    /** One saved chunk asked about, off the server thread: its status, and (for a village's start) its starts. */
    private static void ask(ServerLevel level, State state, long key, boolean statusOnly) {
        CollectFields fields = statusOnly
                ? new CollectFields(new FieldSelector(StringTag.TYPE, "Status"))
                : new CollectFields(new FieldSelector(StringTag.TYPE, "Status"), new FieldSelector("structures", CompoundTag.TYPE, "starts"));
        state.inFlight++;
        try {
            level.getChunkSource().chunkMap.chunkScanner().scanChunk(new ChunkPos(key), fields).whenComplete((v, t) ->
                    state.answers.add(new Object[]{key, t == null ? fields.getResult() : null, statusOnly}));
        } catch (RuntimeException e) {
            state.answers.add(new Object[]{key, null, statusOnly});
        }
    }

    private static void answer(ServerLevel level, CalderaPreviewPacket scene, State state, long key, Tag tag, boolean statusOnly,
                               double ox, double oz) {
        String status = tag instanceof CompoundTag c ? c.getString("Status") : "";
        if (statusOnly) {
            List<Village> askers = state.askedBy.remove(key);
            if (askers == null) return;
            for (Village v : askers) {
                v.answered++;
                if (!whole(status)) unsound(v, key);
                if (v.answered == v.asked && v.stage == Stage.CHECKING) {
                    if (v.chunks.isEmpty()) {
                        v.stage = Stage.DONE;
                        state.dropped++;
                    } else {
                        v.stage = Stage.WAITING;
                        state.found++;
                    }
                }
            }
            return;
        }
        if (!(tag instanceof CompoundTag c) || !whole(status)) return;
        CompoundTag starts = c.getCompound("structures").getCompound("starts");
        var structures = level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.STRUCTURE);
        for (String name : starts.getAllKeys()) {
            CompoundTag start = starts.getCompound(name);
            if ("INVALID".equals(start.getString("id"))) continue;
            var loc = net.minecraft.resources.ResourceLocation.tryParse(name);
            Structure s = loc == null ? null : structures.get(loc);
            if (s == null || !structures.wrapAsHolder(s).is(StructureTags.VILLAGE)) continue;
            if (!state.seenStarts.add(key)) continue;
            Village v = new Village(name);
            v.start = key;
            ListTag children = start.getList("Children", Tag.TAG_COMPOUND);
            for (int i = 0; i < children.size(); i++) {
                int[] bb = children.getCompound(i).getIntArray("BB");
                if (bb.length < 6) continue;
                for (int cx = bb[0] >> 4; cx <= bb[3] >> 4; cx++) {
                    for (int cz = bb[2] >> 4; cz <= bb[5] >> 4; cz++) v.chunks.add(ChunkPos.asLong(cx, cz));
                }
            }
            // Only the part of it the current reaches.
            for (it.unimi.dsi.fastutil.longs.LongIterator it = v.chunks.iterator(); it.hasNext(); ) {
                long ck = it.nextLong();
                double e = CalderaFallout.inCurrent(ChunkPos.getX(ck) * 16 + 8 - ox, ChunkPos.getZ(ck) * 16 + 8 - oz, 1, scene.turn());
                if (e > CalderaFallout.BURN) {
                    it.remove();
                    continue;
                }
                v.near = Math.min(v.near, e);
                v.far = Math.max(v.far, e);
                v.at.put(ck, e);
            }
            if (v.chunks.isEmpty()) continue;
            rebuildHold(v);
            for (long ck : v.hold) {
                v.asked++;
                state.askedBy.computeIfAbsent(ck, k -> new ArrayList<>()).add(v);
                if (state.askedBy.get(ck).size() == 1) state.statusQueue.add(ck);
            }
            state.villages.add(v);
        }
    }

    /**
     * A chunk of a village's ring not saved whole: the village chunks next to it are left to the aftermath, and the
     * start chunk too if it lies next to it.
     */
    private static void unsound(Village v, long key) {
        int x = ChunkPos.getX(key), z = ChunkPos.getZ(key);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                long near = ChunkPos.asLong(x + dx, z + dz);
                v.chunks.remove(near);
                if (near == v.start) v.start = 0;
            }
        }
        rebuildHold(v);
    }

    /**
     * What a village holds loaded: its chunks in the current's way with the ring round each, and its start chunk with
     * its ring, so the game can tell the village's pieces in each chunk swept.
     */
    private static void rebuildHold(Village v) {
        v.hold.clear();
        LongArrayList centres = new LongArrayList(v.chunks);
        if (v.start != 0 && !v.chunks.isEmpty()) centres.add(v.start);
        for (long ck : centres) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) v.hold.add(ChunkPos.asLong(ChunkPos.getX(ck) + dx, ChunkPos.getZ(ck) + dz));
            }
        }
    }

    private static boolean loaded(ServerLevel level, Village v) {
        for (long key : v.hold) {
            if (level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key)) == null) return false;
        }
        return true;
    }

    private static void renew(ServerLevel level, Village v) {
        for (long key : v.ticketed) level.getChunkSource().addRegionTicket(TICKET, new ChunkPos(key), 0, v.serial);
    }

    private static void release(ServerLevel level, Village v) {
        for (long key : v.ticketed) level.getChunkSource().removeRegionTicket(TICKET, new ChunkPos(key), 0, v.serial);
        v.ticketed.clear();
    }

    private static String centre(Village v) {
        long sx = 0, sz = 0;
        for (long k : v.chunks) {
            sx += ChunkPos.getX(k) * 16 + 8;
            sz += ChunkPos.getZ(k) * 16 + 8;
        }
        int n = Math.max(1, v.chunks.size());
        return (sx / n) + ", " + (sz / n);
    }
}
