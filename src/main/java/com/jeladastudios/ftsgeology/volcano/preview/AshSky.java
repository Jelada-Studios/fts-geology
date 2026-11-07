package com.jeladastudios.ftsgeology.volcano.preview;

/**
 * How much a caldera eruption's ash keeps the sun off a place: the arithmetic alone, shared by the server (the ash
 * veil it keeps with the world, the thermometer's volcanic winter) and the clients (the darkened sky, fog and light),
 * so that both reckon the same sky at the same place and time. Distances are blocks, times game ticks.
 *
 * <p><b>The umbrella.</b> While the half-hour scene runs, the umbrella cloud overhead is what darkens the sky. Its middle
 * is carried downwind as the server lays its ash and the clients draw it ({@link #umbrellaMiddle}); its reach is the
 * timeline's. Under it the sky goes dark, darkest near the vent where the cloud is thickest, and it lightens over the
 * last fifth of the way out to its rim, as the shader's own shade of the ground under it does.</p>
 *
 * <p><b>The veil.</b> The fine ash and the sulphur haze that the umbrella puts high into the air do not fall out with
 * the coarse ash: they spread round the world on the high winds and hang there for weeks, dimming the sun far from any
 * volcano. Here that veil starts at the main blast, its edge running out from the caldera at {@link #SPREAD_PER_DAY}
 * blocks an in-game day, and builds up over the scene's half hour, so that when the scene ends it holds the sky as the
 * umbrella did and nothing jumps. It builds slowly at first (as the square of the scene's share gone by): its edge runs
 * out well ahead of the umbrella, and while the umbrella stands on the horizon the sky past it is only hazed. It is thick for some days and thin for some weeks after (both set in the server's
 * config), then gone. It is thicker nearer the caldera, but never gone anywhere it has reached. It is not rain cloud,
 * and nothing here touches the weather.</p>
 */
public final class AshSky {
    /** Ticks in an in-game day. */
    public static final int DAY = 24_000;
    /** How far the veil's edge runs out from the caldera in an in-game day, blocks: 400 kilometres at the relief scale. */
    public static final double SPREAD_PER_DAY = 40_000;
    /** The veil's edge is not a line: it thickens over this many blocks behind it. */
    public static final double EDGE = 3_000;
    /** The veil's thickness in its thick days and in its thin weeks, as a share of the darkest sky. */
    public static final double THICK = 1.0, THIN = 0.35;
    /** How far off the veil thins to two thirds of what it is over the caldera, blocks (it never thins below 0.6). */
    public static final double FALLOFF = 12_000;
    /** Degrees Celsius the air is cooler under the thickest veil: a volcanic winter, read on the thermometers. */
    public static final double COOLING = 4.0;
    /** The umbrella's middle is carried downwind for this many ticks, at this share of the wind. */
    static final int DRIFT_TICKS = 4_000;
    static final double DRIFT_SHARE = 0.55;

    private AshSky() {}

    /**
     * The umbrella's middle {@code age} ticks into the scene, x and z: carried downwind from the vent at
     * {@code (ox, oz)} as the server lays its ash and the shader draws it.
     */
    public static double[] umbrellaMiddle(double ox, double oz, double windX, double windZ, double age) {
        double drift = Math.max(0, Math.min(age, DRIFT_TICKS));
        return new double[]{ox + windX * drift * DRIFT_SHARE, oz + windZ * drift * DRIFT_SHARE};
    }

    /**
     * How much the umbrella keeps the sky off a place {@code distance} blocks from its middle when it reaches
     * {@code radius} blocks, 0 to 1: three quarters and more under it, the most near the middle where its ash falls
     * thickest (as CalderaFallout.ashRate has it), lightening over the last fifth of the way to its rim and none past
     * it, where the server lays no ash either. A young umbrella, under eight hundred blocks across, is thin still.
     */
    public static double umbrellaShade(double distance, double radius) {
        if (radius <= 0 || distance >= radius) return 0;
        double overhead = 1 - smooth(0.8 * radius, radius, distance);
        double grown = smooth(0, 800, radius);
        return overhead * grown * (0.75 + 0.25 * Math.exp(-distance / 1_800));
    }

    /**
     * The umbrella's shade at a place {@code (dx, dz)} blocks from the vent, {@code age} ticks into the scene with the
     * scene's wind: as {@link #umbrellaShade}, faded with the scene itself at its end. None outside the scene's time.
     */
    public static double umbrellaAt(double dx, double dz, double age, double windX, double windZ) {
        if (age < 0 || age >= CalderaTimeline.DURATION) return 0;
        CalderaTimeline.Frame frame = CalderaTimeline.at(age);
        double radius = CalderaTimeline.UMBRELLA_RADIUS * frame.umbrella();
        if (radius <= 0) return 0;
        double[] middle = umbrellaMiddle(0, 0, windX, windZ, age);
        return umbrellaShade(Math.hypot(dx - middle[0], dz - middle[1]), radius) * frame.opacity();
    }

    /**
     * The veil's thickness, 0 to 1, {@code age} ticks after the main blast at {@code distance} blocks from the
     * caldera, for a veil thick for {@code thickTicks} and thin for {@code thinTicks} after that. It builds up over
     * the scene's half hour; where its edge has not yet come there is none; it thins from thick to thin over a day (or
     * a third of its thin time, if shorter), and over its last three days (or last quarter) it clears.
     */
    public static double veil(double age, double distance, long thickTicks, long thinTicks) {
        long total = Math.max(0, thickTicks) + Math.max(0, thinTicks);
        if (total <= 0 || age < 0 || age >= total) return 0;
        double reach = SPREAD_PER_DAY * age / DAY;
        double edge = 1 - smooth(reach - EDGE, reach, distance);
        if (edge <= 0) return 0;
        double base;
        if (thickTicks <= 0) {
            base = THIN;
        } else {
            double thinning = Math.max(1, Math.min(DAY, thinTicks / 3.0));
            base = THIN + (THICK - THIN) * (1 - smooth(thickTicks, thickTicks + thinning, age));
            if (thinTicks <= 0) base = THICK;
        }
        double clearing = Math.max(1, Math.min(3.0 * DAY, total / 4.0));
        double left = 1 - smooth(total - clearing, total, age);
        double build = smooth(0, CalderaTimeline.DURATION - CalderaTimeline.IGNITION_TICK, age);
        build *= build;
        double near = 0.6 + 0.4 * Math.exp(-distance / FALLOFF);
        return base * left * build * edge * near;
    }

    /** Degrees the air is cooled under a veil this thick. */
    public static double cooling(double veil) {
        return COOLING * Math.max(0, Math.min(1, veil));
    }

    static double smooth(double a, double b, double v) {
        double t = Math.max(0, Math.min(1, (v - a) / (b - a)));
        return t * t * (3 - 2 * t);
    }
}
