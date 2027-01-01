// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

/** How a soil that grows crops faster lets them grow besides the game's own roll. Pure arithmetic. */
final class CropRate {

    private CropRate() {}

    /**
     * The chance to let a crop grow besides the game's own roll {@code p}, so that the two together grow it {@code m}
     * times as often: p + (1 - p) q = m p, so q = (m - 1) p / (1 - p), at most every tick.
     */
    static double extraChance(double m, double p) {
        if (m <= 1.0 || p <= 0 || p >= 1.0) return 0;
        return Math.min(1.0, (m - 1.0) * p / (1.0 - p));
    }
}
