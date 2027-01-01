// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The ring fracture's vents (round 340): where they stand round the ring, the order they open in, their columns. */
class CalderaRingTest {

    /** Yellowstone's ring scale (CalderaPreview.yellowstoneRing: nine tenths of the caldera's half length). */
    private static final double YELLOWSTONE = 0.9 * 1_200 / CalderaScene.RING;

    @Test
    void asManyVentsAsTheRingIsLong() {
        assertEquals(9, CalderaScene.ringCount(1));
        assertEquals(11, CalderaScene.ringCount(YELLOWSTONE));
        assertEquals(CalderaScene.RING_LEAST, CalderaScene.ringCount(0.3));
        assertEquals(CalderaScene.RING_MOST, CalderaScene.ringCount(3));
    }

    @Test
    void theFirstFourStayWhereTheyStoodAndTheRestLieBetween() {
        for (long seed = 0; seed < 40; seed++) {
            for (double scale : new double[]{1, YELLOWSTONE}) {
                double turn = seed * 0.37;
                CalderaScene.Ring ring = CalderaScene.ring(seed, scale, turn);
                assertEquals(CalderaScene.ringCount(scale), ring.count());
                // The first ring's four, unchanged (Yellowstone's conduits and lava pools stand under them), in order.
                for (int i = 0; i < CalderaScene.VENTS; i++) {
                    assertArrayEquals(CalderaScene.vent(seed, i, scale, turn), ring.at()[ring.first()[i]], 1e-9);
                    if (i > 0) assertTrue(ring.first()[i] > ring.first()[i - 1]);
                }
                assertEquals(0, ring.first()[0]);
                double c = Math.cos(turn), n = Math.sin(turn);
                double last = Double.NaN;
                double around = 0;
                for (int k = 0; k < ring.count(); k++) {
                    double[] v = ring.at()[k];
                    // Back into the ring's own frame: on it, a little in or out.
                    double u = v[0] * c - v[1] * n, w = v[0] * n + v[1] * c;
                    double r = Math.hypot(u, w / 0.7);
                    assertTrue(r > 0.70 * CalderaScene.RING * scale && r < 1.20 * CalderaScene.RING * scale,
                            "seed " + seed + " vent " + k + " at " + r);
                    // Round the ring one way, each a step on from the last.
                    double a = Math.atan2(w / 0.7, u);
                    if (!Double.isNaN(last)) {
                        double step = a - last;
                        while (step < 0) step += 2 * Math.PI;
                        assertTrue(step > 0.15 && step < 1.6, "seed " + seed + " step " + step + " at " + k);
                        around += step;
                    }
                    last = a;
                    // No two vents in one place.
                    double[] next = ring.at()[(k + 1) % ring.count()];
                    double gap = Math.hypot(next[0] - v[0], next[1] - v[1]);
                    assertTrue(gap > 0.3 * CalderaScene.VENT_SPACING && gap < 2.6 * CalderaScene.VENT_SPACING,
                            "seed " + seed + " gap " + gap + " after " + k);
                }
                assertTrue(around < 2 * Math.PI);
                assertSame(ring, CalderaScene.ring(seed, scale, turn));
            }
        }
    }

    @Test
    void theRingUnzipsBothWaysFromTheFirstVent() {
        int two = 0;
        for (long seed = 0; seed < 60; seed++) {
            CalderaScene.Ring ring = CalderaScene.ring(seed, YELLOWSTONE, 0.4);
            int n = ring.count();
            double[] o = ring.opens();
            assertEquals(CalderaScene.firstVentOpens(), o[0], 1e-9);
            for (double t : o) {
                assertTrue(t >= CalderaScene.firstVentOpens() && t <= CalderaScene.firstVentOpens() + CalderaScene.UNZIP + 1e-9);
            }
            boolean fromTwo = CalderaScene.unzipsFromTwo(seed);
            if (fromTwo) two++;
            // Its neighbours both ways open next, after it; from one place, the vents open later the farther round.
            assertTrue(o[1] > o[0] && o[n - 1] > o[0]);
            if (!fromTwo) {
                for (int k = 1; k <= n / 2; k++) assertTrue(o[k] > o[k - 1], "seed " + seed + " vent " + k);
                for (int k = n - 1; k > (n + 1) / 2; k--) assertTrue(o[k - 1] > o[k], "seed " + seed + " vent " + k);
                assertTrue(ring.closes() > CalderaScene.firstVentOpens() + 0.8 * CalderaScene.UNZIP);
            } else {
                // From two places the ring closes sooner, and the second opens its own way.
                int second = ring.first()[2];
                assertEquals(CalderaScene.firstVentOpens() + CalderaScene.SECOND_LAG, o[second], 1e-9);
                assertTrue(ring.closes() < CalderaScene.firstVentOpens() + 0.75 * CalderaScene.UNZIP);
            }
            // Never two at once: a vent at a time, every few seconds (the ring is not opened in one go).
            double[] sorted = o.clone();
            java.util.Arrays.sort(sorted);
            for (int k = 1; k < n; k++) assertTrue(sorted[k] - sorted[0] > 0, "seed " + seed);
            // Closed well before the current runs out and the floor goes down (the big currents last).
            double blast = CalderaTimeline.IGNITION_TICK / 20.0;
            assertTrue(ring.closes() < blast + 1_700 / 20.0 + 15, "closes " + ring.closes());
            assertTrue(ring.closes() - blast < CalderaCollapse.firstJolt(YELLOWSTONE, 0.4));
        }
        // The shader takes them first to last: the order is every vent once, by when it opens, the first vent first.
        for (long seed = 0; seed < 20; seed++) {
            CalderaScene.Ring ring = CalderaScene.ring(seed, 1, 0);
            int[] order = ring.order();
            assertEquals(ring.count(), order.length);
            assertEquals(ring.first()[0], order[0]);
            boolean[] seen = new boolean[ring.count()];
            for (int k = 0; k < order.length; k++) {
                assertFalse(seen[order[k]]);
                seen[order[k]] = true;
                if (k > 0) assertTrue(ring.opens()[order[k]] >= ring.opens()[order[k - 1]]);
            }
        }
        // Both ways of starting come up.
        assertTrue(two > 15 && two < 45, "from two places: " + two);
    }

    @Test
    void eachColumnGrowsFastFirstThenSlowly() {
        assertEquals(0, CalderaScene.ventTop(0));
        assertEquals(0, CalderaScene.ventFoot(-3));
        double last = 0;
        for (int age = 1; age <= 300; age++) {
            double top = CalderaScene.ventTop(age);
            assertTrue(top > last, "age " + age);
            last = top;
        }
        // Half its height in about twelve seconds, nine tenths by forty; at most some eighteen hundred blocks.
        assertTrue(CalderaScene.ventTop(12) > 0.9 && CalderaScene.ventTop(12) < 1.0, "" + CalderaScene.ventTop(12));
        assertTrue(CalderaScene.ventTop(40) > 1.55);
        assertTrue(CalderaScene.ventTop(1e6) <= 1.8 + 1e-9);
        assertTrue(CalderaScene.ventFoot(1) < 0.06 && CalderaScene.ventFoot(200) > 0.105);
    }

    @Test
    void lowerQualitiesDrawFewerColumnsTheFirstFourAlways() {
        for (long seed = 0; seed < 30; seed++) {
            CalderaScene.Ring ring = CalderaScene.ring(seed, YELLOWSTONE, 1.1);
            int all = 0, half = 0, four = 0;
            for (int k = 0; k < ring.count(); k++) {
                boolean first = CalderaScene.isFirst(ring, k);
                assertTrue(CalderaScene.drawn(ring, k, 2));
                assertEquals(first, CalderaScene.drawn(ring, k, 0));
                if (first) assertTrue(CalderaScene.drawn(ring, k, 1));
                all++;
                if (CalderaScene.drawn(ring, k, 1)) half++;
                if (CalderaScene.drawn(ring, k, 0)) four++;
            }
            assertEquals(CalderaScene.VENTS, four);
            assertTrue(half > four && half < all, half + " of " + all);
        }
        // The vents between the first four stand lower and narrower.
        assertEquals(CalderaScene.FILL_TOP * CalderaScene.ventTop(30), CalderaScene.ventTop(30, false), 1e-12);
        assertEquals(CalderaScene.ventTop(30), CalderaScene.ventTop(30, true), 1e-12);
        assertTrue(CalderaScene.ventFoot(30, false) < CalderaScene.ventFoot(30, true));
    }

    @Test
    void theClimaxComesOnceTheRingHasClosed() {
        CalderaScene.Ring ring = CalderaScene.ring(7, 1, 0);
        double close = ring.closes();
        assertEquals(0, CalderaScene.climax(ring, close - 5));
        assertEquals(0, CalderaScene.climax(ring, close));
        assertEquals(0.5, CalderaScene.climax(ring, close + CalderaScene.CLIMAX_RISE / 2), 1e-9);
        assertEquals(1, CalderaScene.climax(ring, close + CalderaScene.CLIMAX_RISE + 30));
    }

    @Test
    void bombsStillComeFromTheFirstFourAndTheShowerFromAll() {
        double ignition = CalderaTimeline.IGNITION_TICK / 20.0;
        CalderaScene.Ring ring = CalderaScene.ring(42, YELLOWSTONE, 0.4);
        java.util.Set<String> real = new java.util.HashSet<>(), shower = new java.util.HashSet<>();
        for (CalderaScene.Bomb b : CalderaScene.bombs(42, ignition, YELLOWSTONE, 0.4)) {
            if (Math.hypot(b.x(), b.z()) > 500) real.add(Math.round(b.x()) + "," + Math.round(b.z()));
        }
        for (CalderaScene.Bomb b : CalderaScene.shower(42, ignition, YELLOWSTONE, 0.4)) {
            if (Math.hypot(b.x(), b.z()) > 500) shower.add(Math.round(b.x()) + "," + Math.round(b.z()));
        }
        assertEquals(CalderaScene.VENTS, real.size());
        assertEquals(ring.count(), shower.size());
        // None of a vent's bombs before it opens.
        for (CalderaScene.Bomb b : CalderaScene.shower(42, ignition, YELLOWSTONE, 0.4)) {
            for (int k = 0; k < ring.count(); k++) {
                if (b.x() == ring.at()[k][0] && b.z() == ring.at()[k][1]) assertTrue(b.start() > ring.opens()[k]);
            }
        }
    }
}
