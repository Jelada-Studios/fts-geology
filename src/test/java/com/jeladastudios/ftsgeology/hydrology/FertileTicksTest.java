// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The extra random ticks for plants that never ask the crop event (round 276): columns tried, the chance a plant is
 * given its tick, the chunks' turns, and a Monte Carlo run of the whole scheme against the game's own random ticks.
 */
class FertileTicksTest {

    private static final double EPS = 1e-12;

    @Test
    void draws() {
        assertEquals(5.625, FertileTicks.draws(2.5, 3, 20), EPS);
        assertEquals(7.5, FertileTicks.draws(3.0, 3, 20), EPS);
        assertEquals(0.0, FertileTicks.draws(1.0, 3, 20), EPS);
        assertEquals(0.0, FertileTicks.draws(0.5, 3, 20), EPS);
        assertEquals(FertileTicks.MOST_DRAWS, FertileTicks.draws(3.0, 200, 20), EPS);
    }

    @Test
    void count() {
        assertEquals(6, FertileTicks.count(5.625, 0.62));
        assertEquals(5, FertileTicks.count(5.625, 0.63));
        assertEquals(5, FertileTicks.count(5.0, 0.0));
        assertEquals(0, FertileTicks.count(0.0, 0.0));
    }

    @Test
    void accept() {
        assertEquals(0.0, FertileTicks.accept(1.0, 2.5), EPS);
        assertEquals(2.0 / 3, FertileTicks.accept(2.0, 2.5), EPS);
        assertEquals(1.0, FertileTicks.accept(2.5, 2.5), EPS);
        assertEquals(1.0, FertileTicks.accept(4.0, 2.5), EPS);
        assertEquals(0.0, FertileTicks.accept(2.0, 1.0), EPS);
        assertEquals(0.0, FertileTicks.accept(0.5, 2.5), EPS);
    }

    @Test
    void bound() {
        assertEquals(2.5, FertileTicks.bound(1.5, 2.0), EPS);
        assertEquals(3.75, FertileTicks.bound(1.5, 3.0), EPS);
        assertEquals(4.0, FertileTicks.bound(1.5, 4.0), EPS);
        assertEquals(4.0, FertileTicks.bound(4.0, 2.0), EPS);
        assertEquals(1.0, FertileTicks.bound(1.0, 1.0), EPS);
        assertEquals(1.5, FertileTicks.bound(1.5, 1.0), EPS);
    }

    /** Per plant, the extra ticks a visit gives are just the game's random ticks over the visit times m - 1. */
    @Test
    void extraTicksMatchTheRate() {
        for (double bound : new double[]{1.5, 2.5, 3.0, 4.0}) {
            for (int speed : new int[]{1, 3, 10}) {
                for (double m : new double[]{1.2, 1.5, 2.0, bound}) {
                    if (m > bound) continue;
                    double got = FertileTicks.draws(bound, speed, 20) / 256.0 * FertileTicks.accept(m, bound);
                    double want = speed * 20 / 4096.0 * (m - 1);
                    assertEquals(want, got, EPS, "bound " + bound + " speed " + speed + " m " + m);
                }
            }
        }
    }

    @Test
    void phasesSpreadEvenly() {
        int[] seen = new int[FertileTicks.PERIOD];
        for (int cx = 0; cx < 20; cx++) for (int cz = 0; cz < 20; cz++) seen[FertileTicks.phase(cx, cz)]++;
        for (int n : seen) assertEquals(20, n);
        // A player's 17 x 17 square, anywhere (negative chunks too).
        for (int[] at : new int[][]{{0, 0}, {-37, 112}, {1000, -5}}) {
            int[] square = new int[FertileTicks.PERIOD];
            for (int dx = -8; dx <= 8; dx++) for (int dz = -8; dz <= 8; dz++) square[FertileTicks.phase(at[0] + dx, at[1] + dz)]++;
            for (int n : square) assertTrue(n >= 13 && n <= 16, "phase count " + n);
        }
    }

    @Test
    void combine() {
        assertEquals(1.0, FertileTicks.combine(2.0, 0.5, 1.0), EPS);
        assertEquals(1.5, FertileTicks.combine(3.0, 1.0, 0.5), EPS);
    }

    @Test
    void gates() {
        long g = FertileTicks.gate(12_345L, true);
        assertTrue(FertileTicks.open(g));
        assertFalse(FertileTicks.stale(g, 12_344L));
        assertTrue(FertileTicks.stale(g, 12_345L));
        long shut = FertileTicks.gate(99L, false);
        assertFalse(FertileTicks.open(shut));
        assertFalse(FertileTicks.stale(shut, 98L));
    }

    /**
     * A chunk whose every column holds a plant on one layer of a section, growing with chance 0.5 a random tick. The
     * game gives the section {@code speed} random block positions a tick (1 in 16 on the plants' layer); the scheme
     * visits every 20 ticks, tries draws() columns and gives each plant found its tick with accept(). At m = 2 the
     * plants should grow twice as often with the scheme as without.
     */
    @Test
    void monteCarloDoublesGrowth() {
        Random r = new Random(276L);
        int speed = 3;
        double bound = 2.5, m = 2.0, p = 0.5;
        int ticks = 4_000_000;
        long game = 0, extra = 0;
        double draws = FertileTicks.draws(bound, speed, FertileTicks.PERIOD);
        double accept = FertileTicks.accept(m, bound);
        for (int t = 0; t < ticks; t++) {
            for (int k = 0; k < speed; k++) {
                if (r.nextInt(4096) < 256 && r.nextDouble() < p) game++;
            }
            if (t % FertileTicks.PERIOD == 0) {
                int n = FertileTicks.count(draws, r.nextDouble());
                for (int i = 0; i < n; i++) {
                    if (r.nextDouble() < accept && r.nextDouble() < p) extra++;
                }
            }
        }
        double ratio = (game + extra) / (double) game;
        assertEquals(2.0, ratio, 0.02, "growth ratio " + ratio + " (" + game + " game, " + extra + " extra)");
    }
}
