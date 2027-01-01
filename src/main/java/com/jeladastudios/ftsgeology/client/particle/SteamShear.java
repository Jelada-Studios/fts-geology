// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.particle;

/**
 * How the wind bends a geyser's steam: the column is one upright pillar up to the top the geyser reports, and only its
 * upper half leans, the whole of it together and gently, more the higher up. Nothing peels away from it and nothing
 * drifts off past its top: the wind bends the pillar, it does not tear it.
 *
 * <p>This is pure arithmetic, independent of the camera, weather sampling and particle engine. Heights are fractions
 * of the column, and lean is a fraction of its wind offset.</p>
 */
public final class SteamShear {
    /** Below this share of the column the steam rises straight up. */
    public static final double BEND_FROM = 0.5;
    /** The most the top of a column leans, in blocks, and its share of the column's height. */
    public static final double MOST_LEAN = 4.0, LEAN_SHARE = 0.15;
    /** Blocks of lean for each unit of wind, before the caps. */
    static final double PER_WIND = 0.4;

    private SteamShear() {}

    /** The share of the column's whole lean a puff has at this fractional height: none in the lower half. */
    public static double leanAt(double rise) {
        double t = Math.max(0, Math.min(1, rise) - BEND_FROM) / (1.0 - BEND_FROM);
        return t * t;
    }

    /** Wind offset of the column's top in blocks: a short column leans less than a tall one, and never far. */
    public static double windOffset(double height, double wind, double driftScale) {
        return Math.max(0, Math.min(MOST_LEAN, Math.min(LEAN_SHARE * height, wind * PER_WIND * driftScale)));
    }
}
