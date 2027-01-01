// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Where an eruption's ash has fallen, and when it last fell: one game time to each square of {@link #CELL} blocks, kept
 * with the world. The farming on volcanic soil reads it (hydrology.VolcanicSoil): a field under fresh ash is smothered for a while, and once the
 * ash has weathered into the soil the field grows as on a volcano's own slopes, as the farms round Vesuvius and Etna
 * and on Java do on the ash of old eruptions.
 *
 * <p>Only the eruptions' own fall is written (VolcanoEruption's layer of ash, a fissure's tuff ring), never ash a
 * player lays by hand. One entry a square the ash reached: Yellowstone's whole umbrella, seven kilometres across, is
 * about ten thousand. The store keeps at most {@link #MOST} and forgets the oldest quarter past that.</p>
 *
 * <p>Each chunk under it keeps two times more, when ash last fell in it and up to when it has been washed off again: the
 * land's own clock, by which the ash goes from land no one is near as well (preview.BurntLand). A chunk of a world from
 * before that has none, and takes its square's.</p>
 */
public final class AshFall {

    private AshFall() {}

    /** No ash has fallen here. */
    public static final long NEVER = Long.MIN_VALUE;
    /** Side of the squares the fall is kept by, blocks: four chunks. */
    static final int CELL = 64;
    /** Most squares kept. */
    static final int MOST = 100_000;

    /** Up to when a chunk is washed in which no ash is left. */
    private static final long CLEAN = Long.MAX_VALUE;

    /** Ash fell at this block now. Server thread; anything else is ignored. */
    public static void fell(ServerLevel level, int x, int z) {
        if (!level.getServer().isSameThread()) return;
        Store s = store(level);
        long key = ChunkPos.asLong(Math.floorDiv(x, CELL), Math.floorDiv(z, CELL));
        long now = level.getGameTime();
        long was = s.at.put(key, now);
        if (was != now) {
            if (s.at.size() > MOST) s.trim();
            s.setDirty();
        }
        long chunk = ChunkPos.asLong(x >> 4, z >> 4);
        long[] w = s.wash.get(chunk);
        if (w == null) {
            s.wash.put(chunk, new long[]{now, now});
            s.setDirty();
        } else if (w[1] != now) {
            w[0] = w[1] = now;
            s.setDirty();
        }
        com.jeladastudios.ftsgeology.volcano.preview.BurntLand.fell(level, x >> 4, z >> 4);
    }

    /** Whether ash that fell in a chunk may still lie in it. */
    public static boolean lies(ServerLevel level, int cx, int cz) {
        long[] w = washed(level, cx, cz);
        return w != null && w[1] != CLEAN;
    }

    /** When ash last fell in a chunk and up to when it is washed off, game time; null where none fell. */
    public static long[] washed(ServerLevel level, int cx, int cz) {
        Store s = store(level);
        long[] w = s.wash.get(ChunkPos.asLong(cx, cz));
        if (w != null) return w;
        long fell = s.at.isEmpty() ? NEVER : s.at.get(ChunkPos.asLong(Math.floorDiv(cx * 16, CELL), Math.floorDiv(cz * 16, CELL)));
        return fell == NEVER ? null : new long[]{fell, fell};
    }

    /** A chunk's ash is washed off up to {@code to}, or, {@code clean}, all of it is gone. */
    public static void wash(ServerLevel level, int cx, int cz, long fell, long to, boolean clean) {
        Store s = store(level);
        s.wash.put(ChunkPos.asLong(cx, cz), new long[]{fell, clean ? CLEAN : to});
        s.setDirty();
    }

    /** Whether no ash has ever fallen in this world. */
    public static boolean none(ServerLevel level) {
        return store(level).at.isEmpty();
    }

    /** Makes all the ash that fell older by so many ticks ({@code /geology burntland age}). */
    public static void age(ServerLevel level, long ticks) {
        Store s = store(level);
        s.at.replaceAll((k, v) -> v - ticks);
        for (long[] w : s.wash.values()) {
            w[0] -= ticks;
            if (w[1] != CLEAN) w[1] -= ticks;
        }
        s.setDirty();
    }

    /** When ash last fell round this block, game time; {@link #NEVER} if it never has. */
    public static long lastFall(ServerLevel level, int x, int z) {
        return store(level).at.get(ChunkPos.asLong(Math.floorDiv(x, CELL), Math.floorDiv(z, CELL)));
    }

    private static Store store(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(Store::load, Store::new, "fts_geology_ash_fall");
    }

    static final class Store extends SavedData {
        final Long2LongOpenHashMap at = new Long2LongOpenHashMap();
        /** By chunk: when ash last fell in it, and up to when it is washed ({@link #CLEAN} once none is left). */
        final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<long[]> wash = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();

        Store() {
            at.defaultReturnValue(NEVER);
        }

        /** Forgets the oldest quarter. */
        void trim() {
            long[] times = at.values().toLongArray();
            java.util.Arrays.sort(times);
            long cut = times[times.length / 4];
            at.long2LongEntrySet().removeIf(e -> e.getLongValue() <= cut);
            wash.keySet().removeIf((long k) -> !at.containsKey(ChunkPos.asLong(Math.floorDiv(ChunkPos.getX(k) * 16, CELL),
                    Math.floorDiv(ChunkPos.getZ(k) * 16, CELL))));
        }

        static Store load(CompoundTag tag) {
            Store s = new Store();
            long[] keys = tag.getLongArray("Cells"), times = tag.getLongArray("Times");
            for (int i = 0; i < Math.min(keys.length, times.length); i++) s.at.put(keys[i], times[i]);
            long[] chunks = tag.getLongArray("WashAt"), up = tag.getLongArray("Wash");
            for (int i = 0; i < chunks.length && 2 * i + 1 < up.length; i++) s.wash.put(chunks[i], new long[]{up[2 * i], up[2 * i + 1]});
            return s;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            long[] keys = new long[at.size()], times = new long[at.size()];
            int i = 0;
            for (Long2LongOpenHashMap.Entry e : at.long2LongEntrySet()) {
                keys[i] = e.getLongKey();
                times[i++] = e.getLongValue();
            }
            tag.putLongArray("Cells", keys);
            tag.putLongArray("Times", times);
            long[] chunks = new long[wash.size()], up = new long[2 * chunks.length];
            i = 0;
            for (var e : wash.long2ObjectEntrySet()) {
                up[2 * i] = e.getValue()[0];
                up[2 * i + 1] = e.getValue()[1];
                chunks[i++] = e.getLongKey();
            }
            tag.putLongArray("WashAt", chunks);
            tag.putLongArray("Wash", up);
            return tag;
        }
    }
}
