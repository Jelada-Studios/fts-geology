// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * Everything a cell's temperature decides, looked up from tables built once per lava type in 1 K steps, never
 * evaluated per cell: viscosity, yield strength, and the cooling of a still sheet in closed form.
 *
 * <p><b>Radiation.</b> The surface radiates as two parts (Crisp and Baloga 1990): a fraction f is hot core seen
 * through cracks and tears, at the core temperature T, and the rest is crust at {@link LavaType#tCrust}:
 * {@code P = eps sigma (f T^4 + (1 - f) Tc^4 - Tair^4)}, W/m2. The regime gives f: 0.1 for open or torn lava, 0.05
 * for aa, 0.01 for a whole pahoehoe skin cracked here and there (Keszthelyi and Denlinger 1996).
 *
 * <p>The design had 0.5 for open lava and 0.1 for aa (server-model 5.5). Round 355 lowered both: thermal surveys of
 * moving Hawaiian lava see the incandescent part of the surface, cracks and tears in a skin that re-forms within
 * seconds, at about 0.1 to 10 % of it (Crisp and Baloga 1990; Flynn and Mouginis-Mark 1992; recalled, not checked),
 * and open channels lose some kelvin to a few tens of kelvin a kilometre, not the 40 or more that f = 0.5 gave a
 * metre-deep channel at a metre a second. With 0.5 a thin front chilled within the first model hour and the flow
 * stopped short on open slopes, piling up behind; with 0.1 it runs about 1.3 to 1.5 times as far on open ground at
 * about the same speed. Where a flow ends in a closed hollow or at water, as it does on many valley floors, it ends
 * there as before.
 *
 * <p><b>Latent heat.</b> Over the last {@link LavaType#latentBand} kelvin above the stop the lava crystallises and
 * gives up its latent heat; the model folds that into an effective specific heat {@code cp + L / band} there, about
 * four times cp for basalt, so the last 100 K take four times as long as they would without it (plan section 2,
 * item 2).
 *
 * <p><b>Still sheets in closed form.</b> A still cell of thickness h cools as {@code dT/dt = -P(T) / (rho cp_eff h)}.
 * With f fixed, P depends on T alone, so {@code S(T) = integral from T to Tmax of rho cp_eff / P dT'} (seconds per
 * metre of thickness) turns any stretch of cooling into a table look-up: after a time t the temperature is the T with
 * {@code S(T) = S(T0) + t / h}. Sleeping cells (plan 3.2) use it to catch up in one step when they wake, and to know
 * in advance when they will freeze.
 */
public final class Rheology {

    /** Regime index of open or torn lava. */
    public static final int OPEN = 0;
    /** Regime index of aa. */
    public static final int AA = 1;
    /** Regime index of crusted pahoehoe and of levees. */
    public static final int CRUSTED = 2;

    /** Hot fraction of the surface by regime (Crisp and Baloga 1990; round 355 values, see the class comment). */
    static final double[] HOT_FRACTION = {0.1, 0.05, 0.01};

    /** Stefan-Boltzmann constant, W/m2 K4. */
    static final double SIGMA = 5.670374e-8;
    /** Air temperature the surface radiates against, K. */
    static final double T_AIR = 300.0;

    /** Lowest and highest temperature in the tables, K. Mixed lava never runs hotter than the vent. */
    static final int T_MIN = 900;
    static final int T_MAX = 1500;
    private static final int N = T_MAX - T_MIN + 1;

    public final LavaType type;
    private final float[] mu = new float[N];
    private final float[] tau = new float[N];
    /** Cooling integral S by regime, s/m, increasing as T falls; S(T_MAX) = 0. */
    private final double[][] cool = new double[3][N];
    /** {@code eps sigma ((1 - f) Tc^4 - Tair^4)} by regime: the part of the radiation that does not depend on T. */
    private final double[] radConst = new double[3];
    private final double[] radHot = new double[3];
    /** Start of the latent band, K. */
    private final double latentFrom;
    private final double cpLatent;

    private Rheology(LavaType type, double fixedMu, double fixedTau) {
        this.type = type;
        this.latentFrom = type.tStop + type.latentBand;
        this.cpLatent = type.cp + type.latent / type.latentBand;
        double tc4 = Math.pow(type.tCrust, 4);
        double ta4 = Math.pow(T_AIR, 4);
        for (int r = 0; r < 3; r++) {
            double f = HOT_FRACTION[r];
            radHot[r] = type.emissivity * SIGMA * f;
            radConst[r] = type.emissivity * SIGMA * ((1.0 - f) * tc4 - ta4);
        }
        for (int i = 0; i < N; i++) {
            double t = T_MIN + i;
            mu[i] = (float) (Double.isNaN(fixedMu) ? type.viscosityLaw(t) : fixedMu);
            tau[i] = (float) (Double.isNaN(fixedTau) ? type.yieldLaw(t) : fixedTau);
        }
        // S by trapezoids of a tenth of a kelvin from the top down.
        for (int r = 0; r < 3; r++) {
            double[] s = cool[r];
            s[N - 1] = 0.0;
            for (int i = N - 2; i >= 0; i--) {
                double acc = 0.0;
                for (int k = 0; k < 10; k++) {
                    double t0 = T_MIN + i + 1 - k * 0.1;
                    double t1 = t0 - 0.1;
                    acc += 0.05 * (type.rho * cpEff(t0) / radiation(t0, r) + type.rho * cpEff(t1) / radiation(t1, r));
                }
                s[i] = s[i + 1] + acc;
            }
        }
    }

    /** The tables of a lava type's own laws. */
    public static Rheology of(LavaType type) {
        return new Rheology(type, Double.NaN, Double.NaN);
    }

    /**
     * A lava of fixed viscosity and yield strength at every temperature, for tests of the flux law (Hulme's stop
     * thickness, Jeffreys' speed). The thermal numbers stay the type's.
     */
    public static Rheology fixed(LavaType type, double mu, double tauY) {
        return new Rheology(type, mu, tauY);
    }

    private static int index(double t) {
        int i = (int) (t - T_MIN);
        return i < 0 ? 0 : (i >= N - 1 ? N - 2 : i);
    }

    /** Viscosity, Pa s, linear between the 1 K entries. */
    public double viscosity(double t) {
        int i = index(t);
        double w = Math.min(1.0, Math.max(0.0, t - T_MIN - i));
        return mu[i] + (mu[i + 1] - mu[i]) * w;
    }

    /** Yield strength, Pa, linear between the 1 K entries. */
    public double yieldStrength(double t) {
        int i = index(t);
        double w = Math.min(1.0, Math.max(0.0, t - T_MIN - i));
        return tau[i] + (tau[i + 1] - tau[i]) * w;
    }

    /** Effective specific heat with the latent heat folded into the last band above the stop, J/kg K. */
    public double cpEff(double t) {
        return t < latentFrom ? cpLatent : type.cp;
    }

    /** Net radiated power of a two-part surface in a regime, W/m2. */
    public double radiation(double t, int regime) {
        double t2 = t * t;
        return radHot[regime] * t2 * t2 + radConst[regime];
    }

    /** The cooling integral S(T) of a regime, s/m (see the class comment). */
    public double coolingIntegral(double t, int regime) {
        double[] s = cool[regime];
        if (t >= T_MAX) return 0.0;
        if (t <= T_MIN) return s[0];
        int i = index(t);
        double w = t - T_MIN - i;
        return s[i] + (s[i + 1] - s[i]) * w;
    }

    /** The temperature whose cooling integral is {@code target}, the inverse of {@link #coolingIntegral}. */
    public double temperatureAt(double target, int regime) {
        double[] s = cool[regime];
        if (target <= 0.0) return T_MAX;
        if (target >= s[0]) return T_MIN;
        int lo = 0, hi = N - 1; // s[lo] >= target > s[hi]
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (s[mid] >= target) lo = mid; else hi = mid;
        }
        double w = (s[lo] - target) / (s[lo] - s[hi]);
        return T_MIN + lo + w;
    }

    /** Temperature of a still sheet of thickness h after cooling for a time t from t0 in one regime, K. */
    public double coolStill(double t0, double h, double seconds, int regime) {
        if (seconds <= 0.0) return t0;
        return temperatureAt(coolingIntegral(t0, regime) + seconds / h, regime);
    }

    /** Time a still sheet of thickness h takes to cool from t0 to t1 in one regime, s (0 if already there). */
    public double timeToCool(double t0, double t1, double h, int regime) {
        if (t0 <= t1) return 0.0;
        return (coolingIntegral(t1, regime) - coolingIntegral(t0, regime)) * h;
    }
}
