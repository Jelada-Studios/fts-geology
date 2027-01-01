// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat.dh;

import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import java.util.HashMap;
import java.util.Map;

/**
 * The ground a quake moved, drawn again in Distant Horizons' far view once it has settled. Distant Horizons reads a
 * chunk as it is saved; a scarp a quake raised in the chunks round a player stood in the far view only after they had
 * gone and come back, and a river cut and laid again, or a hot spring rebuilt, not at all till then.
 *
 * <p>Chunks are marked as the settling of each tile ends, as a river is laid again and as a spring is rebuilt, and
 * sent to {@link DhRefreshQueue} once nothing has been marked in them for {@link #QUIET} ticks, so a chunk the
 * settling, the river and the spring all touch in turn is drawn once. One that unloads meanwhile is dropped: it was
 * saved, and read then. The server's thread only; nothing without Distant Horizons.</p>
 */
public final class QuakeFarView {

    private QuakeFarView() {}

    /** Ticks with no new mark before a chunk is sent, and the longest a chunk is held whatever goes on in it. */
    static final int QUIET = 200, MOST_WAIT = 6000;
    /** How often the marks are looked over, in ticks. */
    private static final int EVERY = 20;
    /** The most chunks held; past it, marks are not taken (a log line says so once). */
    private static final int CAP = 16_384;

    private static final class Marks {
        /** Chunk to the tick of its last mark. */
        final Long2LongOpenHashMap last = new Long2LongOpenHashMap();
        /** Chunk to the tick of its first mark, for {@link #MOST_WAIT}. */
        final Long2LongOpenHashMap first = new Long2LongOpenHashMap();
    }

    private static final Map<ResourceKey<Level>, Marks> MARKS = new HashMap<>();
    private static boolean full;
    private static long marked, sentCount, dropped;

    /** Marks the chunks of these columns ({@code x << 32 | z}). */
    public static void markColumns(ServerLevel level, long[] columns) {
        if (!DhRefreshQueue.on() || columns == null) return;
        long lastChunk = Long.MIN_VALUE;
        for (long c : columns) {
            long ck = ChunkPos.asLong((int) (c >> 32) >> 4, ((int) c) >> 4);
            if (ck == lastChunk) continue;
            lastChunk = ck;
            mark(level, ck);
        }
    }

    /** Marks the chunks within {@code reach} blocks of a place. */
    public static void markAround(ServerLevel level, int x, int z, int reach) {
        if (!DhRefreshQueue.on()) return;
        for (int cx = (x - reach) >> 4; cx <= (x + reach) >> 4; cx++) {
            for (int cz = (z - reach) >> 4; cz <= (z + reach) >> 4; cz++) mark(level, ChunkPos.asLong(cx, cz));
        }
    }

    /** Marks one chunk. */
    public static void markChunk(ServerLevel level, int cx, int cz) {
        if (!DhRefreshQueue.on()) return;
        mark(level, ChunkPos.asLong(cx, cz));
    }

    private static void mark(ServerLevel level, long ck) {
        Marks m = MARKS.computeIfAbsent(level.dimension(), k -> new Marks());
        long now = level.getServer().getTickCount();
        if (!m.last.containsKey(ck)) {
            if (m.last.size() >= CAP) {
                if (!full) {
                    full = true;
                    com.jeladastudios.ftsgeology.util.Diagnostics.info("far view after quakes: {} chunks waiting, no more taken", CAP);
                }
                return;
            }
            m.first.put(ck, now);
            marked++;
        }
        m.last.put(ck, now);
    }

    /** Sends the chunks that have gone quiet. Called every tick, from {@link DhRefreshQueue#tick}. */
    static void tick(MinecraftServer server) {
        if (MARKS.isEmpty() || server.getTickCount() % EVERY != 0) return;
        long now = server.getTickCount();
        for (Map.Entry<ResourceKey<Level>, Marks> e : MARKS.entrySet()) {
            ServerLevel level = server.getLevel(e.getKey());
            Marks m = e.getValue();
            if (level == null) {
                m.last.clear();
                m.first.clear();
                continue;
            }
            ObjectIterator<Long2LongMap.Entry> it = m.last.long2LongEntrySet().fastIterator();
            while (it.hasNext()) {
                Long2LongMap.Entry en = it.next();
                long ck = en.getLongKey();
                int cx = ChunkPos.getX(ck), cz = ChunkPos.getZ(ck);
                if (level.getChunkSource().getChunkNow(cx, cz) == null) {
                    it.remove();
                    m.first.remove(ck);
                    dropped++;
                    continue;
                }
                boolean quiet = now - en.getLongValue() >= QUIET
                        && !com.jeladastudios.ftsgeology.quake.Weathering.pendingNear(level, cx * 16 + 8, cz * 16 + 8, 8);
                if (!quiet && now - m.first.get(ck) < MOST_WAIT) continue;
                it.remove();
                m.first.remove(ck);
                DhRefreshQueue.add(level, cx, cz);
                sentCount++;
            }
        }
        if (full && MARKS.values().stream().allMatch(m -> m.last.size() < CAP / 2)) full = false;
    }

    /** Drops every mark; as a server stops. */
    public static void clear() {
        MARKS.clear();
        full = false;
    }

    /** For the log and the repairs command. */
    public static String summary() {
        int waiting = 0;
        for (Marks m : MARKS.values()) waiting += m.last.size();
        return "far view after quakes: " + marked + " chunks marked, " + sentCount + " sent, " + dropped
                + " dropped unloaded, " + waiting + " waiting";
    }
}
