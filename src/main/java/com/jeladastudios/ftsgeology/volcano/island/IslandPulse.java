// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.util.SeedHash;

/**
 * How an island's birth comes in bursts and rests instead of one even growth (round 423), pure: a list from the seed, one
 * burst in each slot of a few minutes, of very different sizes, each begun at a stroke and dying down, and hardly
 * anything between two. Surtsey was like that, days of it at a time; what is drawn out over an afternoon here keeps the
 * shares.
 *
 * <p>Six bursts bring together what an even growth brings in the same time, so the birth takes as long as it did and the
 * island is the same one, block for block: only when each block of it is laid has changed. The greatest bursts begin by
 * blowing out the crater ({@link IslandBlowout}).</p>
 */
public final class IslandPulse {

    private IslandPulse() {}

    /** One burst in so many ticks at the birth's own pace; so many of them bring what an even growth would. */
    public static final int SLOT = 3600, ROUND = 6;
    /** What goes on between two bursts, a share of the even growth. */
    public static final double REST = 0.06;
    /** A burst that brings so many times the even growth's share blows out the crater. */
    public static final double GREAT = 1.55;
    /** The most of it: the writing keeps up with no more. */
    private static final double MOST = 1.95;

    /** A burst: when in its slot it begins and how long it lasts, shares of the slot; what it brings by the even growth's 1. */
    public record Burst(double from, double length, double brings) {
        public boolean great() {
            return brings >= GREAT;
        }
    }

    private static double dice(long seed, long n, int what) {
        return SeedHash.rand01(SeedHash.hash(seed, (int) n, what, 0x9B57));
    }

    /** What the slots of a round bring before they are evened out: a few great ones, many small. */
    private static double raw(long seed, long n) {
        double u = dice(seed, n, 1);
        return 0.35 + 1.75 * u * u;
    }

    /** The burst of slot {@code n}, from 0. */
    public static Burst burst(long seed, long n) {
        long first = Math.floorDiv(n, ROUND) * ROUND;
        double[] a = new double[ROUND];
        for (int i = 0; i < ROUND; i++) a[i] = raw(seed, first + i);
        // Evened out to a mean of one, none over the most: what is cut off goes to the others.
        for (int k = 0; k < 8; k++) {
            double all = 0;
            for (double v : a) all += v;
            for (int i = 0; i < ROUND; i++) a[i] = Math.min(MOST, a[i] * ROUND / all);
        }
        double brings = a[(int) (n - first)], length = 0.34 + 0.3 * Math.min(1, brings / MOST) + 0.05 * dice(seed, n, 2);
        return new Burst((0.96 - length) * dice(seed, n, 3), length, brings);
    }

    /** How a burst's strength goes over its length: up at once, then dying down; its mean over the length is 1. */
    static double shape(double t) {
        if (t < 0 || t >= 1) return 0;
        return Math.min(1, t / 0.06) * (1.36 - 0.66 * t);
    }

    private static final double SHAPE_MEAN;

    static {
        double s = 0;
        for (int i = 0; i < 2000; i++) s += shape((i + 0.5) / 2000) / 2000;
        SHAPE_MEAN = s;
    }

    /** How strong the eruption is {@code at} ticks into its bursts, by the even growth's 1. */
    public static double strength(long seed, double at) {
        long n = (long) Math.floor(at / SLOT);
        Burst b = burst(seed, n);
        double t = (at / SLOT - n - b.from) / b.length;
        return REST + (b.brings - REST) / b.length * shape(t) / SHAPE_MEAN;
    }

    /** The slot whose great burst has just begun, {@code pace} ticks before {@code at} it had not; -1 for none. */
    public static long blows(long seed, double at, double pace) {
        long n = (long) Math.floor(at / SLOT);
        Burst b = burst(seed, n);
        double from = (n + b.from) * SLOT;
        return b.great() && at >= from && at - pace < from ? n : -1;
    }

    /** The share of the single blasts that come while the eruption is {@code strength} strong, and how high by their own height. */
    public static double share(double strength) {
        return Math.max(0.12, Math.min(1, 0.1 + 0.9 * strength));
    }

    public static double high(double strength) {
        return Math.max(0.5, Math.min(1.35, 0.5 + 0.5 * strength));
    }

    /** Whether the blast of a slot of {@link IslandJets} comes at all at that strength: the same for the server and every client. */
    public static boolean fires(long seed, long slot, double strength) {
        return SeedHash.rand01(SeedHash.mix(seed ^ slot * 0x9E3779B97F4A7C15L ^ 0x51L)) < share(strength);
    }
}
