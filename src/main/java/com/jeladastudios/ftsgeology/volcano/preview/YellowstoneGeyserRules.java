// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.util.SeedHash;

/** Pure loaded-geyser responses. Position keeps each choice stable across saves and progress steps. */
public final class YellowstoneGeyserRules {
    private YellowstoneGeyserRules() {}
    public static double progress(long now, long from, long end) {
        return Math.max(0, Math.min(1, (now - from) / (double) Math.max(1, end - from)));
    }
    public static double frequentShare(double progress) {
        return 0.4 * Math.max(0, Math.min(1, (progress - 0.3) / 0.7));
    }
    private static double choice(long pos) { return SeedHash.rand01(SeedHash.mix(pos ^ 0x7E57AB1EL)); }
    public static boolean frequent(long pos, double progress) { return choice(pos) < frequentShare(progress); }
    /**
     * The share of geysers that play almost without a break: none until three quarters of the way, then a tenth,
     * growing to a third and more as the eruption nears (always within the frequent ones).
     */
    public static double continuousShare(double progress) {
        return progress < 0.75 ? 0 : 0.1 + 0.25 * Math.min(1, (progress - 0.75) / 0.25);
    }
    public static boolean continuous(long pos, double progress) { return choice(pos) < continuousShare(progress); }
    public static int delay(long pos, int step) {
        return (int) Long.remainderUnsigned(SeedHash.mix(pos ^ (step * 0x7E57L)), 60);
    }
    public static int oldFaithfulInterval(int normal, long pos, double progress) {
        double p = Math.max(0, Math.min(1, progress));
        int end = 180 + (int) Long.remainderUnsigned(SeedHash.mix(pos), 121);
        return (int) Math.round(p <= 0.6 ? normal + (360 - normal) * p / 0.6
                : 360 + (end - 360) * (p - 0.6) / 0.4);
    }
    /** How much the unrest at this progress divides a wait by (the cut quiet makes, before its own floors). */
    public static double divisor(double progress) {
        return 1 + 4 * (0.35 + 0.65 * Math.max(0, Math.min(1, progress)));
    }

    public static int quiet(int normalQuiet, long pos, double progress, boolean oldFaithful, int occupied) {
        if (progress < 0) return normalQuiet;
        if (oldFaithful) return Math.min(normalQuiet,
                Math.max(0, oldFaithfulInterval(normalQuiet + occupied, pos, progress) - occupied));
        int wait = (int) Math.ceil(normalQuiet / (1 + 4 * (0.35 + 0.65 * progress)));
        if (continuous(pos, progress)) return Math.min(wait, 20 + delay(pos, 0) * 40 / 59);
        if (frequent(pos, progress)) return Math.min(wait, 60 + delay(pos, 1));
        return wait;
    }
    /** Ticks between signs: two and a half minutes, from three fifths one, in the last stretch half a minute. */
    public static int signGap(double progress) { return progress >= 0.85 ? 600 : progress >= 0.6 ? 1200 : 3000; }
    public static boolean safeSpacing(double distance, int radius) { return distance >= radius + 8; }
}
