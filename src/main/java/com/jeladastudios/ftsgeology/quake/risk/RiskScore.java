// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake.risk;

import com.jeladastudios.ftsgeology.quake.Topography;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A settlement risk score, 0 to 100, for a place or a house: the formula a student wrote for his science project, which
 * this class only applies. The formula and its numbers are his; every constant comes in through {@link Params}, filled
 * from the server config ({@code risk} section), so he can change them without touching the code.
 *
 * <pre>
 *   Risk = 100 * (a*F + b*V + c*L) * M * T * I * H * G    a + b + c = 1
 *   F = faultTop / (d_fault + faultOffset)^2          the nearest fault (plate boundary), blocks
 *   V = min(1, sum of P_i * volcanoTop / sqrt(d_i + volcanoOffset))
 *                                                     every volcano whose largest eruption reaches the place, d_i its
 *                                                     distance in blocks and P_i its power; with none reaching, the
 *                                                     ash-fall floor (see VolcanoMode for the other two ways)
 *   L = max(0, 1 - ((s - 0.6) / 0.6)^2)               s the ground: rock 0, dry soil 0.3, sand 0.6, saturated sand 1
 *   M = 1 / D                                         D the building's strength, 1 (weakest) to 10
 *   T = 1 / (1 + h / 10)                              h the footing depth, blocks
 *   I = 1 without isolators; with them 0.1, or 0.7 within 10 blocks of the fault
 *   H = 1 + height / heightScale                      the building's height, blocks; 1 for a bare place
 *   G = 1 + clamp(relief - 2, 0, 10) / topographyScale  the ground over the ground round it, blocks; off by default
 * </pre>
 *
 * <p>H is not the student's: it is a proposal for him (taller buildings sway more and fall further), on by default
 * with {@code heightScale} 20 (a five-block house 1.25), off with {@code heightScale} 0.</p>
 *
 * <p>G is not the student's either: it is a second proposal, for him to take or leave, and off until he does
 * ({@code topographyScale} 0). Hilltops and ridge crests are shaken harder than flat ground and valleys (the game's own
 * shaking counts it, see {@code quake.Topography}); the relief is a place's ground over the mean of the ground in two
 * rings 16 and 32 blocks round it, so a hollow has G 1. G has the same shape as the game's shaking: up to
 * {@code Topography.FLAT} (2) blocks over its rings a place counts as flat and has G 1; from there G grows in a straight
 * line, and it stops growing at {@code Topography.FULL} (12) blocks, where the shaking's increase stops too. So the most
 * G can be is 1 + 10 / {@code topographyScale}: with {@code topographyScale} 10 a crest 12 blocks over its surroundings
 * or more has G 2, and one 7 blocks over 1.5; with 20 they have 1.5 and 1.25. The numbers 2 and 10 in the formula above
 * are read from {@code Topography}, so G and the shaking keep one shape if they are ever changed.</p>
 *
 * <p>The student wrote F = 100 / (d + 10)^2 and V = 10 / sqrt(d + 100); the defaults ({@link Params#DEFAULT}) now
 * stretch both so that scores spread over 0 to 100 at the distances houses are built at: F = 4 000 000 / (d + 2000)^2
 * is 1 on the boundary and a quarter 2000 blocks off, V = 20 / sqrt(d + 400) is 1 at the vent. The other numbers
 * written above are the defaults; each one of them is a parameter. Weights that
 * do not add up to one are scaled so they do (two halves and a whole become a quarter, a quarter and a half); weights
 * that add up to nothing count as a third each. Inputs out of their range are brought into it: a distance below zero is
 * zero, D is held between 1 and 10, a footing below zero is none. The score is held between 0 and 100.</p>
 *
 * <p><b>The volcano term</b> is worked out one of three ways ({@link VolcanoMode}): the sum over every volcano whose
 * largest eruption reaches the place, each weighted by its power (the default); the strongest of those alone; or, as
 * the student first wrote it, the nearest of those alone, unweighted. With none reaching, V is the ash floor; in the
 * first two ways it never drops below the floor either. The power of a volcano is the game side's to measure
 * ({@code quake.RiskReader}); 1 is an ordinary large one.</p>
 *
 * <p>Pure: no game classes. The game's side, where the inputs are measured, is {@code quake.RiskReader}.</p>
 */
public final class RiskScore {

    private RiskScore() {}

    /**
     * The ground under a place: the formula's four kinds, and wet soil, the soil the game liquefies (dirt or grass
     * beside water); the value of s for each is a parameter.
     */
    public enum Ground { ROCK, SOIL, WET_SOIL, SAND, SATURATED_SAND }

    /**
     * How the volcanoes that reach a place make V.
     * <ul>
     *   <li>{@link #SUM}: every one of them counts, by its power: {@code V = min(1, sum P_i * top / sqrt(d_i + offset))}.</li>
     *   <li>{@link #STRONGEST}: only the one whose {@code P_i * top / sqrt(d_i + offset)} is largest, capped at 1.</li>
     *   <li>{@link #NEAREST_COVERING}: only the nearest of them, its power left out: {@code top / sqrt(d + offset)}.</li>
     * </ul>
     */
    public enum VolcanoMode { SUM, STRONGEST, NEAREST_COVERING }

    /**
     * A volcano as the formula sees it: its distance from the place, blocks; how far its largest eruption reaches,
     * blocks (NaN where not known: then it is taken to reach); its power, 1 an ordinary large volcano (NaN counts as 1).
     */
    public record Volcano(double distance, double reach, double power) {

        /** Whether its largest eruption reaches a place this far off. */
        public boolean covers() {
            return !Double.isNaN(distance) && (Double.isNaN(reach) || Math.max(0.0, distance) <= reach);
        }

        /** Its power, 1 where not known. */
        public double weight() {
            return Double.isNaN(power) ? 1.0 : Math.max(0.0, power);
        }
    }

    /**
     * The formula's constants.
     *
     * @param a                   the weight of the fault term
     * @param b                   the weight of the volcano term
     * @param c                   the weight of the ground term
     * @param faultTop            F's numerator (100)
     * @param faultOffset         what is added to the fault distance before it is squared (10)
     * @param volcanoTop          V's numerator (10)
     * @param volcanoOffset       what is added to the volcano distance under the root (100)
     * @param ashFloor            V past the volcano's reach, and with no volcano known: ash fall, never zero
     * @param soilPeak            the s at which L is highest (0.6)
     * @param soilWidth           how far from the peak L falls to zero (0.6)
     * @param footingScale        the footing depth at which T is a half (10)
     * @param isolatorFar         I with isolators further than {@code isolatorNearFault} from the fault (0.1)
     * @param isolatorNear        I with isolators that near the fault or nearer (0.7)
     * @param isolatorNearFault   the distance from the fault, blocks, within which {@code isolatorNear} holds (10)
     * @param volcanoMode         how the volcanoes that reach the place make V
     * @param heightScale         the building height, blocks, at which H is 2; 0 or less leaves H out (H = 1)
     * @param topographyScale     the relief past the flat band, blocks, at which G would be 2 (it stops at
     *                            {@code Topography.FULL - Topography.FLAT}); 0 or less leaves G out (G = 1)
     */
    public record Params(double a, double b, double c, double faultTop, double faultOffset, double volcanoTop,
                         double volcanoOffset, double ashFloor, double soilPeak, double soilWidth, double footingScale,
                         double isolatorFar, double isolatorNear, double isolatorNearFault, VolcanoMode volcanoMode,
                         double heightScale, double topographyScale) {

        /** The constants with no topography term (G = 1). */
        public Params(double a, double b, double c, double faultTop, double faultOffset, double volcanoTop,
                      double volcanoOffset, double ashFloor, double soilPeak, double soilWidth, double footingScale,
                      double isolatorFar, double isolatorNear, double isolatorNearFault, VolcanoMode volcanoMode,
                      double heightScale) {
            this(a, b, c, faultTop, faultOffset, volcanoTop, volcanoOffset, ashFloor, soilPeak, soilWidth, footingScale,
                    isolatorFar, isolatorNear, isolatorNearFault, volcanoMode, heightScale, 0.0);
        }

        /**
         * The constants of the student's formula as he wrote it: the nearest volcano that reaches, its power left out,
         * and no height or topography term.
         */
        public Params(double a, double b, double c, double faultTop, double faultOffset, double volcanoTop,
                      double volcanoOffset, double ashFloor, double soilPeak, double soilWidth, double footingScale,
                      double isolatorFar, double isolatorNear, double isolatorNearFault) {
            this(a, b, c, faultTop, faultOffset, volcanoTop, volcanoOffset, ashFloor, soilPeak, soilWidth, footingScale,
                    isolatorFar, isolatorNear, isolatorNearFault, VolcanoMode.NEAREST_COVERING, 0.0);
        }

        /**
         * The defaults: the student's formula with F and V stretched to spread the score over 0 to 100 (F 1 on the
         * boundary and a quarter 2000 blocks off, V 1 at the vent), and an ash floor of 0.05.
         */
        public static final Params DEFAULT = new Params(1.0 / 3, 1.0 / 3, 1.0 / 3, 4_000_000, 2000, 20, 400, 0.05, 0.6,
                0.6, 10, 0.1, 0.7, 10, VolcanoMode.SUM, 20, 0);
    }

    /**
     * What is measured at a place.
     *
     * @param faultDistance    to the nearest fault, blocks
     * @param volcanoes        the volcanoes known round the place, those that do not reach it too (they count for
     *                         nothing but are told); empty when none is known
     * @param soil             s, 0 to 1
     * @param durability       D, 1 to 10
     * @param footing          h, blocks
     * @param isolator         whether the building stands on seismic isolators
     * @param height           the building's height, blocks; 0 for a bare place
     * @param relief           the ground over the mean of the ground round it, blocks; NaN where not known
     */
    public record Inputs(double faultDistance, List<Volcano> volcanoes, double soil, double durability, double footing,
                         boolean isolator, double height, double relief) {

        public Inputs {
            volcanoes = List.copyOf(volcanoes);
        }

        /** The inputs with the relief not known. */
        public Inputs(double faultDistance, List<Volcano> volcanoes, double soil, double durability, double footing,
                      boolean isolator, double height) {
            this(faultDistance, volcanoes, soil, durability, footing, isolator, height, Double.NaN);
        }

        /** The inputs of no height. */
        public Inputs(double faultDistance, List<Volcano> volcanoes, double soil, double durability, double footing,
                      boolean isolator) {
            this(faultDistance, volcanoes, soil, durability, footing, isolator, 0.0);
        }

        /**
         * The inputs with one volcano of power 1 at {@code volcanoDistance} reaching {@code volcanoReach} (none for a
         * NaN distance).
         */
        public Inputs(double faultDistance, double volcanoDistance, double volcanoReach, double soil, double durability,
                      double footing, boolean isolator) {
            this(faultDistance, Double.isNaN(volcanoDistance) ? List.of()
                    : List.of(new Volcano(volcanoDistance, volcanoReach, 1.0)), soil, durability, footing, isolator);
        }

        public Inputs withFault(double d) {
            return new Inputs(d, volcanoes, soil, durability, footing, isolator, height, relief);
        }

        public Inputs withVolcanoes(List<Volcano> v) {
            return new Inputs(faultDistance, v, soil, durability, footing, isolator, height, relief);
        }

        public Inputs withSoil(double s) {
            return new Inputs(faultDistance, volcanoes, s, durability, footing, isolator, height, relief);
        }

        public Inputs withDurability(double d) {
            return new Inputs(faultDistance, volcanoes, soil, d, footing, isolator, height, relief);
        }

        public Inputs withFooting(double h) {
            return new Inputs(faultDistance, volcanoes, soil, durability, h, isolator, height, relief);
        }

        public Inputs withIsolator(boolean on) {
            return new Inputs(faultDistance, volcanoes, soil, durability, footing, on, height, relief);
        }

        public Inputs withHeight(double h) {
            return new Inputs(faultDistance, volcanoes, soil, durability, footing, isolator, h, relief);
        }

        public Inputs withRelief(double r) {
            return new Inputs(faultDistance, volcanoes, soil, durability, footing, isolator, height, r);
        }

        /** How many of the volcanoes reach the place. */
        public int covering() {
            int n = 0;
            for (Volcano v : volcanoes) if (v.covers()) n++;
            return n;
        }
    }

    /**
     * Each term, the weights as used (scaled to add up to one), and the score; with how many volcanoes went into V
     * ({@code volcanoCount}) and which of {@link Inputs#volcanoes} is the one to name ({@code volcano}: the strongest
     * of those that reach the place, the nearest of them for {@link VolcanoMode#NEAREST_COVERING}, the nearest of all
     * where none reaches it; -1 where none is known).
     */
    public record Result(double f, double v, double l, double m, double t, double i, double h, double g, double a,
                         double b, double c, double score, int volcanoCount, int volcano) {}

    /** V and the volcanoes behind it: how many went into it, and which one to name (see {@link Result}). */
    public record VolcanoTerm(double v, int count, int named) {}

    /** F: the fault term; 0 for an unknown distance (NaN). */
    public static double fault(double distance, Params p) {
        if (Double.isNaN(distance)) return 0.0;
        double d = Math.max(0.0, distance) + p.faultOffset();
        return d <= 1.0 ? p.faultTop() : p.faultTop() / (d * d);
    }

    /**
     * V: the volcano term. Within the reach of the volcano's largest eruption, {@code volcanoTop / sqrt(d +
     * volcanoOffset)}; past it the ash floor, and the floor too with no volcano known (a NaN distance). An unknown
     * reach (NaN) counts as reaching.
     */
    public static double volcano(double distance, double reach, Params p) {
        if (Double.isNaN(distance)) return p.ashFloor();
        double d = Math.max(0.0, distance);
        if (!Double.isNaN(reach) && d > reach) return p.ashFloor();
        double under = d + p.volcanoOffset();
        return under <= 0 ? p.ashFloor() : p.volcanoTop() / Math.sqrt(under);
    }

    /** One volcano's share of V before its power: {@code volcanoTop / sqrt(d + volcanoOffset)}, 0 where that is no number. */
    public static double volcanoShare(double distance, Params p) {
        double under = Math.max(0.0, distance) + p.volcanoOffset();
        return under <= 0 ? 0.0 : p.volcanoTop() / Math.sqrt(under);
    }

    /** V from all the volcanoes known round a place, the way {@code p.volcanoMode()} says (see {@link VolcanoMode}). */
    public static VolcanoTerm volcanoes(List<Volcano> volcanoes, Params p) {
        int nearestAll = -1, nearestCovering = -1, strongest = -1, covering = 0;
        double sum = 0.0, most = -1.0;
        for (int k = 0; k < volcanoes.size(); k++) {
            Volcano vk = volcanoes.get(k);
            if (Double.isNaN(vk.distance())) continue;
            if (nearestAll < 0 || vk.distance() < volcanoes.get(nearestAll).distance()) nearestAll = k;
            if (!vk.covers()) continue;
            covering++;
            if (nearestCovering < 0 || vk.distance() < volcanoes.get(nearestCovering).distance()) nearestCovering = k;
            double share = vk.weight() * volcanoShare(vk.distance(), p);
            sum += share;
            if (share > most) {
                most = share;
                strongest = k;
            }
        }
        if (covering == 0) return new VolcanoTerm(p.ashFloor(), 0, nearestAll);
        VolcanoMode mode = p.volcanoMode() == null ? VolcanoMode.SUM : p.volcanoMode();
        return switch (mode) {
            case NEAREST_COVERING -> {
                Volcano n = volcanoes.get(nearestCovering);
                yield new VolcanoTerm(volcano(n.distance(), n.reach(), p), 1, nearestCovering);
            }
            case STRONGEST -> new VolcanoTerm(Math.max(p.ashFloor(), Math.min(1.0, most)), 1, strongest);
            case SUM -> new VolcanoTerm(Math.max(p.ashFloor(), Math.min(1.0, sum)), covering, strongest);
        };
    }

    /**
     * The volcanoes as a place this far from each would have them out of reach: every one that reaches it moved to just
     * past its reach. For the advice to build outside them all.
     */
    public static List<Volcano> outOfReach(List<Volcano> volcanoes) {
        List<Volcano> out = new ArrayList<>(volcanoes.size());
        for (Volcano v : volcanoes) {
            out.add(v.covers() && !Double.isNaN(v.reach()) ? new Volcano(Math.floor(v.reach()) + 1.0, v.reach(), v.power()) : v);
        }
        return out;
    }

    /** L: the ground term, highest at {@code soilPeak}, never below zero; 0 for unknown ground (NaN). */
    public static double ground(double s, Params p) {
        if (Double.isNaN(s)) return 0.0;
        if (p.soilWidth() <= 0) return s == p.soilPeak() ? 1.0 : 0.0;
        double k = (s - p.soilPeak()) / p.soilWidth();
        return Math.max(0.0, 1.0 - k * k);
    }

    /** M: one over D, D held between 1 and 10. */
    public static double material(double durability) {
        double d = Double.isNaN(durability) ? 1.0 : Math.max(1.0, Math.min(10.0, durability));
        return 1.0 / d;
    }

    /** T: the footing term, 1 with no footing. */
    public static double footing(double h, Params p) {
        double depth = Double.isNaN(h) ? 0.0 : Math.max(0.0, h);
        return p.footingScale() <= 0 ? 1.0 : 1.0 / (1.0 + depth / p.footingScale());
    }

    /** I: 1 without isolators; with them the far value, or the near value within {@code isolatorNearFault} of the fault. */
    public static double isolator(boolean isolator, double faultDistance, Params p) {
        if (!isolator) return 1.0;
        return faultDistance <= p.isolatorNearFault() ? p.isolatorNear() : p.isolatorFar();
    }

    /** H: the height term, {@code 1 + height / heightScale}; 1 with no height, or with the scale 0 or less (off). */
    public static double height(double height, Params p) {
        if (!(p.heightScale() > 0) || Double.isNaN(height)) return 1.0;
        return 1.0 + Math.max(0.0, height) / p.heightScale();
    }

    /**
     * G: the topography term, {@code 1 + clamp(relief - FLAT, 0, FULL - FLAT) / topographyScale} with {@code FLAT}
     * and {@code FULL} those of {@link Topography}, the shape of the game's own hilltop shaking
     * ({@link Topography#mercalliIncrease}); 1 on flat ground (up to {@code FLAT} blocks over the ring), in a hollow, for
     * an unknown relief (NaN), or with the scale 0 or less (off).
     */
    public static double topography(double relief, Params p) {
        if (!(p.topographyScale() > 0) || Double.isNaN(relief)) return 1.0;
        double past = Math.max(0.0, Math.min(Topography.FULL - Topography.FLAT, relief - Topography.FLAT));
        return 1.0 + past / p.topographyScale();
    }

    /** The weights scaled to add up to one; a third each when they add up to nothing or less. Negative ones count as 0. */
    public static double[] weights(Params p) {
        double a = Math.max(0.0, p.a()), b = Math.max(0.0, p.b()), c = Math.max(0.0, p.c());
        double sum = a + b + c;
        if (!(sum > 0)) return new double[]{1.0 / 3, 1.0 / 3, 1.0 / 3};
        return new double[]{a / sum, b / sum, c / sum};
    }

    /** The score and its terms. */
    public static Result score(Inputs in, Params p) {
        double[] w = weights(p);
        double f = fault(in.faultDistance(), p);
        VolcanoTerm vt = volcanoes(in.volcanoes(), p);
        double v = vt.v();
        double l = ground(in.soil(), p);
        double m = material(in.durability());
        double t = footing(in.footing(), p);
        double i = isolator(in.isolator(), in.faultDistance(), p);
        double h = height(in.height(), p);
        double g = topography(in.relief(), p);
        double raw = 100.0 * (w[0] * f + w[1] * v + w[2] * l) * m * t * i * h * g;
        double score = Double.isNaN(raw) ? 0.0 : Math.max(0.0, Math.min(100.0, raw));
        return new Result(f, v, l, m, t, i, h, g, w[0], w[1], w[2], score, vt.count(), vt.named());
    }

    /**
     * How far a volcano's largest eruption reaches, blocks: the farthest of its bombs, its pyroclastic flows (0 for a
     * volcano that sends none) and its lava. Ash goes further and is the floor of V, not part of the reach.
     */
    public static double largestReach(double bombs, double flows, double lava) {
        return Math.max(0.0, Math.max(bombs, Math.max(flows, lava)));
    }

    /**
     * D for a building class out of a table of {@code CLASS=D} entries ({@code "C=7"}), the class's name in any case;
     * {@code fallback} where the class is not in the table with a number. An entry without a number is passed over.
     */
    public static double durability(String fabric, List<? extends String> table, double fallback) {
        if (fabric == null || fabric.isEmpty()) return fallback;
        for (String e : table) {
            int eq = e.indexOf('=');
            if (eq <= 0) continue;
            if (!e.substring(0, eq).trim().equalsIgnoreCase(fabric.trim())) continue;
            try {
                return Double.parseDouble(e.substring(eq + 1).trim());
            } catch (NumberFormatException ex) {
                // Passed over: a later entry for the class may still hold a number.
            }
        }
        return fallback;
    }

    /**
     * The default D table: the mod's building classes, weakest to strongest (see {@code Structural.standsTo}), spread
     * so that M runs from 1 down to a tenth.
     */
    public static final List<String> DURABILITY_DEFAULT = List.of(
            "LOOSE=1", "FRAIL=1.2", "A=1.5", "B=2", "C=3", "RESISTANT=4", "D=4", "E=6", "F=10");

    /** The ground kind's name as written in the experiment file. */
    public static String name(Ground g) {
        return g == null ? "" : g.name().toLowerCase(Locale.ROOT);
    }

    /** A ground kind by the name the experiment file writes it with ({@link #name}); null for none of them. */
    public static Ground ground(String name) {
        if (name == null || name.isEmpty()) return null;
        try {
            return Ground.valueOf(name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Whether a kind of ground is wetter or looser than dry soil: wet soil, sand and soaked sand. For these a reading
     * shows beside its score what the same building would score on dry soil, so the ground's part can be seen apart
     * from the rest (the damage itself shows it only under shaking, where the game liquefies such ground).
     */
    public static boolean softerThanSoil(Ground g) {
        return g == Ground.WET_SOIL || g == Ground.SAND || g == Ground.SATURATED_SAND;
    }

    /** The score of the same inputs on dry soil, {@code s = drySoil}: only the ground term changes. */
    public static Result onDrySoil(Inputs in, Params p, double drySoil) {
        return score(in.withSoil(drySoil), p);
    }
}
