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
 */
public final class AshFall {

    private AshFall() {}

    /** No ash has fallen here. */
    public static final long NEVER = Long.MIN_VALUE;
    /** Side of the squares the fall is kept by, blocks: four chunks. */
    static final int CELL = 64;
    /** Most squares kept. */
    static final int MOST = 100_000;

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
    }

    /** When ash last fell round this block, game time; {@link #NEVER} if it never has. */
    public static long lastFall(ServerLevel level, int x, int z) {
        return store(level).at.get(ChunkPos.asLong(Math.floorDiv(x, CELL), Math.floorDiv(z, CELL)));
    }

    private static Store store(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(Store::new, Store::load), "fts_geology_ash_fall");
    }

    static final class Store extends SavedData {
        final Long2LongOpenHashMap at = new Long2LongOpenHashMap();

        Store() {
            at.defaultReturnValue(NEVER);
        }

        /** Forgets the oldest quarter. */
        void trim() {
            long[] times = at.values().toLongArray();
            java.util.Arrays.sort(times);
            long cut = times[times.length / 4];
            at.long2LongEntrySet().removeIf(e -> e.getLongValue() <= cut);
        }

        static Store load(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
            Store s = new Store();
            long[] keys = tag.getLongArray("Cells"), times = tag.getLongArray("Times");
            for (int i = 0; i < Math.min(keys.length, times.length); i++) s.at.put(keys[i], times[i]);
            return s;
        }

        @Override
        public CompoundTag save(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
            long[] keys = new long[at.size()], times = new long[at.size()];
            int i = 0;
            for (Long2LongOpenHashMap.Entry e : at.long2LongEntrySet()) {
                keys[i] = e.getLongKey();
                times[i++] = e.getLongValue();
            }
            tag.putLongArray("Cells", keys);
            tag.putLongArray("Times", times);
            return tag;
        }
    }
}
