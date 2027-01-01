// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VolcanoGorgeTest {

    @Test
    void bankStaysAtTheWater() {
        assertEquals(0.0, VolcanoGorge.rise(0.5, 0, 0), 1e-9);
        assertEquals(0.0, VolcanoGorge.rise(VolcanoGorge.BANK, 1, 1), 1e-9);
    }

    @Test
    void wallRisesSteepThenGentler() {
        double prev = 0;
        double steepStep = VolcanoGorge.rise(VolcanoGorge.BANK + 3, 0, 0) - VolcanoGorge.rise(VolcanoGorge.BANK + 2, 0, 0);
        double gentleStep = VolcanoGorge.rise(VolcanoGorge.BANK + 30, 0, 0) - VolcanoGorge.rise(VolcanoGorge.BANK + 29, 0, 0);
        assertEquals(VolcanoGorge.STEEP, steepStep, 1e-9);
        assertEquals(VolcanoGorge.GENTLE, gentleStep, 1e-9);
        for (double o = 0; o < 60; o += 0.5) {
            double h = VolcanoGorge.rise(o, 0, 0);
            assertTrue(h >= prev - 1e-9, "never falls going out: " + o);
            prev = h;
        }
    }

    @Test
    void roughnessIsSmallAtTheFoot() {
        double foot = VolcanoGorge.BANK + 1;
        assertTrue(Math.abs(VolcanoGorge.rise(foot, 1, 0) - VolcanoGorge.rise(foot, 0, 0)) < 0.5);
        double high = VolcanoGorge.BANK + 40;
        assertTrue(VolcanoGorge.rise(high, 1, 0) - VolcanoGorge.rise(high, 0, 0) <= 2.5 + 1e-9);
    }

    @Test
    void brinkIsRoundedAndNeverAboveEither() {
        for (double a = 0; a < 40; a += 0.5) {
            double m = VolcanoGorge.smoothMin(a, 20, VolcanoGorge.BRINK);
            assertTrue(m <= Math.min(a, 20) + 1e-9);
            assertTrue(m >= Math.min(a, 20) - VolcanoGorge.BRINK * 0.25 - 1e-9);
        }
        // Far apart it is the plain minimum.
        assertEquals(5.0, VolcanoGorge.smoothMin(5, 30, VolcanoGorge.BRINK), 1e-9);
    }

    @Test
    void capLeavesTheChannelAndKeepsLowProfiles() {
        assertEquals(VolcanoGorge.CHANNEL, VolcanoGorge.cap(new double[]{VolcanoGorge.CHANNEL, 100, 0.5}, 150));
        assertEquals(150, VolcanoGorge.cap(null, 150));
        // A profile far under the gorge's wall stays as it is.
        assertEquals(110, VolcanoGorge.cap(new double[]{160, 100}, 110));
        // A high flank is held down to the wall.
        assertTrue(VolcanoGorge.cap(new double[]{112, 100}, 180) <= 112);
    }

    @Test
    void wallMeetsTheFlankByTheReachsEnd() {
        assertEquals(0.0, VolcanoGorge.reachFloor(100, 0), 1e-9);
        assertEquals(100.0, VolcanoGorge.reachFloor(100, 1), 1e-9);
        // A deep gorge's column at the reach's end stands at the flank: no wall where the river is lost.
        assertEquals(195, VolcanoGorge.cap(new double[]{140, 89, 1.0}, 195));
        // Halfway out it is between the water and the flank.
        int mid = VolcanoGorge.cap(new double[]{100, 89, 0.5}, 195);
        assertTrue(mid > 120 && mid < 195, "halfway: " + mid);
    }

    @Test
    void tooDeepGoesUnderTheCone() {
        int deep = 100 + VolcanoGorge.DEEPEST + 10;
        assertEquals(VolcanoGorge.TUNNEL, VolcanoGorge.cap(new double[]{VolcanoGorge.CHANNEL, 100, 0.3}, deep));
        // Its banks and walls are the flank's, not a gorge's.
        assertEquals(deep, VolcanoGorge.cap(new double[]{110, 100, 0.2}, deep));
        assertEquals(6, VolcanoGorge.roof(0));
        assertEquals(3, VolcanoGorge.roof(1));
    }

    @Test
    void valleySideRisesFromTheBankAtItsSlope() {
        assertEquals(0.0, VolcanoGorge.valleyRise(VolcanoGorge.BANK, 0, 0), 1e-9);
        double prev = 0;
        for (double o = 0; o < 200; o += 0.5) {
            double h = VolcanoGorge.valleyRise(o, 0, 0);
            assertTrue(h >= prev - 1e-9, "never falls going out: " + o);
            prev = h;
        }
        double far = VolcanoGorge.valleyRise(VolcanoGorge.BANK + 101, 0, 0) - VolcanoGorge.valleyRise(VolcanoGorge.BANK + 100, 0, 0);
        assertEquals(VolcanoGorge.VALLEY_SLOPE, far, 1e-9);
    }

    @Test
    void valleyMeetsTheFlankWithoutAStep() {
        // As the side's height passes the column's own top the capped top changes a block at a time, never a wall.
        int target = 300, last = Integer.MIN_VALUE;
        for (double side = 250; side <= 350; side += 0.5) {
            int top = VolcanoGorge.cap(new double[]{side, 200}, target);
            assertTrue(top <= target);
            if (last != Integer.MIN_VALUE) assertTrue(Math.abs(top - last) <= 1, "step at side " + side);
            last = top;
        }
        assertEquals(target, last);
        assertEquals(VolcanoGorge.CHANNEL, VolcanoGorge.cap(new double[]{VolcanoGorge.CHANNEL, 200}, target));
    }

    @Test
    void gullyOpensByTheSmoothTopNotTheRoughOne() {
        // The flank's few blocks of roughness neither close an open creek nor open a dry gully.
        for (int d = -3; d <= 3; d++) {
            assertEquals(VolcanoGorge.CHANNEL, VolcanoGorge.cap(new double[]{VolcanoGorge.GULLY, 100, -0.5, Double.NaN, 1.0}, 115 + d, 115));
            int dry = VolcanoGorge.cap(new double[]{VolcanoGorge.GULLY, 100, -0.5, Double.NaN, 1.0}, 130 + d, 130);
            assertTrue(dry > 100 && dry <= 130 + d, "dry floor " + dry);
        }
    }

    @Test
    void gullyHeadRisesFromTheWaterWithoutAWall() {
        // Up the creek the flank rises over its water: open, then a dry floor a block or two over it, rising gently.
        int last = 100;
        for (double smooth = 105; smooth <= 200; smooth += 0.5) {
            int top = VolcanoGorge.cap(new double[]{VolcanoGorge.GULLY, 100, -0.5, Double.NaN, 1.0}, (int) Math.round(smooth), smooth);
            if (top == VolcanoGorge.CHANNEL) top = 100;
            assertTrue(top - last <= 2 && top >= last, "step at " + smooth);
            last = top;
        }
        assertTrue(last >= 200 - VolcanoGorge.GULLY_DEPTH - 1);
    }

    @Test
    void gullyHasNoBenchOnASlopingFlank() {
        // A flank falling 0.8 a block across the creek: the downhill side never stands under the floor in the middle.
        double mid = 200, fall = 0.8;
        int floor = VolcanoGorge.cap(new double[]{VolcanoGorge.GULLY, 150, -0.2, Double.NaN, 1.0}, (int) mid, mid);
        int last = floor;
        for (double over = 0.5; over <= VolcanoGorge.GULLY_HALF + 2; over += 0.5) {
            double smooth = mid - fall * over;
            int top = VolcanoGorge.cap(new double[]{VolcanoGorge.GULLY, 150, over, Double.NaN, 1.0}, (int) Math.round(smooth), smooth);
            assertTrue(top >= Math.min(floor, (int) Math.round(smooth)), "bench at " + over);
            assertTrue(Math.abs(top - last) <= 2, "step at " + over);
            last = top;
        }
    }

    @Test
    void gullyNeverOpensAShaftNearTheSummit() {
        // A flank a hundred blocks over the creek, nearly at the summit: no channel opened down to the water.
        for (double taper = 0.0; taper <= 1.0; taper += 0.05) {
            int top = VolcanoGorge.cap(new double[]{VolcanoGorge.GULLY, 100, -0.5, Double.NaN, taper}, 200, 200);
            assertTrue(top != VolcanoGorge.CHANNEL && top >= 200 - VolcanoGorge.GULLY_DEPTH - 1, "taper " + taper + " top " + top);
        }
    }

    @Test
    void gullyFadesToNothingAtTheSummit() {
        assertEquals(300, VolcanoGorge.cap(new double[]{VolcanoGorge.GULLY, 150, 0.5, Double.NaN, 0.0}, 300, 300));
        assertTrue(VolcanoGorge.cap(new double[]{VolcanoGorge.GULLY, 150, 0.5, Double.NaN, 1.0}, 300, 300) <= 300 - 6);
    }
}
