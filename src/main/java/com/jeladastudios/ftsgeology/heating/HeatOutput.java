package com.jeladastudios.ftsgeology.heating;

/**
 * How much a heat exchanger takes off its source and how far that goes down the pipe, as pure arithmetic on what its
 * survey read (round 277). Heat is counted in <b>radiators kept hot</b>: a source gives so many, each radiator on the
 * network costs one, and a little more far down the pipe.
 *
 * <h2>The sources</h2>
 * <ul>
 *   <li><b>A hot spring</b> by its age: a bare vent that has only just reached daylight half of a source, a spring that
 *       has finished growing all of it. With the default of four radiators a source, that is two to four.</li>
 *   <li><b>A geyser</b> by its size and its steam, as a turbine reads it ({@code TurbineOutput}): the smallest is one
 *       source, the largest (an Old Faithful) the turbine's {@code turbineLargestGeyserFactor} of them, three by
 *       default; half of that at its faintest steam, all of it at full. So two to four radiators off the smallest, six
 *       to twelve off the largest. A dead geyser, or one whose chamber is under {@link #WARM_OF_BOIL} of the boil, gives
 *       none.</li>
 *   <li><b>A well</b> to a hot reservoir, as a turbine's: {@link #WELL_FLOOR} of a source over the faintest heat round
 *       its foot, all of it from the turbine's full heat on, times the spring's age where the foot reaches a spring's
 *       chamber and times how good geothermal ground the place is.</li>
 *   <li><b>A steam vent or a mud pot</b> it touches: half a source and a quarter, times the ground.</li>
 * </ul>
 *
 * <h2>The pipe</h2>
 * A radiator costs one radiator's heat within the first sixteen blocks of pipe, and for each full sixteen blocks
 * further the configured share more is lost on the way: at the default five per cent a radiator 48 blocks out costs
 * 1.17. The loss goes in steps, not smoothly, so a spring giving exactly two keeps both of two radiators near it hot.
 * The radiators are served nearest first, in the order the network was walked, and the first that does not fit stops
 * it: no radiator is half hot, and none further out is kept hot past a cold one.
 *
 * <h2>Steadiness</h2>
 * A geyser's steam moves from one second to the next. What a source gives is therefore smoothed over a few surveys
 * ({@link #smooth}), and a radiator already hot stays hot while it falls short by less than {@link #HOLD} of a
 * radiator ({@link #serve}), so the last radiators on Old Faithful do not blink on and off with each breath of steam.
 *
 * <p>No Minecraft here, only {@link Math}, so the tests run without the game.</p>
 */
public final class HeatOutput {

    private HeatOutput() {}

    /** A bare vent, or a geyser at its faintest steam: half a source. */
    public static final double FAINT = 0.5;
    /** A steam vent and a mud pot touched, in sources. */
    public static final double VENT = 0.5, MUD = 0.25;
    /** A geyser chamber under this share of the boil is cold: no heat from it. */
    public static final double WARM_OF_BOIL = 0.6;
    /** A well over the faintest heat round its foot, in sources. */
    public static final double WELL_FLOOR = 0.25;
    /** How much of the new reading a survey takes into the smoothed supply. */
    public static final double SMOOTH = 1.0 / 3.0;
    /** How far short of its cost a radiator already hot may fall and stay hot, in radiators. */
    public static final double HOLD = 0.25;
    /** Rounding slack, so a supply of exactly what is needed counts as enough. */
    private static final double EPS = 1e-9;

    /** A spring by its age: {@link #FAINT} of a source as a bare vent (stage 0), all of it once grown. */
    public static double springWarmth(int stage, int maxStage, double perSource) {
        int top = Math.max(1, maxStage);
        int s = Math.max(0, Math.min(top, stage));
        return Math.max(0, perSource) * (FAINT + (1 - FAINT) * s / (double) top);
    }

    /**
     * A geyser by its size ({@code factor}, one to the largest-geyser factor) and its steam share (0 to 1); none dead,
     * nor while its chamber is under {@link #WARM_OF_BOIL} of the boiling point.
     */
    public static double geyserWarmth(double factor, double steam, double tempC, double boilingC, boolean dead,
                                      double perSource) {
        if (dead || tempC < WARM_OF_BOIL * boilingC) return 0;
        double st = Math.max(0, Math.min(1, steam));
        return Math.max(0, perSource) * Math.max(0, factor) * (FAINT + (1 - FAINT) * st);
    }

    /**
     * A well: {@link #WELL_FLOOR} of a source over the faintest heat, all of it from {@code heatFull} on, straight
     * between; times the spring's age where the foot reaches a spring ({@code springShare}, 1 elsewhere) and the ground.
     */
    public static double wellWarmth(double heat, double heatFull, double springShare, double region, double perSource) {
        if (heat <= 0) return 0;
        double t = heatFull <= 0 ? 1.0 : Math.min(1.0, heat / heatFull);
        return Math.max(0, perSource) * (WELL_FLOOR + (1 - WELL_FLOOR) * t) * Math.max(0, springShare) * Math.max(0, region);
    }

    /** A steam vent or a mud pot touched ({@link #VENT}, {@link #MUD}): its share of a source times the ground. */
    public static double contactWarmth(double share, double region, double perSource) {
        return Math.max(0, perSource) * Math.max(0, share) * Math.max(0, region);
    }

    /** One exchanger's part when {@code n} exchangers (and turbines) draw on one source; not rounded. */
    public static double shared(double warmth, int n) {
        return Math.max(0, warmth) / Math.max(1, n);
    }

    /**
     * The supply smoothed over a few surveys: the reading itself the first time ({@code previous} under 0), nothing at
     * once when the source gives nothing (a cold source is cold now), and a third of the way to a new reading otherwise.
     */
    public static double smooth(double previous, double now) {
        if (now <= 0) return 0;
        if (previous < 0) return now;
        return previous + (now - previous) * SMOOTH;
    }

    /** What one radiator costs at {@code d} blocks of pipe from the exchanger: 1, more by {@code loss} each full 16. */
    public static double need(int d, double lossPer16) {
        double loss = Math.max(0, Math.min(0.9, lossPer16));
        int steps = Math.max(0, d) / 16;
        return Math.pow(1.0 / (1.0 - loss), steps);
    }

    /** What serving the radiators came to: how many are hot (the first of them), whether the heat is ample, what it used. */
    public record Served(int hot, boolean ample, double used) {}

    /** {@link #serve(double, int[], boolean[], double, double)} with no radiator hot before. */
    public static Served serve(double supply, int[] distances, double lossPer16, double ampleRatio) {
        return serve(supply, distances, null, lossPer16, ampleRatio);
    }

    /**
     * Serves radiators nearest first, in the order given. A radiator is hot while what is left covers its cost; one hot
     * already ({@code wasHot}) stays hot while what is left falls short by less than {@link #HOLD}. The first that does
     * not fit stops it. The heat is ample when every radiator given is hot (and there is one) and the supply is at least
     * {@code ampleRatio} times what the hot ones cost.
     */
    public static Served serve(double supply, int[] distances, boolean[] wasHot, double lossPer16, double ampleRatio) {
        double left = Math.max(0, supply), used = 0;
        int hot = 0;
        for (int i = 0; i < distances.length; i++) {
            double c = need(distances[i], lossPer16);
            boolean held = wasHot != null && i < wasHot.length && wasHot[i];
            if (left + EPS >= c || held && left + HOLD + EPS >= c) {
                hot++;
                used += c;
                left -= c;
            } else {
                break;
            }
        }
        boolean ample = hot > 0 && hot == distances.length && supply + EPS >= ampleRatio * used;
        return new Served(hot, ample, used);
    }
}
