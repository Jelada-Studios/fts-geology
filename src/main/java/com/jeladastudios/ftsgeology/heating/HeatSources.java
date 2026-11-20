package com.jeladastudios.ftsgeology.heating;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.server.level.ServerLevel;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Which heat exchangers draw on which spring or vent, per level (round 277), so exchangers on one source share it by
 * what the source is, not by how far apart they stand: a ring of exchangers round one pool, each out of the others'
 * sight, still divides one spring's heat. A spring is known by its mineral line's block ({@link SpringHeat}), a steam
 * vent or a mud pot by its own block.
 *
 * <p>Geysers and wells are shared the turbine's way instead ({@code GeothermalTurbineBlockEntity}): exchangers and
 * turbines capping one geyser divide it, and those drawing on wells within eight blocks of each other divide one
 * reservoir, as turbines always have.</p>
 */
public final class HeatSources {

    private HeatSources() {}

    /** No source. */
    public static final long NONE = Long.MIN_VALUE;

    private static final Map<ServerLevel, Long2ObjectOpenHashMap<LongOpenHashSet>> BY_SOURCE = new WeakHashMap<>();
    private static final Map<ServerLevel, Long2LongOpenHashMap> BY_EXCHANGER = new WeakHashMap<>();
    private static final Object LOCK = new Object();

    /** Says which source an exchanger draws on now ({@link #NONE} for none); how many draw on it, itself among them. */
    public static int draw(ServerLevel level, long exchanger, long source) {
        synchronized (LOCK) {
            leaveLocked(level, exchanger);
            if (source == NONE) return 1;
            BY_EXCHANGER.computeIfAbsent(level, k -> {
                Long2LongOpenHashMap m = new Long2LongOpenHashMap();
                m.defaultReturnValue(NONE);
                return m;
            }).put(exchanger, source);
            LongOpenHashSet s = BY_SOURCE.computeIfAbsent(level, k -> new Long2ObjectOpenHashMap<>())
                    .computeIfAbsent(source, k -> new LongOpenHashSet());
            s.add(exchanger);
            return s.size();
        }
    }

    /** Takes an exchanger out: it is broken, unloaded, or draws on nothing. */
    public static void leave(ServerLevel level, long exchanger) {
        synchronized (LOCK) {
            leaveLocked(level, exchanger);
        }
    }

    private static void leaveLocked(ServerLevel level, long exchanger) {
        Long2LongOpenHashMap e = BY_EXCHANGER.get(level);
        if (e == null) return;
        long had = e.remove(exchanger);
        if (had == NONE) return;
        Long2ObjectOpenHashMap<LongOpenHashSet> s = BY_SOURCE.get(level);
        LongOpenHashSet set = s == null ? null : s.get(had);
        if (set == null) return;
        set.remove(exchanger);
        if (set.isEmpty()) s.remove(had);
    }

    /** Forgets every draw: the server is going down. */
    public static void clearAll() {
        synchronized (LOCK) {
            BY_SOURCE.clear();
            BY_EXCHANGER.clear();
        }
    }
}
