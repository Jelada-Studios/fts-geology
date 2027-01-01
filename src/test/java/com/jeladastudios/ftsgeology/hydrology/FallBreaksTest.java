// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.function.DoubleUnaryOperator;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A river's steep reach laid from the ground it runs over (round 321, FALL_BREAKS): a fall only where the ground breaks,
 * a cascade of low steps where it does not. The two sites are round 318's measured falls (E4): site 1's first fall stood
 * on an even hillside, site 2's first on the edge of a valley side.
 */
class FallBreaksTest {

    private static final double SLOPE = 1.0 / 3.0, LEAST = 6.0, MOST = 16.0, STEP = 16.0;

    /** The water over and under each lip of the last {@link #lay}, and its counts. */
    private static double[] up, down;
    private static int[] counts;

    /**
     * Ground falling {@code perBlock} a block from {@code top} at arc 0, with drops of {@code cliffs[i + 1]} blocks spread
     * evenly over {@code cliffs[i + 2]} blocks from arc {@code cliffs[i]} on.
     */
    private static DoubleUnaryOperator ground(double top, double perBlock, double... cliffs) {
        return arc -> {
            double g = top - perBlock * arc;
            for (int i = 0; i + 2 < cliffs.length; i += 3) {
                double from = cliffs[i], drop = cliffs[i + 1], over = cliffs[i + 2];
                g -= drop * Math.max(0.0, Math.min(1.0, (arc - from) / over));
            }
            return g;
        };
    }

    /** Water at evenly spaced points falling {@code perBlock} a block from {@code top}. */
    private static double[] water(int n, double top, double perBlock) {
        double[] w = new double[n + 1];
        for (int q = 0; q <= n; q++) w[q] = top - perBlock * STEP * q;
        return w;
    }

    private static double[] lay(double[] qw, double step, int firstFree, double floor, double[] low, double endTo,
                                long seed, DoubleUnaryOperator g) {
        int n = qw.length - 1;
        up = new double[n];
        down = new double[n];
        counts = new int[8];
        double[] was = qw.clone();
        double[] lipT = FallBreaks.lay(qw, n, step, firstFree, SLOPE, LEAST, MOST, floor, low, endTo, counts, seed, g, up,
                down);
        int lips = 0;
        if (lipT != null) {
            for (int q = 0; q < n; q++) {
                if (Double.isNaN(lipT[q])) continue;
                lips++;
                // The length runs down to the lip and on down from the pool; the lip never over the old water there.
                assertTrue(up[q] <= qw[q] + 1e-9 && down[q] >= qw[q + 1] - 1e-9, "lip " + q + " outside its length");
                assertTrue(up[q] - down[q] >= FallPlan.FALL_LOW - 1e-9, "lip " + q + " lower than a fall");
                double oldThere = was[q] + (was[q + 1] - was[q]) * lipT[q];
                assertTrue(up[q] <= oldThere + 1e-9, "lip " + q + " stands over the old water");
                assertTrue(lipT[q] >= FallPlan.LIP_FIRST - 1e-9 && lipT[q] <= FallPlan.LIP_LAST + 1e-9);
            }
        }
        assertEquals(lips, counts[2]);
        assertEquals(counts[2], counts[4] + counts[5]);
        return lipT;
    }

    /** The highest lip of the last lay, blocks; 0 where none. */
    private static double highest(double[] lipT) {
        double most = 0.0;
        if (lipT != null) for (int q = 0; q < lipT.length; q++) if (!Double.isNaN(lipT[q])) most = Math.max(most, up[q] - down[q]);
        return most;
    }

    @Test
    void piecesAtAFallAndAStep() {
        double least = 0.75, inside = 1.5;
        // Site 2's first fall (round 321): a river 3.08 half wide over the lip, the length 3.15. The curtain half a block
        // wider either side than the wider of the two, the pool 1.75 times it.
        double[] w = FallBreaks.pieceWidths(false, 3.15, 3.08, 3.15 * 1.25, least, inside, 3.15 * 1.25 + 4.0);
        assertEquals(3.65, w[0], 1e-9);
        assertEquals(1.75 * 3.15, w[1], 1e-9);
        // A wide river: the pool held to the banks' reach, but never less than LIP_INSIDE outside the curtain.
        w = FallBreaks.pieceWidths(false, 6.15, 6.15, 7.69, least, inside, 7.0);
        assertEquals(6.65, w[0], 1e-9);
        assertEquals(6.65 + inside, w[1], 1e-9);
        w = FallBreaks.pieceWidths(false, 6.15, 6.15, 7.69, least, inside, 11.69);
        assertEquals(1.75 * 6.15, w[1], 1e-9);
        // A stream a block and a half wide: the curtain over the narrowest, the pool the plunge pool's at least.
        w = FallBreaks.pieceWidths(false, 0.6, 0.5, 0.94, least, inside, 4.94);
        assertEquals(1.25, w[0], 1e-9);
        assertEquals(1.25 + inside, w[1], 1e-9);
        // A cascade step on a wide river: as wide as the river below, the upper water LIP_INSIDE inside it.
        w = FallBreaks.pieceWidths(true, 5.0, 9.0, 6.25, least, inside, 10.0);
        assertEquals(3.5, w[0], 1e-9);
        assertEquals(5.0, w[1], 1e-9);
        // A step on a narrow stream: the lower piece widened so the upper's edge still has its water beside it.
        w = FallBreaks.pieceWidths(true, 0.75, 0.75, 0.94, least, inside, 4.94);
        assertEquals(0.75, w[0], 1e-9);
        assertEquals(0.75 + inside, w[1], 1e-9);
        // Whatever comes in: the upper water inside the lower's either side, and never under the narrowest.
        for (double hw = 0.75; hw < 12; hw += 0.37) {
            for (boolean step : new boolean[]{false, true}) {
                w = FallBreaks.pieceWidths(step, hw, hw * 0.9, hw * 1.25, least, inside, hw * 1.25 + 4.0);
                assertTrue(w[0] >= least - 1e-12);
                assertTrue(w[1] >= w[0] + inside - 1e-12);
                assertTrue(w[1] >= hw - 1e-12);
            }
        }
    }

    @Test
    void anEvenSlopeGivesNoCurtain() {
        // Ground and water at four tenths of a block a block: no break, a cascade of low steps, the points as they were.
        DoubleUnaryOperator g = ground(300.0, 0.4);
        assertEquals(3.2, FallBreaks.drop8(g, 50.0), 1e-9);
        assertEquals(0.4, FallBreaks.trend(g, 50.0), 1e-9);
        double[] was = water(10, 298.0, 0.42), qw = was.clone();
        double[] lipT = lay(qw, STEP, 0, 100.0, null, Double.NaN, 7L, g);
        assertEquals(0, counts[4]);
        assertTrue(counts[5] >= 1, "a cascade step somewhere");
        assertTrue(highest(lipT) <= FallBreaks.STEP_HIGH + 1e-9);
        assertArrayEquals(was, qw);
    }

    @Test
    void aStepInTheSlopeGivesACurtainAtIt() {
        // The same slope with a seven-block step between arc 55 and 56: the fall at the top of that step.
        DoubleUnaryOperator g = ground(300.0, 0.4, 55.0, 7.0, 1.0);
        double[] was = water(10, 298.0, 0.42), qw = was.clone();
        double[] lipT = lay(qw, STEP, 0, 100.0, null, Double.NaN, 7L, g);
        assertEquals(1, counts[4]);
        assertFalse(Double.isNaN(lipT[3]), "the fall in the length the step is in");
        double arc = (3 + lipT[3]) * STEP;
        assertTrue(arc <= 55.0 + 1e-9 && arc >= 55.0 - FallBreaks.SAMPLE - 1e-9, "lip at " + arc);
        double h = up[3] - down[3];
        // The step and the slope over eight blocks, and OVER more.
        assertTrue(h > FallBreaks.STEP_HIGH && h <= 7.0 + 0.4 * 8.0 + FallBreaks.OVER + 1e-9, "fall " + h);
        // Under it the water lies at the pool's, or the old water where that is lower; never raised.
        for (int q = 0; q < qw.length; q++) assertTrue(qw[q] <= was[q] + 1e-12);
        assertEquals(Math.min(was[4], down[3]), qw[4], 1e-9);
        assertEquals(was[10], qw[10], 1e-12);
    }

    @Test
    void siteOneHasNoCurtain() {
        // Round 318 site 1: the three falls stood where the ground dropped 2.9, 4.3 and 7.2 over eight blocks,
        // 1.05, 1.09 and 1.62 times its slope round them. None of them is a break.
        assertFalse(FallBreaks.isBreak(2.9, 2.9 / (8 * 1.05), FallBreaks.breakHeight(2.9, 50.0, MOST)));
        assertFalse(FallBreaks.isBreak(4.3, 4.3 / (8 * 1.09), FallBreaks.breakHeight(4.3, 50.0, MOST)));
        assertFalse(FallBreaks.isBreak(7.2, 7.2 / (8 * 1.62), FallBreaks.breakHeight(7.2, 50.0, MOST)));
        // Its first fall's hillside, laid: 0.33 a block, 2.9 over the eight blocks from arc 54 on; the stream came down
        // 51 blocks in 130 (0.39 a block).
        DoubleUnaryOperator g = ground(260.0, 0.33, 54.0, 2.9 - 0.33 * 8, 8.0);
        assertEquals(2.9, FallBreaks.drop8(g, 54.0), 1e-9);
        double[] was = water(8, 258.9, 0.39), qw = was.clone();
        double[] lipT = lay(qw, STEP, 0, 150.0, null, Double.NaN, 318L, g);
        assertEquals(0, counts[4]);
        assertTrue(highest(lipT) <= FallBreaks.STEP_HIGH + 1e-9);
        assertArrayEquals(was, qw);
    }

    @Test
    void siteTwoHasACurtain() {
        // Round 318 site 2's first fall: the ground dropped 9.4 over eight blocks, 3.28 times its slope round them.
        // Laid on ground falling 0.2414 a block with that edge from arc 54 (in the length from point 3, 0.375 along).
        DoubleUnaryOperator g = ground(300.0, 0.2414, 54.0, 9.4 - 0.2414 * 8, 8.0);
        assertEquals(9.4, FallBreaks.drop8(g, 54.0), 1e-9);
        double tr = FallBreaks.trend(g, 54.0);
        assertEquals(3.28, 9.4 / (8 * tr), 0.01);
        assertEquals(11.4, FallBreaks.breakHeight(9.4, 50.0, MOST), 1e-9);
        assertTrue(FallBreaks.isBreak(9.4, tr, 11.4));
        double[] was = water(10, 300.0, 0.45), qw = was.clone();
        double[] lipT = lay(qw, STEP, 0, 100.0, null, Double.NaN, 2811L, g);
        assertEquals(1, counts[4]);
        assertEquals(0.375, lipT[3], 1e-9);
        assertEquals(11.4, up[3] - down[3], 1e-9);
        assertEquals(was[3] + (was[4] - was[3]) * 0.375, up[3], 1e-9);
        // The other lips are the cascade's low steps.
        for (int q = 0; q < lipT.length; q++) {
            if (q != 3 && !Double.isNaN(lipT[q])) assertTrue(up[q] - down[q] <= FallBreaks.STEP_HIGH + 1e-9);
        }
    }

    @Test
    void aJoinsFallIsInItsLastBlocks() {
        // Two edges: a higher one in the length from point 2, a lower one in the run's last 32 blocks (arc 100 of 128).
        DoubleUnaryOperator g = ground(300.0, 0.3, 38.0, 12.0, 2.0, 100.0, 8.0, 2.0);
        double[] was = water(8, 298.0, 0.5);
        // Into no river: the higher edge's.
        double[] qw = was.clone();
        double[] lipT = lay(qw, STEP, 0, 100.0, null, Double.NaN, 5L, g);
        assertEquals(1, counts[4]);
        assertTrue(up[2] - down[2] > FallBreaks.STEP_HIGH, "the fall at the higher edge");
        // Into a river: only the last 32 blocks are looked at.
        qw = was.clone();
        double endTo = was[8] - 1.0;
        lipT = lay(qw, STEP, 0, 100.0, null, endTo, 5L, g);
        assertEquals(1, counts[4]);
        assertFalse(Double.isNaN(lipT[6]));
        assertTrue(up[6] - down[6] > FallBreaks.STEP_HIGH);
        assertTrue((6 + lipT[6]) * STEP >= 8 * STEP - FallBreaks.JOIN_LAST - 1e-9);
        assertTrue(Double.isNaN(lipT[2]) || up[2] - down[2] <= FallBreaks.STEP_HIGH + 1e-9);
        for (int j = 0; j <= 6; j++) assertEquals(was[j], qw[j], 1e-12);
    }

    @Test
    void aJoinWithNoBreakIsSpreadNotForced() {
        DoubleUnaryOperator g = ground(300.0, 0.4);
        double[] was = water(8, 298.0, 0.42);
        // Three blocks over the river it joins: spread over the last two lengths, nothing left at the seam.
        double[] qw = was.clone();
        double[] lipT = lay(qw, STEP, 0, 100.0, null, was[8] - 3.0, 9L, g);
        assertEquals(0, counts[4]);
        assertEquals(1, counts[3]);
        assertEquals(0, counts[6]);
        assertTrue(highest(lipT) <= FallBreaks.STEP_HIGH + 1e-9);
        assertEquals(was[8] - 3.0, qw[8], 1e-9);
        assertEquals(was[7] - 1.5, qw[7], 1e-9);
        for (int j = 0; j <= 6; j++) assertEquals(was[j], qw[j], 1e-12);
        // Nine blocks over it: two steps' worth taken, the rest a step at the seam, counted.
        qw = was.clone();
        lipT = lay(qw, STEP, 0, 100.0, null, was[8] - 9.0, 9L, g);
        assertEquals(0, counts[4]);
        assertEquals(1, counts[3]);
        assertEquals(1, counts[6]);
        assertTrue(highest(lipT) <= FallBreaks.STEP_HIGH + 1e-9);
        assertEquals(was[8] - 2 * FallBreaks.STEP_HIGH, qw[8], 1e-9);
        // A river joined higher than the run's own end: the end stays.
        qw = was.clone();
        lay(qw, STEP, 0, 100.0, null, was[8] + 2.0, 9L, g);
        assertEquals(was[8], qw[8], 1e-12);
        assertEquals(0, counts[3]);
        assertEquals(0, counts[6]);
    }

    @Test
    void gentleShortAndLakesideRunsAreLeftAlone() {
        DoubleUnaryOperator g = ground(300.0, 0.4, 40.0, 10.0, 1.0);
        double[] gentle = water(10, 200.0, 0.2), qw = gentle.clone();
        assertNull(lay(qw, STEP, 0, 100.0, null, Double.NaN, 1L, g));
        assertArrayEquals(gentle, qw);
        double[] shortRun = {120.0, 119.5, 116.8, 114.0, 113.8};
        qw = shortRun.clone();
        assertNull(lay(qw, 8.0, 0, 100.0, null, Double.NaN, 1L, g));
        assertArrayEquals(shortRun, qw);
        assertEquals(1, counts[0]);
        assertEquals(1, counts[1]);
        double[] lakeside = {130.0, 130.0, 120.0, 110.0, 109.8, 109.6};
        qw = lakeside.clone();
        assertNull(lay(qw, 8.0, 3, 100.0, null, Double.NaN, 1L, g));
        assertArrayEquals(lakeside, qw);
    }

    @Test
    void theSameSeedLaysTheSame() {
        DoubleUnaryOperator g = ground(300.0, 0.38, 70.0, 9.0, 3.0);
        double[] a = water(12, 298.0, 0.45), b = a.clone();
        double[] la = lay(a, STEP, 0, 100.0, null, a[12] - 4.0, 12345L, g);
        double[] ua = up.clone(), da = down.clone();
        int[] ca = counts.clone();
        double[] lb = lay(b, STEP, 0, 100.0, null, b[12] - 4.0, 12345L, g);
        assertArrayEquals(a, b);
        assertArrayEquals(la, lb);
        assertArrayEquals(ua, up);
        assertArrayEquals(da, down);
        assertArrayEquals(ca, counts);
    }

    @Test
    void neverRaisedNeverRisingAndTheFloorHolds() {
        Random r = new Random(321);
        int fell = 0, stepped = 0;
        for (int t = 0; t < 3000; t++) {
            int n = 1 + r.nextInt(14);
            double step = 8.0 + r.nextInt(10);
            double[] was = new double[n + 1];
            was[0] = 150 + r.nextDouble() * 50;
            for (int j = 1; j <= n; j++) was[j] = was[j - 1] - (r.nextDouble() < 0.6 ? r.nextDouble() * 12 : r.nextDouble() * 2);
            double floor = was[n] - r.nextDouble() * 6;
            double[] low = null;
            if (r.nextBoolean()) {
                low = new double[n + 1];
                for (int j = 0; j <= n; j++) low[j] = r.nextDouble() < 0.3 ? was[j] - r.nextDouble() * 8 : Double.NEGATIVE_INFINITY;
            }
            double endTo = r.nextBoolean() ? Double.NaN : was[n] - r.nextDouble() * 14 + 2;
            // Ground: a slope with a few random edges.
            double[] cliffs = new double[3 * r.nextInt(4)];
            for (int i = 0; i < cliffs.length; i += 3) {
                cliffs[i] = r.nextDouble() * n * step;
                cliffs[i + 1] = r.nextDouble() * 14;
                cliffs[i + 2] = 1 + r.nextDouble() * 6;
            }
            DoubleUnaryOperator g = ground(was[0] + 2, 0.2 + r.nextDouble() * 0.4, cliffs);
            double[] qw = was.clone();
            int first = r.nextInt(3);
            double[] lipT = lay(qw, step, first, floor, low, endTo, r.nextLong(), g);
            fell += counts[4];
            stepped += counts[5];
            assertEquals(was[0], qw[0], 1e-12);
            for (int j = 0; j <= n; j++) {
                assertTrue(qw[j] <= was[j] + 1e-12, "raised at " + j + " in " + t);
                if (qw[j] < was[j] - 1e-12) {
                    assertTrue(qw[j] >= floor - 1e-9, "under the floor at " + j + " in " + t);
                    if (low != null) assertTrue(qw[j] >= low[j] - 1e-9, "under the gorge's limit at " + j + " in " + t);
                }
            }
            for (int j = 1; j <= n; j++) assertTrue(qw[j] <= qw[j - 1] + 1e-12, "rises at " + j + " in " + t);
            if (Double.isNaN(endTo)) assertEquals(was[n], qw[n], 1e-12);
            else assertTrue(qw[n] >= FallPlan.endAt(was[n], endTo, floor, low == null ? Double.NEGATIVE_INFINITY : low[n]) - 1e-9);
            for (int j = 0; j < Math.min(first, n); j++) assertEquals(was[j + 1], qw[j + 1], 1e-12);
            if (lipT == null) assertArrayEquals(was, qw);
            if (lipT != null) {
                for (int q = 0; q < n; q++) {
                    if (Double.isNaN(lipT[q])) continue;
                    // A step higher than the cascade's is a fall, and a fall stands where the ground breaks.
                    if (up[q] - down[q] > FallBreaks.STEP_HIGH + 1e-9) {
                        double arc = (q + lipT[q]) * step;
                        double d8 = FallBreaks.drop8(g, arc);
                        assertTrue(FallBreaks.isBreak(d8, FallBreaks.trend(g, arc), up[q] - down[q]), "fall off a break in " + t);
                        assertTrue(up[q] - down[q] <= d8 + FallBreaks.OVER + 1e-9);
                    }
                }
            }
        }
        assertTrue(fell > 50, "falls laid " + fell);
        assertTrue(stepped > 50, "steps laid " + stepped);
    }
}
