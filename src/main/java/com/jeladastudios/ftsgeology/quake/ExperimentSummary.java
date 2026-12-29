package com.jeladastudios.ftsgeology.quake;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The short summary {@code /geology experiment auto} tells in chat once its run is over ({@link ExperimentAuto}): for
 * each distance and house group (factor and level) the number of rows, the mean {@code damage_share} and the mean
 * {@code risk_score}; and one check, the mean gap between a house's distance to the nearest plate boundary (the fault
 * term's d) and its distance to the quake's line, over every row. It is read from the run's own file, the rows of that
 * run only, so what it tells is what the file holds. Pure: no game classes, so it is tested on its own.
 *
 * <p>It is no analysis: no spread, no test. The analysis script in the mod's repository does that from the same
 * file.</p>
 */
public final class ExperimentSummary {

    private ExperimentSummary() {}

    /**
     * The mean gap between {@code dist_plate_boundary} and {@code dist_rupture}, blocks, over which the check line warns:
     * the fault term F then reads its distance from a boundary well away from the line the shaking comes from, so F and
     * the damage tell of different places.
     */
    public static final double GAP_WARNING = 200.0;

    /** One distance and house group: its rows, and the means over the rows that have the value (NaN where none). */
    public record Group(int distance, String factor, String level, int n, double meanDamage, double meanRisk) {}

    /**
     * The summary: the groups, nearest distance first and in the file's order within a distance; the rows read; the
     * mean and largest gap between the two distances and the rows it was taken over (0 where no row had both).
     */
    public record Summary(List<Group> groups, int rows, double meanGap, double largestGap, int gapRows) {

        /** Whether the check line should warn. */
        public boolean gapLarge() {
            return gapRows > 0 && meanGap > GAP_WARNING;
        }
    }

    /**
     * Sums up a run file's lines (the header first) for the rows of one run ({@code run_id}; null takes every row).
     * Lines that are empty or of another run are passed over; a cell that does not read as a number is left out of its
     * mean.
     */
    public static Summary of(List<String> lines, String runId) {
        if (lines.isEmpty()) return new Summary(List.of(), 0, Double.NaN, Double.NaN, 0);
        List<String> head = split(lines.get(0));
        int cRun = head.indexOf("run_id"), cDist = head.indexOf("target_distance"), cFactor = head.indexOf("factor"),
                cLevel = head.indexOf("level"), cDamage = head.indexOf("damage_share"), cRisk = head.indexOf("risk_score"),
                cBoundary = head.indexOf("dist_plate_boundary"), cRupture = head.indexOf("dist_rupture");
        Map<String, double[]> sums = new LinkedHashMap<>();
        Map<String, Group> keys = new LinkedHashMap<>();
        int rows = 0, gapRows = 0;
        double gapSum = 0, gapMost = 0;
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line == null || line.isBlank()) continue;
            List<String> cells = split(line);
            if (runId != null && cRun >= 0 && !runId.equals(cell(cells, cRun))) continue;
            rows++;
            double d = number(cell(cells, cDist));
            int distance = Double.isNaN(d) ? 0 : (int) Math.round(d);
            String factor = cell(cells, cFactor), level = cell(cells, cLevel);
            String key = distance + "|" + factor + "|" + level;
            double[] s = sums.computeIfAbsent(key, k -> new double[5]);
            keys.putIfAbsent(key, new Group(distance, factor, level, 0, Double.NaN, Double.NaN));
            s[0]++;
            double damage = number(cell(cells, cDamage)), risk = number(cell(cells, cRisk));
            if (!Double.isNaN(damage)) {
                s[1] += damage;
                s[2]++;
            }
            if (!Double.isNaN(risk)) {
                s[3] += risk;
                s[4]++;
            }
            double boundary = number(cell(cells, cBoundary)), rupture = number(cell(cells, cRupture));
            if (!Double.isNaN(boundary) && !Double.isNaN(rupture)) {
                double gap = Math.abs(boundary - rupture);
                gapSum += gap;
                gapMost = Math.max(gapMost, gap);
                gapRows++;
            }
        }
        List<Group> groups = new ArrayList<>();
        for (Map.Entry<String, Group> e : keys.entrySet()) {
            double[] s = sums.get(e.getKey());
            Group g = e.getValue();
            groups.add(new Group(g.distance(), g.factor(), g.level(), (int) s[0], s[2] > 0 ? s[1] / s[2] : Double.NaN,
                    s[4] > 0 ? s[3] / s[4] : Double.NaN));
        }
        // Stable: the file's order is kept within a distance.
        groups.sort(Comparator.comparingInt(Group::distance));
        return new Summary(groups, rows, gapRows > 0 ? gapSum / gapRows : Double.NaN, gapRows > 0 ? gapMost : Double.NaN,
                gapRows);
    }

    /** A number with some places, or "-" where there is none. */
    public static String dec(double v, int places) {
        return Double.isNaN(v) ? "-" : String.format(Locale.ROOT, "%." + places + "f", v);
    }

    private static String cell(List<String> cells, int i) {
        return i < 0 || i >= cells.size() ? "" : cells.get(i);
    }

    private static double number(String s) {
        if (s == null || s.isEmpty()) return Double.NaN;
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** Splits a CSV line as {@link ExperimentCsv#cell} writes it: cells in double quotes may hold commas and "" quotes. */
    static List<String> split(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (quoted) {
                if (ch == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        sb.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    sb.append(ch);
                }
            } else if (ch == '"') {
                quoted = true;
            } else if (ch == ',') {
                out.add(sb.toString());
                sb.setLength(0);
            } else if (ch != '\r') {
                sb.append(ch);
            }
        }
        out.add(sb.toString());
        return out;
    }

    /**
     * The plan name {@code /geology experiment auto} gives a world: its name with every run of other characters than
     * letters, digits, '_' and '-' made one '_' (as the run files' names are made), "w_" put first where it does not start
     * with a letter, cut to 26 characters so the site copy's name ({@code _site1} after it) stays a good plan name.
     */
    public static String planName(String worldName) {
        String s = worldName == null ? "" : worldName.replaceAll("[^A-Za-z0-9_-]+", "_");
        if (s.isEmpty() || !Character.isLetter(s.charAt(0)) || s.charAt(0) > 'z') s = "w_" + s;
        if (s.length() > 26) s = s.substring(0, 26);
        return s;
    }
}
