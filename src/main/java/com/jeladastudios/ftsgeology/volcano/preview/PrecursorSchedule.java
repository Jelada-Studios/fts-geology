// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

/**
 * What rises over a volcano, or over Yellowstone, in the last stretch before a great eruption, and when: the timetable
 * the clients draw it by (PrecursorPlume), the same on every client, worked out from the unrest's own progress and the
 * window's seed alone, so nothing more is sent for it.
 *
 * <p>The order is what observatories saw before Pinatubo in 1991 and St Helens in 1980, shortened: first only the
 * ground's own signs ({@link Stage#QUIET}); then thin white steam rising from the hot ground, one plume and then two or
 * three, a little taller as the heat comes up ({@link Stage#STEAM}); then grey bursts from the vent as the water over
 * the magma flashes to steam and throws the old rock out (phreatic explosions), each larger than the one before
 * ({@link Stage#BURSTS}); then the vent clears, and a grey column of ash stands over it, growing, with short Vulcanian
 * pulses in it ({@link Stage#CLEARING}); then the eruption itself, whose own scene takes over ({@link Stage#OVER}).</p>
 *
 * <p>The bursts grow as the mass each throws out grows: a plume's height goes with the fourth root of its mass flux
 * (Mastin et al. 2009), so each burst some {@link #BURST_GROWTH} times as high as the last throws about twice the
 * mass. Progress is the unrest's straight share of its window, 0 at its start and 1 at the eruption, as the server
 * counts it (YellowstoneGeyserRules.progress); a volcano's waking is set on the same scale ({@link #strato}).</p>
 */
public final class PrecursorSchedule {

    private PrecursorSchedule() {}

    /** Where each stage begins, as progress; past {@link #HIDE} nothing more is drawn whatever is told. */
    public static final double STEAM = 0.50, BURSTS = 0.80, CLEARING = 0.95, END = 1.0, HIDE = 1.02;

    public enum Stage { QUIET, STEAM, BURSTS, CLEARING, OVER }

    /** How long before Yellowstone's unrest begins its cloud's noise is made: a game day, game ticks. */
    public static final long NOISE_LEAD = 24_000L;

    /**
     * Whether Yellowstone's cloud may be wanted soon, so that its noise is made ahead (ClientCloudNoise): from a game
     * day before its unrest begins until nothing more of the unrest is drawn ({@link #HIDE}). The window is kept by the
     * server after the eruption, and for good where none can come: past it the cloud's noise was made on every join
     * for a cloud that never came. A scene that does come later asks for the noise itself, in haste.
     *
     * @param now  the game time, ticks
     * @param from the unrest's start, ticks
     * @param end  the eruption's tick, the window's end
     */
    public static boolean noiseWanted(long now, long from, long end) {
        if (end <= from || now < from - NOISE_LEAD) return false;
        return (now - from) / (double) (end - from) < HIDE;
    }

    /** The stage at a progress. */
    public static Stage stage(double p) {
        if (p < STEAM) return Stage.QUIET;
        if (p < BURSTS) return Stage.STEAM;
        if (p < CLEARING) return Stage.BURSTS;
        if (p < END) return Stage.CLEARING;
        return Stage.OVER;
    }

    // === Steam ======================================================================================================

    /** At most this many steam plumes at once: the first from the steam stage's start, one more each tenth after. */
    public static final int STEAM_PLUMES = 3;
    /** The longest a steam plume's turn (its time on and its rest) lasts, game ticks: four minutes. */
    static final int STEAM_TURN = 4_800;

    /**
     * How tall the steam stands, as a share of its tallest: a third as the steam stage begins (some 40 blocks of
     * 120), all of it by the bursts, eased between.
     */
    public static double steamHeight(double p) {
        return (1.0 + 2.0 * ease((p - STEAM) / (BURSTS - STEAM))) / 3.0;
    }

    /**
     * Whether steam plume {@code plume} (0 to {@link #STEAM_PLUMES} - 1) rises now. The first rises all the while from
     * the steam stage on, so there is always one to see; the others come in at a tenth of progress apart and then go
     * in turns, a quarter to a half of each turn on and the rest quiet, their turns four minutes long (one and two
     * minutes on, one to three off), shorter where the whole window is short (an unrest begun by command for a few
     * minutes), so a short one still shows them going on and off.
     *
     * @param length the unrest's whole window, game ticks
     */
    public static boolean steamOn(long seed, int plume, double p, double length) {
        if (p < STEAM + 0.1 * plume || p >= END) return false;
        if (plume == 0) return true;
        double turn = Math.min(STEAM_TURN, (BURSTS - STEAM) * Math.max(1.0, length) / 2.0) / Math.max(1.0, length);
        double into = p - STEAM;
        long n = (long) Math.floor(into / turn);
        double on = turn * (0.25 + 0.25 * hash01(seed, plume, n, 0x57EA));
        double start = (turn - on) * hash01(seed, plume, n, 0x57EB);
        double at = into - n * turn;
        return at >= start && at < start + on;
    }

    // === Bursts =====================================================================================================

    /** How many bursts the burst stage has, one in each of as many equal stretches of it. */
    public static final int BURSTS_COUNT = 6;
    /** Each burst this many times as high as the one before. */
    public static final double BURST_GROWTH = 1.2;

    /**
     * When burst {@code k} goes off, as progress: within its own stretch of the burst stage, somewhere in its middle
     * part by the seed, so two follow each other at seven to thirteen tenths of a stretch (some 45 to 80 seconds in
     * the usual two days' unrest).
     */
    public static double burstAt(long seed, int k) {
        double stretch = (CLEARING - BURSTS) / BURSTS_COUNT;
        return BURSTS + stretch * (k + 0.35 + 0.3 * hash01(seed, k, 0, 0xB0B5));
    }

    /** How high burst {@code k} is thrown, as a share of the last and highest. */
    public static double burstHeight(int k) {
        return Math.pow(BURST_GROWTH, k - (BURSTS_COUNT - 1));
    }

    // === The clearing column ========================================================================================

    /** The Vulcanian pulses in the clearing column, as progress. */
    public static final double[] PULSES = {0.955, 0.970, 0.982, 0.992};

    /** How far the column has grown, 0 as the vent clears to 1 at the eruption, eased. */
    public static double columnGrowth(double p) {
        return ease((p - CLEARING) / (END - CLEARING));
    }

    // === A volcano's waking =========================================================================================

    /**
     * A volcano's waking for a Plinian eruption on the same scale as Yellowstone's unrest: its restless share
     * ({@code unrest}, 0 to 1) is the progress up to the bursts and spread over the burst stage from 0.8 on; its
     * rumbling ({@code rumbled}, the share of the rumble gone, 0 to 1) is the clearing stage. Never quite 1: the
     * eruption itself is the scene's.
     *
     * @param phase 3 restless, 1 rumbling (EruptionPacket); any other has nothing to draw (-1)
     */
    public static double strato(int phase, double unrest, double rumbled) {
        if (phase == 3) {
            double u = Math.max(0, Math.min(1, unrest));
            return u < BURSTS ? u : BURSTS + (CLEARING - BURSTS) / (1 - BURSTS) * (u - BURSTS) * 0.999;
        }
        if (phase == 1) return CLEARING + (END - CLEARING) * Math.max(0, Math.min(0.999, rumbled));
        return -1;
    }

    // === Sums =======================================================================================================

    static double ease(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    /** A number from 0 to 1, the same for the same four numbers on every client. */
    public static double hash01(long seed, long a, long b, long salt) {
        long z = seed * 0x9E3779B97F4A7C15L + a * 0xC2B2AE3D27D4EB4FL + b * 0x165667B19E3779F9L + salt;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z ^= z >>> 31;
        return (z >>> 11) * 0x1.0p-53;
    }
}
