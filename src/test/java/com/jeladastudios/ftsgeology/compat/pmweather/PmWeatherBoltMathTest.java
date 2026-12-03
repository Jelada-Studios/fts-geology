package com.jeladastudios.ftsgeology.compat.pmweather;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The choices behind a bolt of PMWeather's for an eruption's strong stroke: versions, pace, place and reach. */
class PmWeatherBoltMathTest {

    @Test
    void onlyTheLineWhoseNamesWereRead() {
        assertTrue(PmWeatherBoltMath.versionFits("0.17.21"));
        assertTrue(PmWeatherBoltMath.versionFits("0.17.0-alpha"));
        assertFalse(PmWeatherBoltMath.versionFits("0.16.4"));
        assertFalse(PmWeatherBoltMath.versionFits("0.18.0"));
        assertFalse(PmWeatherBoltMath.versionFits("0.170.1"));
        assertFalse(PmWeatherBoltMath.versionFits(""));
        assertFalse(PmWeatherBoltMath.versionFits(null));
    }

    @Test
    void oneBoltInTenTicks() {
        assertTrue(PmWeatherBoltMath.due(0, Long.MIN_VALUE));
        assertFalse(PmWeatherBoltMath.due(100, 100));
        assertFalse(PmWeatherBoltMath.due(109, 100));
        assertTrue(PmWeatherBoltMath.due(110, 100));
        // A clock set back lets one through rather than waiting for the old time to come round again.
        assertTrue(PmWeatherBoltMath.due(50, 100));
    }

    @Test
    void reachShrinksWithTheSceneButNotIntoTheColumn() {
        assertEquals(450, PmWeatherBoltMath.reach(1.0), 1e-9);
        assertEquals(450, PmWeatherBoltMath.reach(3.0), 1e-9);
        assertEquals(225, PmWeatherBoltMath.reach(0.5), 1e-9);
        assertEquals(120, PmWeatherBoltMath.reach(0.1), 1e-9);
        assertEquals(120, PmWeatherBoltMath.reach(Double.NaN), 1e-9);
    }

    @Test
    void placeLiesInTheRingAndIsTheSameForOneSeed() {
        double reach = 400;
        double sumX = 0, sumZ = 0;
        int n = 20_000, inner = 0;
        for (long seed = 0; seed < n; seed++) {
            double[] p = PmWeatherBoltMath.place(seed, reach);
            double d = Math.hypot(p[0], p[1]);
            assertTrue(d >= reach * 0.25 - 1e-9 && d <= reach + 1e-9, "distance " + d);
            if (d < Math.sqrt((reach * reach * 0.25 * 0.25 + reach * reach) / 2)) inner++;
            sumX += p[0];
            sumZ += p[1];
        }
        // All round the vent: no side favoured.
        assertEquals(0, sumX / n, 8);
        assertEquals(0, sumZ / n, 8);
        // Evenly over the ground: half the places inside the circle that halves the ring's area.
        assertEquals(0.5, inner / (double) n, 0.02);
        assertArrayEquals(PmWeatherBoltMath.place(12345L, reach), PmWeatherBoltMath.place(12345L, reach), 0);
        double[] a = PmWeatherBoltMath.place(1L, reach), b = PmWeatherBoltMath.place(2L, reach);
        assertTrue(Math.hypot(a[0] - b[0], a[1] - b[1]) > 1);
    }

    @Test
    void drawnOnlyNearEnoughAndLowEnough() {
        assertTrue(PmWeatherBoltMath.within(100, 100, 192));
        assertFalse(PmWeatherBoltMath.within(150, 150, 192));
        assertTrue(PmWeatherBoltMath.within(192, 0, 192));
        assertTrue(PmWeatherBoltMath.footFits(64));
        assertTrue(PmWeatherBoltMath.footFits(629));
        assertFalse(PmWeatherBoltMath.footFits(630));
        assertFalse(PmWeatherBoltMath.footFits(900));
    }
}
