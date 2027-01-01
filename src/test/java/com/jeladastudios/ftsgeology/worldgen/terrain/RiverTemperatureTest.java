// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The climate's temperature a river channel is asked at (CLIMATE_RIVERS): the country's own at the sea, colder the
 * higher the river's water stands, never warmer, and held at the parameter's coldest end.
 */
class RiverTemperatureTest {
    @BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    private static final double METRES = 12.0;

    @Test
    void atTheSeaTheCountrysOwn() {
        for (double t = -1.0; t <= 1.0; t += 0.05) {
            assertEquals(t, GeologyBiomeSource.riverTemperature(t, 63, METRES), 0.0);
            assertEquals(t, GeologyBiomeSource.riverTemperature(t, 40, METRES), 0.0);
            // One block up the cooling is a hair, not a jump.
            assertEquals(t, GeologyBiomeSource.riverTemperature(t, 64, METRES), 0.01);
        }
    }

    @Test
    void colderGoingUp() {
        for (double t = -0.9; t <= 1.0; t += 0.1) {
            double last = t;
            for (int y = 64; y <= 320; y += 8) {
                double here = GeologyBiomeSource.riverTemperature(t, y, METRES);
                assertTrue(here <= last + 1e-12, "t " + t + " y " + y);
                assertTrue(here >= -1.0);
                last = here;
            }
        }
    }

    @Test
    void aTemperateRiverHighUpIsFrozen() {
        // A temperate country (13 C at the sea, summer 20): at y 180, about 1400 m over the sea at 12 m a block, the
        // summer is near 11 C, the cold band's (-0.45 to -0.15); at y 320 near freezing, the frozen band's.
        double mid = GeologyBiomeSource.riverTemperature(0.2, 180, METRES);
        assertTrue(mid < -0.15 && mid > -0.45, "mid " + mid);
        assertTrue(GeologyBiomeSource.riverTemperature(0.2, 320, METRES) < -0.45);
    }
}
