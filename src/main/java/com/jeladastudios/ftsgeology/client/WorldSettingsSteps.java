// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * The plain sums behind the world settings page (WorldSettingsScreen), kept apart from the screen so they can be
 * tested without a game. Each slider on that page runs over a short ladder of chosen values rather than over the
 * setting's whole range: a quake interval of 16 days and one of 17 are the same to a player, while the step from 1 day
 * to 2 is a large one, so the ladders are close together at the small end and wide apart at the large end. The ends of
 * every ladder lie inside the range the setting's own definition in GeyserConfig allows, so whatever the page writes
 * is a value the file would accept. The list of ores turned off (disabledOres) is typed as text, and read back here.
 */
public final class WorldSettingsSteps {
    private WorldSettingsSteps() {}

    /** The large quakes' mean interval, quakeRecurrenceDays, in game days (the setting allows 0.01 to 1000). */
    public static final double[] QUAKE_DAYS = {1, 2, 3, 4, 5, 6, 8, 10, 12, 14, 16, 20, 24, 28, 32, 40, 48, 64, 80,
            100, 128, 160, 200, 256, 365, 500, 1000};
    /** How many small quakes there are against the usual, smallQuakeRate (0 to 50). */
    public static final double[] SMALL_QUAKE_RATE = {0, 0.05, 0.1, 0.15, 0.2, 0.25, 0.3, 0.4, 0.5, 0.6, 0.75, 1,
            1.25, 1.5, 2, 2.5, 3, 4, 5, 7.5, 10, 15, 20, 30, 50};
    /** The faintest shaking felt, quakeFeltFloor, on the Mercalli scale (1 to 3). */
    public static final double[] FELT_FLOOR = {1, 1.1, 1.2, 1.3, 1.4, 1.5, 1.6, 1.7, 1.8, 1.9, 2, 2.1, 2.2, 2.3,
            2.4, 2.5, 2.6, 2.7, 2.8, 2.9, 3};
    /**
     * The volcanoes' quiet time between eruptions in real minutes, as the page shows it; volcanoDormantMinTicks and
     * volcanoDormantMaxTicks hold it in ticks (200 to 720000, that is a sixth of a minute to 600 minutes).
     */
    public static final double[] DORMANT_MINUTES = {1, 2, 3, 4, 5, 6, 8, 10, 12, 15, 20, 25, 30, 40, 45, 60, 75, 90,
            120, 150, 180, 240, 300, 360, 480, 600};
    /** The share of large stratovolcanoes' eruptions that are Plinian, stratoPlinianChance, in hundredths (0 to 1). */
    public static final double[] PLINIAN_PERCENT = {0, 1, 2, 3, 4, 5, 6, 8, 10, 12, 15, 20, 25, 30, 40, 50, 60, 75,
            100};

    /** The share of a shield's eruptions that open on its flank, volcanoFlankShare, in hundredths (0 to 1). */
    public static final double[] FLANK_PERCENT = {0, 5, 10, 15, 20, 25, 30, 40, 50, 60, 70, 80, 90, 100};

    /** The furthest lava runs from its crater, lavaReachBlocks, in blocks (0 to 10000; 0 is no limit). */
    public static final double[] LAVA_REACH = {0, 25, 50, 75, 100, 150, 200, 250, 300, 400, 500, 750, 1000, 1500, 2000};

    /** Ticks in a real minute at twenty ticks a second. */
    public static final int TICKS_PER_MINUTE = 1200;

    /**
     * The step of a ladder nearest a value: where a slider stands for what the world's file holds. A value the ladder
     * does not have (one typed into the file by hand) gets the nearest step, the lower of two equally near.
     */
    public static int nearest(double[] steps, double value) {
        int best = 0;
        double bestGap = Double.MAX_VALUE;
        for (int i = 0; i < steps.length; i++) {
            double gap = Math.abs(steps[i] - value);
            if (gap < bestGap) {
                bestGap = gap;
                best = i;
            }
        }
        return best;
    }

    /**
     * The step a slider's position picks, the position running from 0 at the left end to 1 at the right; each step
     * has an equal share of the slider's length.
     */
    public static int stepAt(double[] steps, double position) {
        int n = steps.length;
        if (n <= 1) return 0;
        int i = (int) Math.round(Math.max(0.0, Math.min(1.0, position)) * (n - 1));
        return Math.max(0, Math.min(n - 1, i));
    }

    /** Where on the slider a step stands, 0 to 1: the inverse of {@link #stepAt}. */
    public static double positionOf(double[] steps, int index) {
        int n = steps.length;
        if (n <= 1) return 0.0;
        return Math.max(0, Math.min(n - 1, index)) / (double) (n - 1);
    }

    /** Minutes as the page shows them, from the ticks the file holds. */
    public static double minutes(int ticks) {
        return ticks / (double) TICKS_PER_MINUTE;
    }

    /** Ticks for the file, from minutes on the page, kept inside the 200 to 720000 the settings allow. */
    public static int ticks(double minutes) {
        long t = Math.round(minutes * TICKS_PER_MINUTE);
        return (int) Math.max(200, Math.min(720000, t));
    }

    /**
     * The volcanoes' shortest and longest quiet time kept in order after one of them is moved: the one not moved
     * follows the one moved, so the shortest never comes out longer than the longest. Returns the pair as
     * {shortest, longest}.
     */
    public static int[] ordered(int shortest, int longest, boolean movedShortest) {
        if (shortest <= longest) return new int[]{shortest, longest};
        return movedShortest ? new int[]{shortest, shortest} : new int[]{longest, longest};
    }

    /**
     * A number as a player reads it: no decimals for a whole number, otherwise up to two with the trailing zeros
     * dropped, and always a point for the decimal sign whatever the language (16, 0.5, 1.25, 0.17).
     */
    public static String text(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return String.valueOf(value);
        BigDecimal d = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
        if (d.signum() == 0) return "0";
        return d.toPlainString();
    }

    /** Whether two values are the same setting, within what the page can tell apart (its two decimals). */
    public static boolean same(double a, double b) {
        return Math.abs(a - b) < 1e-6;
    }

    /**
     * The disabledOres list as the page's text box shows it: the entries one after another with a comma and a space
     * between them ("iron, minecraft:diamond_ore"), an empty box for an empty list.
     */
    public static String oresText(List<? extends String> ores) {
        if (ores == null || ores.isEmpty()) return "";
        StringBuilder s = new StringBuilder();
        for (String o : ores) {
            if (o == null || o.isBlank()) continue;
            if (s.length() > 0) s.append(", ");
            s.append(o.trim());
        }
        return s.toString();
    }

    /**
     * The disabledOres list from what the player typed: split at commas (or spaces, or semicolons), each entry trimmed
     * and freed of the quotes a player may copy from the file, empty ones and repeats left out, in the order typed.
     * The setting's own check wants no blank entry, so none is ever returned. Upper and lower case are left as typed;
     * the ore filter reads them without regard to case.
     */
    public static List<String> ores(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String part : text.split("[,;\\s]+")) {
            String s = part.replace("\"", "").replace("'", "").trim();
            if (s.isEmpty() || out.contains(s)) continue;
            out.add(s);
        }
        return out;
    }
}
