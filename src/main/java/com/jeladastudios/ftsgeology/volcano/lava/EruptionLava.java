// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import com.jeladastudios.ftsgeology.volcano.EruptionStyle;
import com.jeladastudios.ftsgeology.volcano.VolcanoType;

/**
 * How much lava a natural eruption pours through the flow model, and how (round 385, plan step 10): the effusive
 * phase of an eruption, sized for each eruption on its own.
 *
 * <p>A volcano's kind and its eruption's style pick the lava's kind and the middle of its rate and length: a shield or
 * a fissure pours fast, runny lava at 20 to 40 m3/s for 6 to 10 game minutes; a small stratovolcano (one that bursts
 * as Stromboli does) a normal flow of 3 to 8 m3/s for 2 to 3 minutes; a large one (Vulcanian) a short, thick, slow
 * flow of 5 to 15 m3/s, and only on half its eruptions; a caldera a normal flow on two eruptions in three. The
 * magnitude moves the middle within that range. Then each eruption rolls its own size round the middle, from its
 * seed: the rate on a log-normal (most eruptions near the middle or under it, a few far larger), the length a fifth
 * either way. Small eruptions are common and large ones rare, as on real volcanoes.</p>
 *
 * <p>Pure, so that the tests can ask it.</p>
 */
public final class EruptionLava {

    private EruptionLava() {}

    /** The kind of lava, in the flow model's terms (its {@code Effusion}): fast and runny, normal, or slow and thick. */
    public enum Kind { FAST, NORMAL, SLOW }

    /**
     * What an eruption's lava does in its crater (round 399, the owner's L9: every eruption shows lava in its crater):
     * {@link #FLOW} pours as much as it was planned and runs out over the rim when the crater is full (a Hawaiian
     * eruption, a shield's or a fissure's); {@link #LAKE} raises the crater's lake to its brim and spills a little over
     * the rim's low spot (a Strombolian one); {@link #DOME} pushes a small plug of stiff lava up into the crater floor,
     * which crusts over almost at once (a Vulcanian one, as the domes that grow in the
     * craters of Soufriere Hills or Unzen between their blasts). Sized against what the crater holds by
     * {@link #craterPour}.
     */
    public enum Crater { FLOW, LAKE, DOME }

    /**
     * What one eruption pours: no lava at all ({@link #NONE}), or a kind, a peak rate in m3/s, game minutes and what it
     * does in its crater.
     */
    public record Plan(Kind kind, double q, double minutes, Crater crater) {
        public Plan(Kind kind, double q, double minutes) {
            this(kind, q, minutes, Crater.FLOW);
        }

        public boolean pours() {
            return kind != null && q > 0 && minutes > 0;
        }
    }

    /** An eruption that pours no lava; no natural eruption's plan is this since round 399 (a dome instead). */
    public static final Plan NONE = new Plan(null, 0, 0);

    /**
     * A dome's rate, m3/s, from a small volcano's to a large one's, and its game minutes; before {@link #craterPour}
     * sizes it by its crater.
     */
    static final double DOME_Q_LOW = 2.0, DOME_Q_HIGH = 6.0, DOME_MIN_LOW = 1.5, DOME_MIN_HIGH = 2.5;
    /**
     * What a crater holds up to its rim's low spot, m3, up to which it is a small one and from which a large one (round
     * 407): a small stratovolcano's holds one to two million, a large one's fifty.
     */
    static final double SMALL_HOLD = 3.0e6, LARGE_HOLD = 3.0e7;
    /**
     * The share of a small crater one eruption fills (round 407, the owner's "too little lava"): a lake nearly all of
     * it, a flow most, a dome a good part of it; so one or two ordinary eruptions fill it. And of a large crater,
     * whatever the eruption: three or four fill it. Before, a cap on how many times its plan an eruption was raised left
     * a large crater's dome two columns wide.
     */
    public static final double SMALL_LAKE = 0.9, SMALL_FLOW = 0.8, SMALL_DOME = 0.45, LARGE_SHARE = 0.3;
    /** The most an eruption pours by its crater's rule, m3, however large the crater (a caldera's floor). */
    public static final double POUR_MOST = 2.0e7;
    /** What an eruption spills over the rim once its crater is full, at most: a share of the crater (a dome's less), and m3. */
    static final double SPILL_SHARE = 0.3, DOME_SPILL = 0.1, SPILL_MOST = 1.5e6;
    /**
     * The highest peak rate a crater is filled at, m3/s, the most game minutes a pour is drawn out to for it, and the
     * rate one vent in a crater pours, past which it opens another. The largest basaltic eruptions known peaked at some
     * thousands of m3/s (Laki 1783, recalled).
     */
    public static final double Q_MOST = 800.0, MINUTES_MOST = 12.0, VENT_Q = 150.0;
    /** The most vents a crater's floor opens at once, and the columns it must have for more than one. */
    public static final int VENTS_MOST = 7, VENTS_FROM = 150;

    /** The spread of the log-normal on the rate (its sigma), and how far it may go from the middle either way. */
    static final double SIGMA = 0.5, LOW = 0.35, HIGH = 3.0;

    /**
     * The lava of one eruption.
     *
     * @param type      the volcano's kind (null is taken as a stratovolcano)
     * @param magnitude the volcano's magnitude, 4 to 40
     * @param style     the eruption's style (null is taken as Strombolian)
     * @param seed      this eruption's own seed: the same seed gives the same plan
     */
    public static Plan plan(VolcanoType type, int magnitude, EruptionStyle style, long seed) {
        VolcanoType t = type != null ? type : VolcanoType.STRATOVOLCANO;
        EruptionStyle s = style != null ? style : EruptionStyle.STROMBOLIAN;
        double m = Math.max(0.0, Math.min(1.0, (magnitude - 4) / 36.0));
        double u0 = unit(seed, 1), u1 = unit(seed, 2), u2 = unit(seed, 3), u3 = unit(seed, 4);
        Kind kind;
        double qLow, qHigh, minLow, minHigh, chance;
        switch (t) {
            case SHIELD, FISSURE -> {
                kind = Kind.FAST;
                qLow = 20; qHigh = 40; minLow = 6; minHigh = 10; chance = 1.0;
            }
            case CALDERA -> {
                kind = Kind.NORMAL;
                qLow = 5; qHigh = 15; minLow = 3; minHigh = 5; chance = 2.0 / 3.0;
            }
            default -> {
                if (s == EruptionStyle.VULCANIAN) {
                    // A Vulcanian eruption's stiff magma plugs its vent: a dome in the crater (round 399).
                    return dome(m, u1, u2, u3);
                } else if (s == EruptionStyle.HAWAIIAN) {
                    kind = Kind.FAST;
                    qLow = 10; qHigh = 25; minLow = 4; minHigh = 7; chance = 1.0;
                } else {
                    kind = Kind.NORMAL;
                    qLow = 3; qHigh = 8; minLow = 2; minHigh = 3; chance = 1.0;
                }
            }
        }
        // A caldera's eruption that pours no flow pushes up a dome in its crater instead (round 399).
        if (u0 >= chance) return dome(m, u1, u2, u3);
        double middle = qLow + (qHigh - qLow) * m;
        double q = middle * Math.exp(SIGMA * normal(u1, u2));
        q = Math.max(middle * LOW, Math.min(middle * HIGH, q));
        double minutes = (minLow + (minHigh - minLow) * m) * (0.8 + 0.4 * u3);
        Crater crater = t != VolcanoType.SHIELD && t != VolcanoType.FISSURE && t != VolcanoType.CALDERA
                && s == EruptionStyle.STROMBOLIAN ? Crater.LAKE : Crater.FLOW;
        return new Plan(kind, q, minutes, crater);
    }

    /** A dome's plan: slow lava, a small rate rolled as a flow's is, a short time. */
    private static Plan dome(double m, double u1, double u2, double u3) {
        double middle = DOME_Q_LOW + (DOME_Q_HIGH - DOME_Q_LOW) * m;
        double q = middle * Math.exp(SIGMA * normal(u1, u2));
        q = Math.max(middle * LOW, Math.min(middle * HIGH, q));
        double minutes = (DOME_MIN_LOW + (DOME_MIN_HIGH - DOME_MIN_LOW) * m) * (0.8 + 0.4 * u3);
        return new Plan(Kind.SLOW, q, minutes, Crater.DOME);
    }

    /** The share of a crater holding {@code hold} m3 one eruption fills: by its size, between a small one's and a large one's. */
    public static double fillShare(Crater crater, double hold) {
        double small = crater == Crater.DOME ? SMALL_DOME : crater == Crater.LAKE ? SMALL_LAKE : SMALL_FLOW;
        double t = Math.log(Math.max(1.0, hold) / SMALL_HOLD) / Math.log(LARGE_HOLD / SMALL_HOLD);
        return small + (LARGE_SHARE - small) * Math.max(0.0, Math.min(1.0, t));
    }

    /**
     * The lava, m3, an eruption pours into a crater that holds {@code hold} m3 up to its rim's low spot, {@code held} of
     * them there already as melt, when its plan pours {@code pour} (round 407): its share of the crater
     * ({@link #fillShare}), or its plan where that is more (a flow's all of it, a lake's or a dome's no more than the
     * crater). Once the crater is full the rest spills over the rim, no more than {@link #SPILL_SHARE} of the crater,
     * {@link #SPILL_MOST} or the plan, whichever rule leaves more. With no crater ({@code hold} 0 or less) the plan's own.
     */
    public static double craterPour(Crater crater, double pour, double hold, double held) {
        if (hold <= 0 || pour <= 0) return pour;
        double want = Math.min(POUR_MOST, fillShare(crater, hold) * hold);
        want = Math.max(want, crater == null || crater == Crater.FLOW ? pour : Math.min(pour, hold));
        double room = Math.max(0.0, hold - Math.max(0.0, held));
        return Math.min(want, room + Math.max(pour, Math.min(SPILL_MOST, (crater == Crater.DOME ? DOME_SPILL : SPILL_SHARE) * hold)));
    }

    /** Vents a crater of {@code columns} columns opens for a peak rate of {@code q} m3/s: one for each {@link #VENT_Q}. */
    public static int vents(double q, int columns) {
        if (columns < VENTS_FROM) return 1;
        return Math.max(1, Math.min(VENTS_MOST, (int) Math.ceil(q / VENT_Q)));
    }

    /** The seed of one eruption of the volcano whose core is at {@code (x, y, z)}, from the world's game time. */
    public static long seed(long worldSeed, int x, int y, int z, long gameTime) {
        long h = worldSeed ^ (long) x * 0x9E3779B97F4A7C15L ^ (long) z * 0xC2B2AE3D27D4EB4FL ^ (long) y * 0x165667B19E3779F9L
                ^ gameTime * 0xD6E8FEB86659FD93L;
        return mix(h);
    }

    /** A number in [0, 1) from the seed and a lane. */
    static double unit(long seed, int lane) {
        return (mix(seed + lane * 0x9E3779B97F4A7C15L) >>> 11) / (double) (1L << 53);
    }

    /** A standard normal from two uniforms (Box-Muller), held to four sigma. */
    static double normal(double u1, double u2) {
        double r = Math.sqrt(-2.0 * Math.log(Math.max(1e-12, u1)));
        return Math.max(-4.0, Math.min(4.0, r * Math.cos(2.0 * Math.PI * u2)));
    }

    private static long mix(long h) {
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        h *= 0xC4CEB9FE1A85EC53L;
        h ^= h >>> 33;
        return h;
    }

    // ------------------------------------------------------------------ the crater's lid (round 385, roadmap item 6)

    /**
     * Bombs a crater's lid throws when the volcano wakes under it: four for a lid just crusted, more the longer it
     * sat quiet over it ({@code quiet} ticks against the {@code crustAfter} ticks it took to crust), up to 24.
     */
    public static int lidBombs(long quiet, long crustAfter) {
        if (crustAfter <= 0) return 4;
        double times = Math.max(1.0, quiet / (double) crustAfter);
        return (int) Math.max(4, Math.min(24, Math.round(4 * times)));
    }

    /**
     * Bombs thrown of {@code bombs} for a server that asks {@code perEruption} an eruption ({@code
     * volcanoBombsPerEruption}, 40 as made), {@code most} at most (round 406): none at 0, so that the lid of a crater
     * throws none either, which it did whatever the setting said; at least one otherwise.
     */
    public static int bombShare(int bombs, int perEruption, int most) {
        if (bombs <= 0 || perEruption <= 0) return 0;
        return Math.max(1, Math.min(most, (int) Math.round(bombs * (perEruption / 40.0))));
    }

    /** Whether a crater quiet for {@code quiet} ticks has crusted over ({@code crustAfter} ticks; 0 or less: never). */
    public static boolean crusts(long quiet, long crustAfter) {
        return crustAfter > 0 && quiet >= crustAfter;
    }

    // ------------------------------------------------------------------ waiting for a flow (round 394, Y2)

    /** Seconds between two tries of an eruption whose lava waits for a flow to start. */
    public static final int WAIT_SECONDS = 5;

    /** Game minutes of effusion left under which a late start is not worth a flow: the eruption then pours none. */
    public static final double LATE_MINUTES = 0.25;

    /**
     * Whether an eruption whose flow could not start waits and tries again, pouring no vanilla lava meanwhile:
     * {@code fail} is the reason the start gave ({@code busy}: the flow slots are full; {@code unloaded}: its summit is
     * not loaded yet). Any other reason (no ground the model can read) is for good, and the volcano pours vanilla lava
     * as before.
     */
    public static boolean waitsFor(String fail) {
        return "busy".equals(fail) || "unloaded".equals(fail);
    }

    /**
     * Game minutes a volcano still erupting when the server comes back pours again (round 406): its flow was lost with
     * the server. A flow down the flank pours what is left of its plan; a lake or a dome, sized by its crater, its
     * whole plan if the eruption was cut short inside it, else nothing: it was done. 0 for no lava more.
     */
    public static double resumeMinutes(Plan plan, long eruptionTicks) {
        if (!plan.pours()) return 0.0;
        if (plan.crater() == Crater.FLOW) return minutesLeft(plan.minutes(), eruptionTicks);
        return eruptionTicks < plan.minutes() * 1200.0 ? plan.minutes() : 0.0;
    }

    /**
     * Game minutes of effusion left of a plan of {@code minutes} when its flow starts {@code lateTicks} game ticks
     * into the eruption; 0 when less than {@link #LATE_MINUTES} would be left.
     */
    public static double minutesLeft(double minutes, long lateTicks) {
        double left = minutes - Math.max(0L, lateTicks) / 1200.0;
        return left < LATE_MINUTES ? 0.0 : left;
    }
}
