// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

/**
 * The clocks the caldera preview's ash lobes move by: one a layer of lobes, worked out once a frame and handed to the
 * {@code caldera_cloud} shader, so no pixel works them out again.
 *
 * <p>Each layer of lobes is read twice from the noise, each read carried along the ash's flow for a while and then put
 * back to a new place in the noise; the second read runs half a cycle behind the first, and the two are faded into
 * each other so that each is put back while it is not seen. Carried for ever, a read would be drawn out and torn by a
 * flow that differs from place to place (fast up the column, slower out through the umbrella); never carried, the lobes
 * would hold still. This way they roll, swell and sink as they go, and nothing is kept from one frame to the next: the
 * whole is a function of the scene's own clock.</p>
 *
 * <p>For most of a cycle one read alone is seen (weight 0 or 1), and the shader reads the noise once; only while one
 * fades into the other (a fifth of each half cycle) does it read twice.</p>
 */
public final class CloudFlow {

    /** Seconds a cycle of each layer: the big lobes, the middle ones, the small puffs, the finest billows. */
    static final double[] PERIOD = {36, 22, 14, 9};
    /** Where in its cycle each layer starts, so that the layers do not all fade at the same moment. */
    static final double[] LAG = {0, 0.37, 0.71, 0.13};
    /**
     * Half the width of the fade on the triangle that rises from 0 to 1 over half a cycle: the two reads are blended
     * over a fifth of each half cycle (3.6 seconds for the big lobes, under a second for the finest billows), one
     * alone the rest of it.
     */
    static final double BLEND = 0.1;

    private CloudFlow() {}

    /**
     * Layer {@code layer}'s clock at this many seconds since the scene began: the first read's weight (the second's is
     * one less it), how far each read has been carried along the flow (seconds, from half a period back to half a
     * period on), and the first read's cycle count (each read lies at a new place in the noise every cycle; the
     * second's count is one more than the first's once the first has run half its cycle).
     */
    public static float[] clock(double seconds, int layer) {
        double period = PERIOD[layer];
        double u = seconds / period + LAG[layer];
        double count = Math.floor(u);
        double a = u - count;
        double b = a + 0.5 - Math.floor(a + 0.5);
        double rise = 1 - Math.abs(2 * a - 1);
        double weight = smooth(0.5 - BLEND, 0.5 + BLEND, rise);
        return new float[]{(float) weight, (float) ((a - 0.5) * period), (float) ((b - 0.5) * period), (float) count};
    }

    private static double smooth(double low, double high, double v) {
        double t = Math.max(0, Math.min(1, (v - low) / (high - low)));
        return t * t * (3 - 2 * t);
    }
}
