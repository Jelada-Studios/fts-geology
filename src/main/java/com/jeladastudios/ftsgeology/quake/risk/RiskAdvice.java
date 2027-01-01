// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake.risk;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * What would lower a risk score ({@link RiskScore}): the few changes, out of a short list of plain ones, that bring the
 * score down the most, for the lines under {@code /geology risk}. Each change is tried on its own: the inputs are
 * changed as the change would change them, the score worked out again with the same constants, and the changes kept
 * that take off the most.
 *
 * <ul>
 *   <li>{@link Kind#FOOTING}: a deeper footing, down to the depth past which the mod's own shaking gains nothing
 *   ({@code Structural.FOOTING_MOST}, eight blocks). The formula would go on falling past it; the game does not, so the
 *   advice stops there.</li>
 *   <li>{@link Kind#MATERIAL}: the next stronger building class in the config's D table.</li>
 *   <li>{@link Kind#ISOLATOR}: seismic isolators under the house, where it has none.</li>
 *   <li>{@link Kind#HEIGHT}: a lower house, half as tall, where the height term is on and the house is taller than
 *   one block.</li>
 *   <li>{@link Kind#FAULT}: building further from the plate boundary, so far that F is ten times smaller.</li>
 *   <li>{@link Kind#VOLCANO}: building just outside the reach of the largest eruption of every volcano that reaches the
 *   place, where V falls to the ash floor.</li>
 *   <li>{@link Kind#GROUND}: building on firmer ground, the kind of ground whose L is the lowest.</li>
 * </ul>
 *
 * <p>The first four are for a building only: a bare place has none to change. A change is kept when it takes off at
 * least {@link #WORTH} of the score, so a line never promises what would hardly show; where none does, there is no
 * advice. At most {@code most} are given, the largest first; two that take off the same come in the order of
 * {@link Kind}.</p>
 *
 * <p>Pure: no game classes.</p>
 */
public final class RiskAdvice {

    private RiskAdvice() {}

    /** The changes advice is chosen from, in the order two that take off the same are given. */
    public enum Kind { FOOTING, MATERIAL, ISOLATOR, HEIGHT, FAULT, VOLCANO, GROUND }

    /** The share of the score a change has to take off to be worth a line. */
    public static final double WORTH = 0.05;
    /** How many times smaller F is made by the change of place in {@link Kind#FAULT}. */
    public static final double FAULT_STEP = 10.0;

    /**
     * What the changes may change to, worked out by the caller from the game and the config.
     *
     * @param building     whether there is a building, so footing, material and isolators can be changed
     * @param footingMost  the footing depth past which the game's shaking gains nothing, blocks
     * @param strongerD    D of the next stronger building class; NaN where there is none
     * @param firmerSoil   s of the ground kind with the lowest L, where it is lower than now; NaN where there is none
     */
    public record Choices(boolean building, double footingMost, double strongerD, double firmerSoil) {}

    /**
     * A change and what it would do: the inputs as they would be, the score then, and how much it takes off.
     */
    public record Option(Kind kind, RiskScore.Inputs changed, double score, double gain) {}

    /** The changes worth a line, the largest first, at most {@code most}. */
    public static List<Option> choose(RiskScore.Inputs in, RiskScore.Params p, Choices c, int most) {
        double now = RiskScore.score(in, p).score();
        List<Option> all = new ArrayList<>();
        if (!(now > 0) || most <= 0) return all;
        for (Kind k : Kind.values()) {
            RiskScore.Inputs changed = change(k, in, p, c);
            if (changed == null) continue;
            double then = RiskScore.score(changed, p).score();
            double gain = now - then;
            if (gain > 0) all.add(new Option(k, changed, then, gain));
        }
        // Stable, so two of one gain keep the order of Kind.
        all.sort(Comparator.comparingDouble(Option::gain).reversed());
        List<Option> out = new ArrayList<>();
        for (Option o : all) {
            if (out.size() >= most) break;
            if (o.gain() >= WORTH * now) out.add(o);
        }
        return out;
    }

    /** The inputs as a change would leave them; null where the change does not apply. */
    static RiskScore.Inputs change(Kind k, RiskScore.Inputs in, RiskScore.Params p, Choices c) {
        switch (k) {
            case FOOTING -> {
                double h = Double.isNaN(in.footing()) ? 0.0 : in.footing();
                if (!c.building() || !(h < c.footingMost())) return null;
                return in.withFooting(c.footingMost());
            }
            case MATERIAL -> {
                if (!c.building() || Double.isNaN(c.strongerD()) || !(c.strongerD() > in.durability())) return null;
                return in.withDurability(c.strongerD());
            }
            case ISOLATOR -> {
                if (!c.building() || in.isolator()) return null;
                return in.withIsolator(true);
            }
            case HEIGHT -> {
                if (!c.building() || !(p.heightScale() > 0) || !(in.height() > 1)) return null;
                return in.withHeight(lower(in.height()));
            }
            case FAULT -> {
                double d = further(in.faultDistance(), p);
                if (Double.isNaN(d)) return null;
                return in.withFault(d);
            }
            case VOLCANO -> {
                // Only where every volcano that reaches here has a known reach to move out of.
                boolean any = false;
                for (RiskScore.Volcano v : in.volcanoes()) {
                    if (!v.covers()) continue;
                    if (Double.isNaN(v.reach())) return null;
                    any = true;
                }
                if (!any) return null;
                return in.withVolcanoes(RiskScore.outOfReach(in.volcanoes()));
            }
            case GROUND -> {
                if (Double.isNaN(c.firmerSoil())) return null;
                return in.withSoil(c.firmerSoil());
            }
        }
        return null;
    }

    /** The height of the lower house the advice offers: half, in whole blocks, at least one. */
    public static double lower(double height) {
        return Math.max(1.0, Math.floor(height / 2.0));
    }

    /**
     * The distance from the plate boundary at which F is {@link #FAULT_STEP} times smaller than at {@code d}: with
     * {@code F = top / (d + offset)^2}, {@code (d' + offset) = sqrt(step) * (d + offset)}. NaN for an unknown distance.
     */
    public static double further(double d, RiskScore.Params p) {
        if (Double.isNaN(d)) return Double.NaN;
        double from = Math.max(0.0, d) + p.faultOffset();
        return Math.max(0.0, Math.sqrt(FAULT_STEP) * from - p.faultOffset());
    }

    /**
     * The firmest ground worth moving to: of the kinds of ground with their s, the one whose L is the lowest, where it is
     * lower than L now; two of one L give the one with the smaller s. -1 where none is lower. NaN entries are passed
     * over.
     */
    public static int firmerGround(double soilNow, double[] kinds, RiskScore.Params p) {
        double lNow = RiskScore.ground(soilNow, p);
        int best = -1;
        double bestL = lNow;
        for (int i = 0; i < kinds.length; i++) {
            if (Double.isNaN(kinds[i])) continue;
            double l = RiskScore.ground(kinds[i], p);
            if (l < bestL || (best >= 0 && l == bestL && kinds[i] < kinds[best])) {
                best = i;
                bestL = l;
            }
        }
        return best;
    }

    /**
     * The next stronger building class in a D table of {@code CLASS=D} entries: the entry with the smallest D above
     * {@code durability}, the first of them in the table where two share it; classes in {@code skip} (any case) are
     * passed over, as are entries without a number. Null where there is none.
     */
    public static String strongerClass(double durability, List<? extends String> table, Collection<String> skip) {
        String best = null;
        double bestD = Double.POSITIVE_INFINITY;
        for (String e : table) {
            int eq = e.indexOf('=');
            if (eq <= 0) continue;
            String name = e.substring(0, eq).trim();
            if (skipped(name, skip)) continue;
            double d;
            try {
                d = Double.parseDouble(e.substring(eq + 1).trim());
            } catch (NumberFormatException ex) {
                continue;
            }
            if (d > durability && d < bestD) {
                best = name.toUpperCase(Locale.ROOT);
                bestD = d;
            }
        }
        return best;
    }

    private static boolean skipped(String name, Collection<String> skip) {
        for (String s : skip) if (s.equalsIgnoreCase(name)) return true;
        return false;
    }
}
