package com.jeladastudios.ftsgeology.compat.pmweather;

/**
 * The plain choices behind a bolt of PMWeather's drawn for an eruption's strong stroke ({@link PmWeatherBolts}), kept
 * apart from the game so that each can be tried on its own: which versions of PMWeather it is tried with, how often a
 * bolt may be added, where round a great column's vent the stroke comes down to the ground, and whether a place is
 * near enough the camera to be drawn at all. Nothing here is PMWeather's; no type of the game is used.
 */
public final class PmWeatherBoltMath {

    private PmWeatherBoltMath() {}

    /**
     * The versions of PMWeather the bolt is added for: the line whose names were read (0.17). The names changed from
     * 0.16 to 0.17 (the bolt's class moved and its constructor took a strength), so another line is left alone.
     */
    public static final String VERSION_PREFIX = "0.17.";

    /** The fewest game ticks between two bolts of PMWeather's added for eruptions. */
    public static final long MIN_GAP = 10;

    /**
     * The highest a bolt's foot may stand, blocks: PMWeather draws its bolt from twice its cloud layer's height (630 by
     * default) down to the foot, and nothing for a foot above that layer.
     */
    public static final double MAX_FOOT = 630;

    /** How strong a bolt PMWeather is told of (its own run 1 to 20): a strong stroke's, thick and bright from afar. */
    public static final float STRENGTH = 12f;

    /** The farthest from a great column's vent a stroke comes down, blocks, for a scene of full size. */
    public static final double REACH = 450;

    /** The nearest the farthest may be, blocks, for a small scene: still out of the column's foot. */
    public static final double REACH_LEAST = 120;

    /** Whether a version string of PMWeather's is of the line the bolt is added for. */
    public static boolean versionFits(String version) {
        return version != null && version.startsWith(VERSION_PREFIX);
    }

    /**
     * Whether a bolt may be added at game tick {@code now}, the last one having been added at {@code last}
     * ({@link Long#MIN_VALUE} for none yet). A clock set back (another world, the time set by a command) lets one through.
     */
    public static boolean due(long now, long last) {
        return last == Long.MIN_VALUE || now < last || now - last >= MIN_GAP;
    }

    /** The farthest from the vent a great column's stroke comes down, blocks, for a scene {@code space} times the caldera's. */
    public static double reach(double space) {
        double r = REACH * space;
        if (!(r > REACH_LEAST)) return REACH_LEAST;
        return Math.min(REACH, r);
    }

    /**
     * Where round the vent a great column's stroke comes down, as {x, z} off the vent, blocks: at a bearing and a
     * distance drawn from {@code seed}, between a quarter of {@code reach} and all of it, as evenly over that ring's
     * ground as by chance. The same seed gives the same place, so every viewer of a scene sees the stroke at one place.
     */
    public static double[] place(long seed, double reach) {
        long a = mix(seed), b = mix(a);
        double u = (a >>> 11) * 0x1.0p-53, v = (b >>> 11) * 0x1.0p-53;
        double inner = reach * 0.25;
        // Evenly over the ring's ground: the square of the distance runs evenly between the two radii's squares.
        double d = Math.sqrt(inner * inner + v * (reach * reach - inner * inner));
        double bearing = u * Math.PI * 2;
        return new double[]{Math.cos(bearing) * d, Math.sin(bearing) * d};
    }

    /** Whether a place {@code dx, dz} off the camera, blocks, lies within {@code reach} of it across the ground. */
    public static boolean within(double dx, double dz, double reach) {
        return dx * dx + dz * dz <= reach * reach;
    }

    /** Whether a bolt's foot at height {@code y} can be drawn by PMWeather. */
    public static boolean footFits(double y) {
        return y < MAX_FOOT;
    }

    /** A 64-bit mix (SplitMix64's finaliser), so that seeds a step apart give places far apart. */
    static long mix(long z) {
        z += 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
