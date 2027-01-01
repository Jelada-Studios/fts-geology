// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** A river's steep reach laid as falls (round 313, RIVER_FALLS; uneven since round 316). */
class FallPlanTest {

    private static final double SLOPE = RiverPieces.FALL_SLOPE, LEAST = RiverPieces.FALL_LEAST,
            MOST = RiverPieces.FALL_MAX, BELOW = RiverPieces.FALL_BELOW;

    /** The water over and under each lip of the last {@link #lay}. */
    private static double[] up, down;

    private static double[] lay(double[] qw, double step, int firstFree, double floor, double[] low, int[] counts) {
        return lay(qw, step, firstFree, floor, low, counts, 4.0, 0L, null);
    }

    private static double[] lay(double[] qw, double step, int firstFree, double floor, double[] low, int[] counts,
                                double width, long seed, java.util.function.IntToDoubleFunction hard) {
        up = new double[qw.length - 1];
        down = new double[qw.length - 1];
        double[] was = qw.clone();
        double[] lipT = FallPlan.lay(qw, qw.length - 1, step, firstFree, SLOPE, LEAST, MOST, BELOW, 1.0 / step, floor, low,
                Double.NaN, counts, width, seed, hard, up, down);
        if (lipT != null) {
            for (int q = 0; q < lipT.length; q++) {
                if (Double.isNaN(lipT[q])) continue;
                // The length runs down to the lip and on down from the pool; the lip's water never over the old water by
                // more than LIP_HOLD where it lies.
                assertTrue(up[q] <= qw[q] + 1e-9 && down[q] >= qw[q + 1] - 1e-9 && up[q] - down[q] >= FallPlan.FALL_LOW - 1e-9);
                double oldThere = was[q] + (was[q + 1] - was[q]) * lipT[q];
                assertTrue(up[q] <= oldThere + FallPlan.LIP_HOLD + 1e-9, "lip " + q + " stands over the old water");
                assertTrue(lipT[q] >= FallPlan.LIP_FIRST - 1e-9 && lipT[q] <= FallPlan.LIP_LAST + 1e-9);
            }
        }
        return lipT;
    }

    private static int falls(double[] lipT) {
        int f = 0;
        if (lipT != null) for (double t : lipT) if (!Double.isNaN(t)) f++;
        return f;
    }

    @Test
    void theTributaryOfRound312ComesDownAsOneFall() {
        double[] was = {213.1, 211.2, 209.5, 207.6, 203.0, 198.6, 194.6};
        double[] qw = was.clone();
        int[] counts = new int[4];
        double[] lipT = lay(qw, 8.0, 0, 193.7, null, counts);
        assertTrue(falls(lipT) >= 1);
        assertEquals(falls(lipT), counts[2]);
        assertFalse(Double.isNaN(lipT[3]), "the first lip lies in the length from 207.6, at the run's head");
        assertTrue(up[3] - down[3] >= FallPlan.FALL_LOW);
        assertEquals(was[6], qw[6], 1e-12);
        for (int j = 0; j <= 3; j++) assertEquals(was[j], qw[j], 1e-12);
        for (int j = 0; j < qw.length; j++) assertTrue(qw[j] <= was[j] + 1e-12);
        for (int j = 1; j < qw.length; j++) assertTrue(qw[j] <= qw[j - 1] + 1e-12);
    }

    @Test
    void aGentleRiverIsLeftAlone() {
        double[] was = new double[12];
        for (int j = 0; j < was.length; j++) was[j] = 150.0 - 0.2 * 8.0 * j;
        double[] qw = was.clone();
        assertNull(lay(qw, 8.0, 0, 100.0, null, null));
        assertArrayEquals(was, qw);
    }

    @Test
    void aShortSteepRunIsLeftAlone() {
        double[] was = {120.0, 119.5, 116.8, 114.0, 113.8};
        double[] qw = was.clone();
        int[] counts = new int[4];
        assertNull(lay(qw, 8.0, 0, 100.0, null, counts));
        assertArrayEquals(was, qw);
        assertEquals(1, counts[0]);
        assertEquals(1, counts[1]);
    }

    @Test
    void aLongRunComesDownInSeveralFalls() {
        double[] was = {200.0, 199.5, 193.5, 187.5, 179.5, 175.5, 169.5, 164.5, 159.5, 159.0, 158.5};
        double[] qw = was.clone();
        double[] lipT = lay(qw, 8.0, 0, 100.0, null, null);
        assertTrue(falls(lipT) >= 2);
        assertFalse(Double.isNaN(lipT[1]), "a fall at the run's head");
        for (int q = 0; q < lipT.length; q++) {
            if (Double.isNaN(lipT[q])) continue;
            assertTrue(up[q] - down[q] <= MOST + 1e-9, "fall at " + q + " is " + (up[q] - down[q]));
        }
        assertEquals(was[8], qw[8], 1e-12);
        assertEquals(was[10], qw[10], 1e-12);
    }

    /** A long, evenly steep run: heights of a steady slope, its points evenly spaced. */
    private static double[] evenRun(int lengths, double perBlock, double step) {
        double[] w = new double[lengths + 3];
        w[0] = 300.0;
        w[1] = 299.5;
        for (int j = 2; j <= lengths + 1; j++) w[j] = w[j - 1] - perBlock * step;
        w[lengths + 2] = w[lengths + 1] - 0.5;
        return w;
    }

    @Test
    void anEvenRunGivesUnevenFalls() {
        // Round 313 laid such a run as a flight of equal falls, one every length. Now heights and spacing differ.
        int uneven = 0;
        java.util.List<Double> heights = new java.util.ArrayList<>();
        for (long seed = 1; seed <= 40; seed++) {
            double[] qw = evenRun(24, 0.7, 20.0);
            double[] lipT = lay(qw, 20.0, 0, -1000.0, null, null, 5.0, seed * 7919L, null);
            assertNotNull(lipT);
            java.util.Set<Long> hs = new java.util.HashSet<>(), gaps = new java.util.HashSet<>();
            int prev = -1;
            for (int q = 0; q < lipT.length; q++) {
                if (Double.isNaN(lipT[q])) continue;
                double fall = up[q] - down[q];
                heights.add(fall);
                hs.add(Math.round(fall));
                if (prev >= 0) gaps.add(Math.round((q + lipT[q] - prev - lipT[prev]) * 20.0));
                prev = q;
            }
            if (hs.size() >= 2 && gaps.size() >= 2) uneven++;
        }
        assertTrue(uneven >= 36, "uneven in " + uneven + " of 40");
        java.util.Collections.sort(heights);
        double lo = heights.get(heights.size() / 10), hi = heights.get(heights.size() * 9 / 10);
        assertTrue(hi >= 2.0 * lo, "heights spread " + lo + " .. " + hi);
        // None over the highest fall where the run allows.
        assertTrue(heights.get(heights.size() - 1) <= MOST + 1e-9);
    }

    @Test
    void theSameSeedLaysTheSameFalls() {
        double[] a = evenRun(16, 0.6, 8.0), b = evenRun(16, 0.6, 8.0);
        double[] la = FallPlan.lay(a, a.length - 1, 8.0, 0, SLOPE, LEAST, MOST, BELOW, 0.125, 100.0, null, Double.NaN,
                null, 4.0, 12345L, null, null, null);
        double[] lb = FallPlan.lay(b, b.length - 1, 8.0, 0, SLOPE, LEAST, MOST, BELOW, 0.125, 100.0, null, Double.NaN,
                null, 4.0, 12345L, null, null, null);
        assertArrayEquals(a, b);
        assertArrayEquals(la, lb);
    }

    @Test
    void fallsSitOnHardRock() {
        // Hard rock at every fifth point, soft elsewhere: lips there far more often than one in five.
        java.util.function.IntToDoubleFunction hard = q -> q % 5 == 0 ? 1.0 : 0.2;
        int onHard = 0, all = 0;
        for (long seed = 1; seed <= 200; seed++) {
            double[] qw = evenRun(30, 0.36, 20.0);
            double[] lipT = lay(qw, 20.0, 0, -1000.0, null, null, 6.0, seed * 104729L, hard);
            for (int q = 2; q < lipT.length; q++) {
                if (Double.isNaN(lipT[q])) continue;
                all++;
                if (q % 5 == 0) onHard++;
            }
        }
        assertTrue(all > 0);
        assertTrue(onHard > all * 0.27, onHard + " of " + all + " on hard rock");
    }

    @Test
    void neverUnderTheFloor() {
        double[] was = {125.0, 124.5, 120.0, 115.0, 110.0, 109.6, 109.2};
        double[] qw = was.clone();
        double floor = 111.0;
        double[] lipT = lay(qw, 8.0, 0, floor, null, null);
        assertTrue(falls(lipT) >= 1);
        for (int j = 2; j <= 3; j++) assertTrue(qw[j] >= floor - 1e-12);
        for (int j = 0; j < qw.length; j++) assertTrue(qw[j] <= was[j] + 1e-12);
    }

    @Test
    void notBesideTheLake() {
        double[] was = {130.0, 130.0, 120.0, 110.0, 109.8, 109.6};
        double[] qw = was.clone();
        assertNull(lay(qw, 8.0, 3, 100.0, null, null));
        assertArrayEquals(was, qw);
    }

    @Test
    void theGorgeLimitHoldsTheWaterUp() {
        double[] was = {150.0, 149.5, 142.0, 134.0, 126.0, 125.6, 125.2};
        double[] qw = was.clone();
        double[] low = new double[was.length];
        java.util.Arrays.fill(low, Double.NEGATIVE_INFINITY);
        low[2] = 138.0;
        lay(qw, 8.0, 0, 100.0, low, null);
        assertTrue(qw[2] >= 138.0 - 1e-12);
        assertTrue(qw[1] >= qw[2] - 1e-12);
        for (int j = 0; j < qw.length; j++) assertTrue(qw[j] <= was[j] + 1e-12);
    }

    @Test
    void neverRaisedAndTheDropKept() {
        Random r = new Random(313);
        for (int t = 0; t < 500; t++) {
            int n = 2 + r.nextInt(14);
            double[] was = new double[n + 1];
            was[0] = 150 + r.nextDouble() * 50;
            for (int j = 1; j <= n; j++) was[j] = was[j - 1] - (r.nextDouble() < 0.4 ? r.nextDouble() * 12 : r.nextDouble() * 2);
            double floor = was[n] - r.nextDouble() * 3;
            double[] qw = was.clone();
            double[] lipT = lay(qw, 8.0 + r.nextInt(13), r.nextInt(3), floor, null, null, 2.0 + r.nextDouble() * 10.0,
                    r.nextLong(), q -> (q * 31 % 7) / 6.0);
            for (int j = 0; j <= n; j++) assertTrue(qw[j] <= was[j] + 1e-12, "raised at " + j + " in " + t);
            assertEquals(was[0], qw[0], 1e-12);
            assertEquals(was[n], qw[n], 1e-12);
            for (int j = 1; j <= n; j++) assertTrue(qw[j] <= qw[j - 1] + 1e-12, "rises at " + j + " in " + t);
            if (lipT == null) assertArrayEquals(was, qw);
        }
    }

    @Test
    void aRunIntoAJunctionEndsAtTheRiverItJoins() {
        // Round 313's reach as laid: the pool kept the course's end, 196.69, two blocks over the main river's 194.6.
        double[] was = {213.75, 211.04, 208.34, 196.69};
        double[] qw = was.clone();
        int[] counts = new int[4];
        double[] lipT = FallPlan.lay(qw, 3, 17.3, 0, SLOPE, LEAST, MOST, BELOW, 0.1, 193.7, null, 194.6, counts);
        assertEquals(1, falls(lipT));
        assertEquals(1, counts[3]);
        assertEquals(194.6, qw[3], 1e-12);
        assertFalse(Double.isNaN(lipT[2]), "the lip lies in the length from 208.34");
        for (int j = 0; j <= 2; j++) assertEquals(was[j], qw[j], 1e-12);
        // Never raised: a river joined higher than the run's own end leaves the end where it was.
        qw = was.clone();
        FallPlan.lay(qw, 3, 17.3, 0, SLOPE, LEAST, MOST, BELOW, 0.1, 193.7, null, 199.0, null);
        assertEquals(was[3], qw[3], 1e-12);
        // Never under the floor, nor under where the gorge may be cut to.
        assertEquals(195.0, FallPlan.endAt(196.69, 190.0, 195.0, Double.NEGATIVE_INFINITY), 1e-12);
        assertEquals(195.5, FallPlan.endAt(196.69, 190.0, 193.7, 195.5), 1e-12);
        assertEquals(196.69, FallPlan.endAt(196.69, Double.NaN, 193.7, 0.0), 1e-12);
        // A gentle end is no run's: left alone however low the river joined stands.
        double[] gentle = {200.0, 199.0, 198.0, 197.0};
        qw = gentle.clone();
        assertNull(FallPlan.lay(qw, 3, 8.0, 0, SLOPE, LEAST, MOST, BELOW, 0.125, 190.0, null, 191.0, null));
        assertArrayEquals(gentle, qw);
    }

    @Test
    void aColumnAtTheUpperWaterLeavesThePoolOut() {
        // Beside the lip, the pool's pieces weighing as much as the upper's: the upper water's column leaves them out.
        assertTrue(FallPlan.leavesFootOut(false, 0.5, 0.5 * 196.7, 1.0, 208.3));
        // Its nearest is the pool: the pool's own column.
        assertFalse(FallPlan.leavesFootOut(true, 0.5, 0.5 * 196.7, 1.0, 196.7));
        // The pool level with the column's water (a junction past the pool): nothing left out.
        assertFalse(FallPlan.leavesFootOut(false, 0.5, 0.5 * 194.6, 1.0, 194.6));
        // No pool near, or nothing but the pool.
        assertFalse(FallPlan.leavesFootOut(false, 0.0, 0.0, 1.0, 208.3));
        assertFalse(FallPlan.leavesFootOut(false, 1.0, 196.7, 1.0, 208.3));
    }

    @Test
    void aFallsLipPieceHoldsTheBankUpFar() {
        assertTrue(BankProfile.guardsFar(true, 0.0));
        assertTrue(BankProfile.guardsFar(false, 0.5));
        assertFalse(BankProfile.guardsFar(false, 0.0));
        assertFalse(BankProfile.guardsFar(false, BankProfile.GUARD_CUT_FALL));
    }
}
