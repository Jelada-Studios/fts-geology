// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.Map;
import java.util.function.IntBinaryOperator;
import org.junit.jupiter.api.Test;

/** The outline of a filled hollow's plain ({@link FillEdges}), on plains made up for it. */
class FillEdgesTest {
    private static final double LOW = 88.0, HIGH = 94.0;

    /** A country of nodes: a plain where {@code in} says 1, over ground that lies at {@code low} there and {@code out} elsewhere. */
    private static final class Country implements FillEdges.Nodes, FillEdges.Kept {
        final IntBinaryOperator in;
        final double low, high, out;
        final Map<Long, double[]> kept = new HashMap<>();

        Country(double low, double high, double out, IntBinaryOperator in) {
            this.in = in;
            this.low = low;
            this.high = high;
            this.out = out;
        }

        @Override
        public double fill(int i, int j) {
            return in.applyAsInt(i, j) == 1 ? high - low : 0.0;
        }

        @Override
        public double top(int i, int j) {
            return in.applyAsInt(i, j) == 1 ? high : out;
        }

        @Override
        public double[] of(int i, int j) {
            return kept.computeIfAbsent(((long) i << 32) ^ (j & 0xFFFFFFFFL), k -> {
                double[] n = new double[4];
                FillEdges.node(this, i, j, n, 0);
                return n;
            });
        }

        @Override
        public int at(int i, int j) {
            return 0;
        }

        /** The fill or the ground with it, read evenly between the nodes as the hollows' own is. */
        double even(double x, double z, boolean top) {
            double fx = x / 128.0 - 0.5, fz = z / 128.0 - 0.5, v = 0;
            int i = (int) Math.floor(fx), j = (int) Math.floor(fz);
            for (int a = 0; a <= 1; a++) for (int b = 0; b <= 1; b++) {
                double w = (a == 0 ? 1 - fx + i : fx - i) * (b == 0 ? 1 - fz + j : fz - j);
                v += w * (top ? top(i + a, j + b) : fill(i + a, j + b));
            }
            return v;
        }

        double ground(double x, double z, double wave) {
            double[] r = new double[4];
            double top = even(x, z, true);
            return FillEdges.read(this, x, z, r) ? top + FillEdges.change(r[0], r[1], r[2], even(x, z, false), top, wave) : top;
        }
    }

    private static double wave(long seed, double x, double z) {
        return FillEdges.wander(seed, x, z);
    }

    /** Where the ground comes down to the water going east along a row. */
    private static double shore(Country c, long seed, int z, boolean waves) {
        for (int x = -900; x < 900; x++) if (c.ground(x, z, waves ? wave(seed, x, z) : 0.0) < LOW + 1.0) return x;
        return Double.NaN;
    }

    @Test
    void aLongSideTurnsAndLiesBothSidesOfItsLine() {
        Country c = new Country(LOW, HIGH, LOW, (i, j) -> i < 0 ? 1 : 0);
        int longest = 0, run = 0, in = 0, out = 0;
        double[] at = new double[600];
        for (int k = 0; k < 600; k++) {
            at[k] = shore(c, 7L, k * 20, true);
            assertFalse(Double.isNaN(at[k]), "a shore at z " + k * 20);
            if (at[k] < -60) in++;
            if (at[k] > 60) out++;
        }
        // Over four hundred blocks a side may keep within a steep angle of its axis only so long.
        for (int k = 0; k + 20 < 600; k++) {
            run = Math.abs(at[k + 20] - at[k]) < 0.14 * 400 ? run + 20 : 0;
            longest = Math.max(longest, run);
        }
        assertTrue(in > 40 && out > 40, "bays " + in + ", capes " + out);
        assertTrue(longest < 1000, "a side along the axis " + longest + " blocks long");
    }

    @Test
    void aSideSeveralKilometresLongSwingsAsAWhole() {
        // The bays taken out of it, 500 blocks at a time: from far, what is left is the line the side seems to follow.
        double sum = 0;
        for (long seed = 1; seed <= 12; seed++) {
            double low = 1e9, high = -1e9;
            for (int z = 0; z < 4000; z += 500) {
                double mean = 0;
                for (int k = 0; k < 500; k += 20) mean += FillEdges.wander(seed, 0, z + k) / 25;
                low = Math.min(low, mean);
                high = Math.max(high, mean);
            }
            sum += high - low;
        }
        assertTrue(sum / 12 > 250, "a side of 4 km swings by " + sum / 12);
    }

    @Test
    void aPlainsHollowsAreShallowAndGentle() {
        double low = 1e9, high = -1e9;
        for (int x = 0; x < 6000; x += 7) {
            double s = FillEdges.sunk(3L, x, 77, 5.0);
            low = Math.min(low, s);
            high = Math.max(high, s);
            assertTrue(Math.abs(FillEdges.sunk(3L, x + 1, 77, 5.0) - s) < 0.05, "at " + x);
        }
        assertTrue(low >= 0 && low < 0.2 && high <= FillEdges.HOLLOWS && high > 0.6, low + " to " + high);
        assertEquals(0.0, FillEdges.sunk(3L, 100, 77, 0.0));
    }

    @Test
    void aSquareCornerIsRounded() {
        Country c = new Country(LOW, HIGH, LOW, (i, j) -> i < 0 && j < 0 ? 1 : 0);
        // On the diagonal the corner stood out into the water; rounded, it is under it there, without any wave.
        assertTrue(c.even(-40, -40, true) > LOW + 3.0);
        assertTrue(c.ground(-40, -40, 0.0) < LOW + 0.5);
        assertEquals(HIGH, c.ground(-500, -500, 0.0), 0.3);
        assertEquals(LOW, c.ground(300, 300, 0.0), 0.05);
    }

    @Test
    void noStepInTheGround() {
        Country c = new Country(LOW, HIGH, LOW, (i, j) -> i < 0 && j < 2 || i < -4 ? 1 : 0);
        for (int x = -900; x < 700; x += 3) {
            for (int z = -900; z < 900; z += 53) {
                double g = c.ground(x, z, wave(5L, x, z));
                assertTrue(Math.abs(c.ground(x + 1, z, wave(5L, x + 1, z)) - g) < 0.5, x + "," + z);
                assertTrue(Math.abs(c.ground(x, z + 1, wave(5L, x, z + 1)) - g) < 0.5, x + "," + z);
                assertTrue(g > LOW - 0.01 && g < HIGH + 0.01, x + "," + z + ": " + g);
            }
        }
    }

    @Test
    void whereTheGroundComesUpToThePlainNothingMoves() {
        Country c = new Country(LOW, HIGH, HIGH + 0.5, (i, j) -> i < 0 ? 1 : 0), sea = new Country(64.0, 70.0, 64.0, (i, j) -> i < 0 ? 1 : 0);
        for (int x = -700; x < 700; x += 17) {
            for (double w : new double[] {-FillEdges.BACK, 0.0, FillEdges.OUT}) {
                assertEquals(c.even(x, 40, true), c.ground(x, 40, w), 1e-9);
                assertEquals(sea.even(x, 40, true), sea.ground(x, 40, w), 1e-9);
            }
        }
    }

    @Test
    void farFromAnEdgeNothingMoves() {
        Country c = new Country(LOW, HIGH, LOW, (i, j) -> i < 0 ? 1 : 0);
        for (double w : new double[] {-FillEdges.BACK, FillEdges.OUT}) {
            assertEquals(HIGH, c.ground(-800, 40, w), 1e-6);
            assertEquals(LOW, c.ground(800, 40, w), 1e-6);
        }
    }

    @Test
    void theDistanceIsToldFromTheShare() {
        Country c = new Country(LOW, HIGH, LOW, (i, j) -> i < 0 ? 1 : 0);
        double[] r = new double[4];
        for (int x = -300; x <= 300; x += 50) {
            assertTrue(FillEdges.read(c, x, 40, r));
            assertEquals(-x, FillEdges.inside(r[0]), 45.0, "at " + x);
        }
    }

    @Test
    void aStraightReadingEndsWithItsQuestion() {
        assertEquals(4.0, FillEdges.straight(() -> FillEdges.straight(() -> 4.0)));
        assertThrows(IllegalStateException.class, () -> FillEdges.straight(() -> {
            throw new IllegalStateException();
        }));
    }
}
