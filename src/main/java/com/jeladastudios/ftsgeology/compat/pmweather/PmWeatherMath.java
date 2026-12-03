package com.jeladastudios.ftsgeology.compat.pmweather;

/**
 * The sums the readings taken from PMWeather need, kept apart from the game: miles an hour into metres a second and
 * knots, the air's relative humidity from its temperature and its dew point, where a storm moving in a straight line
 * comes nearest a place and when it reaches it, and the two public scales a storm's wind is named by. Nothing here is
 * PMWeather's: the formulas are the textbook's and the scales are the weather services' own. No type of the game is
 * used, so each can be tried on its own.
 */
public final class PmWeatherMath {

    private PmWeatherMath() {}

    /** Metres a second in a mile an hour. */
    public static final double MPS_PER_MPH = 0.44704;

    /** Knots in a metre a second. */
    public static final double KNOTS_PER_MPS = 1.94384;

    public static double mphToMps(double mph) {
        return mph * MPS_PER_MPH;
    }

    public static double mphToKnots(double mph) {
        return mph * MPS_PER_MPH * KNOTS_PER_MPS;
    }

    /**
     * The air's relative humidity, 0 to 1, from its temperature and its dew point in degrees C, by the Magnus formula:
     * the vapour the air holds (what would saturate it at the dew point) over what would saturate it as warm as it is.
     * A dew point over the temperature reads 1; a reading that is no number gives none.
     */
    public static double relativeHumidity(double temperature, double dewPoint) {
        double rh = Math.exp(17.625 * dewPoint / (243.04 + dewPoint) - 17.625 * temperature / (243.04 + temperature));
        if (Double.isNaN(rh)) return Double.NaN;
        return Math.max(0, Math.min(1, rh));
    }

    /**
     * The bearing a wind comes from, degrees from north through east (0 north, 90 east), for a wind blowing towards
     * +x and +z: north is -z, and it comes from the other way than it blows.
     */
    public static double bearingFrom(double towardX, double towardZ) {
        return (Math.toDegrees(Math.atan2(-towardX, towardZ)) % 360.0 + 360.0) % 360.0;
    }

    /**
     * How long from now a storm at {@code sx, sz} moving {@code vx, vz} a tick is nearest a place, ticks: 0 for one
     * standing still or already moving away, whose nearest is now.
     */
    public static double closestApproachTicks(double sx, double sz, double vx, double vz, double px, double pz) {
        double v2 = vx * vx + vz * vz;
        if (!(v2 > 0)) return 0;
        return Math.max(0, ((px - sx) * vx + (pz - sz) * vz) / v2);
    }

    /** How near the place that storm comes on its straight line, from now on, in the units of its place. */
    public static double closestApproachDistance(double sx, double sz, double vx, double vz, double px, double pz) {
        double t = closestApproachTicks(sx, sz, vx, vz, px, pz);
        return Math.hypot(sx + vx * t - px, sz + vz * t - pz);
    }

    /**
     * How long from now that storm's middle first lies within {@code reach} of the place, ticks: 0 where it already
     * does, and no number where its straight line never brings it that near (it passes wide, stands still, or is
     * moving away).
     */
    public static double arrivalTicks(double sx, double sz, double vx, double vz, double px, double pz, double reach) {
        double dx = sx - px, dz = sz - pz;
        double c = dx * dx + dz * dz - reach * reach;
        if (c <= 0) return 0;
        double a = vx * vx + vz * vz;
        if (!(a > 0)) return Double.NaN;
        double b = 2 * (dx * vx + dz * vz);
        double disc = b * b - 4 * a * c;
        if (disc < 0) return Double.NaN;
        double t = (-b - Math.sqrt(disc)) / (2 * a);
        return t >= 0 ? t : Double.NaN;
    }

    /**
     * A tornado's place on the Enhanced Fujita scale for its wind in miles an hour, 0 to 5, or -1 for a wind under the
     * scale's foot of 65: EF0 from 65, EF1 from 86, EF2 from 111, EF3 from 136, EF4 from 166, EF5 over 200.
     */
    public static int efScale(double mph) {
        if (!(mph >= 65)) return -1;
        if (mph < 86) return 0;
        if (mph < 111) return 1;
        if (mph < 136) return 2;
        if (mph < 166) return 3;
        return mph <= 200 ? 4 : 5;
    }

    /**
     * A tropical cyclone's category on the Saffir-Simpson scale for its wind in miles an hour, 1 to 5, or 0 under a
     * hurricane's 74: category 1 from 74, 2 from 96, 3 from 111, 4 from 130, 5 from 157.
     */
    public static int hurricaneCategory(double mph) {
        if (!(mph >= 74)) return 0;
        if (mph < 96) return 1;
        if (mph < 111) return 2;
        if (mph < 130) return 3;
        return mph < 157 ? 4 : 5;
    }

    /**
     * Ticks ahead past which the storms out now count for nothing in a forecast: they live some five to fifteen game
     * hours, turn and die, and new ones form that are not known yet, so a straight line is trusted less the further it
     * goes, and not at all from six game hours on.
     */
    public static final double STORM_HORIZON = 6000;

    /** How much a storm's straight line counts {@code ahead} ticks from now, 1 now down to 0 at {@link #STORM_HORIZON}. */
    public static double stormWeight(double ahead) {
        if (!(ahead > 0)) return 1;
        return Math.max(0, 1 - ahead / STORM_HORIZON);
    }

    /**
     * How likely it rains at a time for a rain's strength then, 0 to 1: none under half of {@code wet} (the strength
     * from which it counts as rain at all), sure from one and a half of it, in a straight ramp between, so that a
     * reading on the edge is a half chance.
     */
    public static double wetChance(double rain, double wet) {
        if (!(rain > 0) || !(wet > 0)) return 0;
        return Math.max(0, Math.min(1, (rain - 0.5 * wet) / wet));
    }

    /**
     * How likely thunder is in some hours under a thundercloud of a strength, 0 to 1 (its background lightning falls
     * the oftener the thicker that cloud): two and a half times it, never above 0.95.
     */
    public static double thunderChance(double thunderCloud) {
        if (!(thunderCloud > 0)) return 0;
        return Math.min(0.95, 2.5 * thunderCloud);
    }

    /** Two chances of things that do not hang on each other, together: how likely at least one of them is. */
    public static double either(double a, double b) {
        return 1 - (1 - a) * (1 - b);
    }

    /**
     * Whether readings kept since tick {@code at} are to be read afresh at tick {@code now}: never kept yet
     * ({@code at} is {@link Long#MIN_VALUE}, where {@code now - at} would run over to a number below nought), kept
     * {@code keep} ticks or longer, or kept at a tick still to come (the world's clock set back).
     */
    /** Nearer than this a stroke's thunder is PMWeather's "next" recording, and nearer than the second its "near". */
    public static final double THUNDER_NEXT = 60, THUNDER_NEAR = 600;

    /**
     * Which of PMWeather's thunder recordings fits a stroke: its sounds are made for three distances (next to the
     * listener, near, far) and for two kinds of stroke, the strong positive and the common negative. The path of the
     * sound's id in PMWeather's namespace.
     *
     * @param distance slant distance from the listener to the stroke, blocks
     * @param strong   one of the strong strokes
     */
    public static String thunderSound(double distance, boolean strong) {
        String kind = strong ? "positive_" : "negative_";
        return kind + (distance < THUNDER_NEXT ? "next" : distance < THUNDER_NEAR ? "near" : "far");
    }

    /**
     * How long a peal of PMWeather's thunder is counted as sounding, seconds at its own pitch: its recordings run from
     * nine seconds to three quarters of a minute, and a peal counted for as long as the longest would keep every
     * other one out. The body of it is heard; its tail is let go (ThunderVoice fades it out).
     *
     * @param sound the path {@link #thunderSound} gave
     */
    public static double thunderSeconds(String sound) {
        if (sound.startsWith("positive_")) return 18;
        return sound.endsWith("_next") ? 9 : 14;
    }

    public static boolean stale(long now, long at, long keep) {
        return at == Long.MIN_VALUE || now < at || now - at >= keep;
    }
}
