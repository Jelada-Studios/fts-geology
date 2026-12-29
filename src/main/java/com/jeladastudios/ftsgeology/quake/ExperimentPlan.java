package com.jeladastudios.ftsgeology.quake;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The plan of an automatic experiment ({@code /geology experiment run <plan>}, {@link ExperimentRun}): a small JSON file
 * in {@code config/fts_geology/experiments/plans/} that names the quake, the distances of the houses from its fault, the
 * reference house and the one factor changed in each other house, a combined house for the interaction, and how many
 * times the whole is repeated. Read here, checked, and laid out into house sites; nothing here touches a world. Pure.
 *
 * <p><b>One factor at a time.</b> At every distance stand a reference house and, for each factor the plan names, one
 * house with that factor alone changed to the plan's level, every other factor as in the reference. The combined house
 * changes several factors at once (by default the weak material and the liquefiable soil) and stands at one distance
 * (by default the nearest), so its damage can be set against the reference's and the single-factor houses' there.</p>
 *
 * <p><b>The fields</b> (unknown fields, such as {@code note}, are passed over):</p>
 * <ul>
 *   <li>{@code magnitude}, {@code depth_km}, {@code fault_type} (subduction, collision, rift, transform): the fixed
 *   quake ({@link FixedQuake}).</li>
 *   <li>{@code epicentre} [x, z], with {@code strike} (degrees, optional: the nearest plate boundary's where left out,
 *   as {@code /geology quake fixed} does) and {@code length} (blocks, optional: the planner's own); or instead
 *   {@code fault_line} [x1, z1, x2, z2]: the epicentre is its middle, the strike its bearing, the length its own.</li>
 *   <li>{@code distances}: blocks from the fault line to the houses, default 300, 1000, 2000. {@code side}: 1 or -1,
 *   which side of the line (1: to the right looking along the strike). {@code spacing}: blocks between the houses of one
 *   distance along the line, default 48. {@code shift}: blocks the whole row is moved along the line, default 0.</li>
 *   <li>{@code repeats}: how many times the quake is set off, the houses put back exactly between, default 5.</li>
 *   <li>{@code slot_seed}: a whole number from which the order of the houses in each row is drawn, afresh for every
 *   repeat ({@link #repeatSeed}, {@link #assign}); default {@link #DEFAULT_SLOT_SEED}. The order is shuffled because
 *   the shaking is not the same all along a row (directivity, the ends of the rupture): a house that always stood at
 *   the end would carry that into its factor.</li>
 *   <li>{@code max_spread}: the most the ground round each house may rise and fall (highest minus lowest top within
 *   nine blocks of its middle), default {@link #DEFAULT_SPREAD}, 2 to 20; a site over it is refused before building.</li>
 *   <li>{@code reference}: {@code material} (concrete or wood), {@code footing} (0 to 8 blocks), {@code isolator}
 *   (true or false), {@code soil} (firm or liquefiable).</li>
 *   <li>{@code factors}: the factors to change, each with its level, in the same words; leave one out to drop it.</li>
 *   <li>{@code combined}: the factors the combined house changes together, and {@code distance} (one of the
 *   distances); null for no combined house.</li>
 * </ul>
 */
public final class ExperimentPlan {

    private ExperimentPlan() {}

    /** The house materials the template is built in. */
    public enum Material { CONCRETE, WOOD }

    /** The ground built under a house: firm rock, or loose sand with water in it that liquefies. */
    public enum Soil { FIRM, LIQUEFIABLE }

    /** The factors a house can change, in the order their houses stand. */
    public static final List<String> FACTORS = List.of("material", "footing", "isolator", "soil");

    /** The factor name of the reference house and of the combined house in the rows. */
    public static final String REFERENCE = "reference", COMBINED = "combined";

    /** The most distances, repeats and houses a plan may have; the deepest footing (Structural's count). */
    public static final int MOST_DISTANCES = 6, MOST_REPEATS = 50, MOST_HOUSES = 40, MOST_FOOTING = 8;
    /** The farthest a house may stand from the fault line, blocks. */
    public static final int MOST_DISTANCE = 20_000;
    /** The slot seed of a plan that gives none. */
    public static final long DEFAULT_SLOT_SEED = 377L;
    /** The ground spread a site may have where the plan gives none, blocks. */
    public static final int DEFAULT_SPREAD = 6;

    /** What a house is: its material, footing depth in blocks, isolator or not, and its ground. */
    public record Variant(Material material, int footing, boolean isolator, Soil soil) {

        /** This house with one factor set to a level, as read from the plan ({@link #level}). */
        public Variant with(String factor, Object level) {
            return switch (factor) {
                case "material" -> new Variant((Material) level, footing, isolator, soil);
                case "footing" -> new Variant(material, (Integer) level, isolator, soil);
                case "isolator" -> new Variant(material, footing, (Boolean) level, soil);
                case "soil" -> new Variant(material, footing, isolator, (Soil) level);
                default -> throw new IllegalArgumentException(factor);
            };
        }

        /** A factor's level in this house, as the rows write it: wood, 8, yes, liquefiable. */
        public String level(String factor) {
            return switch (factor) {
                case "material" -> material.name().toLowerCase(Locale.ROOT);
                case "footing" -> Integer.toString(footing);
                case "isolator" -> isolator ? "yes" : "no";
                case "soil" -> soil.name().toLowerCase(Locale.ROOT);
                default -> throw new IllegalArgumentException(factor);
            };
        }
    }

    /**
     * A plan as read. {@code strike} NaN where it is to come from the nearest plate boundary; {@code length} 0 for the
     * planner's own. {@code factors} maps each factor changed to its level (a {@link Material}, an Integer footing, a
     * Boolean isolator or a {@link Soil}), in plan order; {@code combined} likewise, empty for no combined house, which
     * stands at {@code combinedDistance}.
     */
    public record Plan(String name, double magnitude, double depthKm, String faultType, int epicentreX, int epicentreZ,
                       double strike, int length, List<Integer> distances, int side, int spacing, int shift, int repeats,
                       Variant reference, Map<String, Object> factors, Map<String, Object> combined,
                       int combinedDistance, long slotSeed, int maxSpread) {

        /** The same plan with its epicentre moved (a fault line moves with it: its bearing and length stay). */
        public Plan atEpicentre(int x, int z) {
            return at(x, z, side);
        }

        /** The same plan with its epicentre moved and its houses on the given side of the line. */
        public Plan at(int x, int z, int side) {
            return new Plan(name, magnitude, depthKm, faultType, x, z, strike, length, distances, side, spacing, shift,
                    repeats, reference, factors, combined, combinedDistance, slotSeed, maxSpread);
        }

        /** How many houses the plan builds. */
        public int houses() {
            return distances.size() * (1 + factors.size()) + (combined.isEmpty() ? 0 : 1);
        }
    }

    /** A plan that cannot be used: the message says which field and why. */
    public static final class PlanException extends Exception {
        public PlanException(String message) {
            super(message);
        }
    }

    /** A house of the plan: its name, the factor it changes and that factor's level, its distance and what it is. */
    public record HouseSpec(String name, String factor, String level, int distance, Variant variant) {}

    /**
     * A place laid out for a house (a slot): where its middle stands (a chunk's middle block), and how far along the
     * fault line from the epicentre that middle really is (after the move onto the chunk's middle). {@code spec} is the
     * house the slot has in the plan's own order; which house stands there in a repeat is {@link #assign}'s.
     */
    public record Site(HouseSpec spec, int x, int z, double along) {}

    /** A plan's name as a file name allows it: a letter, then letters, digits, - and _, up to 32 in all. */
    public static boolean goodName(String name) {
        return name != null && name.matches("[A-Za-z][A-Za-z0-9_-]{0,31}");
    }

    /**
     * The name of the plan's copy {@code findsite save} writes for a rank: the plan's name, cut to 26 characters so the
     * copy's name stays a good plan name, and {@code _site<rank>}.
     */
    public static String siteName(String plan, int rank) {
        String base = plan.length() > 26 ? plan.substring(0, 26) : plan;
        return base + "_site" + rank;
    }

    /** Reads a plan from its JSON text; {@code name} is the file's name without {@code .json}. */
    public static Plan parse(String name, String json) throws PlanException {
        JsonObject o;
        try {
            JsonElement e = JsonParser.parseString(json);
            if (!e.isJsonObject()) throw new PlanException("the plan must be a JSON object { ... }");
            o = e.getAsJsonObject();
        } catch (RuntimeException e) {
            throw new PlanException("not valid JSON: " + e.getMessage());
        }
        double magnitude = number(o, "magnitude", Double.NaN);
        if (!(magnitude >= 1.0 && magnitude <= 9.5)) throw new PlanException("magnitude must be between 1 and 9.5");
        double depth = number(o, "depth_km", 10.0);
        if (!(depth >= 0.5 && depth <= 700.0)) throw new PlanException("depth_km must be between 0.5 and 700");
        String fault = text(o, "fault_type", "").toLowerCase(Locale.ROOT);
        if (FixedQuake.fault(fault) == null) throw new PlanException("fault_type must be subduction, collision, rift or transform");

        int ex, ez, length;
        double strike;
        if (present(o, "fault_line")) {
            double[] line = numbers(o, "fault_line", 4);
            double dx = line[2] - line[0], dz = line[3] - line[1];
            if (Math.hypot(dx, dz) < 16) throw new PlanException("fault_line must be at least 16 blocks long");
            ex = (int) Math.round((line[0] + line[2]) / 2.0);
            ez = (int) Math.round((line[1] + line[3]) / 2.0);
            strike = RuptureLine.bearing(dx, dz);
            length = present(o, "length") ? (int) number(o, "length", 0) : (int) Math.round(Math.hypot(dx, dz));
        } else if (present(o, "epicentre")) {
            double[] at = numbers(o, "epicentre", 2);
            ex = (int) Math.round(at[0]);
            ez = (int) Math.round(at[1]);
            strike = present(o, "strike") ? number(o, "strike", Double.NaN) : Double.NaN;
            if (!Double.isNaN(strike) && !(strike >= 0 && strike <= 360)) throw new PlanException("strike must be between 0 and 360");
            length = (int) number(o, "length", 0);
        } else {
            throw new PlanException("give the quake's place: epicentre [x, z] or fault_line [x1, z1, x2, z2]");
        }
        if (length != 0 && (length < 16 || length > 100_000)) throw new PlanException("length must be 0 or 16 to 100000 blocks");
        if (Math.abs(ex) > 29_000_000 || Math.abs(ez) > 29_000_000) throw new PlanException("the epicentre is outside the world");

        List<Integer> distances = new ArrayList<>();
        if (present(o, "distances")) {
            JsonArray a = array(o, "distances");
            for (JsonElement e : a) distances.add((int) Math.round(asNumber(e, "distances")));
        } else {
            distances.addAll(List.of(300, 1000, 2000));
        }
        if (distances.isEmpty() || distances.size() > MOST_DISTANCES) {
            throw new PlanException("distances must hold 1 to " + MOST_DISTANCES + " numbers");
        }
        for (int i = 0; i < distances.size(); i++) {
            int d = distances.get(i);
            if (d < 32 || d > MOST_DISTANCE) throw new PlanException("each distance must be 32 to " + MOST_DISTANCE + " blocks");
            if (distances.indexOf(d) != i) throw new PlanException("distance " + d + " is given twice");
        }
        int side = (int) number(o, "side", 1);
        if (side != 1 && side != -1) throw new PlanException("side must be 1 or -1");
        int spacing = (int) number(o, "spacing", 48);
        if (spacing < 32 || spacing > 512) throw new PlanException("spacing must be 32 to 512 blocks");
        int shift = (int) number(o, "shift", 0);
        if (Math.abs(shift) > 10_000) throw new PlanException("shift must be within 10000 blocks");
        int repeats = (int) number(o, "repeats", 5);
        if (repeats < 1 || repeats > MOST_REPEATS) throw new PlanException("repeats must be 1 to " + MOST_REPEATS);
        double seedNumber = number(o, "slot_seed", DEFAULT_SLOT_SEED);
        if (seedNumber != Math.rint(seedNumber) || Math.abs(seedNumber) > 1e15) {
            throw new PlanException("slot_seed must be a whole number");
        }
        long slotSeed = (long) seedNumber;
        double spread = number(o, "max_spread", DEFAULT_SPREAD);
        if (spread != Math.rint(spread) || spread < 2 || spread > 20) throw new PlanException("max_spread must be a whole number 2 to 20");

        Variant reference = new Variant(Material.CONCRETE, 0, false, Soil.FIRM);
        if (present(o, "reference")) {
            JsonObject r = object(o, "reference");
            for (String f : FACTORS) if (present(r, f)) reference = reference.with(f, level(r, f, "reference"));
        }
        Map<String, Object> factors = new LinkedHashMap<>();
        if (present(o, "factors")) {
            JsonObject f = object(o, "factors");
            for (String k : f.keySet()) {
                if (!FACTORS.contains(k)) throw new PlanException("factors: unknown factor " + k + " (material, footing, isolator, soil)");
            }
            for (String k : FACTORS) {
                if (!present(f, k)) continue;
                Object level = level(f, k, "factors");
                if (reference.with(k, level).equals(reference)) {
                    throw new PlanException("factors: " + k + " is the same as in the reference house");
                }
                factors.put(k, level);
            }
        } else {
            factors.put("material", Material.WOOD);
            factors.put("footing", 8);
            factors.put("isolator", true);
            factors.put("soil", Soil.LIQUEFIABLE);
        }
        Map<String, Object> combined = new LinkedHashMap<>();
        int combinedDistance = distances.stream().min(Integer::compare).orElse(0);
        if (!present(o, "combined") && !o.has("combined")) {
            combined.put("material", Material.WOOD);
            combined.put("soil", Soil.LIQUEFIABLE);
        } else if (present(o, "combined")) {
            JsonObject c = object(o, "combined");
            for (String k : c.keySet()) {
                if (!FACTORS.contains(k) && !k.equals("distance")) {
                    throw new PlanException("combined: unknown field " + k + " (material, footing, isolator, soil, distance)");
                }
            }
            for (String k : FACTORS) if (present(c, k)) combined.put(k, level(c, k, "combined"));
            if (present(c, "distance")) combinedDistance = (int) Math.round(number(c, "distance", combinedDistance));
            if (!distances.contains(combinedDistance)) throw new PlanException("combined: distance must be one of the distances");
            Variant v = reference;
            for (Map.Entry<String, Object> e : combined.entrySet()) v = v.with(e.getKey(), e.getValue());
            int changed = 0;
            for (String k : FACTORS) if (!v.level(k).equals(reference.level(k))) changed++;
            if (changed < 2) throw new PlanException("combined: change at least two factors from the reference house");
        }
        Plan plan = new Plan(name, magnitude, depth, fault, ex, ez, strike, length, List.copyOf(distances), side, spacing,
                shift, repeats, reference, factors, combined, combinedDistance, slotSeed, (int) spread);
        if (plan.houses() > MOST_HOUSES) throw new PlanException("too many houses (" + plan.houses() + "); at most " + MOST_HOUSES);
        return plan;
    }

    /** The houses of a plan, distance by distance: the reference, the single-factor houses, then the combined one. */
    public static List<HouseSpec> houses(Plan plan) {
        List<HouseSpec> out = new ArrayList<>();
        for (int d : plan.distances()) {
            out.add(new HouseSpec("d" + d + "_ref", REFERENCE, REFERENCE, d, plan.reference()));
            for (Map.Entry<String, Object> e : plan.factors().entrySet()) {
                Variant v = plan.reference().with(e.getKey(), e.getValue());
                out.add(new HouseSpec("d" + d + "_" + e.getKey(), e.getKey(), v.level(e.getKey()), d, v));
            }
            if (!plan.combined().isEmpty() && d == plan.combinedDistance()) {
                Variant v = plan.reference();
                for (Map.Entry<String, Object> e : plan.combined().entrySet()) v = v.with(e.getKey(), e.getValue());
                StringBuilder level = new StringBuilder();
                for (String k : FACTORS) {
                    if (v.level(k).equals(plan.reference().level(k))) continue;
                    if (level.length() > 0) level.append('+');
                    level.append(k.equals("footing") ? "footing" + v.footing() : k.equals("isolator")
                            ? (v.isolator() ? "isolator" : "no_isolator") : v.level(k));
                }
                out.add(new HouseSpec("d" + d + "_combined", COMBINED, level.toString(), d, v));
            }
        }
        return out;
    }

    /**
     * Lays the houses out for a strike (degrees, as {@link RuptureLine}): the houses of each distance in a row along the
     * fault line at that distance from it, on the plan's side, {@code spacing} apart and centred on the epicentre (moved
     * by {@code shift}). Each middle is then put on the middle block of its chunk, as the shaking reads a chunk's ground
     * there; a house whose chunk would lie next to another's (or be the same) is moved on along the line a chunk at a
     * time, so every house has a chunk of its own and the chunks round it free of other houses. Pure.
     */
    public static List<Site> layout(Plan plan, double strike) {
        double[] along = RuptureLine.direction(strike);
        double[] across = RuptureLine.direction(strike + 90.0 * plan.side());
        List<HouseSpec> specs = houses(plan);
        List<Site> out = new ArrayList<>();
        List<long[]> taken = new ArrayList<>();
        int i = 0;
        while (i < specs.size()) {
            int d = specs.get(i).distance();
            int j = i;
            while (j < specs.size() && specs.get(j).distance() == d) j++;
            int n = j - i;
            for (int k = 0; k < n; k++) {
                double t = plan.shift() + (k - (n - 1) / 2.0) * plan.spacing();
                int tries = 0;
                while (true) {
                    double x = plan.epicentreX() + across[0] * d + along[0] * t;
                    double z = plan.epicentreZ() + across[1] * d + along[1] * t;
                    int cx = (int) Math.floor(x / 16.0), cz = (int) Math.floor(z / 16.0);
                    boolean free = true;
                    for (long[] c : taken) {
                        if (Math.max(Math.abs(c[0] - cx), Math.abs(c[1] - cz)) < 2) {
                            free = false;
                            break;
                        }
                    }
                    if (free || ++tries > 64) {
                        taken.add(new long[]{cx, cz});
                        int mx = cx * 16 + 8, mz = cz * 16 + 8;
                        // How far along the line the middle really stands, after the moves.
                        double real = (mx - plan.epicentreX()) * along[0] + (mz - plan.epicentreZ()) * along[1];
                        out.add(new Site(specs.get(i + k), mx, mz, real));
                        break;
                    }
                    t += 16.0;
                }
            }
            i = j;
        }
        return out;
    }

    // === Which house stands in which slot ===================================

    /**
     * The seed of one repeat's order: the plan's slot seed, the world's seed and the repeat, mixed (SplitMix64), so
     * that the order differs from repeat to repeat and from world to world, and the same three give the same order.
     */
    public static long repeatSeed(long planSeed, long worldSeed, int repeat) {
        long z = planSeed * 0x9E3779B97F4A7C15L + worldSeed;
        z = mix(z) + repeat * 0xBF58476D1CE4E5B9L;
        return mix(z) & 0x7FFFFFFFFFFFL;
    }

    private static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /**
     * Which house of the plan stands in each slot in a repeat: within each distance the houses of that distance are
     * shuffled over its slots (Fisher-Yates with {@link java.util.Random} of the seed, one draw after another, distance
     * by distance). The list is in slot order, one house a slot. Pure.
     */
    public static List<HouseSpec> assign(List<Site> slots, long seed) {
        java.util.Random random = new java.util.Random(seed);
        List<HouseSpec> out = new ArrayList<>(slots.size());
        int i = 0;
        while (i < slots.size()) {
            int d = slots.get(i).spec().distance();
            int j = i;
            while (j < slots.size() && slots.get(j).spec().distance() == d) j++;
            List<HouseSpec> group = new ArrayList<>();
            for (int k = i; k < j; k++) group.add(slots.get(k).spec());
            for (int k = group.size() - 1; k > 0; k--) {
                int r = random.nextInt(k + 1);
                HouseSpec t = group.get(k);
                group.set(k, group.get(r));
                group.set(r, t);
            }
            out.addAll(group);
            i = j;
        }
        return out;
    }

    // === Reading the JSON ===================================================

    private static boolean present(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull();
    }

    private static double asNumber(JsonElement e, String key) throws PlanException {
        try {
            if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) return e.getAsDouble();
        } catch (RuntimeException ignored) {
            // falls through to the message
        }
        throw new PlanException(key + " must be a number");
    }

    private static double number(JsonObject o, String key, double fallback) throws PlanException {
        if (!present(o, key)) {
            if (Double.isNaN(fallback) && !key.equals("strike")) throw new PlanException(key + " is missing");
            return fallback;
        }
        return asNumber(o.get(key), key);
    }

    private static String text(JsonObject o, String key, String fallback) throws PlanException {
        if (!present(o, key)) return fallback;
        JsonElement e = o.get(key);
        if (!e.isJsonPrimitive()) throw new PlanException(key + " must be a word in quotes");
        return e.getAsString();
    }

    private static JsonArray array(JsonObject o, String key) throws PlanException {
        JsonElement e = o.get(key);
        if (!e.isJsonArray()) throw new PlanException(key + " must be a list [ ... ]");
        return e.getAsJsonArray();
    }

    private static JsonObject object(JsonObject o, String key) throws PlanException {
        JsonElement e = o.get(key);
        if (!e.isJsonObject()) throw new PlanException(key + " must be an object { ... }");
        return e.getAsJsonObject();
    }

    private static double[] numbers(JsonObject o, String key, int count) throws PlanException {
        JsonArray a = array(o, key);
        if (a.size() != count) throw new PlanException(key + " must hold " + count + " numbers");
        double[] out = new double[count];
        for (int i = 0; i < count; i++) out[i] = asNumber(a.get(i), key);
        return out;
    }

    /** A factor's level as written in the plan: a Material, an Integer, a Boolean or a Soil. */
    private static Object level(JsonObject o, String factor, String where) throws PlanException {
        JsonElement e = o.get(factor);
        String at = where + ": " + factor;
        switch (factor) {
            case "material" -> {
                String s = e.isJsonPrimitive() ? e.getAsString().toLowerCase(Locale.ROOT) : "";
                if (s.equals("concrete")) return Material.CONCRETE;
                if (s.equals("wood")) return Material.WOOD;
                throw new PlanException(at + " must be \"concrete\" or \"wood\"");
            }
            case "footing" -> {
                double d = asNumber(e, at);
                if (d != Math.rint(d) || d < 0 || d > MOST_FOOTING) throw new PlanException(at + " must be a whole number 0 to " + MOST_FOOTING);
                return (int) d;
            }
            case "isolator" -> {
                if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean()) return e.getAsBoolean();
                throw new PlanException(at + " must be true or false");
            }
            case "soil" -> {
                String s = e.isJsonPrimitive() ? e.getAsString().toLowerCase(Locale.ROOT) : "";
                if (s.equals("firm")) return Soil.FIRM;
                if (s.equals("liquefiable")) return Soil.LIQUEFIABLE;
                throw new PlanException(at + " must be \"firm\" or \"liquefiable\"");
            }
            default -> throw new PlanException(at + ": unknown factor");
        }
    }

    /** The example plan written into the plans folder for the student to copy (seed 12345, Relief: a collision boundary). */
    public static final String EXAMPLE = String.join("\n",
            "{",
            "  \"note\": \"Example plan. Copy this file, change the numbers, run it with /geology experiment run <file name without .json>.\",",
            "  \"magnitude\": 7.0,",
            "  \"depth_km\": 10,",
            "  \"fault_type\": \"collision\",",
            "  \"epicentre\": [1640, 590],",
            "  \"note_strike\": \"Leave strike out to take the nearest plate boundary's, or give fault_line [x1, z1, x2, z2] instead of epicentre.\",",
            "  \"distances\": [300, 1000, 2000],",
            "  \"side\": 1,",
            "  \"spacing\": 48,",
            "  \"shift\": 0,",
            "  \"repeats\": 5,",
            "  \"slot_seed\": 377,",
            "  \"max_spread\": 6,",
            "  \"reference\": {\"material\": \"concrete\", \"footing\": 0, \"isolator\": false, \"soil\": \"firm\"},",
            "  \"factors\": {\"material\": \"wood\", \"footing\": 8, \"isolator\": true, \"soil\": \"liquefiable\"},",
            "  \"combined\": {\"material\": \"wood\", \"soil\": \"liquefiable\", \"distance\": 300}",
            "}",
            "");
}
