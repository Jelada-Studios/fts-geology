// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.heating;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The hot radiators of each level, by chunk (round 277): what the snow, the melt, the radiator's own look, Tough As
 * Nails' heated room and the crops kept through a winter ask, so none of them reads a block to know where the heat is.
 *
 * <p>The exchanger keeping a radiator hot writes it here at each of its surveys, with the heat (1 hot, 2 with heat to
 * spare), itself as the owner and the game time. An entry not written again for {@link #STALE} ticks, three surveys,
 * counts for nothing, so a radiator whose exchanger has gone (broken, unloaded, its source gone cold) goes cold here on
 * its own. Two exchangers reaching one radiator do not fight over it: the lowest packed position holds it
 * ({@link #mayClaim}), the same way every time, and the other leaves it alone.</p>
 *
 * <p>Per level, under one lock: a chunk's map is small, and the snow's question is a few lookups in at most four of
 * them. Nothing here is saved; after a load the exchangers fill it again on their first survey.</p>
 */
public final class RadiatorIndex {

    private RadiatorIndex() {}

    /** Ticks after which an entry not written again counts for nothing: three surveys. */
    public static final long STALE = 300;
    /** What {@link #owner} answers for a radiator nobody keeps hot. */
    public static final long NOBODY = Long.MIN_VALUE;

    /** One hot radiator: its heat (1 hot, 2 ample), the exchanger keeping it so, and when that was last said. */
    record Entry(byte heat, long owner, long seen) {}

    private static final Map<ServerLevel, Long2ObjectOpenHashMap<Long2ObjectOpenHashMap<Entry>>> LEVELS = new WeakHashMap<>();
    private static final Object LOCK = new Object();

    // === Pure rules =========================================================

    /** Whether an entry last written at {@code seen} still counts at {@code now}. */
    public static boolean fresh(long now, long seen) {
        long age = now - seen;
        return age >= 0 && age < STALE;
    }

    /**
     * Whether {@code owner} may write a radiator: nobody holds it, or the holder's entry is stale, or it is the owner's
     * own, or the owner's packed position is lower than the holder's (the lowest wins, the same way every time).
     */
    public static boolean mayClaim(boolean present, long heldBy, long seenAt, long owner, long now) {
        return !present || !fresh(now, seenAt) || heldBy == owner || owner < heldBy;
    }

    /**
     * Whether a radiator {@code dx, dy, dz} from a place is in its box: within {@code reach} either way across, at most
     * {@code below} blocks under it and {@code above} over it ({@code dy} is the radiator's height less the place's).
     */
    public static boolean within(int dx, int dy, int dz, int reach, int below, int above) {
        return Math.abs(dx) <= reach && Math.abs(dz) <= reach && dy >= -below && dy <= above;
    }

    // === The index ==========================================================

    /** Writes a radiator as kept hot by {@code owner}, if it may ({@link #mayClaim}); whether it did. */
    public static boolean put(ServerLevel level, BlockPos pos, int heat, long owner, long now) {
        long chunk = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        synchronized (LOCK) {
            Long2ObjectOpenHashMap<Entry> m = LEVELS.computeIfAbsent(level, k -> new Long2ObjectOpenHashMap<>())
                    .computeIfAbsent(chunk, k -> new Long2ObjectOpenHashMap<>());
            Entry e = m.get(pos.asLong());
            if (!mayClaim(e != null, e == null ? NOBODY : e.owner(), e == null ? 0 : e.seen(), owner, now)) return false;
            m.put(pos.asLong(), new Entry((byte) Math.max(1, Math.min(2, heat)), owner, now));
            // What nobody has said again for a while goes, so a chunk's map does not keep radiators long cold: looked
            // over only when a radiator is new to the map, not at every radiator's every survey. A stale entry left
            // till then counts for nothing ({@link #fresh}), and a chunk's whole map goes when it unloads.
            if (e == null) m.values().removeIf(x -> !fresh(now, x.seen()));
            return true;
        }
    }

    /** Takes a radiator out, only if it is {@code owner}'s. */
    public static void remove(ServerLevel level, BlockPos pos, long owner) {
        long chunk = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        synchronized (LOCK) {
            var byChunk = LEVELS.get(level);
            Long2ObjectOpenHashMap<Entry> m = byChunk == null ? null : byChunk.get(chunk);
            if (m == null) return;
            Entry e = m.get(pos.asLong());
            if (e != null && e.owner() == owner) m.remove(pos.asLong());
            if (m.isEmpty()) byChunk.remove(chunk);
        }
    }

    /** Takes a radiator out whoever holds it: the block is gone. */
    public static void removeAny(ServerLevel level, BlockPos pos) {
        long chunk = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        synchronized (LOCK) {
            var byChunk = LEVELS.get(level);
            Long2ObjectOpenHashMap<Entry> m = byChunk == null ? null : byChunk.get(chunk);
            if (m == null) return;
            m.remove(pos.asLong());
            if (m.isEmpty()) byChunk.remove(chunk);
        }
    }

    private static Entry entry(ServerLevel level, BlockPos pos) {
        var byChunk = LEVELS.get(level);
        if (byChunk == null) return null;
        Long2ObjectOpenHashMap<Entry> m = byChunk.get(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
        if (m == null) return null;
        Entry e = m.get(pos.asLong());
        return e == null || !fresh(level.getGameTime(), e.seen()) ? null : e;
    }

    /** A radiator's heat now: 0 cold (no fresh entry), 1 hot, 2 hot with heat to spare. */
    public static int heat(ServerLevel level, BlockPos pos) {
        synchronized (LOCK) {
            Entry e = entry(level, pos);
            return e == null ? 0 : e.heat();
        }
    }

    /** The exchanger keeping a radiator hot, packed, or {@link #NOBODY}. */
    public static long owner(ServerLevel level, BlockPos pos) {
        synchronized (LOCK) {
            Entry e = entry(level, pos);
            return e == null ? NOBODY : e.owner();
        }
    }

    /** The highest heat of the fresh radiators in a place's box ({@link #within}); 0 where there is none. */
    public static int best(ServerLevel level, BlockPos at, int reach, int below, int above) {
        long now = level.getGameTime();
        int x = at.getX(), y = at.getY(), z = at.getZ();
        int best = 0;
        synchronized (LOCK) {
            var byChunk = LEVELS.get(level);
            if (byChunk == null || byChunk.isEmpty()) return 0;
            for (int cx = (x - reach) >> 4; cx <= (x + reach) >> 4; cx++) {
                for (int cz = (z - reach) >> 4; cz <= (z + reach) >> 4; cz++) {
                    Long2ObjectOpenHashMap<Entry> m = byChunk.get(ChunkPos.asLong(cx, cz));
                    if (m == null) continue;
                    for (var it = m.long2ObjectEntrySet().fastIterator(); it.hasNext(); ) {
                        var en = it.next();
                        Entry e = en.getValue();
                        if (e.heat() <= best || !fresh(now, e.seen())) continue;
                        long p = en.getLongKey();
                        if (!within(BlockPos.getX(p) - x, BlockPos.getY(p) - y, BlockPos.getZ(p) - z, reach, below, above)) continue;
                        best = e.heat();
                        if (best >= 2) return best;
                    }
                }
            }
        }
        return best;
    }

    /** A fresh hot radiator found round a place: its packed position and its heat (1 hot, 2 ample). */
    public record Hot(long pos, int heat) {}

    /**
     * The fresh hot radiators in a place's box ({@link #within}), at most {@code most} of them: the ample ones first,
     * then the nearer (by the square of the distance), so a caller looking for the best one it can reach stops early.
     * Map lookups only, no block is read.
     */
    public static List<Hot> hot(ServerLevel level, BlockPos at, int reach, int below, int above, int most) {
        long now = level.getGameTime();
        int x = at.getX(), y = at.getY(), z = at.getZ();
        List<Hot> found = new ArrayList<>();
        synchronized (LOCK) {
            var byChunk = LEVELS.get(level);
            if (byChunk == null || byChunk.isEmpty()) return found;
            for (int cx = (x - reach) >> 4; cx <= (x + reach) >> 4; cx++) {
                for (int cz = (z - reach) >> 4; cz <= (z + reach) >> 4; cz++) {
                    Long2ObjectOpenHashMap<Entry> m = byChunk.get(ChunkPos.asLong(cx, cz));
                    if (m == null) continue;
                    for (var it = m.long2ObjectEntrySet().fastIterator(); it.hasNext(); ) {
                        var en = it.next();
                        Entry e = en.getValue();
                        if (!fresh(now, e.seen())) continue;
                        long p = en.getLongKey();
                        if (!within(BlockPos.getX(p) - x, BlockPos.getY(p) - y, BlockPos.getZ(p) - z, reach, below, above)) continue;
                        found.add(new Hot(p, e.heat()));
                    }
                }
            }
        }
        found.sort(Comparator.comparingInt((Hot h) -> -h.heat()).thenComparingLong(h -> distanceSq(h.pos(), x, y, z)));
        return found.size() > most ? new ArrayList<>(found.subList(0, Math.max(0, most))) : found;
    }

    private static long distanceSq(long p, int x, int y, int z) {
        long dx = BlockPos.getX(p) - x, dy = BlockPos.getY(p) - y, dz = BlockPos.getZ(p) - z;
        return dx * dx + dy * dy + dz * dz;
    }

    /**
     * How far under and over a place a hot radiator keeps snow off it: the melt's box round a radiator
     * ({@code HeatExchangerBlockEntity}: one block under it to three over), turned round.
     */
    public static final int SNOW_BELOW = 3, SNOW_ABOVE = 1;

    /**
     * Whether no snow may lie and no ice form at a place: a hot radiator is within the melt's reach of it. The ample
     * reach (one more) is not asked here; what lies there anyway melts.
     */
    public static boolean stopsSnow(ServerLevel level, BlockPos pos) {
        int r = GeyserConfig.HEATING_MELT.get();
        if (r <= 0) return false;
        return best(level, pos, r, SNOW_BELOW, SNOW_ABOVE) > 0;
    }

    /**
     * How far under and over a crop a hot radiator may be and keep it (step 3): one in the floor up to three blocks
     * under it, one on the wall up to two over it, {@code heatingWarmthReach} across.
     */
    public static final int CROP_BELOW = 3, CROP_ABOVE = 2;

    /**
     * Whether a hot radiator keeps a crop through the cold, Serene Seasons' winter or a volcanic one: one is within
     * {@code heatingWarmthReach} across and {@link #CROP_BELOW}/{@link #CROP_ABOVE} up and down. Map lookups only.
     */
    public static boolean warmsCrop(ServerLevel level, BlockPos crop) {
        return best(level, crop, GeyserConfig.HEATING_REACH.get(), CROP_BELOW, CROP_ABOVE) > 0;
    }

    /**
     * How many exchangers keep a fresh hot radiator in a place's box ({@link #within}): the ones that each draw the
     * place for tending, so each gives it its share. Map lookups only.
     */
    public static int tenders(ServerLevel level, BlockPos at, int reach, int below, int above) {
        long now = level.getGameTime();
        int x = at.getX(), y = at.getY(), z = at.getZ();
        it.unimi.dsi.fastutil.longs.LongArrayList owners = new it.unimi.dsi.fastutil.longs.LongArrayList(2);
        synchronized (LOCK) {
            var byChunk = LEVELS.get(level);
            if (byChunk == null || byChunk.isEmpty()) return 0;
            for (int cx = (x - reach) >> 4; cx <= (x + reach) >> 4; cx++) {
                for (int cz = (z - reach) >> 4; cz <= (z + reach) >> 4; cz++) {
                    Long2ObjectOpenHashMap<Entry> m = byChunk.get(ChunkPos.asLong(cx, cz));
                    if (m == null) continue;
                    for (var it = m.long2ObjectEntrySet().fastIterator(); it.hasNext(); ) {
                        var en = it.next();
                        Entry e = en.getValue();
                        if (!fresh(now, e.seen()) || owners.contains(e.owner())) continue;
                        long p = en.getLongKey();
                        if (!within(BlockPos.getX(p) - x, BlockPos.getY(p) - y, BlockPos.getZ(p) - z, reach, below, above)) continue;
                        owners.add(e.owner());
                    }
                }
            }
        }
        return owners.size();
    }

    /** Whether no radiator is hot in a level: the snow's fast way out. */
    public static boolean isEmpty(ServerLevel level) {
        synchronized (LOCK) {
            var byChunk = LEVELS.get(level);
            return byChunk == null || byChunk.isEmpty();
        }
    }

    /** Radiators held in a level, fresh or not, for {@code /geology heating}. */
    public static int size(ServerLevel level) {
        synchronized (LOCK) {
            var byChunk = LEVELS.get(level);
            if (byChunk == null) return 0;
            int n = 0;
            for (Long2ObjectOpenHashMap<Entry> m : byChunk.values()) n += m.size();
            return n;
        }
    }

    /** A chunk going out: its radiators go with it (their exchanger writes them again when it is back). */
    public static void dropChunk(ServerLevel level, long chunk) {
        synchronized (LOCK) {
            var byChunk = LEVELS.get(level);
            if (byChunk != null) byChunk.remove(chunk);
        }
    }

    /** Forgets every radiator: the server is going down. */
    public static void clearAll() {
        synchronized (LOCK) {
            LEVELS.clear();
        }
    }
}
