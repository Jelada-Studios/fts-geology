// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

/**
 * The relief world's own climate (OWN_CLIMATE), the arithmetic of it, kept apart from the game so it can be tested on
 * its own: a place's warmth from how far south it lies, its rain from its latitude and from what the wind brings it
 * ({@link WindRain}), each broken up by the noises vanilla draws its climate from, and the two of them turned into the
 * temperature and the humidity the climate's list of biomes is asked with.
 *
 * <p>Vanilla draws the temperature and the humidity from two noises that know nothing of the ground or of each other:
 * a desert lay on a coast the wind comes in over, a jungle in a rain shadow, and hot country was desert however wet.
 * Here the list of biomes stays what it is, vanilla's or a terrain mod's, and only the question changes, so every biome
 * of it, another mod's too, still has its place: the place whose climate it is.</p>
 *
 * <p>The scale of both is the biome table's own: temperature bands at -0.45, -0.15, 0.2 and 0.55 (snow, cold,
 * temperate, warm, hot), humidity bands at -0.35, -0.1, 0.1 and 0.3.</p>
 */
public final class ClimateZones {

    private ClimateZones() {}

    /** Blocks from the world's temperate middle north to the coldest country, a pole, and south to the hottest, an equator. */
    public static final double TO_POLE = 11000.0;
    /** How far the zones wander north and south of their line, in blocks, and over what length. */
    private static final double WANDER = 2600.0, WANDER_SCALE = 15000.0;
    /** How much of the temperature is the latitude's, the noise's and a fine noise's of its own. */
    private static final double T_ZONE = 0.58, T_NOISE = 0.68, T_FINE = 0.26, T_MEAN = 0.10;
    /** The same of the wetness, and the wind's. */
    private static final double W_ZONE = 0.30, W_NOISE = 0.65, W_FINE = 0.30, W_WIND = 0.7, W_MEAN = 0.10;
    /** How much of the wetness goes where the ground is a dry country's ({@link #climate}). */
    private static final double W_GROUND = 0.2;
    /** What the wind brings an ordinary place (WindRain): over it a place is wet for its latitude, under it dry. */
    private static final double WIND_MEAN = 0.55;
    /** How big the patches of a climate's variants are (the table's weirdness) against vanilla's noise. */
    static final double VARIANTS = 0.8;
    /** The length of the fine noises, in blocks. */
    private static final double FINE = 1300.0;

    /**
     * How warm a place's latitude is, -1 at a pole to 1 at an equator, 0 at the world's middle: warmer to the south, as
     * the ground's sunny faces are (BeltShift), and turning at the equator and at the pole, so the world has no end where
     * one climate goes on for ever.
     */
    public static double latitude(double z) {
        double s = Math.sin(z * Math.PI / (2.0 * TO_POLE));
        // Straighter than a sine, which lingers at its two ends: as much of the way is temperate as hot or cold.
        return Math.asin(0.96 * s) / Math.asin(0.96);
    }

    /** {@link #latitude} with the zones' own wander, for a column read at {@code x}, {@code z}. */
    static double latitude(long seed, double x, double z) {
        return latitude(z + WANDER * Simplex.fbm(seed ^ 0x1A71L, x, z, WANDER_SCALE, 2, 0.5));
    }

    /**
     * How wet a latitude is for the air's great circulation alone, -1 to 1: the rains of the equator, the dry belt
     * either side of the tropics where the air comes down again (the Sahara, Arabia, the Kalahari), the storms of the
     * middle latitudes, the dry cold of the poles.
     */
    public static double zoneRain(double latitude) {
        double[] at = {-1.0, -0.65, -0.1, 0.2, 0.52, 0.75, 1.0};
        double[] rain = {0.0, 0.2, 0.45, 0.1, -1.0, 0.1, 1.2};
        if (latitude <= at[0]) return rain[0];
        for (int i = 1; i < at.length; i++) {
            if (latitude <= at[i]) {
                double t = (latitude - at[i - 1]) / (at[i] - at[i - 1]);
                return rain[i - 1] + (rain[i] - rain[i - 1]) * t * t * (3 - 2 * t);
            }
        }
        return rain[rain.length - 1];
    }

    /** A place's temperature at the sea's level, in the table's units: its latitude's, broken up by the two noises. */
    public static double warmth(double latitude, double noise, double fine) {
        return T_MEAN + T_ZONE * latitude + T_NOISE * noise + T_FINE * fine;
    }

    /**
     * A place's wetness, in the table's units: its latitude's rain, what the wind brings it ({@link WindRain}, about a
     * half on ordinary country) and the noises.
     */
    public static double wetness(double latitude, double wind, double noise, double fine) {
        return W_MEAN + W_ZONE * zoneRain(latitude) + W_WIND * (wind - WIND_MEAN) + W_NOISE * noise + W_FINE * fine;
    }

    /** The fine noise of the temperature and of the wetness: {@code which} 0 or 1. */
    static double fine(long seed, double x, double z, int which) {
        return Simplex.fbm(seed ^ (which == 0 ? 0x7E3FL : 0x3C19L), x, z, FINE, 2, 0.5);
    }

    /** The table's edges between its five temperature bands. */
    private static final double SNOW = -0.45, COLD = -0.15, WARM = 0.2, HOT = 0.55;

    /**
     * How dry the biomes of a temperature and a humidity of the table are, 0 to 1. Vanilla's deserts and badlands are its
     * hottest band, whatever the humidity; its savannas the warm band's driest.
     */
    static double dryness(double t, double h) {
        double hot = ReliefGround.smooth((t - 0.45) / 0.2);
        double savanna = 0.6 * ReliefGround.smooth((-0.05 - h) / 0.35) * ReliefGround.smooth((t - 0.05) / 0.2);
        return Math.max(hot, savanna);
    }

    /** Whether a temperature of the table is its hot band's: deserts and badlands. */
    public static boolean desert(double temperature) {
        return temperature >= HOT;
    }

    /** Where the warm band begins in a climate this wet: dry steppe turns to savanna sooner than wet forest to jungle. */
    static double warmFrom(double wetness) {
        return 0.25 + 0.12 * ReliefGround.smooth((wetness + 0.1) / 0.3);
    }

    /**
     * Where the hot band begins, the table's deserts and badlands: only in dry country, and the drier the sooner. Hot
     * country that has its rain is savanna, dry forest and jungle, the warm band's, however hot it is.
     */
    static double hotFrom(double wetness) {
        return 0.36 + 1.3 * ReliefGround.smooth((wetness + 0.36) / 0.55);
    }

    /**
     * The temperature the list of biomes is asked with, for a place's warmth and wetness. It climbs with the warmth
     * through the table's bands, each band entered where the climate enters it ({@link #warmFrom}, {@link #hotFrom}).
     */
    public static double temperature(double warmth, double wetness) {
        double warm = warmFrom(wetness), hot = hotFrom(wetness);
        if (warmth <= COLD) return warmth;
        if (warmth <= warm) return ReliefGround.lerp((warmth - COLD) / (warm - COLD), COLD, WARM);
        if (warmth <= hot) return ReliefGround.lerp((warmth - warm) / (hot - warm), WARM, HOT);
        return Math.min(HOT + warmth - hot, 1.5);
    }

    /**
     * A column's climate, into {@code out}: the temperature and the humidity the list of biomes is asked with, the
     * temperature its sea is chosen by, and its true warmth and wetness, in the same units, for all that reads degrees
     * or damp rather than a place in the list.
     *
     * @param x,z     where the zones and the fine noises are read, at the world's own biome size
     * @param tn,hn   vanilla's temperature and humidity noises there
     * @param wind    the rain the wind brings the column ({@link WindRain})
     * @param dry     how dry the noises alone make the country at the column itself, as the ground reads them
     * @param offset  the world's own temperature offset
     */
    static void climate(long seed, double x, double z, double tn, double hn, double dry, double wind, double offset, double[] out) {
        double latitude = latitude(seed, x, z);
        double warmth = warmth(latitude, tn, fine(seed, x, z, 0)) + offset;
        // Drier where the noises alone are a dry country's: the ground still reads those, and its lakes with no way out
        // lie there (ReliefBasins). A salt lake in a jungle would be the one without the other.
        double wetness = wetness(latitude, wind, hn, fine(seed, x, z, 1)) - W_GROUND * dry;
        out[0] = temperature(warmth, wetness);
        double humidity = humidity(warmth, wetness);
        out[1] = listed(out[0], humidity);
        out[2] = warmth;
        // A desert's list temperature is over its warmth, and it is as hot as its list says; elsewhere the warmth.
        out[3] = Math.max(out[0], warmth);
        out[4] = humidity;
    }

    /** How far round a cold place the snow country is looked for, in blocks, and how many of the eight places must be cold. */
    static final int LONE_REACH = 220, LONE_LEAST = 3;
    /** How far under the snowy band's edge a dip may go and still be asked about: a deeper one is wide enough by itself. */
    private static final double LONE_DEEP = 0.2;

    /** A place's true warmth, by where it lies from the one asked about. */
    @FunctionalInterface
    interface Around {
        double warmth(int dx, int dz);
    }

    /**
     * The list's temperature {@code t} with no snow country in it that stands alone (WHOLE_WATERS): where the noises only
     * just dip into the list's snowy band, a round patch of snowy plains a hundred blocks across lay by itself in a green
     * meadow. A place just inside the band whose surroundings are mostly out of it is taken for the band beside it. Only
     * what the list is asked with changes: the place's own warmth, which the belts and the snow line read, keeps its dip.
     */
    static double snowless(double t, Around around) {
        if (t >= SNOW || t < SNOW - LONE_DEEP) return t;
        int cold = 0, half = (int) Math.round(LONE_REACH * 0.7071);
        for (int i = 0; i < 8; i++) {
            int dx = i % 4 == 2 ? 0 : i > 2 && i < 6 ? -1 : 1, dz = i % 4 == 0 ? 0 : i < 4 ? 1 : -1;
            int reach = dx == 0 || dz == 0 ? LONE_REACH : half;
            if (around.warmth(dx * reach, dz * reach) < SNOW && ++cold >= LONE_LEAST) return t;
        }
        return SNOW + 0.01;
    }

    /** The true warmth {@link #climate} gives a column, by itself. */
    static double warmthAt(long seed, double x, double z, double tn, double offset) {
        return warmth(latitude(seed, x, z), tn, fine(seed, x, z, 0)) + offset;
    }

    /** A place's humidity: the wetness, less what the heat takes back into the air. */
    public static double humidity(double warmth, double wetness) {
        return wetness - 0.12 * ReliefGround.smooth((warmth - 0.2) / 0.5);
    }

    /** What the hot band's humidity is, and what the list is asked with for it ({@link #listed}). */
    private static final double[] HOT_DAMP = {-1.0, -0.60, -0.44, -0.1}, HOT_LISTED = {-0.6, -0.1, 0.1, 0.6};

    /**
     * The humidity the list of biomes is asked with, for a list's temperature and a place's humidity. Only dry country
     * comes into the list's hot band, and the list spreads that band over all its humidities: the wooded badlands stand
     * in its wetter half, and other mods' savannas and dry woods with them, and asked with the desert's own humidity they
     * were nowhere. So a desert's dampness, the driest to the least dry of them, is laid over the list's whole width.
     */
    static double listed(double temperature, double humidity) {
        if (!desert(temperature)) return humidity;
        if (humidity <= HOT_DAMP[0]) return HOT_LISTED[0];
        for (int i = 1; i < HOT_DAMP.length; i++) {
            if (humidity <= HOT_DAMP[i]) {
                return ReliefGround.lerp((humidity - HOT_DAMP[i - 1]) / (HOT_DAMP[i] - HOT_DAMP[i - 1]), HOT_LISTED[i - 1], HOT_LISTED[i]);
            }
        }
        return HOT_LISTED[HOT_LISTED.length - 1];
    }
}
