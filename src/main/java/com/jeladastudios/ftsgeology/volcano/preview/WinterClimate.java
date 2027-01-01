// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

/**
 * The numbers of a volcanic winter ({@link VolcanicWinter}): how much colder the air is at a place and time after a
 * caldera's eruption, and what that does to the weather's own temperature, to crops and to the sky. Pure numbers.
 *
 * <p>A great eruption puts sulphur into the high air, where it hangs as a haze for years and keeps the sun off: the
 * year after Tambora (1815) was the "year without a summer" half a world away, and a super-eruption's haze is reckoned
 * to cool the world by several degrees for a few years. Here the cold is worst round the caldera and a good third of
 * that everywhere else; it builds up over a few days as the haze spreads (so it takes over smoothly from the ash veil's
 * own cold), holds through the first third of its length, and fades to nothing by its end.</p>
 */
public final class WinterClimate {

    private WinterClimate() {}

    /** A degree C in the game's biome temperature: the mod's thermometers read 25 C to the unit (Atmosphere). */
    public static final float TEMPERATURE_PER_DEGREE = 0.04f;
    /**
     * The share of the cold at the caldera that reaches everywhere, the cold at the caldera past which the far cold
     * grows no more, degrees, and the distance the cold falls off over, blocks. The far cold is 2.5 degrees at the worst
     * of any winter set to {@link #FAR_NEAR} at the caldera or colder: what the whole world gets is the haze's own, and a
     * colder setting is colder round the caldera only ({@link #farOf}).
     */
    static final double FAR_SHARE = 2.5 / 7.0, FAR_NEAR = 7.0, REACH = 16_000;
    /** Ticks the cold takes to build at the most, and the share of its length it holds at its worst. */
    static final double BUILD_MOST = 5.0 * AshSky.DAY, HOLD = 1.0 / 3.0;
    /** Crops never slower than this share of their pace. */
    static final double MIN_PACE = 0.3;
    /** The sky's haze a degree of cold, and its most: far under where the game's own clouds are hidden. */
    static final double HAZE_PER_DEGREE = 0.12 / 7.0, HAZE_MOST = 0.15;

    /** How much of its cold a winter has at {@code age} ticks after its blast, of {@code length} ticks: 0 to 1. */
    public static double timeFactor(double age, double length) {
        if (length <= 0 || age <= 0 || age >= length) return 0;
        return AshSky.smooth(0, Math.min(BUILD_MOST, length / 12.0), age) * (1 - AshSky.smooth(HOLD * length, length, age));
    }

    /** Degrees colder {@code distance} blocks from the caldera, with {@code near} at it and {@code far} far off. */
    public static double cooling(double distance, double near, double far) {
        if (near <= 0) return 0;
        return far + (near - far) * Math.exp(-Math.max(0, distance) / REACH);
    }

    /**
     * The cold far off for a cold of {@code near} at the caldera now, in a winter set to {@code configured} degrees at
     * its worst: the old share of what the cold at the caldera would be now were the winter set to {@link #FAR_NEAR},
     * where it is set colder. So the far cold builds and fades with the winter and a lesser winter's is lesser, as
     * they were, whatever the setting.
     */
    public static double farOf(double near, double configured) {
        return (configured > FAR_NEAR ? near * FAR_NEAR / configured : near) * FAR_SHARE;
    }

    /**
     * The cold crops answer to, {@code distance} blocks from the caldera of a winter {@code near} degrees cold there now
     * and set to {@code configured} degrees at its worst: the winter as it would be at {@link #FAR_NEAR} degrees, where
     * it is set colder. The setting was raised so that rain falls as snow on the plains by the caldera; fields a day's
     * walk away were not to stop growing for it.
     */
    public static double cropCooling(double distance, double near, double configured) {
        double as = configured > FAR_NEAR ? near * FAR_NEAR / configured : near;
        return cooling(distance, as, as * FAR_SHARE);
    }

    /** What the cold takes off a biome's temperature at a block. */
    public static float biomeOffset(double degrees) {
        return TEMPERATURE_PER_DEGREE * (float) Math.max(0, degrees);
    }

    /** The share of their pace crops keep at {@code degrees} colder, losing {@code perDegree} of it a degree. */
    public static double cropPace(double degrees, double perDegree) {
        if (perDegree <= 0 || degrees <= 0) return 1;
        return Math.max(MIN_PACE, 1 - perDegree * degrees);
    }

    /** How hazy the sky is at {@code degrees} colder, 0 to {@link #HAZE_MOST}. */
    public static double haze(double degrees) {
        return Math.min(HAZE_MOST, HAZE_PER_DEGREE * Math.max(0, degrees));
    }

    /**
     * Ticks a winter grows older over a step: the game's own ticks, or the day's where the day ran ahead of them (a
     * night slept through, time added), a day at the most; a day set back counts as the game's ticks, and a day held
     * still (doDaylightCycle off) does not stop the winter.
     */
    public static long ageStep(long gameDelta, long dayDelta) {
        return Math.max(Math.max(0, gameDelta), Math.max(0, Math.min(dayDelta, AshSky.DAY)));
    }
}
