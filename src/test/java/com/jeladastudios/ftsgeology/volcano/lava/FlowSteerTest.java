// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The fall-line steering of round 394 (T1): pure shares, and a flow on a plane kept to a tongue. */
class FlowSteerTest {

    private static final double DX = 10.0;

    /** On a plain slope east the diagonals give up almost all of their share to the cell straight down; the sum stays. */
    @Test
    void plainSlopeGoesStraightDown() {
        double[] v = new double[8], rate = new double[8], cap = new double[8], scratch = new double[8];
        double s = 0.32; // drop per metre east
        v[0] = 10.0; rate[0] = s;
        v[1] = 6.0; rate[1] = s / Math.sqrt(2.0);
        v[7] = 6.0; rate[7] = s / Math.sqrt(2.0);
        for (int d = 0; d < 8; d++) cap[d] = 1.0e9;
        double coherence = FlowSteer.share(v, rate, cap, scratch, 1.0);
        assertTrue(coherence > 0.8 && coherence < 0.86, "coherence " + coherence);
        assertEquals(22.0, v[0] + v[1] + v[7], 1e-9);
        assertTrue(v[1] < 0.01 * v[0] && v[7] < 0.01 * v[0], "diagonals " + v[1] + " " + v[7]);
        assertEquals(v[1], v[7], 1e-12);
    }

    /**
     * Round 2: where the way straight down the ground's fall line is shut (lava ahead as high) and only the diagonals
     * are open, the steered share waits rather than going sideways down them; the way straight down open again takes
     * the whole outflow.
     */
    @Test
    void shutWayDownHoldsBack() {
        double[] v = new double[8], rate = new double[8], cap = new double[8], scratch = new double[8];
        v[1] = 6.0; rate[1] = 0.1;
        v[7] = 6.0; rate[7] = 0.1;
        for (int d = 0; d < 8; d++) cap[d] = 1.0e9;
        FlowSteer.share(v, rate, cap, scratch, 1.0, 0.33, 0.0);
        assertTrue(v[1] + v[7] < 0.05 * 12.0, "diagonals " + v[1] + " " + v[7]);
        double[] w = new double[8];
        w[0] = 10.0; rate[0] = 0.33;
        w[1] = 6.0; w[7] = 6.0;
        FlowSteer.share(w, rate, cap, scratch, 1.0, 0.33, 0.0);
        assertEquals(22.0, w[0] + w[1] + w[7], 1e-9);
        // The way down barely open: the diagonals still get little.
        double[] u = new double[8];
        u[0] = 0.001; u[1] = 6.0; u[7] = 6.0;
        FlowSteer.share(u, rate, cap, scratch, 1.0, 0.33, 0.0);
        assertTrue(u[1] + u[7] < 0.05 * 12.0, "diagonals " + u[1] + " " + u[7]);
    }

    /** The top of a round mound has no fall line: its shares are left as they were. */
    @Test
    void moundSpreadsEveryWay() {
        double[] v = new double[8], rate = new double[8], cap = new double[8], scratch = new double[8];
        for (int d = 0; d < 8; d++) {
            v[d] = (d & 1) == 0 ? 4.0 : 2.5;
            rate[d] = (d & 1) == 0 ? 0.1 : 0.1 / Math.sqrt(2.0);
            cap[d] = 1.0e9;
        }
        double coherence = FlowSteer.share(v, rate, cap, scratch, 1.0);
        assertTrue(coherence < 1e-9, "coherence " + coherence);
        for (int d = 0; d < 8; d++) assertEquals((d & 1) == 0 ? 4.0 : 2.5, v[d], 1e-12);
    }

    /** No direction is given more than its cap. */
    @Test
    void capsHold() {
        double[] v = new double[8], rate = new double[8], cap = new double[8], scratch = new double[8];
        v[0] = 10.0; rate[0] = 0.3; cap[0] = 12.0;
        v[1] = 6.0; rate[1] = 0.2; cap[1] = 1e9;
        v[7] = 6.0; rate[7] = 0.2; cap[7] = 1e9;
        FlowSteer.share(v, rate, cap, scratch, 1.0);
        assertTrue(v[0] <= 12.0);
    }

    /**
     * A basalt flow from one vent on an 18 degree plane keeps to a tongue: over its first 70 columns its mean width in
     * the last quarter is at most 1.5 times that in the first, and it is at least four times as long as it is wide;
     * unsteered the same flow is a fan more than twice as wide.
     */
    @Test
    void flowOnPlaneIsATongue() {
        int[] steered = widths(1.0), plain = widths(0.0);
        double fan = mean(steered, 53, 70) / mean(steered, 0, 17);
        double meanW = mean(steered, 0, 70), meanP = mean(plain, 0, 70);
        System.out.printf("STEER fan=%.2f mean width %.1f (unsteered %.1f)%n", fan, meanW, meanP);
        assertTrue(fan <= 1.5, "fan " + fan);
        assertTrue(70.0 / meanW >= 4.0, "L/W " + 70.0 / meanW);
        assertTrue(meanP > 2.0 * meanW, "unsteered " + meanP + " steered " + meanW);
    }

    /**
     * A staircase of one block down every three columns, the game's own slope, steered by the ground's fall line: the
     * flow does not spread across each tread into a fan. Its last quarter is at most 1.5 times as wide as its first
     * (2.2 before the sharp steering of round 2; unsteered, about 3) and it is at least six times as long as it is wide.
     */
    @Test
    void flowOnStairsIsATongue() {
        int[] steered = widths(1.0, true), plain = widths(0.0, true);
        double fan = mean(steered, 53, 70) / mean(steered, 0, 17);
        double meanW = mean(steered, 0, 70), meanP = mean(plain, 0, 70);
        System.out.printf("STAIRS fan=%.2f mean width %.1f (unsteered %.1f)%n", fan, meanW, meanP);
        assertTrue(fan <= 1.5, "fan " + fan);
        assertTrue(70.0 / meanW >= 6.0, "L/W " + 70.0 / meanW);
        assertTrue(meanP > 1.5 * meanW, "unsteered " + meanP + " steered " + meanW);
    }

    /**
     * Round 2: a tongue that runs off a staircase onto level ground keeps its heading there, so its foot is no fan: its
     * mean width over the first 25 columns of the flat is smaller than with no heading kept.
     */
    @Test
    void footKeepsHeading() {
        int[] kept = footWidths(1.0), none = footWidths(0.0);
        double wk = mean(kept, 26, 50), wn = mean(none, 26, 50);
        System.out.printf("FOOT width on the flat %.1f (no heading %.1f), on the stairs %.1f%n", wk, wn, mean(kept, 0, 23));
        assertTrue(wk < wn, "kept " + wk + " none " + wn);
    }

    private static int[] footWidths(double heading) {
        LavaSettings s = new LavaSettings();
        s.heading = heading;
        LavaGround ground = (x, z) -> -Math.floor(Math.min(x, 24.0) / 3.0) * DX;
        LavaGrid g = new LavaGrid(LavaType.BASALT, Rheology.of(LavaType.BASALT), ground, s, 7L);
        g.addVent(0, 0);
        g.setEffusion(new EffusionCurve(15.0, 4320.0, 8 * 3600.0, 4 * 3600.0));
        for (int i = 0; i < 4000; i++) g.step();
        int[] w = new int[71];
        for (int x = 0; x <= 70; x++) {
            for (int z = -60; z <= 60; z++) if (g.thickness(x, z) + g.deposit(x, z) > 0.06) w[x]++;
        }
        return w;
    }

    private static int[] widths(double steer) {
        return widths(steer, false);
    }

    private static int[] widths(double steer, boolean stairs) {
        double drop = DX * Math.tan(Math.toRadians(18.0));
        LavaSettings s = new LavaSettings();
        s.steer = steer;
        LavaGround ground = stairs ? (x, z) -> -Math.floor(x / 3.0) * DX : (x, z) -> -x * drop;
        LavaGrid g = new LavaGrid(LavaType.BASALT, Rheology.of(LavaType.BASALT), ground, s, 7L);
        g.addVent(0, 0);
        g.setEffusion(new EffusionCurve(15.0, 4320.0, 8 * 3600.0, 4 * 3600.0));
        for (int i = 0; i < 4000; i++) g.step();
        int[] w = new int[71];
        for (int x = 0; x <= 70; x++) {
            for (int z = -60; z <= 60; z++) if (g.thickness(x, z) + g.deposit(x, z) > 0.06) w[x]++;
        }
        return w;
    }

    private static double mean(int[] w, int from, int to) {
        double s = 0.0;
        for (int x = from; x <= to; x++) s += w[x];
        return s / (to - from + 1);
    }
}
