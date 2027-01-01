// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A river's width along its course (RIVER_REACHES): a slow wander within its bounds, none on a rill. */
class ReachWidthTest {

    private static final double H = 2.5, EPS = 1e-9;
    private static final double[] HALVES = {2.0, 3.0, 4.0, 6.0, 10.0, 17.5, 31.5};

    @Test
    void aStreamUnderAHalfWidthOfOneAndAHalfKeepsItsWidth() {
        for (int i = 0; i < 1000; i++) {
            double fx = i * 37.3 - 9000.0, fz = i * -11.7 + 4000.0;
            assertEquals(0.75, ReachWidth.half(0.75, fx, fz, (int) fx + 1, (int) fz, 1.0, H), 0.0);
            assertEquals(1.5, ReachWidth.half(1.5, fx, fz, (int) fx + 2, (int) fz, 1.0, H), 0.0);
        }
    }

    @Test
    void theWidthStaysWithinItsBounds() {
        for (double hw : HALVES) {
            for (int i = 0; i < 20000; i++) {
                double fx = i * 13.37 - 120000.0, fz = i * -7.91 + 50000.0;
                double half = ReachWidth.half(hw, fx, fz, (int) Math.floor(fx) + 3, (int) Math.floor(fz) - 2, 1.0, H);
                assertTrue(half >= 0.8 * hw - 0.25 - EPS && half <= 1.25 * hw + 0.25 + EPS, "hw " + hw + " gave " + half);
                assertTrue(Math.abs(half - hw) <= 3.25 + EPS, "hw " + hw + " gave " + half);
                assertTrue(half >= 0.75);
                assertTrue(half <= ReachWidth.HALF_MOST * H + EPS);
            }
        }
    }

    @Test
    void theWidthChangesSlowlyAlongTheRiver() {
        double ang = Math.toRadians(23.0), ux = Math.cos(ang), uz = Math.sin(ang), nx = -uz, nz = ux;
        for (double hw : HALVES) {
            double worst = 0.0;
            int steps = 0, steep = 0;
            for (int start = 0; start < 3; start++) {
                double ox = start * 7919.5 + 0.37, oz = -start * 3301.25 + 0.61;
                double last = Double.NaN;
                for (int s = 0; s < 3000; s++) {
                    double fx = ox + ux * s, fz = oz + uz * s;
                    // The edge column of one bank, as the model reads it.
                    int cx = (int) Math.floor(fx + nx * (hw + 0.5)), cz = (int) Math.floor(fz + nz * (hw + 0.5));
                    double half = ReachWidth.half(hw, fx, fz, cx, cz, 1.0, H);
                    if (!Double.isNaN(last)) {
                        double change = Math.abs(half - last);
                        worst = Math.max(worst, change);
                        steps++;
                        if (change > 0.25) steep++;
                    }
                    last = half;
                }
            }
            // A quarter of a block a block at most up to a half width of ten; a broad river's edge, its humps the same
            // length, swings a little faster where the noise is steepest, on under a hundredth of its blocks.
            double most = hw <= 10.0 ? 0.25 : hw <= 17.5 ? 0.30 : 0.45;
            assertTrue(worst <= most, "hw " + hw + " changed " + worst + " in a block");
            assertTrue(steep <= 0.01 * steps, "hw " + hw + ": " + steep + " of " + steps + " blocks over a quarter");
        }
    }

    @Test
    void noFadeNoWobble() {
        for (double hw : HALVES) {
            for (int i = 0; i < 200; i++) {
                assertEquals(hw, ReachWidth.half(hw, i * 41.0, i * -23.0, i, -i, 0.0, H), 0.0);
            }
        }
    }

    @Test
    void theSameFootGivesTheSameWidthOnBothBanks() {
        for (double hw : HALVES) {
            for (int i = 0; i < 500; i++) {
                double fx = i * 17.25 - 3000.0, fz = i * 9.5 + 700.0;
                int ax = (int) Math.floor(fx) + 5, az = (int) Math.floor(fz) - 3;
                int bx = (int) Math.floor(fx) - 5, bz = (int) Math.floor(fz) + 3;
                // The wander comes in over the narrowest widths, the bank's own unevenness with it.
                double in = BankProfile.smooth((hw - ReachWidth.FROM_HALF * H) / (ReachWidth.OVER_HALF * H));
                double a = ReachWidth.half(hw, fx, fz, ax, az, 1.0, H) - in * ReachWidth.edge(ax, az, H);
                double b = ReachWidth.half(hw, fx, fz, bx, bz, 1.0, H) - in * ReachWidth.edge(bx, bz, H);
                // Equal but where a bound held one bank's own unevenness back.
                double lo = Math.min(hw, ReachWidth.HALF_LEAST) + 0.25, hi = ReachWidth.HALF_MOST * H - 0.25;
                if (a > lo && a < hi && b > lo && b < hi) assertEquals(a, b, 1e-9);
            }
        }
    }

    @Test
    void itIsPure() {
        for (double hw : HALVES) {
            assertEquals(ReachWidth.half(hw, 123.4, -567.8, 130, -570, 0.7, H),
                    ReachWidth.half(hw, 123.4, -567.8, 130, -570, 0.7, H), 0.0);
            assertEquals(ReachWidth.factor(123.4, -567.8, hw, H), ReachWidth.factor(123.4, -567.8, hw, H), 0.0);
        }
        assertEquals(1.0, ReachWidth.apartFade(Double.MAX_VALUE, H), 0.0);
        assertEquals(0.0, ReachWidth.apartFade(5.0, H), 0.0);
        assertEquals(1.0, ReachWidth.apartFade(15.0, H), 0.0);
        assertEquals(0.0, ReachWidth.channelFade(0.5), 0.0);
        assertEquals(1.0, ReachWidth.channelFade(0.9), EPS);
    }

    @Test
    void aRillThatCannotWanderIsNotWorkedOut() {
        // The network's look skips the whole fade for a river that does not wander: half must give it back as it is.
        for (double hw = 0.5; hw <= ReachWidth.FROM_HALF * H; hw += 0.05) {
            assertTrue(!ReachWidth.wanders(hw, H), "hw " + hw);
            for (int i = 0; i < 200; i++) {
                double fx = i * 29.1 - 4000.0, fz = i * -13.3 + 900.0;
                assertEquals(hw, ReachWidth.half(hw, fx, fz, (int) fx + 2, (int) fz - 1, i / 199.0, H), 0.0);
            }
        }
        assertTrue(ReachWidth.wanders(ReachWidth.FROM_HALF * H + 0.01, H));
    }

    @Test
    void onAHigherLakesRimTheWidthIsTheNetworks() {
        double keep = 2.0 * H;
        for (int grid : new int[]{1, 2, 4, 5, 8, 10, 16}) {
            // Everywhere the river's wall is kept off a higher lake (within keep and half a grid step of its water), no
            // wander at all, so the rim is where it was.
            for (double d = 0.0; d <= keep + grid * 0.5 + 1e-9; d += 0.05) {
                double fade = ReachWidth.apartFade(ReachWidth.lakeApart(d, grid, true, keep), H);
                assertEquals(0.0, fade, 0.0, "grid " + grid + " at " + d);
                for (double hw : HALVES) assertEquals(hw, ReachWidth.half(hw, 311.5, -77.25, 320, -80, fade, H), 0.0);
            }
            // A lake no higher than the river: from its water less a grid step, as the shaped bed reads it.
            assertEquals(0.0, ReachWidth.lakeApart(grid * 0.5, grid, false, keep), 0.0);
            assertEquals(3.0, ReachWidth.lakeApart(grid + 3.0, grid, false, keep), EPS);
            // The wander comes back in by the full fade a few blocks on from either.
            assertEquals(1.0, ReachWidth.apartFade(ReachWidth.lakeApart(keep + grid * 0.5 + ReachWidth.APART_LOOK * H,
                    grid, true, keep), H), EPS);
            assertEquals(Double.MAX_VALUE, ReachWidth.lakeApart(Double.MAX_VALUE, grid, true, keep), 0.0);
        }
    }

    @Test
    void aNarrowStretchIsDeeperAndAWideOneShallower() {
        assertEquals(2.0, ReachWidth.depth(2.0, 4.0, 4.0), 0.0);
        assertTrue(ReachWidth.depth(2.0, 4.0, 3.5) > 2.0);
        assertTrue(ReachWidth.depth(2.0, 4.0, 4.5) < 2.0);
        assertEquals(2.0 * ReachWidth.DEEP_MOST, ReachWidth.depth(2.0, 10.0, 5.0), EPS);
        assertEquals(2.0 * ReachWidth.DEEP_LEAST, ReachWidth.depth(2.0, 4.0, 8.0), EPS);
    }
}
