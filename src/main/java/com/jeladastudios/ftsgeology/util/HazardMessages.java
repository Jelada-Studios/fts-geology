// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * The lines the server sends a player about earthquakes and volcanoes, which a player may hide on their own machine
 * (the client setting hazardMessages; GitHub #18): the waves' lines and the early warning over the hotbar, a quake's
 * size and place read off a seismograph, being woken by the shaking, a pyroclastic flow or a lahar coming down, a great volcano
 * waking, Yellowstone erupting, how far a great eruption's scene changes the land and that a new one cut the last
 * off, the volcanic winter's start and end, and that the sea boils where an island is being born. They go as the game's own system lines, so the client knows one by
 * its translation key alone, and nothing about the server or the packets has to change. What a command answers, and
 * the reason a bed refuses, are not among them.
 */
public final class HazardMessages {

    private HazardMessages() {}

    private static final String PREFIX = "message.fts_geology.";

    /** The keys, after {@link #PREFIX}. */
    private static final Set<String> KEYS = Set.of(
            "early_warning", "p_wave_felt", "p_wave_count", "s_wave_felt", "quake_woke",
            "earthquake", "earthquake_far", "aftershock", "aftershock_far",
            "pyroclastic_flow", "lahar", "plinian.coming", "yellowstone.erupting",
            "caldera.reach", "caldera.cut",
            "volcanic_winter.begins", "volcanic_winter.ends", "sea_island.begins");

    /** How deep into a line's parts a hazard line's key is looked for: the line, and the parts appended to it. */
    public static final int DEPTH = 2;

    /** Whether a line with this translation key is one of the hazard lines. */
    public static boolean isHazard(String key) {
        return key != null && key.startsWith(PREFIX) && KEYS.contains(key.substring(PREFIX.length()));
    }

    /**
     * Whether a line, or a part appended to plain text before it ({@link #DEPTH} levels down), is a hazard line: a
     * server or another mod may put a prefix before one, as an empty or coloured text with the line appended.
     * {@code key} gives a part's translation key (null for plain text), {@code parts} the parts appended to it. Only
     * plain text is looked behind: a translated line is judged by its own key, its arguments and what is appended to
     * it left alone, so a command's answer that quotes or adds a hazard line is never hidden.
     */
    public static <T> boolean anyHazard(T line, Function<T, String> key, Function<T, List<T>> parts, int depth) {
        if (line == null || depth <= 0) return false;
        String k = key.apply(line);
        if (k != null) return isHazard(k);
        for (T part : parts.apply(line)) {
            if (anyHazard(part, key, parts, depth - 1)) return true;
        }
        return false;
    }
}
