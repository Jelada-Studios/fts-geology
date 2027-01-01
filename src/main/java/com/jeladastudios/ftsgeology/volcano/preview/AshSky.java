// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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

    /** How far a scene's wind has carried its high cloud {@code age} ticks in, as a share of the wind: ticks, capped. */
    public static double drift(double age) {
        return Math.max(0, Math.min(age, DRIFT_TICKS));
    }

    /**
     * The wind's shaping of the umbrella: at its fullest it reaches this much further downwind, this much less far
     * upwind and is this much narrower across; and it is at its fullest once the wind has carried the cloud this share
     * of the umbrella's own radius.
     */
    static final double LEE = 0.8, WINDWARD = 0.3, NARROW = 0.1, WIND_FULL = 0.35;

    /**
     * How far a place lies from the umbrella's middle as the umbrella's own outline counts it: {@code radius} at its
     * rim. The umbrella was a disc whatever blew; the wind draws it out downwind (caldera_cloud.fsh, umbrellaRho, is
     * the same, with lobes round the rim that only the picture has). The ash falls under this outline, and the sky is
     * dark under it.
     *
     * @param mx,mz         the place from the umbrella's middle
     * @param driftX,driftZ how far the wind has carried the high cloud, in the same unit
     * @param radius        the umbrella's radius, in that unit
     */
    public static double umbrellaDistance(double mx, double mz, double driftX, double driftZ, double radius) {
        double dl = Math.hypot(driftX, driftZ);
        if (dl < 1e-4 || radius <= 0) return Math.hypot(mx, mz);
        double wind = Math.min(1.0, dl / (WIND_FULL * radius));
        double wx = driftX / dl, wz = driftZ / dl;
        double s = mx * wx + mz * wz, t = mz * wx - mx * wz;
        return Math.hypot(s / (s >= 0 ? 1.0 + LEE * wind : 1.0 - WINDWARD * wind), t / (1.0 - NARROW * wind));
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
        return umbrellaAt(dx, dz, age, windX, windZ, EruptionProfile.CALDERA);
    }

    /** The same for an eruption of the profile's size and clock. */
    public static double umbrellaAt(double dx, double dz, double age, double windX, double windZ, EruptionProfile p) {
        if (age < 0 || age >= p.duration()) return 0;
        CalderaTimeline.Frame frame = p.frame(age);
        double radius = CalderaTimeline.UMBRELLA_RADIUS * frame.umbrella();
        if (radius <= 0) return 0;
        double[] middle = umbrellaMiddle(0, 0, windX, windZ, age);
        double drift = drift(age);
        return umbrellaShade(umbrellaDistance(dx - middle[0], dz - middle[1], windX * drift, windZ * drift, radius), radius)
                * frame.opacity();
    }

    /**
     * The veil's thickness, 0 to 1, {@code age} ticks after the main blast at {@code distance} blocks from the
     * caldera, for a veil thick for {@code thickTicks} and thin for {@code thinTicks} after that. It builds up over
     * the scene's half hour; where its edge has not yet come there is none; it thins from thick to thin over a day (or
     * a third of its thin time, if shorter), and over its last three days (or last quarter) it clears.
     */
    public static double veil(double age, double distance, long thickTicks, long thinTicks) {
        return veil(age, distance, thickTicks, thinTicks, BUILD);
    }

    /** The caldera's scene from its main blast to its end: how long its veil builds up. */
    public static final long BUILD = CalderaTimeline.DURATION - CalderaTimeline.IGNITION_TICK;

    /** The same for a veil that builds up over {@code buildTicks} (its own eruption's scene, from the main blast on). */
    public static double veil(double age, double distance, long thickTicks, long thinTicks, long buildTicks) {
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
        double build = smooth(0, buildTicks > 0 ? buildTicks : BUILD, age);
        build *= build;
        double near = 0.6 + 0.4 * Math.exp(-distance / FALLOFF);
        return base * left * build * edge * near;
    }

    /** Degrees the air is cooled under a veil this thick. */
    public static double cooling(double veil) {
        return COOLING * Math.max(0, Math.min(1, veil));
    }

    /**
     * One eruption's veil as the server keeps it and sends it: its caldera, the game tick of its main blast, how strong
     * (0 for none), and how long it is thick and thin, ticks.
     */
    public record Veil(int x, int z, long start, float strength, long thickTicks, long thinTicks, long buildTicks) {
        public static final Veil NONE = new Veil(0, 0, 0, 0f, 0, 0);

        /** A caldera's: built up over its scene ({@link #BUILD}). */
        public Veil(int x, int z, long start, float strength, long thickTicks, long thinTicks) {
            this(x, z, start, strength, thickTicks, thinTicks, BUILD);
        }

        /** How thick it is at a place at game tick {@code now}, 0 to its strength. */
        public double at(double px, double pz, double now) {
            if (strength <= 0) return 0;
            return strength * veil(now - start, Math.hypot(px - x - 0.5, pz - z - 0.5), thickTicks, thinTicks, buildTicks);
        }

        /** Whether it is none, or has cleared by game tick {@code now}. */
        public boolean over(long now) {
            return strength <= 0 || now - start >= Math.max(0, thickTicks) + Math.max(0, thinTicks);
        }
    }

    /**
     * The sky under a veil and the one it followed, at a place and game tick: the thicker of the two. A new eruption
     * under an old veil leaves the old one overhead until its own has grown thicker, so the sky does not clear while the
     * new one's main blast is still to come.
     */
    public static double veils(Veil veil, Veil earlier, double px, double pz, double now) {
        return Math.max(veil.at(px, pz, now), earlier.at(px, pz, now));
    }

    /**
     * The veil a new eruption keeps behind its own, of the one overhead and the one that one followed: whichever has not
     * cleared by game tick {@code now}, the thicker over the new caldera at {@code (px, pz)} if both, none if neither.
     */
    public static Veil kept(Veil veil, Veil earlier, double px, double pz, long now) {
        if (veil.over(now)) return earlier.over(now) ? Veil.NONE : earlier;
        if (earlier.over(now)) return veil;
        return veil.at(px, pz, now) >= earlier.at(px, pz, now) ? veil : earlier;
    }

    static double smooth(double a, double b, double v) {
        double t = Math.max(0, Math.min(1, (v - a) / (b - a)));
        return t * t * (3 - 2 * t);
    }
}
