// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * How fast a vent pours, over model time: the usual curve of an effusive eruption, a fast rise and a slow decline
 * (Wadge 1981):
 *
 * <pre>
 * Q(t) = Qpeak * min(1, t / tRise) * exp(-max(0, t - tRise) / tDecay),   0 &lt;= t &lt; tEnd
 * </pre>
 *
 * <p>All times are model seconds. The volume poured is integrated in closed form, so the flow's ledger counts exactly
 * what the curve says, whatever the substep. For scale: the prototype flow (plan section 6) is Qpeak 15 m3/s, a rise
 * of one game minute (72 model minutes) and five game minutes in all (6 model hours); Etna and Kilauea flank
 * effusions run 1 to 30 m3/s (Harris et al. 2007).
 */
public final class EffusionCurve {

    public final double qPeak;
    public final double tRise;
    public final double tDecay;
    public final double tEnd;

    /**
     * @param qPeak  peak effusion rate, m3/s
     * @param tRise  time to the peak, model s (0 for a vent that opens at full rate)
     * @param tDecay e-folding time of the decline, model s ({@code Double.POSITIVE_INFINITY} for none)
     * @param tEnd   time the vent stops, model s
     */
    public EffusionCurve(double qPeak, double tRise, double tDecay, double tEnd) {
        this.qPeak = qPeak;
        this.tRise = Math.max(0.0, tRise);
        this.tDecay = tDecay;
        this.tEnd = tEnd;
    }

    /** A vent pouring at one rate from the start to {@code tEnd}. */
    public static EffusionCurve constant(double q, double tEnd) {
        return new EffusionCurve(q, 0.0, Double.POSITIVE_INFINITY, tEnd);
    }

    /** Effusion rate at model time t, m3/s. */
    public double rate(double t) {
        if (t < 0.0 || t >= tEnd) return 0.0;
        double rise = tRise <= 0.0 ? 1.0 : Math.min(1.0, t / tRise);
        double decay = t <= tRise || Double.isInfinite(tDecay) ? 1.0 : Math.exp(-(t - tRise) / tDecay);
        return qPeak * rise * decay;
    }

    /** Volume poured from the start to model time t, m3. */
    public double volumeTo(double t) {
        t = Math.min(t, tEnd);
        if (t <= 0.0) return 0.0;
        if (t <= tRise) return qPeak * t * t / (2.0 * tRise);
        double rise = qPeak * tRise / 2.0;
        double after = t - tRise;
        if (Double.isInfinite(tDecay)) return rise + qPeak * after;
        return rise + qPeak * tDecay * (1.0 - Math.exp(-after / tDecay));
    }

    /**
     * The model time by which {@code v} m3 has been poured, s; NaN when the whole eruption pours less (round 355: how
     * long a crater takes to fill). Bisection on {@link #volumeTo}, which only grows.
     */
    public double timeToPour(double v) {
        if (v <= 0.0) return 0.0;
        if (volumeTo(tEnd) < v) return Double.NaN;
        double lo = 0.0, hi = tEnd;
        for (int i = 0; i < 60; i++) {
            double mid = 0.5 * (lo + hi);
            if (volumeTo(mid) >= v) hi = mid;
            else lo = mid;
        }
        return hi;
    }

    /** Volume poured between two model times, m3. */
    public double volume(double t0, double t1) {
        return Math.max(0.0, volumeTo(t1) - volumeTo(t0));
    }
}
