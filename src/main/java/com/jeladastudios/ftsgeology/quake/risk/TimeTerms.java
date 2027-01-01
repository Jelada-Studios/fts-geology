// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake.risk;

/**
 * The risk of a place that changes with time, beside the student's score ({@link RiskScore}), which does not: how
 * many aftershocks are still to be expected after a large quake, how far the nearest stretch of fault is through its
 * seismic cycle and how likely it is to break soon, and how much a rupture next to it has brought it on. The game's
 * side, where the quakes and the clocks are read, is {@code quake.DynamicRisk}; this class only does the sums, so they
 * can be worked out again by hand and tested. Pure: no game classes.
 *
 * <h2>Aftershocks (modified Omori)</h2>
 * A sequence of {@code n} aftershocks is spread over {@code span} ticks after its main shock with a density falling as
 * {@code (t + c)^-p}, as {@code quake.Aftershocks} draws their times. So the expected number in a tick at {@code t}
 * ticks after it is
 * <pre>
 *   rate(t) = n * (t + c)^-p / K      K = integral from 0 to span of (s + c)^-p ds
 *                                       = (c^(1-p) - (span + c)^(1-p)) / (p - 1)
 * </pre>
 * and nothing past {@code span}. Times a day (24000 ticks) and the share of the sequence at or above a magnitude
 * ({@link #shareAbove}, Gutenberg-Richter with b = 1 between the sequence's smallest and largest), it is the number of
 * aftershocks of that size or more to be expected in a day at the rate of this moment. The rate now over the rate at
 * the main shock itself is {@code (c / (t + c))^p}: 1 straight after it, a half when {@code t} is about 0.88 c, a
 * hundredth some 65 c on.
 *
 * <h2>The fault's clock (Rayleigh renewal)</h2>
 * Each stretch of boundary breaks after a time drawn from a Rayleigh distribution with mean {@code mean}
 * ({@code quake.FaultClocks}): its chance to hold to {@code t} is {@code exp(-pi/4 (t / mean)^2)}. So having held
 * {@code held} already, its chance to break in the next {@code window} is
 * <pre>
 *   P = 1 - exp(-pi/4 * ((held + window)^2 - held^2) / mean^2)
 * </pre>
 * with {@code held} capped at {@code overdue} means, as the clocks cap it. The fill of its clock is {@code held / mean}:
 * 0 straight after it broke, 1 at the mean time between breaks, more when it is overdue.
 *
 * <h2>Stress passed on</h2>
 * What a rupture lets go of loads the stretches just beyond its ends: each is brought nearer its own breaking by a share
 * of its mean cycle, the whole share right at the end and less in a straight line further out, nothing past
 * {@code reach} stretches ({@link #stressPush}). The great quakes of the North Anatolian Fault from 1939 to 1999 each
 * brought on the next one west of it in this way.
 */
public final class TimeTerms {

    private TimeTerms() {}

    /** Game ticks in a game day. */
    public static final double TICKS_PER_DAY = 24000.0;
    /** Game ticks in a game minute at twenty ticks a second (a real minute, where the server keeps up). */
    public static final double TICKS_PER_MINUTE = 1200.0;

    // === Aftershocks =========================================================

    /**
     * Omori's normaliser: the integral of {@code (s + c)^-p} from 0 to {@code span}. Its limit, the natural logarithm,
     * where {@code p} is 1.
     */
    public static double omoriIntegral(double span, double p, double c) {
        if (!(span > 0) || !(c > 0)) return 0.0;
        if (Math.abs(p - 1.0) < 1e-9) return Math.log((span + c) / c);
        return (Math.pow(c, 1.0 - p) - Math.pow(span + c, 1.0 - p)) / (p - 1.0);
    }

    /**
     * The expected number of aftershocks a tick, {@code t} ticks after the main shock (as the sequence's times are
     * counted), of a sequence of {@code n} over {@code span} ticks: {@code n (t + c)^-p / K}. Nothing before the
     * sequence's first moment or past its span.
     */
    public static double perTick(double t, double n, double span, double p, double c) {
        if (!(n > 0) || !(t >= 0) || t > span) return 0.0;
        double k = omoriIntegral(span, p, c);
        if (!(k > 0)) return 0.0;
        return n * Math.pow(t + c, -p) / k;
    }

    /**
     * The expected number of aftershocks at or above a magnitude in a day at the rate of this moment: {@link #perTick}
     * times a day, times the sequence's share at or above that magnitude ({@code share}, 0 to 1).
     */
    public static double perDay(double t, double n, double span, double p, double c, double share) {
        return perTick(t, n, span, p, c) * TICKS_PER_DAY * Math.max(0.0, Math.min(1.0, share));
    }

    /**
     * The rate now over the rate at the main shock: {@code (c / (t + c))^p}, 1 at the start and falling; 0 past the
     * sequence's span, and 1 for a time before its first moment.
     */
    public static double decay(double t, double span, double p, double c) {
        if (t > span) return 0.0;
        if (!(t > 0)) return 1.0;
        return Math.pow(c / (t + c), p);
    }

    /**
     * The share of a sequence's aftershocks at or above magnitude {@code m}, their sizes following Gutenberg and Richter
     * with b = 1 from {@code smallest} to {@code largest}: all of them at or below the smallest, none past the largest.
     */
    public static double shareAbove(double m, double smallest, double largest) {
        if (m <= smallest) return 1.0;
        if (!(largest > smallest) || m >= largest) return 0.0;
        double tail = Math.pow(10.0, -(largest - smallest));
        return (Math.pow(10.0, -(m - smallest)) - tail) / (1.0 - tail);
    }

    // === The fault's clock ===================================================

    /** How far a stretch is through its cycle: the time it has held over its mean time between breaks, 0 or more. */
    public static double fill(double held, double mean) {
        if (!(mean > 0)) return Double.NaN;
        return Math.max(0.0, held) / mean;
    }

    /**
     * Rayleigh renewal: the chance a stretch of mean cycle {@code mean} that has held {@code held} breaks within the next
     * {@code window}, {@code held} taken as no less than 0 and no more than {@code overdue} means. Any time unit, the
     * same for all three.
     */
    public static double chanceWithin(double held, double mean, double window, double overdue) {
        if (!(mean > 0) || !(window > 0)) return 0.0;
        double age = Math.max(0.0, Math.min(held, overdue * mean));
        double a = Math.PI / 4.0 / (mean * mean);
        return 1.0 - Math.exp(-a * ((age + window) * (age + window) - age * age));
    }

    // === Stress passed on ====================================================

    /**
     * How far a stretch is brought on, in the same unit as {@code mean}, standing {@code beyond} blocks past a rupture's
     * end: {@code share * mean * (1 - beyond / (reach * seg))}, the whole share at the end and nothing from
     * {@code reach} stretches of {@code seg} blocks out. Nothing for a stretch inside the rupture ({@code beyond} below
     * 0), with no reach or with no share.
     */
    public static double stressPush(double beyond, int reach, double share, double mean, int seg) {
        if (reach <= 0 || !(share > 0) || !(mean > 0) || seg <= 0 || !(beyond >= 0)) return 0.0;
        double left = 1.0 - beyond / ((double) reach * seg);
        return left > 0 ? left * share * mean : 0.0;
    }

    // === The formula =========================================================

    /**
     * The score with the time terms joined on, a proposal for the student and off until he gives them a weight:
     * {@code score * (1 + wAftershock * A + wClock * P)}, held between 0 and 100, with {@code A} the aftershock rate now
     * over its rate at the main shock ({@link #decay}, 0 with no sequence going on) and {@code P} the chance the nearest
     * stretch breaks within the window ({@link #chanceWithin}). With both weights 0 it is the score itself, unchanged. A
     * term that is not known counts as 0.
     */
    public static double dynamicScore(double score, double aftershockShare, double clockChance, double wAftershock,
                                      double wClock) {
        if (wAftershock == 0.0 && wClock == 0.0) return score;
        double a = Double.isNaN(aftershockShare) ? 0.0 : aftershockShare;
        double k = Double.isNaN(clockChance) ? 0.0 : clockChance;
        double s = score * (1.0 + wAftershock * a + wClock * k);
        return Math.max(0.0, Math.min(100.0, s));
    }
}
