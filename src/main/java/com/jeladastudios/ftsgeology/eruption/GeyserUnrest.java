// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.eruption;

import com.jeladastudios.ftsgeology.util.SeedHash;

/**
 * Loaded-time responses to nearby unrest. The core's position chooses whether it becomes a frequent
 * player and its short quiet wait, so neither loading order nor a restart rerolls that choice.
 * A live cooldown records the greatest unrest already applied: only a further rise can shorten it,
 * using a ratio of factors rather than multiplying the entire factor again every second.
 */
public final class GeyserUnrest {
    private GeyserUnrest() {}
    private static final long CHOICE_SALT = 0x474559534552L, WAIT_SALT = 0x554E52455354L;
    private static final double CONTINUOUS_AT = 0.85;
    private static final double SHORT_ERUPTION = 0.8;

    public static double clamp(double near) {
        return Double.isNaN(near) ? 0.0 : Math.max(0.0, Math.min(1.0, near));
    }

    public static double waitFactor(double near) {
        return 1.0 / (1.0 + 4.0 * clamp(near));
    }

    public static boolean frequent(long position, double near) {
        return clamp(near) >= CONTINUOUS_AT && (SeedHash.mix(position ^ CHOICE_SALT) & 3L) == 0;
    }

    /** A stable quiet wait, inclusive of both ends, for the frequent quarter of cores. */
    public static int shortWait(long position) {
        return 30 + (int) Long.remainderUnsigned(SeedHash.mix(position ^ WAIT_SALT), 61);
    }

    /** Applied once to the final quiet time, after the ordinary cycle and groundwater rules. */
    public static int cooldown(int seconds, long position, double near) {
        if (clamp(near) == 0.0 || seconds <= 0) return seconds;
        int reduced = (int) Math.ceil(seconds * waitFactor(near));
        return frequent(position, near) ? Math.max(30, Math.min(shortWait(position), reduced)) : reduced;
    }

    /** A small per-second chance, only sampled by the caller while unrest exceeds the applied value. */
    public static double cutChance(double near) { return 0.08 * clamp(near); }

    /** Reduces an existing wait without ever postponing an eruption already close to playing. */
    public static int remaining(int seconds, long position, double applied, double near) {
        if (clamp(near) <= clamp(applied) || seconds <= 0) return seconds;
        int reduced = (int) Math.ceil(seconds * waitFactor(near) / waitFactor(applied));
        if (frequent(position, near)) reduced = Math.max(30, Math.min(shortWait(position), reduced));
        return Math.min(seconds, reduced);
    }

    /** Slightly shorter water play at the strongest unrest; the class and preplay stay unchanged. */
    public static int waterTicks(int ticks, long position, double near) {
        if (!frequent(position, near)) return ticks;
        return Math.min(ticks, Math.max(20, (int) Math.round(ticks * SHORT_ERUPTION)));
    }
}
