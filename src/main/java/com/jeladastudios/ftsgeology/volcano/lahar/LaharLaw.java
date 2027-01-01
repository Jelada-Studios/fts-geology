// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lahar;

/**
 * The numbers and laws a lahar goes by (round 409), with no Minecraft types in them, so each can be tested. One block
 * is one metre here, as in the published laws; the lava model's ten metres a block would make a mudflow a kilometre
 * wide.
 *
 * <h2>The material</h2>
 * A lahar is half to three quarters solid by volume (Pinatubo; USGS Fact Sheet and Pierson and others), weighs about
 * 1900 kg/m3 and moves as a Bingham body: it holds still until it is thick enough for its slope, {@code rho g h s =
 * tau}, and then flows. The yield strength decides what shape it stops in. {@link #YIELD} is chosen so that on level
 * ground the lobe covers what {@link #planArea} asks for: a mound held by its yield strength has the profile
 * {@code h^2 = 2 tau (R - r) / (rho g)}, and with 560 Pa a flow of 30 000 m3 stops at 88 blocks from its middle and 1.2
 * blocks thick on average, one of 100 000 at 142 blocks and 1.6.
 *
 * <h2>The runout law, and where the game leaves it</h2>
 * LAHARZ (Iverson, Schilling and Vallance 1998) gives the largest cross-section and the ground covered from the volume
 * alone: {@code A = 0.05 V^(2/3)} and {@code B = 200 V^(2/3)}, in square metres. The first is kept. The second spreads
 * 100 000 m3 to 23 cm, less than a block can show, so {@link #PLAN} is 30, between the lahars' 200 and the 20 the same
 * method uses for debris flows.
 */
public final class LaharLaw {

    private LaharLaw() {}

    /** Bulk density of the mud, kg/m3: hyperconcentrated flow is about 1300, a dense debris flow 1800 to 2300. */
    public static final double RHO = 1900.0;
    /** Yield strength, Pa (see the class comment). */
    public static final double YIELD = 560.0;
    /** Viscosity, Pa s: two metres of mud on a slope of one in ten then run at five to six blocks a second. */
    public static final double VISCOSITY = 400.0;
    /** LAHARZ's cross-section coefficient, and the one for the ground covered, brought down for whole blocks. */
    public static final double SECTION = 0.05, PLAN = 30.0;
    /** What of the moving volume is left lying when its water has run out of it. */
    public static final double DEPOSIT_SHARE = 0.6;
    /** The most a lahar may grow by what it picks up, times its first volume (Ruiz 1985 grew fourfold). */
    public static final double BULKED_MOST = 3.0;
    /** The least and the most volume of a lahar, blocks. */
    public static final double VOLUME_LEAST = 500.0, VOLUME_MOST = 150_000.0;

    /** The largest cross-section a lahar of this volume fills, blocks squared. */
    public static double crossSection(double volume) {
        return SECTION * Math.pow(Math.max(0.0, volume), 2.0 / 3.0);
    }

    /** The ground a lahar of this volume covers, columns. */
    public static double planArea(double volume) {
        return PLAN * Math.pow(Math.max(0.0, volume), 2.0 / 3.0);
    }

    /** The peak discharge, m3/s, of a lahar of this volume: Merapi's own fit (Rickenmann 1999), its lahars being of the game's size. */
    public static double peakDischarge(double volume) {
        return 0.00558 * Math.pow(Math.max(0.0, volume), 0.831);
    }

    /** The speed of a debris flow of this discharge on this slope (m per m), m/s (Rickenmann 1999). */
    public static double speed(double discharge, double slope) {
        return 2.1 * Math.pow(Math.max(0.0, discharge), 0.33) * Math.pow(Math.max(0.0, slope), 0.33);
    }

    /** The thickness at which the mud stands still on a slope given as metres down per metre along, blocks. */
    public static double stopThickness(double slope) {
        double sine = slope / Math.sqrt(1.0 + slope * slope);
        return sine <= 0.0 ? Double.POSITIVE_INFINITY : YIELD / (RHO * 9.81 * sine);
    }

    // ------------------------------------------------------------------ rain on ash

    /** Rain that sets fresh ash off, mm within half an hour (Pinatubo 1991: about 10 to 12). */
    static final double RAIN_FIRST_YEAR = 10.0;
    /** How the threshold grows with the years as the ash is washed out, packs down and grows over; none after the fifth. */
    private static final double[] RAIN_GROWS = {1.0, 1.3, 1.3 * 1.5, 1.3 * 1.5 * 1.7, 1.3 * 1.5 * 1.7 * 1.7};
    /** What share of the ash lying on its slopes one year's lahars take: a third in the first, half in four years. */
    private static final double[] TAKES = {0.30, 0.10, 0.06, 0.04, 0.02};

    /** The rain within half an hour that starts a lahar on ash this many years old, mm; infinite once it is too old. */
    public static double rainNeeded(double years) {
        if (years < 0.0 || years >= RAIN_GROWS.length) return Double.POSITIVE_INFINITY;
        return RAIN_FIRST_YEAR * RAIN_GROWS[(int) years];
    }

    /** The share of the ash of its catchment one lahar takes, for ash this many years old. */
    public static double ashTaken(double years) {
        return years < 0.0 || years >= TAKES.length ? 0.0 : TAKES[(int) years];
    }

    /**
     * Rain on a slope, mm an hour, by how hard it rains (weather.Storms, 0 to 1). The soil's own figures are an average
     * storm's over hours; a lahar answers the half hour of a cloudburst, 15 mm an hour where the rain turns heavy (0.5)
     * and 60 in the heart of a storm. Light rain, and vanilla's rain without thunder (0.4), start none.
     */
    public static double burst(double sky) {
        if (sky < 0.5) return Math.max(0.0, sky) * 10.0;
        return 15.0 + 90.0 * (Math.min(1.0, sky) - 0.5);
    }

    /** The rain of the last half hour, kept as a sum that forgets: after {@code hours} more at {@code rate} mm an hour. */
    public static double gauge(double had, double rate, double hours) {
        double keep = Math.exp(-Math.max(0.0, hours) / 0.5);
        return had * keep + rate * 0.5 * (1.0 - keep);
    }

    /** The volume of mud from this many cubic blocks of ash taken off the slopes: its grains, and the water between them. */
    public static double mudOf(double ash) {
        return ash / DEPOSIT_SHARE;
    }

    /** A volume held between the least and the most a lahar may be, times the server's own scale; 0 when it is too small. */
    public static double sized(double volume, double scale, double most) {
        double v = volume * scale;
        return v < VOLUME_LEAST ? 0.0 : Math.min(v, Math.min(most, VOLUME_MOST));
    }

    /** The speed the source's time is reckoned at, blocks a second: a middling lahar's (Pinatubo 4 to 8 m/s). */
    static final double TYPICAL_SPEED = 6.0;

    /**
     * How long the mud goes on coming at its source, game seconds: as long as the whole of it takes through the
     * cross-section the law gives it at a middling speed, so a flow is as wide and as deep as its volume says. Half a
     * minute to three minutes; real lahars last half an hour to an hour and a half.
     */
    public static double sourceSeconds(double volume) {
        return volume <= 0.0 ? 0.0 : Math.max(15.0, volume / (crossSection(volume) * TYPICAL_SPEED));
    }

    /**
     * The push of moving mud on what stands in it, kPa: the drag of its speed and the weight of its depth. Two metres at
     * five metres a second push at some 65 kPa, which takes wooden walls and glass and leaves good stone.
     */
    public static double push(double depth, double speed) {
        return (RHO * speed * speed + 0.5 * RHO * 9.81 * depth) / 1000.0;
    }

    /**
     * Whether a wall of this strength (quake.Structural: glass 6, wood 48, stone 80 to 240, obsidian 800) gives way to
     * that push. Glass goes at a few kPa, wood at some 30, brick and stone only in the fastest and deepest, obsidian never.
     */
    public static boolean breaks(double strength, double kPa) {
        return strength < 800.0 && kPa > 2.0 + 0.6 * strength;
    }
}
