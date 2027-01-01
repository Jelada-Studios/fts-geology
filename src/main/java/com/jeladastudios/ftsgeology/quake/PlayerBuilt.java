// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.GeysersMod;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ChunkDataEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Where players have placed blocks, kept with each chunk. A house of sand or of cobblestone is made of the very blocks
 * the ground is, and nothing in the block itself tells the two apart; where it was put by a hand does. Read by the
 * shaking (see {@link ShakingDamage}), which loosens builds and never the landscape.
 *
 * <p>A position is dropped when a player breaks the block there, and when the chunk is saved with air in it. A block
 * a player placed before this was kept is not known here: builds of worked materials -- planks, glass, bricks -- are
 * still told by what they are made of.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class PlayerBuilt {

    private PlayerBuilt() {}

    public static final String TAG = "fts_player_placed";

    /** Placed positions by dimension-qualified chunk key; each set is guarded by itself. */
    private static final Map<String, LongSet> PLACED = new ConcurrentHashMap<>();
    /**
     * Chunks unloading: their set is written with the save that follows and then let go, so a long-running server does
     * not keep every built chunk it ever loaded. Forge posts the unload before that save, so the set cannot go at the
     * unload itself: the save would then find nothing to write and the chunk would lose its markers.
     */
    private static final java.util.Set<String> LEAVING = ConcurrentHashMap.newKeySet();
    /** Chunks whose set has changed since it was last written: a clean one is let go at its unload with no save. */
    private static final java.util.Set<String> DIRTY = ConcurrentHashMap.newKeySet();

    private static String key(LevelAccessor level, int cx, int cz) {
        String dim = level instanceof net.minecraft.world.level.Level l ? l.dimension().location().toString() : "unknown";
        return dim + "|" + ChunkPos.asLong(cx, cz);
    }

    @SubscribeEvent
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getEntity() instanceof Player) || !(event.getLevel() instanceof ServerLevel level)) return;
        mark(level, event.getPos());
    }

    /** Records a block as placed by a player. */
    static void mark(ServerLevel level, BlockPos p) {
        String k = key(level, p.getX() >> 4, p.getZ() >> 4);
        LongSet set = PLACED.computeIfAbsent(k, x -> new LongOpenHashSet());
        synchronized (set) {
            set.add(p.asLong());
        }
        DIRTY.add(k);
        // Saved with the chunk, so the chunk has to be saved: a chunk written out since its last change kept none.
        net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4);
        if (chunk != null) chunk.setUnsaved(true);
    }

    /** A placed block moved: by liquefaction settling its column, say. */
    public static void move(ServerLevel level, long from, BlockPos to) {
        String k = key(level, BlockPos.getX(from) >> 4, BlockPos.getZ(from) >> 4);
        LongSet set = PLACED.get(k);
        if (set != null) {
            synchronized (set) {
                set.remove(from);
            }
            DIRTY.add(k);
        }
        mark(level, to);
    }

    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        BlockPos p = event.getPos();
        String k = key(level, p.getX() >> 4, p.getZ() >> 4);
        LongSet set = PLACED.get(k);
        if (set == null) return;
        synchronized (set) {
            set.remove(p.asLong());
        }
        DIRTY.add(k);
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        ChunkAccess chunk = event.getChunk();
        String k = key(level, chunk.getPos().x, chunk.getPos().z);
        if (!PLACED.containsKey(k)) return;
        // Nothing changed since it was written and the chunk not to be saved: what is on disk is the set, let go now.
        if (!DIRTY.contains(k) && !chunk.isUnsaved()) {
            PLACED.remove(k);
            return;
        }
        LEAVING.add(k);
        // Saved straight after this only if it counts as changed; its markers are let go with that save.
        chunk.setUnsaved(true);
    }

    /** A chunk back before its unloading save: its set stays. */
    @SubscribeEvent
    public static void onChunkLoaded(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        LEAVING.remove(key(level, event.getChunk().getPos().x, event.getChunk().getPos().z));
    }

    @SubscribeEvent
    public static void onChunkSave(ChunkDataEvent.Save event) {
        ChunkAccess chunk = event.getChunk();
        String k = key(event.getLevel(), chunk.getPos().x, chunk.getPos().z);
        // Let go only by a save on the server's own thread, where unload, save and load follow each other in turn; a
        // save a mod runs elsewhere could fall after the chunk came back, and take the set it had loaded again.
        boolean leaving = LEAVING.contains(k) && event.getLevel() instanceof ServerLevel sl && sl.getServer().isSameThread();
        if (leaving) LEAVING.remove(k);
        LongSet set = PLACED.get(k);
        if (set == null) return;
        long[] kept;
        synchronized (set) {
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
            set.removeIf((long p) -> chunk.getBlockState(m.set(p)).isAir());
            kept = set.toLongArray();
        }
        if (kept.length > 0) event.getData().putLongArray(TAG, kept);
        DIRTY.remove(k);
        if (leaving) PLACED.remove(k, set);
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkDataEvent.Load event) {
        if (!event.getData().contains(TAG)) return;
        long[] stored = event.getData().getLongArray(TAG);
        if (stored.length == 0) return;
        ChunkPos cp = event.getChunk().getPos();
        LongSet set = PLACED.computeIfAbsent(key(event.getLevel(), cp.x, cp.z), k -> new LongOpenHashSet());
        synchronized (set) {
            for (long p : stored) set.add(p);
        }
    }

    /** Counts a block as a player's build: for builds pasted in or set by command, which no placing recorded. */
    public static void markBuilt(ServerLevel level, BlockPos p) {
        mark(level, p);
    }

    /** No longer counts a block as a player's build. */
    public static void unmark(ServerLevel level, BlockPos p) {
        String k = key(level, p.getX() >> 4, p.getZ() >> 4);
        LongSet set = PLACED.get(k);
        if (set == null) return;
        synchronized (set) {
            set.remove(p.asLong());
        }
        DIRTY.add(k);
        net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4);
        if (chunk != null) chunk.setUnsaved(true);
    }

    /** Whether a player placed the block at a position: one lookup, no copy. */
    public static boolean contains(ServerLevel level, net.minecraft.core.BlockPos p) {
        if (PLACED.isEmpty()) return false;
        LongSet set = PLACED.get(key(level, p.getX() >> 4, p.getZ() >> 4));
        if (set == null) return false;
        synchronized (set) {
            return set.contains(p.asLong());
        }
    }

    /** Whether players placed anything known in a chunk: one lookup, for callers that ask of many blocks in it. */
    public static boolean anyIn(ServerLevel level, int cx, int cz) {
        LongSet set = PLACED.get(key(level, cx, cz));
        if (set == null) return false;
        synchronized (set) {
            return !set.isEmpty();
        }
    }

    /** A copy of what players placed in a chunk, empty where nothing is known. */
    public static LongSet inChunk(ServerLevel level, int cx, int cz) {
        LongSet set = PLACED.get(key(level, cx, cz));
        if (set == null) return new LongOpenHashSet();
        synchronized (set) {
            return new LongOpenHashSet(set);
        }
    }

    /** The server is going down, and the next may be another world with the same dimension names. */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        PLACED.clear();
        LEAVING.clear();
        DIRTY.clear();
    }
}
