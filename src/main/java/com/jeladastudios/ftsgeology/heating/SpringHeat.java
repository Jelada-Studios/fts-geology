// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.heating;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * The warm springs of each level as their own mineral line knows them (round 277): where the pool is, how high its
 * water stands, how wide it is, and how old the spring is. Written by each {@code SpringSourceBlockEntity} on its
 * two-second check, read by a heat exchanger set in the pool's floor, so the exchanger knows which spring feeds it and
 * how grown it is without reading the spring's blocks.
 *
 * <p>A spring writes only while it flows: not while it is dormant, nor drawn dry by a well or a drought, nor boiled off
 * by an eruption, nor before its vent has reached daylight. A record not written again for {@link #STALE} ticks counts
 * for nothing, so a spring gone quiet gives no heat after half a minute; one dug out or unloaded is let go at once
 * ({@link #forget}).</p>
 */
public final class SpringHeat {

    private SpringHeat() {}

    /** Ticks after which a spring not heard from gives no heat. */
    public static final long STALE = 600;
    /** How far under a pool's water line its bed and its water may be and still be the pool's: a deep funnel's foot. */
    public static final int BELOW = 16;
    /** How many springs a level's map may hold before the stale ones are let go. */
    private static final int PRUNE_AT = 256;

    /** One spring: its key (the mineral line's block), outlet column, water line, pool radius, stage, last stage, when. */
    public record Spring(long key, int x, int z, int waterY, int radius, int stage, int maxStage, long seen) {}

    private static final Map<ServerLevel, Long2ObjectOpenHashMap<Spring>> LEVELS = new WeakHashMap<>();
    /** When each level's map was last looked over for stale springs. */
    private static final Map<ServerLevel, Long> PRUNED = new WeakHashMap<>();
    private static final Object LOCK = new Object();

    /** A spring says it is flowing: its line's block, its outlet column, its water line, pool radius and age. */
    public static void spring(ServerLevel level, BlockPos source, int x, int z, int waterY, int radius, int stage,
                              int maxStage) {
        long now = level.getGameTime();
        synchronized (LOCK) {
            Long2ObjectOpenHashMap<Spring> m = LEVELS.computeIfAbsent(level, k -> new Long2ObjectOpenHashMap<>());
            m.put(source.asLong(), new Spring(source.asLong(), x, z, waterY, radius, stage, maxStage, now));
            // Springs far behind a travelling player are let go now and then, so the map holds about what is loaded:
            // on a clock, not at every report, so a server with many springs all fresh does not look them all over
            // each time one of them speaks.
            Long last = PRUNED.get(level);
            if (prune(m.size(), now, last == null ? Long.MIN_VALUE : last)) {
                m.values().removeIf(s -> !fresh(now, s.seen()));
                PRUNED.put(level, now);
            }
        }
    }

    /** A spring's line is gone or unloaded: it gives no heat from now. */
    public static void forget(ServerLevel level, BlockPos source) {
        synchronized (LOCK) {
            Long2ObjectOpenHashMap<Spring> m = LEVELS.get(level);
            if (m != null) m.remove(source.asLong());
        }
    }

    /**
     * Whether a level's map of {@code size} springs, last looked over at {@code last}, is looked over for stale ones at
     * {@code now}: once it holds more than {@link #PRUNE_AT}, at most once in {@link #STALE} ticks.
     */
    static boolean prune(int size, long now, long last) {
        return size > PRUNE_AT && (last == Long.MIN_VALUE || now - last >= STALE || now < last);
    }

    /** Whether a record last written at {@code seen} still counts at {@code now}. */
    public static boolean fresh(long now, long seen) {
        long age = now - seen;
        return age >= 0 && age < STALE;
    }

    /**
     * Whether a block is in a spring's pool or under it: within its radius and one of the outlet column across, at its
     * water line or up to {@link #BELOW} under it.
     */
    public static boolean covers(int sx, int sz, int waterY, int radius, int x, int y, int z) {
        long dx = x - sx, dz = z - sz;
        long r = radius + 1L;
        return dx * dx + dz * dz <= r * r && y <= waterY && y >= waterY - BELOW;
    }

    /** The fresh spring whose line's block this is, or null. */
    public static Spring source(ServerLevel level, BlockPos source) {
        long now = level.getGameTime();
        synchronized (LOCK) {
            Long2ObjectOpenHashMap<Spring> m = LEVELS.get(level);
            Spring s = m == null ? null : m.get(source.asLong());
            return s == null || !fresh(now, s.seen()) ? null : s;
        }
    }

    /** The fresh spring whose pool covers a block ({@link #covers}), the nearest outlet if two do; or null. */
    public static Spring covering(ServerLevel level, BlockPos at) {
        long now = level.getGameTime();
        Spring best = null;
        long bestD = Long.MAX_VALUE;
        synchronized (LOCK) {
            Long2ObjectOpenHashMap<Spring> m = LEVELS.get(level);
            if (m == null) return null;
            for (Spring s : m.values()) {
                if (!fresh(now, s.seen()) || !covers(s.x(), s.z(), s.waterY(), s.radius(), at.getX(), at.getY(), at.getZ())) continue;
                long dx = at.getX() - s.x(), dz = at.getZ() - s.z();
                long d = dx * dx + dz * dz;
                if (d < bestD) {
                    bestD = d;
                    best = s;
                }
            }
        }
        return best;
    }

    /** The fresh spring whose outlet is nearest a column within {@code radius} blocks across, or null (the live panel). */
    public static Spring nearest(ServerLevel level, int x, int z, int radius) {
        long now = level.getGameTime();
        Spring best = null;
        long bestD = (long) radius * radius;
        synchronized (LOCK) {
            Long2ObjectOpenHashMap<Spring> m = LEVELS.get(level);
            if (m == null) return null;
            for (Spring s : m.values()) {
                if (!fresh(now, s.seen())) continue;
                long dx = x - s.x(), dz = z - s.z();
                long d = dx * dx + dz * dz;
                if (d <= bestD) {
                    bestD = d;
                    best = s;
                }
            }
        }
        return best;
    }

    /** Forgets every spring: the server is going down. */
    public static void clearAll() {
        synchronized (LOCK) {
            LEVELS.clear();
            PRUNED.clear();
        }
    }
}
