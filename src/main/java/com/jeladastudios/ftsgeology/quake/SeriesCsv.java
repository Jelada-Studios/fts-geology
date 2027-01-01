// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * The time series file of an experiment ({@link ExperimentSeries}) and its timetable: after an experiment's quake, every
 * so many game minutes, one row for each named house and one for the quake's epicentre, so the time terms can be
 * followed as they fade (the aftershock share) or stay (the fault clocks) beside the score. Pure.
 *
 * <p>The timetable counts from the moment the quake's ground moves ({@code startAt}, after the warning): step 0 is
 * written then, step {@code k} at {@code startAt + k * every} game minutes, the last at {@code total} minutes or the
 * last whole step before it. A game minute is 1200 ticks, a real minute where the server keeps up, the minute the
 * experiment file's {@code minutes_since_quake} counts in. A server that falls behind writes the steps it missed one
 * after another, each with its own minute; {@code series_minute} is the minute the step was due at,
 * {@code minutes_since_quake} the minute it was written at.</p>
 *
 * <p>The columns: {@code series_step} and {@code series_minute} the step and its minute; {@code point} the house's name or
 * {@code epicentre}; then the time terms as the experiment file names them ({@link ExperimentCsv}), with
 * {@code aftershock_share} (the sequences' rate now over their rate at their main shocks), {@code clock_days} (the
 * window of {@code clock_prob}), {@code clock_held_days} and {@code clock_mean_days} (the clock's days since it last
 * broke and its mean days between breaks) and {@code stress_share} (the stress advance over the mean); then the score's
 * terms and the score, read from the house as it stands where it is loaded and from its snapshot where not
 * ({@code read_now} 1 or 0), a bare place for the epicentre; {@code aftershock_weight}, {@code clock_weight} and
 * {@code risk_dynamic}, the score with the time terms joined on; {@code gone} and {@code damage_share} the house's
 * damage so far where it is loaded.</p>
 */
public final class SeriesCsv {

    private SeriesCsv() {}

    /** Ticks in a game minute. */
    public static final long TICKS_PER_MINUTE = 1200L;
    /** The longest series, game minutes: a hundred real hours at 20 ticks a second. */
    public static final int MOST_MINUTES = 6000;
    /** The most steps a series may have, its first included. */
    public static final int MOST_STEPS = 2000;

    public static final List<String> COLUMNS = List.of(
            "time", "game_time", "world", "quake", "mw", "fault_type", "epicentre_x", "epicentre_z",
            "series_every", "series_step", "series_minute", "point", "x", "z", "read_now",
            "minutes_since_quake", "aftershock_rate", "aftershock_share", "aftershocks_fire",
            "clock_fill", "clock_prob", "clock_days", "clock_held_days", "clock_mean_days", "stress_advance", "stress_share",
            "F", "V", "L", "M", "T", "I", "H", "G", "a", "b", "c", "risk_score",
            "aftershock_weight", "clock_weight", "risk_dynamic", "gone", "damage_share");

    /** How many steps a series of {@code total} minutes every {@code every} minutes has: step 0 and each whole step. */
    public static int steps(int every, int total) {
        if (every <= 0 || total < 0) return 0;
        return total / every + 1;
    }

    /** Why a series cannot be set: null where it can, else a word for the chat's key. */
    public static String refuse(int every, int total) {
        if (every < 1) return "every";
        if (total < every) return "short";
        if (total > MOST_MINUTES) return "long";
        if (steps(every, total) > MOST_STEPS) return "many";
        return null;
    }

    /** The game time step {@code k} is due at. */
    public static long dueAt(long startAt, int every, int k) {
        return startAt + (long) k * every * TICKS_PER_MINUTE;
    }

    /**
     * The step to write now, or -1 for none: the next one after the {@code written} steps, once its time has come; -1
     * too once every step is written.
     */
    public static int due(long startAt, long now, int every, int total, int written) {
        if (written >= steps(every, total)) return -1;
        return now >= dueAt(startAt, every, written) ? written : -1;
    }

    /** Whether every step is written. */
    public static boolean done(int every, int total, int written) {
        return written >= steps(every, total);
    }

    /** The file's name: {@code <world>-series-<yyyyMMdd-HHmmss>.csv}. */
    public static String fileName(String world, LocalDateTime when) {
        return world + "-series-" + when.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".csv";
    }

    public static String header() {
        return String.join(",", COLUMNS);
    }

    /** One row, in the order of {@link #COLUMNS}, each cell as the experiment file writes it ({@link ExperimentCsv#cell}). */
    public static String line(Map<String, ?> row) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < COLUMNS.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(ExperimentCsv.cell(row.get(COLUMNS.get(i))));
        }
        return sb.toString();
    }
}
