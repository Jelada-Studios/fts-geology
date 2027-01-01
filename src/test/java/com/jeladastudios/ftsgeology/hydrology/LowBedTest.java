// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The bed of a low river (LEVEL_BEDS): its deep line, its bars, its pools and riffles. */
class LowBedTest {
    private static double depth(double wet, double mean, double along, double v, double bend, double amp, double rough) {
        double hw = wet - mean / RiverPieces.WALL, flat = 60 - mean + RiverPieces.WALL * Math.max(0.0, Math.abs(v) * wet - hw);
        return 60 - BedProfile.lowFloor(60, 60, Math.min(59.5, flat), mean, along, v, wet, bend, amp, false, rough, rough);
    }

    @Test
    void aWetColumnStaysWetAndABoatGetsThrough() {
        for (double wet : new double[]{4, 9, 19.5}) for (double mean : new double[]{2, 3, 4}) for (double bend = 0; bend <= 1; bend += 0.25) {
            for (double along : new double[]{BedProfile.along(-1, bend), 1, BedProfile.along(1, bend)}) {
                double deepest = 0, run = 0, way = 0;
                for (double v = -1; v <= 1.0001; v += 0.01) {
                    double d = depth(wet, mean, along, v, bend, 1, v * 7 % 1);
                    assertTrue(d >= 0.5 - 1e-9, "dry at " + v);
                    deepest = Math.max(deepest, d);
                    run = d >= Math.min(mean, BedProfile.WAY_DEEP) - 1e-6 ? run + 0.01 * wet : 0;
                    way = Math.max(way, run);
                }
                assertTrue(way >= Math.min(2 * BedProfile.WAY_HALF, 0.4 * wet) - 0.5, wet + " " + mean + " " + bend + ": " + way);
                assertTrue(deepest <= mean * 1.4 + BedProfile.SHALLOW_EXTRA + 0.5, "too deep " + deepest);
            }
        }
    }

    @Test
    void theDeepLineIsAsDeepAsASurveyedRivers() {
        for (double bend : new double[]{0, 1}) {
            double most = 0, sum = 0;
            int n = 400;
            for (int i = 0; i <= n; i++) {
                double d = depth(19.5, 4, 1, -1 + 2.0 * i / n, bend, 1, 0);
                most = Math.max(most, d);
                sum += d / (n + 1);
            }
            assertTrue(most / sum > (bend > 0 ? 1.6 : 1.3) && most / sum < (bend > 0 ? 2.6 : 1.5), bend + ": " + most / sum);
        }
        double pool = BedProfile.along(1, 0), riffle = BedProfile.along(-1, 0);
        assertTrue(pool / riffle > 1.5 && pool / riffle < 2.2);
        assertEquals(BedProfile.along(1, 1), BedProfile.along(-1, 1), 1e-9);
    }

    @Test
    void nothingIsLeftOfItAtTheSea() {
        for (double v = -0.9; v <= 0.9; v += 0.1) assertEquals(4, depth(19.5, 4, 1.2, v, 0.5, 0, 1), 1.0 + 3 * Math.max(0, Math.abs(v) - 0.89));
        assertEquals(4, depth(19.5, 4, 1.2, 0.3, 0.5, 0, 1), 1e-9);
    }

    @Test
    void theFloorHasNoStepWhereAStraightReachTurnsOver() {
        assertEquals(0.0, BedProfile.swung(0, 0), 0.0);
        assertEquals(1.0, BedProfile.swung(1, -1), 1e-12);
        double last = Double.NaN;
        for (double b = -0.3; b <= 0.3; b += 0.001) {
            double c = Math.abs(b), v = b > 0 ? 0.4 : -0.4, d = depth(19.5, 4, BedProfile.along(0.3, c), v, c, 1, 0);
            if (!Double.isNaN(last)) assertEquals(last, d, 0.05);
            last = d;
        }
    }

    @Test
    void aDryIsletStaysAsHighAsItWas() {
        assertEquals(68.02, BedProfile.onLow(62.5, 64.7, 68.02, 68), 1e-9);
        assertEquals(62.5, BedProfile.onLow(62.5, 64.7, 64.7, 68), 1e-9);
        assertEquals(61.9, BedProfile.onLow(62.5, 64.7, 64.1, 68), 1e-9);
        double last = 62.5;
        for (double laid = 64.7; laid < 68; laid += 0.01) {
            double y = BedProfile.onLow(62.5, 64.7, laid, 68);
            assertTrue(y >= last - 1e-9 && y - last < 0.1);
            last = y;
        }
    }

    @Test
    void whatLiesOnIt() {
        assertEquals(BedProfile.STILL, BedProfile.lowKind(-0.9, 0.6, 1, 0.6, 4));
        assertEquals(BedProfile.BAR, BedProfile.lowKind(-0.6, 0.6, 1, 1, 4));
        assertEquals(BedProfile.GRAVELLY, BedProfile.lowKind(0.3, 0.6, 1, 6, 4));
        assertEquals(BedProfile.GRAVELLY, BedProfile.lowKind(0, 0, 0.65, 2.8, 4));
        assertEquals(BedProfile.PLAIN, BedProfile.lowKind(0.9, 0, 0.65, 1, 4));
        assertEquals(BedProfile.PLAIN, BedProfile.lowKind(0.2, 0, 0.9, 4.5, 4));
    }

    @Test
    void poolsAndRifflesFollowOneAnother() {
        int turns = 0;
        boolean pool = false;
        double half = 17.5, step = 5, length = 40000;
        for (double s = 0; s < length; s += step) {
            double p = RiverBed.pools(12345, s, 0.3 * s, half);
            assertTrue(p >= -1 && p <= 1);
            if (pool ? p < -0.15 : p > 0.15) {
                pool = !pool;
                turns++;
            }
        }
        double widths = length * Math.hypot(1, 0.3) / (turns / 2.0) / (2 * (half + 2));
        assertTrue(widths > 4 && widths < 13, "a pool every " + widths + " widths");
    }
}
