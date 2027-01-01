// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

/**
 * The shaking at a place in the units a science report uses: the Modified Mercalli intensity as a real number, and the
 * peak ground acceleration that goes with it. Pure.
 *
 * <p>The mod shakes by its own intensity, {@code I}, with Mercalli = 1.35 I - 1 ({@link FeltShaking#mercalli}). The
 * acceleration is not something the mod works with: it is read back from the Mercalli intensity by Worden, Gerstenberger,
 * Rhoades and Wald's (2012) relation for California, MMI = 1.78 + 1.55 log10(PGA) up to MMI 4.22, and
 * MMI = -1.60 + 3.70 log10(PGA) above it, PGA in cm/s squared. It is what a strong-motion instrument would most likely
 * have read where people felt that intensity, not a second measurement.</p>
 */
public final class ShakingMeasures {

    private ShakingMeasures() {}

    /** Standard gravity, cm/s squared. */
    public static final double G_CM = 980.665;

    /** Worden et al. (2012), MMI from PGA: the two lines and the intensity they meet at. */
    private static final double C1 = 1.78, C2 = 1.55, C3 = -1.60, C4 = 3.70, T2 = 4.22;

    /** Mercalli units in one unit of the mod's intensity: Mercalli = 1.35 I - 1. */
    public static final double MMI_PER_INTENSITY = 1.35;

    /** The Mercalli intensity, as a real number between 1 and 12, of the mod's intensity. */
    public static double mercalli(double intensity) {
        return Math.max(1.0, Math.min(12.0, MMI_PER_INTENSITY * intensity - 1.0));
    }

    /** The peak ground acceleration most likely at a Mercalli intensity, in g (Worden et al. 2012, inverted). */
    public static double pgaG(double mercalli) {
        double log = mercalli <= T2 ? (mercalli - C1) / C2 : (mercalli - C3) / C4;
        return Math.pow(10.0, log) / G_CM;
    }
}
