// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The experiment file's columns and how a row is written: one row for each house after each quake (see
 * {@link Experiments}). Plain comma-separated text with a header line, numbers with a point for the decimal, so a
 * spreadsheet in any language reads it the same way (in a Turkish spreadsheet, open it through the import dialog and
 * pick the comma as the separator). An unknown value is an empty cell, never a zero. Pure.
 *
 * <p>Distances are in blocks; {@code blocks_to_km} in each row turns them into kilometres for that world. The risk
 * score ({@code risk_score}) and its terms ({@code F} to {@code I}, the weights {@code a b c} as used) are worked out
 * from what was read at the house's snapshot, before the quake, with the config's constants at the time the row is
 * written ({@link RiskReader}); {@code soil_s}, {@code durability_d} and {@code isolated} are the formula's s, D and
 * isolator, {@code footing_depth} its h, {@code height} the height in its H (with {@code height_scale}),
 * {@code dist_plate_boundary} its d_fault. {@code ground_type}, {@code soil_class} and {@code soil_s} are read from the
 * natural ground under the house's middle below the bottom of its footing, its top block at {@code ground_y}. {@code volcano_count} is how many
 * volcanoes went into V ({@code volcano_mode} says how); {@code dist_volcano}, {@code volcano_kind},
 * {@code volcano_reach} and {@code volcano_power} (P) are the strongest of them, or the nearest volcano known where none
 * reaches the house.</p>
 *
 * <p>{@code local_relief} is the lie of the land at the house's middle when its snapshot was taken: its natural
 * ground over the mean of the ground in two rings 16 and 32 blocks round it, blocks (above zero on a hill, below in a
 * hollow). {@code topo_amp} is what that adds to the shaking, in Mercalli units, with the config at the time the row
 * is written ({@code topographicAmplification}; 0 with it off); it is part of {@code local_mmi}. {@code G} is the
 * risk formula's topography term from that relief, a proposal for the student, 1 while {@code topography_scale} is 0
 * (off). The damage a quake does to a marked house takes the same relief as its row here ({@link HouseHills}): two
 * houses in one chunk, one on a crest and one at its foot, are each shaken by their own hilltop term. The rest of a
 * chunk, and the soft ground's share, are still read once for the chunk at its middle.</p>
 *
 * <p>Two lines of a quake are given. {@code rupture_x1} to {@code rupture_z2}, {@code rupture_length} and
 * {@code dist_rupture} are the line the shaking comes from: as long as the whole fault a quake of that size breaks in
 * the real world, centred on the epicentre along {@code strike_deg}. {@code local_mmi} and {@code pga_g} are worked out
 * from the distance to it, {@code dist_rupture}. {@code broken_length} and {@code dist_broken} are the ground the quake
 * actually broke in the world, the scarp that can be seen, on the same middle and bearing: often shorter, as the
 * config caps it, so a house past the scarp's ends is further from it than from the shaking's line. Measured from the
 * scarp in game, a distance is {@code dist_broken}, not the one the shaking used.</p>
 *
 * <p>The last five columns are the risk's time terms at the house's middle when the row is written
 * ({@link DynamicRisk}), added after the others so a sheet made for the older files keeps its columns.
 * {@code minutes_since_quake}: game minutes since the ground moved in the last quake that broke the ground near the
 * house. {@code aftershock_rate}: aftershocks of magnitude 4 or more expected in a game day at that moment's rate, by the
 * mod's own Omori sequence (what its sequences would give; none are set off in experiment mode). {@code clock_fill}: the
 * nearest stretch of plate boundary's game days since it last broke over its mean days between breaks.
 * {@code clock_prob}: its chance to break within the config's {@code risk.clockDays} game days. {@code stress_advance}:
 * game days its clock has been put forward by ruptures beside it since it last broke.</p>
 *
 * <p>After them, the risk after the quake: the house read again as it stands when the row is written (its blocks after
 * the damage, the ground under it, its footing), with the same formula and config. {@code risk_after} and
 * {@code F_after} to {@code G_after} are the score and its terms then, {@code risk_change} {@code risk_after} less
 * {@code risk_score}; {@code soil_class_after} to {@code height_after} the inputs that may have changed. Empty where the
 * house's chunks were not loaded. {@code aftershock_share} is the aftershock share when the row is written (the
 * sequences' rate now over their rate at their main shocks); {@code aftershock_share_before}, {@code clock_fill_before}
 * and {@code clock_prob_before} the time terms just before an experiment's quake was set off (only in its own rows).
 * {@code risk_dynamic_before} and {@code risk_dynamic_after} are the score with the time terms joined on by the config's
 * weights, before and after; the same as the scores while both weights are 0.</p>
 */
public final class ExperimentCsv {

    private ExperimentCsv() {}

    /** The columns, in order. A row is a map from these names to values; a name it lacks is an empty cell. */
    public static final List<String> COLUMNS = List.of(
            "time", "game_time", "world", "seed", "blocks_to_km", "row_kind",
            "quake", "fault_type", "mw", "depth_km", "epicentre_x", "epicentre_z", "strike_deg", "strike_source",
            "rupture_x1", "rupture_z1", "rupture_x2", "rupture_z2", "rupture_length", "broken_length",
            "house", "x", "y", "z", "size",
            "material_class", "material_share", "height", "footing_depth", "isolator_share", "ground_type", "ground_y", "site_response",
            "local_relief", "topo_amp",
            "soil_class", "soil_s",
            "dist_plate_boundary", "dist_rupture", "dist_broken", "dist_volcano", "volcano_kind", "volcano_reach", "volcano_power", "volcano_count",
            "volcano_mode",
            "local_mmi", "pga_g",
            "blocks", "gone", "fallen", "moved", "sunk_blocks", "sunk_columns", "damage_share",
            "durability_d", "isolated", "F", "V", "L", "M", "T", "I", "H", "height_scale", "G", "topography_scale", "a", "b", "c",
            "risk_score", "loaded", "snapshot_game_time",
            "minutes_since_quake", "aftershock_rate", "clock_fill", "clock_prob", "stress_advance",
            "risk_after", "risk_change", "F_after", "V_after", "L_after", "M_after", "T_after", "I_after", "H_after", "G_after",
            "soil_class_after", "soil_s_after", "material_class_after", "durability_d_after", "footing_depth_after",
            "isolator_share_after", "height_after",
            "aftershock_share", "aftershock_share_before", "clock_fill_before", "clock_prob_before",
            "risk_dynamic_before", "risk_dynamic_after");

    /** An experiment quake's file name: {@code <world>-q<quake>-<yyyyMMdd-HHmmss>.csv}. */
    public static String quakeFileName(String world, long quakeId, LocalDateTime when) {
        return world + "-q" + quakeId + "-" + when.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".csv";
    }

    /** The file for compare rows where no experiment quake has been: {@code <world>-compare-<yyyyMMdd>.csv}. */
    public static String compareFileName(String world, LocalDateTime when) {
        return world + "-compare-" + when.format(DateTimeFormatter.ofPattern("yyyyMMdd")) + ".csv";
    }

    /** The header line. */
    public static String header() {
        return String.join(",", COLUMNS);
    }

    /** One row, its cells in the order of {@link #COLUMNS}. */
    public static String line(Map<String, ?> row) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < COLUMNS.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(cell(row.get(COLUMNS.get(i))));
        }
        return sb.toString();
    }

    /**
     * A cell: nothing for null or a number that is not one; a whole number as it is; any other number with up to four
     * decimals (eight below a hundredth) and no trailing zeros; text quoted when it holds a comma, a quote or a line
     * break.
     */
    public static String cell(Object v) {
        if (v == null) return "";
        if (v instanceof Double || v instanceof Float) {
            double d = ((Number) v).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) return "";
            // Small numbers (the fault term far from a fault is a few hundred-thousandths) keep four figures.
            String s = String.format(Locale.ROOT, Math.abs(d) < 0.01 ? "%.8f" : "%.4f", d);
            if (s.indexOf('.') >= 0) {
                s = s.replaceAll("0+$", "");
                if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
            }
            return s.equals("-0") ? "0" : s;
        }
        if (v instanceof Number || v instanceof Boolean) return v.toString();
        String s = v.toString();
        if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            return '"' + s.replace("\"", "\"\"") + '"';
        }
        return s;
    }
}
