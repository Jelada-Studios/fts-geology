package com.jeladastudios.ftsgeology.client.particle;

/**
 * The wind peels a growing share of the steam away from a geyser's upright core. A puff draws its peel height once:
 * none leave below a third of the column, and thirty-five per cent stay in the core all the way to its top.
 *
 * <p>Inverting smoothstep distributes the peel heights so the share already drifting at any height is smoothstep
 * of that height, scaled by the share allowed to leave. This is pure arithmetic, independent of the camera, weather
 * sampling and particle engine. Heights are fractions of the column, and lean is a fraction of its wind offset.</p>
 */
public final class SteamShear {
    public static final double TOP_SHARE = 0.65;
    private static final double START = 1.0 / 3.0;

    private SteamShear() {}

    /** A uniform roll selects the peel height, or infinity for a puff that remains in the upright core. */
    public static float peelHeight(double roll) {
        if (roll >= TOP_SHARE) return Float.POSITIVE_INFINITY;
        double t = Math.max(0, roll) / TOP_SHARE;
        double inverse = 0.5 - Math.sin(Math.asin(1.0 - 2.0 * t) / 3.0);
        return (float) (START + (1.0 - START) * inverse);
    }

    /** The fraction of all emitted puffs that have peeled by this fractional height. */
    public static double shareAt(double rise) {
        double t = Math.max(0, Math.min(1, (rise - START) / (1.0 - START)));
        return TOP_SHARE * t * t * (3.0 - 2.0 * t);
    }

    /** A peeled puff bends continuously from its own peel height; a core puff has zero lean at every height. */
    public static double leanAt(double rise, double peelHeight) {
        double t = Math.max(0, Math.min(1, rise) - Math.max(START, peelHeight)) / (1.0 - START);
        return t * t;
    }

    /** How far a peeled puff has travelled through its remaining updraft, for its extra swelling. */
    public static double peelProgress(double rise, double peelHeight) {
        if (peelHeight < 0 || peelHeight >= 1) return 0;
        return Math.max(0, Math.min(1, (rise - peelHeight) / (1 - peelHeight)));
    }

    /** Wind offset in blocks: short columns must not lean as far as tall ones. */
    public static double windOffset(double height, double wind, double driftScale) {
        return Math.max(0, Math.min(8, Math.min(0.4 * height, wind * 0.68 * driftScale)));
    }
}
