// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.heating;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.server.level.ServerLevel;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Which heat exchangers draw on which spring or vent, per level (round 277), so exchangers on one source share it by
 * what the source is, not by how far apart they stand: a ring of exchangers round one pool, each out of the others'
 * sight, still divides one spring's heat. A spring is known by its mineral line's block ({@link SpringHeat}), a steam
 * vent or a mud pot by its own block.
 *
 * <p>Each draw is written with its tick, and only those said again within {@link #RECENT} ticks count: an exchanger
 * in a chunk still loaded but no longer ticking (past the simulation distance) stops surveying without being unloaded,
 * and would otherwise keep half of a spring from the one beside it that still works.</p>
 *
 * <p>Geysers and wells are shared the turbine's way instead ({@code GeothermalTurbineBlockEntity}): exchangers and
 * turbines making anything off a geyser or a well within eight blocks of each other divide it, as turbines always
 * have. The two ways do not see each other: a well whose foot reaches a spring's chamber or a vent draws on it beside
 * the exchangers in its pool or on the vent, as a turbine on such a well always has.</p>
 */
public final class HeatSources {

    private HeatSources() {}

    /** No source. */
    public static final long NONE = Long.MIN_VALUE;

    /**
     * How long a draw counts without being said again, ticks: two surveys and a second over, since a survey's gap is
     * at most {@link HeatExchangerBlockEntity#SURVEY_EVERY}.
     */
    public static final long RECENT = 2L * HeatExchangerBlockEntity.SURVEY_EVERY + 20;

    /** Per source, the exchangers drawing on it and the tick each last said so. */
    private static final Map<ServerLevel, Long2ObjectOpenHashMap<Long2LongOpenHashMap>> BY_SOURCE = new WeakHashMap<>();
    private static final Map<ServerLevel, Long2LongOpenHashMap> BY_EXCHANGER = new WeakHashMap<>();
    private static final Object LOCK = new Object();

    /**
     * Says which source an exchanger draws on now ({@link #NONE} for none), at tick {@code now}; how many draw on it
     * and have said so lately ({@link #recent}), itself among them.
     */
    public static int draw(ServerLevel level, long exchanger, long source, long now) {
        synchronized (LOCK) {
            leaveLocked(level, exchanger);
            if (source == NONE) return 1;
            BY_EXCHANGER.computeIfAbsent(level, k -> {
                Long2LongOpenHashMap m = new Long2LongOpenHashMap();
                m.defaultReturnValue(NONE);
                return m;
            }).put(exchanger, source);
            Long2LongOpenHashMap s = BY_SOURCE.computeIfAbsent(level, k -> new Long2ObjectOpenHashMap<>())
                    .computeIfAbsent(source, k -> new Long2LongOpenHashMap());
            s.put(exchanger, now);
            int n = 0;
            for (long seen : s.values()) {
                if (recent(now, seen)) n++;
            }
            return Math.max(1, n);
        }
    }

    /** Whether a draw said at {@code seen} still counts at {@code now}. */
    public static boolean recent(long now, long seen) {
        long age = now - seen;
        return age >= 0 && age < RECENT;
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
        Long2ObjectOpenHashMap<Long2LongOpenHashMap> s = BY_SOURCE.get(level);
        Long2LongOpenHashMap set = s == null ? null : s.get(had);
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
