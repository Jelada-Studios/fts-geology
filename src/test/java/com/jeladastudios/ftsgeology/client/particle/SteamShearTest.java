// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.particle;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SteamShearTest {
    @Test
    void theLowerHalfStandsUprightAndTheUpperHalfBendsSmoothly() {
        for (double rise : new double[]{-1, 0, 0.25, 0.5}) assertEquals(0, SteamShear.leanAt(rise));
        assertEquals(0.25, SteamShear.leanAt(0.75), 1e-12);
        assertEquals(1, SteamShear.leanAt(1), 1e-12);
        assertEquals(1, SteamShear.leanAt(2), 1e-12);
        double last = 0;
        for (int i = 0; i <= 100; i++) {
            double lean = SteamShear.leanAt(i / 100.0);
            assertTrue(lean >= last && lean <= 1);
            last = lean;
        }
        // No kink where the bend begins.
        assertEquals(0, SteamShear.leanAt(0.5 + 1e-6), 1e-10);
    }

    @Test
    void windOffsetStaysGentle() {
        assertEquals(1.5, SteamShear.windOffset(10, 100, 1), 1e-12);
        assertEquals(4, SteamShear.windOffset(50, 100, 1));
        assertEquals(0.8, SteamShear.windOffset(50, 2, 1), 1e-12);
        assertEquals(1.6, SteamShear.windOffset(50, 2, 2), 1e-12);
        for (double height : new double[]{0, 1, 8, 15, 50}) {
            for (double wind : new double[]{0, 0.05, 1, 10, 100}) {
                for (double drift : new double[]{0, 0.5, 1, 2}) {
                    double lean = SteamShear.windOffset(height, wind, drift);
                    assertTrue(lean >= 0 && lean <= SteamShear.MOST_LEAN && lean <= SteamShear.LEAN_SHARE * height + 1e-12);
                    assertTrue(lean <= wind * 0.4 * drift + 1e-12);
                }
            }
        }
    }
}
