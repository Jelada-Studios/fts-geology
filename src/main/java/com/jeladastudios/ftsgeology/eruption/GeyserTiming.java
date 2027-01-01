// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.eruption;

import com.jeladastudios.ftsgeology.util.SeedHash;

/**
 * A natural core's waiting times, in seconds of loaded simulation. Position gives each vent its own first wait
 * and preplay; the eruption number salts later intervals. These clocks never consume the placement dice and never
 * read the wall clock, so finding a new vent cannot change its neighbours or advance an unloaded chamber.
 *
 * <p>The interval is measured from one eruption's onset to the next. A short large eruption is followed by about
 * two thirds of its ordinary interval; one that played for at least two and a half minutes uses the upper part.
 * The caller takes the elapsed eruption, recharge and next preplay off that interval when it sets the quiet wait.</p>
 */
public final class GeyserTiming {
    private GeyserTiming() {}

    /** First quiet wait: small 2-10 min, middling 5-20 min, large 5-15 min. */
    public static int firstWaitSeconds(long position, int magnitude) {
        return switch (GeyserClass.of(magnitude)) {
            case GeyserClass.SMALL -> between(position, 0xF1757L, 120, 600);
            case GeyserClass.MEDIUM -> between(position, 0xF1757L, 300, 1_200);
            default -> between(position, 0xF1757L, 300, 900);
        };
    }

    /** Minimum splashing before water: small 30-60 s, middling 60-120 s, large 120-300 s. */
    public static int preplaySeconds(long position, int magnitude) {
        return switch (GeyserClass.of(magnitude)) {
            case GeyserClass.SMALL -> between(position, 0xBABB1EL, 30, 60);
            case GeyserClass.MEDIUM -> between(position, 0xBABB1EL, 60, 120);
            default -> between(position, 0xBABB1EL, 120, 300);
        };
    }

    /** Intervals before heat, groundwater and earthquake effects: 20-45, 40-80 and 60-110 minutes. */
    public static int intervalSeconds(long position, int magnitude, int eruptionNumber, int waterTicks, double scale) {
        return intervalSeconds(position, magnitude, eruptionNumber, waterTicks, (int) Math.round(3_000 / SHORT_SHARE), scale);
    }

    /**
     * The same, the eruption just over counted short against {@code fullTicks}, the water a full eruption of its class
     * plays: under {@link #SHORT_SHARE} of that is a short one.
     */
    public static int intervalSeconds(long position, int magnitude, int eruptionNumber, int waterTicks, int fullTicks, double scale) {
        long key = position ^ ((long) eruptionNumber * 0x9E3779B97F4A7C15L);
        int seconds = switch (GeyserClass.of(magnitude)) {
            case GeyserClass.SMALL -> between(key, 0x1A7E2L, 1_200, 2_700);
            case GeyserClass.MEDIUM -> between(key, 0x1A7E2L, 2_400, 4_800);
            default -> waterTicks < SHORT_SHARE * fullTicks
                    ? (int) Math.round(between(key, 0x1A7E2L, 3_600, 6_600) * 0.65)
                    : between(key, 0x1A7E2L, 5_100, 6_600);
        };
        return (int) Math.max(1, Math.min(Integer.MAX_VALUE / 2, Math.round(seconds * scale)));
    }

    /** How much of a full eruption's water counts as a short one. */
    public static final double SHORT_SHARE = 0.78;

    /**
     * How much of its class's full water a natural large geyser's eruption plays, from its place and the eruption's
     * number: some short, some full, as Old Faithful's do, so its intervals alternate as they follow them.
     */
    public static double eruptionShare(long position, int eruptionNumber) {
        long key = position ^ ((long) eruptionNumber * 0x632BE59BD9B4E019L);
        return 0.55 + 0.45 * (between(key, 0x5A4EL, 0, 1_000) / 1_000.0);
    }

    /** Quiet seconds still owed after the preceding play and recharge, allowing for the next preplay. */
    public static int quietSeconds(int interval, int eruptionTicks, int rechargeSeconds, int preplaySeconds) {
        long elapsed = (Math.max(0, (long) eruptionTicks) + 19) / 20 + Math.max(0, (long) rechargeSeconds);
        // One second in HEATING follows COOLING before PRESSURIZING begins.
        return (int) Math.max(1, (long) interval - elapsed - preplaySeconds - 1);
    }

    /** Smoothly stronger spurts as the warning approaches its minimum length. */
    public static double preplayStrength(int age, int duration) {
        double t = Math.max(0, Math.min(1, age / (double) Math.max(1, duration)));
        return t * t * (3 - 2 * t);
    }

    private static int between(long position, long salt, int min, int max) {
        return min + (int) Long.remainderUnsigned(SeedHash.mix(position ^ salt), max - min + 1L);
    }
}
