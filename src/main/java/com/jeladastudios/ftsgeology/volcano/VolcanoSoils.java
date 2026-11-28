package com.jeladastudios.ftsgeology.volcano;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the small and middling volcanoes stand, for the soil round them (hydrology.VolcanicSoil): each one's middle
 * and how far its mountain and apron reach, kept with the world.
 *
 * <p>The large volcanoes need no record: their places come from the world seed (VolcanoField). The smaller ones are
 * laid by the surface pass's own dice, so nothing but a record of them can say where they are later. A volcano is
 * written when its core is planted (VolcanoSummit), and one from before this record is written the first time its core
 * ticks, from the shape the core remembers.</p>
 *
 * <p>Asked on every crop's growth: the record is filed by squares of {@link #SQUARE} blocks, each listing the
 * volcanoes whose soil reaches into it, so a lookup reads one short list.</p>
 */
public final class VolcanoSoils {

    private VolcanoSoils() {}

    /** Side of the squares the record is filed by, blocks. */
    static final int SQUARE = 256;
    /** Most volcanoes kept: far more than a world grows. */
    static final int MOST = 20_000;
    /** Blocks past a small or middling volcano's apron over which its soil turns ordinary. */
    public static final int FADE = 64;

    /** A volcano's soil was written here; server thread, anything else is passed to it. */
    public static void add(ServerLevel level, int x, int z, int reach, int fade) {
        if (!level.getServer().isSameThread()) {
            level.getServer().execute(() -> add(level, x, z, reach, fade));
            return;
        }
        Store s = store(level);
        if (s.add(x, z, Math.max(1, reach), Math.max(0, fade))) s.setDirty();
    }

    /** Whether a volcano centred here is already on record. */
    public static boolean known(ServerLevel level, int x, int z) {
        return store(level).centres.contains(ChunkPos.asLong(x, z));
    }

    /**
     * The volcano's share of the soil at a column, 0 to 1: all of it on the mountain and its apron, fading to none over
     * the volcano's own fade past that. The most of all the volcanoes on record round it.
     */
    public static double share(ServerLevel level, int x, int z) {
        Store s = store(level);
        int[][] near = s.bySquare.get(ChunkPos.asLong(Math.floorDiv(x, SQUARE), Math.floorDiv(z, SQUARE)));
        if (near == null) return 0;
        double best = 0;
        for (int[] v : near) {
            best = Math.max(best, share(Math.hypot(x - v[0], z - v[1]), v[2], v[3]));
            if (best >= 1) break;
        }
        return best;
    }

    /** One volcano's share at this distance from its middle: 1 out to its reach, then down to 0 over the fade. */
    static double share(double distance, int reach, int fade) {
        if (distance <= reach) return 1;
        if (fade <= 0) return 0;
        return Math.max(0, 1 - (distance - reach) / fade);
    }

    private static Store store(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(Store::new, Store::load), "fts_geology_volcano_soils");
    }

    static final class Store extends SavedData {
        /** Each volcano as {x, z, reach, fade}, in the order written. */
        final List<int[]> volcanoes = new ArrayList<>();
        final LongOpenHashSet centres = new LongOpenHashSet();
        final Long2ObjectOpenHashMap<int[][]> bySquare = new Long2ObjectOpenHashMap<>();

        boolean add(int x, int z, int reach, int fade) {
            if (volcanoes.size() >= MOST || !centres.add(ChunkPos.asLong(x, z))) return false;
            int[] v = {x, z, reach, fade};
            volcanoes.add(v);
            file(v);
            return true;
        }

        private void file(int[] v) {
            int r = v[2] + v[3];
            for (int sx = Math.floorDiv(v[0] - r, SQUARE); sx <= Math.floorDiv(v[0] + r, SQUARE); sx++) {
                for (int sz = Math.floorDiv(v[1] - r, SQUARE); sz <= Math.floorDiv(v[1] + r, SQUARE); sz++) {
                    long key = ChunkPos.asLong(sx, sz);
                    int[][] was = bySquare.get(key);
                    int[][] now = was == null ? new int[1][] : java.util.Arrays.copyOf(was, was.length + 1);
                    now[now.length - 1] = v;
                    bySquare.put(key, now);
                }
            }
        }

        static Store load(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
            Store s = new Store();
            int[] all = tag.getIntArray("Volcanoes");
            for (int i = 0; i + 3 < all.length; i += 4) s.add(all[i], all[i + 1], all[i + 2], all[i + 3]);
            return s;
        }

        @Override
        public CompoundTag save(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
            int[] all = new int[volcanoes.size() * 4];
            for (int i = 0; i < volcanoes.size(); i++) System.arraycopy(volcanoes.get(i), 0, all, i * 4, 4);
            tag.putIntArray("Volcanoes", all);
            return tag;
        }
    }
}
