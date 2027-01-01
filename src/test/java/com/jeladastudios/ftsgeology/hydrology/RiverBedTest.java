// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The channel of a bent river (LOOSE_RIVERS): its width, its bars and islets, and the way kept open through them. */
class RiverBedTest {
    private static RiverBed.Bed bed(Random r, double half) {
        double slow = (r.nextDouble() - 0.5) * 0.8 / RiverSwing.wet(half);
        return RiverBed.at(412, r.nextDouble() * 40000 - 20000, r.nextDouble() * 40000 - 20000, half, slow, slow, r.nextDouble() * 0.012);
    }

    @Test
    void whatStandsInTheRiverLeavesItOpen() {
        Random r = new Random(1);
        for (int i = 0; i < 4000; i++) {
            double half = 5 + r.nextDouble() * 13;
            RiverBed.Bed b = bed(r, half);
            assertTrue(b.bar() + b.isle() + b.second() <= Math.max(0.25, 1.0 - RiverBed.OPEN_LEAST / RiverSwing.wet(half)) + 1e-6, "" + b);
            assertTrue(b.wide() >= RiverBed.NARROW_MOST - 1e-6 && b.wide() <= RiverBed.WIDE_MOST + 1e-6, "" + b);
        }
    }

    @Test
    void aBoatsWayIsTwoDeepAndNoTopEndsUnderTheWatersTop() {
        Random r = new Random(2);
        for (int i = 0; i < 400; i++) {
            double half = 5 + r.nextDouble() * 13, mean = 3 + r.nextDouble(), water = 70 + r.nextDouble();
            RiverBed.Bed b = bed(r, half);
            int top = (int) Math.floor(water);
            double wet = half * b.wide() + mean / RiverPieces.WALL;
            for (int k = -100; k <= 100; k++) {
                double v = k / 100.0, off = Math.abs(v - RiverBed.way(b, wet)) * wet;
                double floor = water - mean;
                RiverBed.Laid on = RiverBed.lay(412, i * 31, k, b, 1.0, v, water, top, floor, mean, wet, half, BedProfile.PLAIN);
                double y = on == null ? floor : on.y();
                if (off <= RiverBed.wayHalf(wet)) assertTrue(y <= top - Math.min(2.0, 0.6 * mean) + 1e-9, "in the way at " + v + " " + y);
                assertTrue(y <= top - 0.5 || y >= top + 0.02, "half sunk at " + v + ": " + y);
                assertTrue(on == null || on.kind() == BedProfile.ROCK || y <= water + RiverBed.TOP_MOST + 1e-9, "too high " + y);
                // A stone's top block is a block over the water's at the most.
                assertTrue(on == null || on.kind() != BedProfile.ROCK || Math.floor(y) <= top + 1, "a tall stone " + y);
            }
        }
    }

    /** An islet that stands out of the water is two blocks wide there: no post of one block in the stream. */
    @Test
    void noIsletIsAPost() {
        Random r = new Random(3);
        int dry = 0;
        for (int i = 0; i < 3000; i++) {
            double half = 5 + r.nextDouble() * 13, mean = 3 + r.nextDouble(), water = 70 + r.nextDouble(), wet = RiverSwing.wet(half);
            RiverBed.Bed b = new RiverBed.Bed(0f, 0f, 0f, 0f, 1f, 0.15f + r.nextFloat() * 0.4f, r.nextFloat() - 0.5f, 0f, 0f, 0f);
            int top = (int) Math.floor(water);
            for (double at = -wet; at <= wet; at += 1.0) {
                if (!out(b, at, water, top, mean, wet, half)) continue;
                dry++;
                assertTrue(out(b, at - 1, water, top, mean, wet, half) || out(b, at + 1, water, top, mean, wet, half), "a post at " + at + " " + b);
            }
        }
        assertTrue(dry > 100, "islets still stand out of the water: " + dry);
    }

    private static boolean out(RiverBed.Bed b, double at, double water, int top, double mean, double wet, double half) {
        RiverBed.Laid on = RiverBed.lay(412, 0, 0, b, 1.0, at / wet, water, top, water - mean, mean, wet, half, BedProfile.PLAIN);
        return on != null && on.y() > top - 0.5;
    }

    @Test
    void theBarLiesInsideTheBend() {
        double half = 12, wet = RiverSwing.wet(half);
        RiverBed.Bed right = new RiverBed.Bed(0.01f, 0.01f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0.3f);
        assertTrue(RiverBed.lay(1, 0, 0, right, 1.0, 0.95, 70.4, 70, 66.4, 4, wet, half, BedProfile.PLAIN).y() > 70);
        assertTrue(RiverBed.behindBar(right, 1.0, 1.01, wet));
        assertTrue(!RiverBed.behindBar(right, 1.0, -1.01, wet));
        assertTrue(RiverBed.way(right, wet) < 0);
    }

    @Test
    void aBendBeginsThin() {
        int n = 40;
        double[] x = new double[n], z = new double[n], half = new double[n], slow = new double[n];
        for (int j = 0; j < n; j++) {
            x[j] = 10 * j;
            half[j] = 10;
            slow[j] = j < 20 ? -0.02 : 0.02;
        }
        double[] t = RiverSwing.tapered(slow, x, z, half);
        assertTrue(Math.abs(t[20]) < 0.007 && Math.abs(t[19]) < 0.007);
        assertEquals(-0.02, t[5], 1e-9);
        assertEquals(0.02, t[35], 1e-9);
        for (int j = 0; j < n; j++) assertTrue(t[j] * slow[j] > 0);
    }

    @Test
    void theChannelRunsFromOnePlaceToTheNext() {
        RiverBed.Bed a = new RiverBed.Bed(0, 0, 0, 0, 1, 0, 0, 0, 0, 0), b = new RiverBed.Bed(1, 1, 1, 1, 2, 1, 1, 1, 1, 1);
        assertEquals(a, a.toward(b, 0));
        assertEquals(b, a.toward(b, 1));
        assertEquals(1.5f, a.toward(b, 0.5f).wide(), 1e-6);
    }
}
