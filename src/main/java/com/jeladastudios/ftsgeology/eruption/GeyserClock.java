// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.eruption;

/**
 * A small block geyser's cycle (geyser_nozzle), the same on every client: worked out from the game time, which the
 * server keeps every client in step with, and from where the lip is, so no two geysers keep time together and nothing
 * is ever sent.
 *
 * <p>Eight to twenty minutes a cycle: a long quiet with a thin wisp, about a minute of preplay -- short bursts of steam
 * and spattering drops --, the water column, ten to thirty seconds for a small one and thirty to sixty for a middling
 * one, and then the steam phase, one and a half times as long as the water.</p>
 *
 * <p>Under Yellowstone's unrest (YellowstoneUnrest) the geysers on its caldera go faster and faster as the eruption
 * nears: each one's clock runs ahead of the game's, by up to {@link #UNREST_RATE} times at the end, the more the nearer
 * the caldera. The clock is the game time warped by the unrest's window, worked out in one step (the rate grows
 * straight with the unrest), so no geyser jumps in its cycle as the unrest grows, and after the window it keeps the lead
 * it gained. The window, a few numbers, is the one thing the server sends ({@link #window(Window)}).</p>
 */
public final class GeyserClock {

    private GeyserClock() {}

    public static final int QUIET = 0, PREPLAY = 1, WATER = 2, STEAM = 3;

    /** How many times faster than the game's a geyser's clock runs at the very end of the unrest, on the caldera. */
    public static final double UNREST_RATE = 2.5;
    /**
     * The last ticks before the eruption, two minutes, in which every geyser on the caldera plays without a stop, the
     * cored ones (GeyserCoreBlockEntity) and the block ones alike.
     */
    public static final int FINALE = 2400;
    /** The share of the unrest ({@link #share}) a place needs to be on the caldera for the finale. */
    public static final double FINALE_SHARE = 0.5;

    /**
     * Ticks left of the finale at this place and game time, the stretch it plays without a stop; -1 outside it: no
     * window, before its last two minutes, from the eruption on, or off the caldera.
     */
    public static long finaleLeft(Window w, double x, double z, long gameTime) {
        if (w == null || gameTime >= w.end() || gameTime < Math.max(w.from(), w.end() - FINALE)) return -1;
        return share(x - w.x(), z - w.z(), w.turn()) >= FINALE_SHARE ? w.end() - gameTime : -1;
    }

    /**
     * Yellowstone's unrest as the geysers' clocks need it: its first and last tick (the eruption), and where its
     * caldera lies (middle, and the way its long axis is turned, radians). The geysers' clocks read only these.
     *
     * <p>And {@code points}: the caldera's middle and its four basins' middles on the ground, in that order
     * (YellowstoneUnrest.points), for the steam and ash a client draws rising over them before the eruption
     * (PrecursorPlume). A client far off has none of that ground loaded, and a plume would stand at a guessed height.
     * Empty where none were told.</p>
     */
    public record Window(long from, long end, int x, int z, float turn, java.util.List<net.minecraft.core.BlockPos> points) {
        public Window {
            points = points == null ? java.util.List.of() : java.util.List.copyOf(points);
        }

        /** A window without the caldera's points: all the geysers' clocks need. */
        public Window(long from, long end, int x, int z, float turn) {
            this(from, end, x, z, turn, java.util.List.of());
        }
    }

    private static volatile Window window;

    /** The unrest's window now (from the server's own record, or as it sent it to a client); null for none. */
    public static void window(Window w) {
        window = w;
    }

    public static Window window() {
        return window;
    }

    /**
     * How much of the unrest a place has, 0 to 1: all of it on the caldera (an ellipse 1200 by 800 blocks, turned), none
     * from half as far again out.
     */
    public static double share(double dx, double dz, double turn) {
        double c = Math.cos(turn), s = Math.sin(turn);
        // In the caldera's own frame, as ReliefYellowstone.world lays it out.
        double along = dx * c - dz * s, across = dx * s + dz * c;
        double e = Math.sqrt(along * along / (1200.0 * 1200.0) + across * across / (800.0 * 800.0));
        double k = Math.max(0, Math.min(1, (1.5 - e) / 0.5));
        return k * k * (3 - 2 * k);
    }

    /**
     * A geyser's own clock at a game time: the game time, with the lead the unrest has given it. The rate is
     * {@code 1 + (UNREST_RATE - 1) * share * progress}, progress running straight from 0 to 1 over the window; its
     * integral is {@code (t - from)^2 / (2 (end - from))} inside the window and half the window after it.
     */
    public static long clock(long key, long gameTime, Window w) {
        if (w == null || gameTime <= w.from() || w.end() <= w.from()) return gameTime;
        long length = w.end() - w.from();
        double into = Math.min(gameTime, w.end()) - w.from();
        double gained = into * into / (2.0 * length);
        int x = (int) (key >> 38), z = (int) (key << 26 >> 38);
        double lead = (UNREST_RATE - 1) * share(x + 0.5 - w.x(), z + 0.5 - w.z(), w.turn()) * gained;
        return gameTime + (long) lead;
    }

    /**
     * How many times as fast as the game's a geyser's clock runs at a game time ({@link #clock}'s own rate): 1 with no
     * window, before it and after it, up to {@link #UNREST_RATE} at its end on the caldera.
     */
    public static double rate(long key, long gameTime, Window w) {
        if (w == null || gameTime <= w.from() || gameTime >= w.end() || w.end() <= w.from()) return 1.0;
        int x = (int) (key >> 38), z = (int) (key << 26 >> 38);
        double progress = (gameTime - w.from()) / (double) (w.end() - w.from());
        return 1.0 + (UNREST_RATE - 1) * share(x + 0.5 - w.x(), z + 0.5 - w.z(), w.turn()) * progress;
    }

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

    /** Ticks a whole cycle takes: eight to twenty minutes, including at least a minute and a half of quiet. */
    public static int period(long key, int cls) {
        int p = 9600 + (int) Long.remainderUnsigned(mix(key), 14401);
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
        Window unrest = window;
        // The finale: water from the start of the last two minutes until the eruption, without a break.
        long finale = finaleLeft(unrest, (int) (key >> 38) + 0.5, (int) (key << 26 >> 38) + 0.5, gameTime);
        if (finale >= 0) return new int[]{WATER, (int) (FINALE - finale), FINALE};
        gameTime = clock(key, gameTime, unrest);
        int p = period(key, cls);
        int r = preplayTicks(key), w = waterTicks(key, cls), s = GeyserClass.steamTicks(w);
        int t = cycleTick(key, gameTime, p);
        int quiet = p - r - w - s;
        if (t < quiet) return new int[]{QUIET, t, quiet};
        t -= quiet;
        if (t < r) return new int[]{PREPLAY, t, r};
        t -= r;
        if (t < w) return new int[]{WATER, t, w};
        return new int[]{STEAM, t - w, s};
    }

    /** A newly discovered active lip waits for the next quiet, without moving the shared clock. */
    public static int ticksUntilQuiet(long key, int cls, long gameTime) {
        gameTime = clock(key, gameTime, window);
        int p = period(key, cls);
        int t = cycleTick(key, gameTime, p);
        int water = waterTicks(key, cls);
        int quiet = p - preplayTicks(key) - water - GeyserClass.steamTicks(water);
        return t < quiet ? 0 : p - t;
    }

    private static int cycleTick(long key, long gameTime, int period) {
        long offset = Long.remainderUnsigned(mix(key) >>> 20, period);
        return (int) ((Math.floorMod(gameTime, (long) period) + offset) % period);
    }
}
