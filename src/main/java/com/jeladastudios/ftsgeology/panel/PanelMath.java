// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.panel;

/**
 * The sums the live data panel shows beside a quake, worked out the way the mod itself works them, so that a row on the
 * panel can be checked by hand against its formula. Pure: no game classes.
 *
 * <p>The waves are timed as {@code FeltShaking.travelTicks} times them: the straight-line distance from the source to
 * the place (the distance across to the nearest point of the rupture, and down to the focal depth) over the wave's
 * speed, {@code t = r / v}. The P wave goes at 6 km/s and the S wave at 3.5 km/s ({@code SeismicWave}); the gap between
 * them grows with the distance, which is how a seismograph tells how far away a quake was.</p>
 */
public final class PanelMath {

    private PanelMath() {}

    /** What a quake's waves are doing where the panel's player stands. */
    public enum Status {
        /** Neither wave is here yet. */
        WAITING,
        /** The P wave is here; the S wave is still on its way. */
        P_WAVE,
        /** The S wave is here, and the strong shaking with it. */
        SHAKING,
        /** The shaking has passed. */
        OVER
    }

    /**
     * The seismic moment of a quake of moment magnitude {@code mw}, in newton metres: the moment magnitude's own
     * definition, {@code Mw = 2/3 log10(M0) - 6.07}, turned round, {@code M0 = 10^(1.5 (Mw + 6.07))}.
     */
    public static double momentNm(double mw) {
        return Math.pow(10.0, 1.5 * (mw + 6.07));
    }

    /** Blocks across in kilometres, at {@code metresPerBlock} to the block. */
    public static double km(double blocks, double metresPerBlock) {
        return Math.max(0.0, blocks) * metresPerBlock / 1000.0;
    }

    /**
     * The straight-line distance from a quake's source to a place, km: {@code blocks} across to the nearest point of the
     * rupture and {@code depthMetres} down, {@code r = sqrt(d^2 + depth^2)}.
     */
    public static double hypocentralKm(double blocks, double depthMetres, double metresPerBlock) {
        double across = km(blocks, metresPerBlock);
        double down = Math.max(0.0, depthMetres) / 1000.0;
        return Math.sqrt(across * across + down * down);
    }

    /** Seconds for a wave at {@code kmPerSecond} to cover {@code km}: {@code t = r / v}; 0 for a speed of nothing. */
    public static double travelSeconds(double km, double kmPerSecond) {
        return kmPerSecond <= 0 ? 0.0 : km / kmPerSecond;
    }

    /** Seconds between the P and the S wave at {@code km}: {@code r (1/vS - 1/vP)}. */
    public static double gapSeconds(double km, double pKmPerSecond, double sKmPerSecond) {
        return travelSeconds(km, sKmPerSecond) - travelSeconds(km, pKmPerSecond);
    }

    /**
     * How long the strong shaking lasts in nature, seconds, as {@code FeltShaking.durationTicks} reckons it before its
     * own slowing down: {@code 10^(0.32 Mw - 1.1) + 0.05 d}, d in km, held between 2 and 90 seconds.
     */
    public static double shakingSeconds(double mw, double km) {
        double s = Math.pow(10.0, 0.32 * mw - 1.1) + 0.05 * Math.max(0.0, km);
        return Math.max(2.0, Math.min(90.0, s));
    }

    /** What the waves are doing at game tick {@code now}, by the ticks the P and S waves arrive and the shaking's length. */
    public static Status status(long now, long pWave, long sWave, long lastsTicks) {
        if (now < pWave) return Status.WAITING;
        if (now < sWave) return Status.P_WAVE;
        if (now <= sWave + lastsTicks) return Status.SHAKING;
        return Status.OVER;
    }

    /**
     * Whether a quake has still to pass the place at game tick {@code now}: its waves are on their way or shaking it,
     * not yet {@link Status#OVER}. The risk tab's note that a quake is going on asks this of the player's own spot, not
     * whether the quake's record is still kept (that lasts until the waves reach the farthest place they are felt).
     */
    public static boolean notYetPassed(long now, long pWave, long sWave, long lastsTicks) {
        return status(now, pWave, sWave, lastsTicks) != Status.OVER;
    }

    /**
     * Seconds the ground has been shaking at game tick {@code now}: from the P wave's arrival, never below 0 and never
     * past the end of the strong shaking.
     */
    public static double shakenSeconds(long now, long pWave, long sWave, long lastsTicks) {
        long end = sWave + Math.max(0L, lastsTicks);
        long t = Math.max(pWave, Math.min(now, end));
        return (t - pWave) / 20.0;
    }

    /** A Mercalli class, 1 to 12, as a Roman numeral. */
    public static String roman(int n) {
        String[] r = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI", "XII"};
        return r[Math.max(1, Math.min(12, n)) - 1];
    }
}
