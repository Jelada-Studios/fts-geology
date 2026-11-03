package com.jeladastudios.ftsgeology.eruption;

/**
 * A small block geyser's cycle (geyser_nozzle), the same on every client: worked out from the game time, which the
 * server keeps every client in step with, and from where the lip is, so no two geysers keep time together and nothing
 * is ever sent.
 *
 * <p>Three to eight minutes a cycle: a long quiet with a thin wisp, about a minute of preplay -- short bursts of steam
 * and spattering drops --, the water column, ten to thirty seconds for a small one and thirty to sixty for a middling
 * one, and then the steam phase, one and a half times as long as the water.</p>
 */
public final class GeyserClock {

    private GeyserClock() {}

    public static final int QUIET = 0, PREPLAY = 1, WATER = 2, STEAM = 3;

    /** The quiet a cycle keeps at the least, ticks. */
    static final int LEAST_QUIET = 1800;

    /** Mixes a lip's packed position into its own dice; no world seed, which a client does not know. */
    static long mix(long key) {
        long z = key * 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** Ticks the water plays: 10-30 s small, 30-60 s middling. */
    public static int waterTicks(long key, int cls) {
        long h = mix(key);
        return cls == GeyserClass.SMALL ? 200 + (int) Long.remainderUnsigned(h >>> 16, 401)
                : 600 + (int) Long.remainderUnsigned(h >>> 16, 601);
    }

    /** Ticks of preplay before it goes: thirty seconds to a minute. */
    public static int preplayTicks(long key) {
        return 600 + (int) Long.remainderUnsigned(mix(key) >>> 32, 601);
    }

    /** Ticks a whole cycle takes: three to eight minutes, and never so short the quiet is under a minute and a half. */
    public static int period(long key, int cls) {
        int p = 3600 + (int) Long.remainderUnsigned(mix(key), 6001);
        int w = waterTicks(key, cls);
        return Math.max(p, preplayTicks(key) + w + GeyserClass.steamTicks(w) + LEAST_QUIET);
    }

    /** How high the water goes, blocks: 8-12 small, 15-20 middling. */
    public static int columnHeight(long key, int cls) {
        long h = mix(key) >>> 48;
        return cls == GeyserClass.SMALL ? 8 + (int) (h % 5) : 15 + (int) (h % 6);
    }

    /**
     * Where in its cycle the geyser is at this game time.
     *
     * @return {stage, ticks into the stage, ticks the stage lasts}
     */
    public static int[] at(long key, int cls, long gameTime) {
        int p = period(key, cls);
        int r = preplayTicks(key), w = waterTicks(key, cls), s = GeyserClass.steamTicks(w);
        long offset = Long.remainderUnsigned(mix(key) >>> 20, p);
        int t = (int) Math.floorMod(gameTime + offset, (long) p);
        int quiet = p - r - w - s;
        if (t < quiet) return new int[]{QUIET, t, quiet};
        t -= quiet;
        if (t < r) return new int[]{PREPLAY, t, r};
        t -= r;
        if (t < w) return new int[]{WATER, t, w};
        return new int[]{STEAM, t - w, s};
    }
}
