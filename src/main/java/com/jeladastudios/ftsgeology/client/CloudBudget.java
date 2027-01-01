// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL33;

/**
 * The caldera eruption's ash cloud kept to a share of the frame (ClientConfig.eruptionCloudBudget): the graphics card's
 * own time for the cloud's marches is read back with timer queries a few frames late (never waited for), and when it
 * runs over the budget the cloud's picture is drawn smaller, down to half its quality's size; when it runs well under,
 * it grows back. The picture is laid over the screen smoothed either way, so a smaller one is softer, not blocky.
 *
 * <p>Measured in round 234: the march's cost grows with the cloud's share of the view, from well under a millisecond
 * with the eruption on the horizon to several with the column filling it, so a fixed size either wastes the far views or
 * stutters at the near ones. Off (0) or without timer queries (OpenGL 3.3), the quality's own size is kept.</p>
 */
public final class CloudBudget {

    private CloudBudget() {}

    /** The smallest share of the quality's own size the picture is drawn at. */
    public static final double LEAST = 0.5;
    /** Steps the scale moves in, so the picture is not made anew for every small change. */
    static final double STEP = 0.05;

    /** Queries per pass, each read back that many frames later. */
    private static final int RING = 4;
    /** The passes timed: the sky pass and the late one, and the same two for a second cloud drawn in the frame. */
    private static final int PASSES = 4;
    private static final int[][] QUERIES = new int[PASSES][RING];
    private static boolean made, supported, checked;
    private static int frame;
    private static final boolean[][] USED = new boolean[PASSES][RING];
    /** The cloud's time a frame at the last look, milliseconds, and when it was last written to the log. */
    private static double lastMs;
    private static long lastTold;

    private static double scale = 1;
    /** The cloud's time on the card read back since the last look, milliseconds, and the frames that went by. */
    private static double pending;
    private static int frames;
    private static long lastMove;

    /** The clouds' GPU time a frame at the last look, ms; 0 unmeasured (eruptionCloudBudget 0). For ClientReport. */
    static double lastMs() {
        return lastMs;
    }

    /** The share of the quality's size to draw the picture at now, 0.5 to 1. */
    public static double scale() {
        return budget() > 0 && supported() ? scale : 1;
    }

    private static double budget() {
        return com.jeladastudios.ftsgeology.config.ClientConfig.ERUPTION_CLOUD_BUDGET.get();
    }

    private static boolean supported() {
        if (!checked) {
            checked = true;
            var caps = GL.getCapabilities();
            supported = caps.OpenGL33 || caps.GL_ARB_timer_query;
        }
        return supported;
    }

    /** Whether a timing of ours is open: {@link #end} never closes another's. */
    private static boolean running;

    /** Opens the timing of one pass's march (0 the sky pass, 1 the late one; 2 and 3 the same for a second cloud). */
    public static void begin(int pass) {
        if (budget() <= 0 || !supported()) return;
        if (!made) {
            for (int[] q : QUERIES) GL15.glGenQueries(q);
            made = true;
        }
        int slot = frame % RING;
        // The query in this slot was opened RING frames ago: its time is read first, if the card has it by now.
        if (USED[pass][slot]) {
            int q = QUERIES[pass][slot];
            if (GL15.glGetQueryObjecti(q, GL15.GL_QUERY_RESULT_AVAILABLE) != 0) {
                pending += GL33.glGetQueryObjecti64(q, GL15.GL_QUERY_RESULT) / 1.0e6;
            }
            USED[pass][slot] = false;
        }
        // The game times the whole frame the same way while its debug screen is up, and the card takes one such timing at
        // a time: ours is left out then, and the scale stays where it is.
        if (GL15.glGetQueryi(GL33.GL_TIME_ELAPSED, GL15.GL_CURRENT_QUERY) != 0) return;
        GL15.glBeginQuery(GL33.GL_TIME_ELAPSED, QUERIES[pass][slot]);
        running = true;
        USED[pass][slot] = true;
    }

    /** Closes the timing opened by {@link #begin}. */
    public static void end(int pass) {
        if (!running) return;
        running = false;
        GL15.glEndQuery(GL33.GL_TIME_ELAPSED);
    }

    /**
     * One frame done: the next frame's queries go in the next slots, and twice a second the scale is looked at from the
     * cloud's average time a frame since the last look (both passes together).
     */
    public static void frameDone() {
        if (budget() <= 0 || !supported()) return;
        frame++;
        frames++;
        long now = System.currentTimeMillis();
        if (now - lastMove < 500) return;
        lastMove = now;
        if (frames > 0 && pending > 0) {
            lastMs = pending / frames;
            scale = next(scale, lastMs, budget());
            // For a test or a report (eruptionCloudTimings): what the clouds cost, every five seconds.
            if (com.jeladastudios.ftsgeology.config.ClientConfig.ERUPTION_CLOUD_TIMINGS.get() && now - lastTold >= 5000) {
                lastTold = now;
                com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(
                        "Eruption cloud: {} ms a frame on the graphics card, picture at {} of its quality's size; {} particles; "
                                + "Distant Horizons' far terrain depth: {}; {}",
                        String.format(java.util.Locale.ROOT, "%.2f", lastMs), String.format(java.util.Locale.ROOT, "%.2f", scale),
                        net.minecraft.client.Minecraft.getInstance().particleEngine.countParticles(),
                        ShaderWater.packInUse() ? com.jeladastudios.ftsgeology.compat.dh.OculusDhDepth.state()
                                : com.jeladastudios.ftsgeology.compat.dh.DhDepth.state(),
                        ClientCalderaGround.skylineReport());
            }
        }
        pending = 0;
        frames = 0;
    }

    /** Forgets the timings, for a new scene or world. */
    public static void reset() {
        scale = 1;
        pending = 0;
        frames = 0;
        lastMs = 0;
    }

    /**
     * The next scale from the last one and the cloud's time a frame against the budget (milliseconds): over it, down by
     * about the square root of how far over (the cost goes with the pixels, the square of the scale); well under it, up a
     * step; between, kept. Never under {@link #LEAST} nor over 1, and in steps of {@link #STEP}.
     */
    public static double next(double scale, double ms, double budget) {
        if (budget <= 0 || ms < 0) return scale;
        double want = scale;
        if (ms > budget * 1.1) want = scale * Math.sqrt(budget / ms);
        else if (ms < budget * 0.6) want = scale + STEP;
        want = Math.max(LEAST, Math.min(1, want));
        return Math.round(want / STEP) * STEP;
    }
}
