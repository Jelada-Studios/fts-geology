package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Boxes an addon has asked the earthquakes to leave alone (round 190, API 5): Feel the Nature's lookout towers, laid as
 * features from plain vanilla blocks, were read as buildings and shaken down, felled as thin towers, wrecked with the
 * ground under them. Inside a box nothing comes off, nothing falls, the rupture does not move the ground, the ground
 * does not slide or sink; the shaking is still felt and heard, and dust still comes down. Kept with the level, so a
 * box laid while a chunk was made stays after a restart; asked for from any thread, world generation's included.
 */
@EventBusSubscriber(modid = GeysersMod.MODID)
public final class QuakeShelters {

    private QuakeShelters() {}

    /** The boxes of each loaded level. */
    private static final Map<ResourceKey<Level>, Store> STORES = new ConcurrentHashMap<>();
    /** Boxes laid before their level's store was read in (a chunk made while the level was still loading). */
    private static final Map<ResourceKey<Level>, List<BoundingBox>> EARLY = new ConcurrentHashMap<>();

    static final class Store extends SavedData {
        /** Every box, for saving; and each box under every chunk it reaches, for the column questions. */
        final List<BoundingBox> boxes = new CopyOnWriteArrayList<>();
        final Map<Long, List<BoundingBox>> byChunk = new ConcurrentHashMap<>();

        static Store load(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
            Store s = new Store();
            for (Tag t : tag.getList("boxes", Tag.TAG_INT_ARRAY)) {
                int[] a = ((IntArrayTag) t).getAsIntArray();
                if (a.length == 6) s.index(new BoundingBox(a[0], a[1], a[2], a[3], a[4], a[5]));
            }
            return s;
        }

        @Override
        public CompoundTag save(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
            ListTag list = new ListTag();
            for (BoundingBox b : boxes) {
                list.add(new IntArrayTag(new int[] {b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()}));
            }
            tag.put("boxes", list);
            return tag;
        }

        synchronized void index(BoundingBox b) {
            if (boxes.contains(b)) return;
            boxes.add(b);
            for (int cx = b.minX() >> 4; cx <= b.maxX() >> 4; cx++) {
                for (int cz = b.minZ() >> 4; cz <= b.maxZ() >> 4; cz++) {
                    byChunk.computeIfAbsent(ChunkPos.asLong(cx, cz), k -> new CopyOnWriteArrayList<>()).add(b);
                }
            }
            setDirty();
        }

        synchronized boolean drop(BoundingBox b) {
            if (!boxes.remove(b)) return false;
            for (int cx = b.minX() >> 4; cx <= b.maxX() >> 4; cx++) {
                for (int cz = b.minZ() >> 4; cz <= b.maxZ() >> 4; cz++) {
                    List<BoundingBox> l = byChunk.get(ChunkPos.asLong(cx, cz));
                    if (l != null) l.remove(b);
                }
            }
            setDirty();
            return true;
        }
    }

    /** The server level behind a level handed in from anywhere: itself, a world generation region's, or null on a client. */
    private static ServerLevel server(LevelAccessor level) {
        if (level instanceof ServerLevel s) return s;
        if (level instanceof WorldGenLevel w) return w.getLevel();
        return null;
    }

    /** Lays a box the quakes leave alone. Any thread. */
    public static void protect(LevelAccessor level, BoundingBox box) {
        ServerLevel s = server(level);
        if (s == null || box == null) return;
        Store store = STORES.get(s.dimension());
        if (store != null) store.index(box);
        else EARLY.computeIfAbsent(s.dimension(), k -> new CopyOnWriteArrayList<>()).add(box);
    }

    /** Takes a box away again (the same corners as were laid). Any thread. */
    public static boolean unprotect(LevelAccessor level, BoundingBox box) {
        ServerLevel s = server(level);
        if (s == null || box == null) return false;
        Store store = STORES.get(s.dimension());
        if (store != null) return store.drop(box);
        List<BoundingBox> early = EARLY.get(s.dimension());
        return early != null && early.remove(box);
    }

    /** Whether a block stands in a box. */
    public static boolean covers(Level level, int x, int y, int z) {
        Store store = STORES.get(level.dimension());
        if (store == null || store.boxes.isEmpty()) return false;
        List<BoundingBox> l = store.byChunk.get(ChunkPos.asLong(x >> 4, z >> 4));
        if (l == null) return false;
        for (BoundingBox b : l) if (b.isInside(x, y, z)) return true;
        return false;
    }

    public static boolean covers(Level level, BlockPos p) {
        return covers(level, p.getX(), p.getY(), p.getZ());
    }

    /**
     * Whether any box stands over a column, {@code margin} blocks round it included: the ground under a box is its
     * footing, and moving or sliding it brings the box's contents down as surely as shaking them.
     */
    public static boolean coversColumn(Level level, int x, int z, int margin) {
        Store store = STORES.get(level.dimension());
        if (store == null || store.boxes.isEmpty()) return false;
        for (int cx = (x - margin) >> 4; cx <= (x + margin) >> 4; cx++) {
            for (int cz = (z - margin) >> 4; cz <= (z + margin) >> 4; cz++) {
                List<BoundingBox> l = store.byChunk.get(ChunkPos.asLong(cx, cz));
                if (l == null) continue;
                for (BoundingBox b : l) {
                    if (x >= b.minX() - margin && x <= b.maxX() + margin && z >= b.minZ() - margin && z <= b.maxZ() + margin) return true;
                }
            }
        }
        return false;
    }

    /** How many boxes a level holds, for a test to read. */
    public static int count(Level level) {
        Store store = STORES.get(level.dimension());
        return store == null ? 0 : store.boxes.size();
    }

    /** A copy of a level's boxes, for a test to read. */
    public static List<BoundingBox> all(Level level) {
        Store store = STORES.get(level.dimension());
        return store == null ? List.of() : new ArrayList<>(store.boxes);
    }

    @SubscribeEvent
    public static void onLevelLoad(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Store store = level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(Store::new, Store::load, null), "fts_geology_quake_shelters");
        STORES.put(level.dimension(), store);
        List<BoundingBox> early = EARLY.remove(level.dimension());
        if (early != null) for (BoundingBox b : early) store.index(b);
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) STORES.remove(level.dimension());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        STORES.clear();
        EARLY.clear();
    }
}
