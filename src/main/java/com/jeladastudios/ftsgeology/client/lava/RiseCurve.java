// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

/**
 * The plain numbers by which a molten block's drawn surface rises to the level the server wrote (round 399), with
 * nothing of the game in it, so that they can be tested on their own.
 *
 * <p>The server writes a flow's lava in eighths of a block, a column at a time and now and then; drawn as written, the
 * surface stood still and then jumped an eighth or two, and a block of new lava stood there whole in one frame, so the
 * flow seemed to appear rather than run. The client now draws each new level as a rise from the height it showed
 * before, over about the time since that block last changed: the time the server takes between two writes of it, so
 * the surface goes up about as fast as the lava does and the next write comes as the last rise ends. A block just come
 * has no time of its own yet and takes {@link #NEW_TICKS}; it starts as a film of {@link #FILM} and spreads up quickly
 * at first, then slower (ease out), as the toe of a lobe swells. A level that rises in steady writes is drawn in
 * straight lines from one write to the next, so the rise does not pulse at each write.</p>
 */
public final class RiseCurve {

    private RiseCurve() {}

    /** The shortest and the longest a rise takes, ticks. */
    public static final int MIN_TICKS = 4, MAX_TICKS = 40;
    /** What a block just come takes to rise, ticks: the front's step spreads over five ticks on the server. */
    public static final int NEW_TICKS = 10;
    /** Where a block just come starts, blocks: a film, never nothing (a quad flat on the ground would flicker in it). */
    public static final float FILM = 1.0F / 16.0F;
    /** A change smaller than this is drawn at once, blocks. */
    public static final float LEAST = 1.0F / 64.0F;

    /**
     * The ticks a rise takes: the ticks since the block last changed, held to {@link #MIN_TICKS} .. {@link #MAX_TICKS};
     * {@link #NEW_TICKS} for a block with none (a negative {@code sinceLast}).
     */
    public static int ticks(long sinceLast) {
        if (sinceLast < 0) return NEW_TICKS;
        return (int) Math.max(MIN_TICKS, Math.min(MAX_TICKS, sinceLast));
    }

    /**
     * Where a rise to {@code to} starts: the height drawn now, if a rise is under way ({@code shownNow} not NaN), else
     * {@code oldHeight}; a block just come ({@code fresh}) from the film, or from as high as it is if it is thinner.
     */
    public static float start(float shownNow, float oldHeight, float to, boolean fresh) {
        if (fresh) return Math.min(FILM, to);
        return Float.isNaN(shownNow) ? oldHeight : shownNow;
    }

    /** Whether a change from {@code from} to {@code to} is worth drawing as a rise. */
    public static boolean eases(float from, float to) {
        return Math.abs(to - from) >= LEAST;
    }

    /**
     * The height drawn {@code elapsed} ticks into a rise of {@code ticks} from {@code from} to {@code to}: in a straight
     * line, or easing out for a block just come ({@code fresh}); {@code to} from the end on, {@code from} before it.
     */
    public static float at(float from, float to, double elapsed, int ticks, boolean fresh) {
        if (ticks <= 0 || elapsed >= ticks) return to;
        if (elapsed <= 0) return from;
        double u = elapsed / ticks;
        if (fresh) u = 1.0 - (1.0 - u) * (1.0 - u);
        return (float) (from + (to - from) * u);
    }

    /** Whether a rise begun at {@code start} and taking {@code ticks} is over at {@code now}. */
    public static boolean over(double start, int ticks, double now) {
        return now - start >= ticks;
    }

    /**
     * The largest step the drawn height takes from one tick to the next in a rise (the most a frame can show it move,
     * since the meshes are built again at most once a tick), blocks.
     */
    public static float largestStep(float from, float to, int ticks, boolean fresh) {
        if (ticks <= 0) return Math.abs(to - from);
        // Straight: the same step every tick. Easing out: the first tick's is the largest.
        return Math.abs(at(from, to, 1.0, ticks, fresh) - from);
    }
}
