// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.heating;

import com.jeladastudios.ftsgeology.GeysersMod;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The copper pipe between a heat exchanger and its radiators (round 277).
 *
 * <p>Pipes and radiators have no block entity and no tick: the exchanger is the only part that works, and it finds its
 * network by walking it ({@link #walk}) only when something changed: a pipe or a radiator was put down or taken up
 * near it, a chunk it reaches came in or went out, or once a minute as a safety net. The walk is breadth first from
 * the exchanger, six directions in a fixed order, so it finds the same radiators in the same order every time, nearest
 * first; it counts every pipe and radiator as a block of length, stops adding past the configured length, never steps
 * into a chunk that is not loaded (it notes the chunk instead, and the exchanger walks again until it is in), and
 * never crosses another exchanger. Radiators pass the heat on, so a bank of them side by side is one run.</p>
 *
 * <p>Each exchanger tells this class which chunks its network has blocks in ({@link #watch}). A pipe or a radiator
 * changed ({@link #changed}) or a chunk loading or unloading marks every exchanger watching that chunk dirty, and the
 * exchanger walks again on its next look ({@link #takeDirty}). Only map lookups here; the walk itself runs in the
 * exchanger's own server tick. All of it is per level and under one lock, since chunk events may come off the server
 * thread in some setups.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class HeatNetwork {

    private HeatNetwork() {}

    /** What a cell of the world is to the walk. A radiator's code also carries the faces it does not join on. */
    public static final int NONE = 0, PIPE = 1, RADIATOR = 2, EXCHANGER = 3, UNLOADED = 4;
    /** The low bits of a cell's code: its kind. */
    private static final int KIND = 7;
    /** Where the faces a radiator does not join on start in its code, one bit per face by its 3D data value. */
    public static final int CLOSED_SHIFT = 8;

    /** The six directions in Minecraft's order (down, up, north, south, west, east): x, y, z steps. */
    private static final int[][] STEPS = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
    /** The face opposite each of {@link #STEPS}. */
    private static final int[] OPPOSITE = {1, 0, 3, 2, 5, 4};

    /** The world as the walk sees it: what is at a block. */
    @FunctionalInterface
    public interface Cells {
        int at(int x, int y, int z);
    }

    /**
     * What one walk found: the radiators, packed, nearest first, with their distances in blocks of pipe from the
     * exchanger (the radiator itself counted); how many blocks it reached; whether it stopped at the length cap; the
     * chunks it could not step into; and every chunk it has a block in, the exchanger's own among them.
     */
    public record Walk(long[] radiators, int[] distances, int length, boolean capped, long[] blockedChunks,
                       long[] chunks) {
        public static final Walk EMPTY = new Walk(new long[0], new int[0], 0, false, new long[0], new long[0]);
    }

    /** Whether a cell joins on a face (by its 3D data value): pipes and exchangers on all, a radiator not on its front. */
    public static boolean joins(int code, int face) {
        return (code & KIND) != RADIATOR || (code >> CLOSED_SHIFT & (1 << face)) == 0;
    }

    /** The code of a radiator whose front is on {@code front} (a 3D data value): it does not join there. */
    public static int radiator(int front) {
        return RADIATOR | (1 << front) << CLOSED_SHIFT;
    }

    /** Breadth first from the exchanger at x, y, z, at most {@code maxLength} pipes and radiators. */
    public static Walk walk(Cells cells, int x, int y, int z, int maxLength) {
        long start = BlockPos.asLong(x, y, z);
        LongLinkedOpenHashSet chunks = new LongLinkedOpenHashSet();
        LongLinkedOpenHashSet blocked = new LongLinkedOpenHashSet();
        chunks.add(ChunkPos.asLong(x >> 4, z >> 4));
        LongOpenHashSet seen = new LongOpenHashSet();
        seen.add(start);
        LongArrayList queue = new LongArrayList();
        it.unimi.dsi.fastutil.ints.IntArrayList depth = new it.unimi.dsi.fastutil.ints.IntArrayList();
        it.unimi.dsi.fastutil.ints.IntArrayList codes = new it.unimi.dsi.fastutil.ints.IntArrayList();
        queue.add(start);
        depth.add(0);
        codes.add(EXCHANGER);
        LongArrayList radiators = new LongArrayList();
        it.unimi.dsi.fastutil.ints.IntArrayList distances = new it.unimi.dsi.fastutil.ints.IntArrayList();
        int length = 0;
        boolean capped = false;
        for (int head = 0; head < queue.size(); head++) {
            long p = queue.getLong(head);
            int px = BlockPos.getX(p), py = BlockPos.getY(p), pz = BlockPos.getZ(p);
            int d = depth.getInt(head), code = codes.getInt(head);
            for (int f = 0; f < 6; f++) {
                if (!joins(code, f)) continue;
                int nx = px + STEPS[f][0], ny = py + STEPS[f][1], nz = pz + STEPS[f][2];
                long n = BlockPos.asLong(nx, ny, nz);
                if (seen.contains(n)) continue;
                int c = cells.at(nx, ny, nz);
                int kind = c & KIND;
                if (kind == UNLOADED) {
                    blocked.add(ChunkPos.asLong(nx >> 4, nz >> 4));
                    continue;
                }
                if (kind != PIPE && kind != RADIATOR) continue;
                if (!joins(c, OPPOSITE[f])) continue;
                if (length >= maxLength) {
                    capped = true;
                    continue;
                }
                seen.add(n);
                length++;
                queue.add(n);
                depth.add(d + 1);
                codes.add(c);
                chunks.add(ChunkPos.asLong(nx >> 4, nz >> 4));
                if (kind == RADIATOR) {
                    radiators.add(n);
                    distances.add(d + 1);
                }
            }
        }
        return new Walk(radiators.toLongArray(), distances.toIntArray(), length, capped, blocked.toLongArray(),
                chunks.toLongArray());
    }

    // === Who watches what ===================================================

    /** Per level: chunk -> exchangers whose walk has a block in it or was blocked at it. */
    private static final Map<ServerLevel, Long2ObjectOpenHashMap<LongOpenHashSet>> WATCH = new WeakHashMap<>();
    /** Per level: exchanger -> the chunks it watches, to take it out again. */
    private static final Map<ServerLevel, Long2ObjectOpenHashMap<long[]>> WATCHING = new WeakHashMap<>();
    /** Per level: exchangers to walk again. */
    private static final Map<ServerLevel, LongOpenHashSet> DIRTY = new WeakHashMap<>();
    /** Per level: exchangers loaded now, for {@code /geology heating}. */
    private static final Map<ServerLevel, LongOpenHashSet> LOADED = new WeakHashMap<>();
    private static final Object LOCK = new Object();

    /** Walks made and blocks read by exchangers since the server started, for {@code /geology heating}. */
    static final AtomicLong WALKS = new AtomicLong(), READS = new AtomicLong();

    /** Sets the chunks an exchanger watches, after a walk: its walk's chunks and those it was blocked at. */
    public static void watch(ServerLevel level, long exchanger, long[] chunks, long[] blocked) {
        synchronized (LOCK) {
            unwatchLocked(level, exchanger);
            long[] all = new long[chunks.length + blocked.length];
            System.arraycopy(chunks, 0, all, 0, chunks.length);
            System.arraycopy(blocked, 0, all, chunks.length, blocked.length);
            Long2ObjectOpenHashMap<LongOpenHashSet> w = WATCH.computeIfAbsent(level, k -> new Long2ObjectOpenHashMap<>());
            for (long c : all) w.computeIfAbsent(c, k -> new LongOpenHashSet()).add(exchanger);
            WATCHING.computeIfAbsent(level, k -> new Long2ObjectOpenHashMap<>()).put(exchanger, all);
        }
    }

    /** Takes an exchanger out of every map here: it is broken, or its chunk is going. */
    public static void forget(ServerLevel level, long exchanger) {
        synchronized (LOCK) {
            unwatchLocked(level, exchanger);
            LongOpenHashSet d = DIRTY.get(level);
            if (d != null) d.remove(exchanger);
            LongOpenHashSet l = LOADED.get(level);
            if (l != null) l.remove(exchanger);
        }
    }

    /** Counts an exchanger as loaded, for the command. */
    public static void loaded(ServerLevel level, long exchanger) {
        synchronized (LOCK) {
            LOADED.computeIfAbsent(level, k -> new LongOpenHashSet()).add(exchanger);
        }
    }

    private static void unwatchLocked(ServerLevel level, long exchanger) {
        Long2ObjectOpenHashMap<long[]> ing = WATCHING.get(level);
        long[] had = ing == null ? null : ing.remove(exchanger);
        if (had == null) return;
        Long2ObjectOpenHashMap<LongOpenHashSet> w = WATCH.get(level);
        if (w == null) return;
        for (long c : had) {
            LongOpenHashSet s = w.get(c);
            if (s == null) continue;
            s.remove(exchanger);
            if (s.isEmpty()) w.remove(c);
        }
    }

    /**
     * A pipe or a radiator was put down or taken up at {@code pos}: every exchanger watching its chunk or a chunk beside
     * it (at most three different ones) walks again. Map lookups only.
     */
    public static void changed(ServerLevel level, BlockPos pos) {
        int x = pos.getX(), z = pos.getZ();
        synchronized (LOCK) {
            Long2ObjectOpenHashMap<LongOpenHashSet> w = WATCH.get(level);
            if (w == null || w.isEmpty()) return;
            dirtyLocked(level, w, ChunkPos.asLong(x >> 4, z >> 4));
            dirtyLocked(level, w, ChunkPos.asLong((x + 1) >> 4, z >> 4));
            dirtyLocked(level, w, ChunkPos.asLong((x - 1) >> 4, z >> 4));
            dirtyLocked(level, w, ChunkPos.asLong(x >> 4, (z + 1) >> 4));
            dirtyLocked(level, w, ChunkPos.asLong(x >> 4, (z - 1) >> 4));
        }
    }

    private static void dirtyLocked(ServerLevel level, Long2ObjectOpenHashMap<LongOpenHashSet> w, long chunk) {
        LongOpenHashSet s = w.get(chunk);
        if (s == null || s.isEmpty()) return;
        DIRTY.computeIfAbsent(level, k -> new LongOpenHashSet()).addAll(s);
    }

    /** Marks one exchanger to walk again. */
    public static void dirty(ServerLevel level, long exchanger) {
        synchronized (LOCK) {
            DIRTY.computeIfAbsent(level, k -> new LongOpenHashSet()).add(exchanger);
        }
    }

    /** Whether an exchanger was marked to walk again; the mark is used up. */
    public static boolean takeDirty(ServerLevel level, long exchanger) {
        synchronized (LOCK) {
            LongOpenHashSet d = DIRTY.get(level);
            return d != null && d.remove(exchanger);
        }
    }

    /** Exchangers loaded in a level now. */
    public static int loadedCount(ServerLevel level) {
        synchronized (LOCK) {
            LongOpenHashSet l = LOADED.get(level);
            return l == null ? 0 : l.size();
        }
    }

    private static void chunkEvent(ServerLevel level, ChunkPos pos) {
        synchronized (LOCK) {
            Long2ObjectOpenHashMap<LongOpenHashSet> w = WATCH.get(level);
            if (w != null && !w.isEmpty()) dirtyLocked(level, w, pos.toLong());
        }
    }

    /** A chunk in: an exchanger whose walk was blocked at its edge grows into it. */
    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        chunkEvent(level, event.getChunk().getPos());
    }

    /** A chunk out: the exchangers reaching into it walk again, and its radiators leave the index. */
    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        chunkEvent(level, event.getChunk().getPos());
        RadiatorIndex.dropChunk(level, event.getChunk().getPos().toLong());
    }

    /**
     * {@code /geology heating}: the exchangers loaded in the level the command runs in, the radiators held hot in it,
     * and the walks made and blocks read by all exchangers since the server started; with Serene Seasons, the ticks
     * given to out-of-season crops round hot radiators.
     */
    public static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> command() {
        return net.minecraft.commands.Commands.literal("heating").executes(ctx -> {
            ServerLevel level = ctx.getSource().getLevel();
            int exchangers = loadedCount(level), radiators = RadiatorIndex.size(level);
            long walks = WALKS.get(), reads = READS.get();
            ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.translatable(
                    "command.fts_geology.heating", exchangers, radiators, walks, reads), false);
            if (HeatedCrops.active() && HeatedCrops.hooked()) {
                long passed = HeatedCrops.PASSED.get();
                ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.translatable(
                        "command.fts_geology.heating.crops_in_season", passed), false);
            } else if (HeatedCrops.active()) {
                long given = HeatedCrops.GIVEN.get();
                ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.translatable(
                        HeatedCrops.breaksCrops() ? "message.fts_geology.heating.crops_broken" : "command.fts_geology.heating.crops",
                        given), false);
            }
            return exchangers;
        });
    }

    /** Forgets every network: the server is going down, and the next may be another world. */
    public static void clearAll() {
        synchronized (LOCK) {
            WATCH.clear();
            WATCHING.clear();
            DIRTY.clear();
            LOADED.clear();
        }
        WALKS.set(0);
        READS.set(0);
        HeatedCrops.GIVEN.set(0);
    }
}
