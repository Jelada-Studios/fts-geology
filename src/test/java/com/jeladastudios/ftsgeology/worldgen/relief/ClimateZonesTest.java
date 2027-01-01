// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The relief world's own climate (OWN_CLIMATE): its zones, its rain and the table it is asked with. */
class ClimateZonesTest {

    @Test
    void itIsWarmerToTheSouthAndTurnsAtThePole() {
        double pole = ClimateZones.TO_POLE;
        assertEquals(0.0, ClimateZones.latitude(0), 1e-12);
        assertEquals(1.0, ClimateZones.latitude(pole), 1e-9);
        assertEquals(-1.0, ClimateZones.latitude(-pole), 1e-9);
        for (double z = -pole; z < pole; z += 500) assertTrue(ClimateZones.latitude(z + 500) > ClimateZones.latitude(z));
        assertEquals(ClimateZones.latitude(pole - 3000), ClimateZones.latitude(pole + 3000), 1e-9);
    }

    @Test
    void theDryBeltLiesBetweenTheEquatorAndTheMiddleLatitudes() {
        double tropics = ClimateZones.zoneRain(0.52);
        assertTrue(tropics < ClimateZones.zoneRain(1.0) - 1 && tropics < ClimateZones.zoneRain(-0.1) - 1);
        for (double l = -1.2; l < 1.2; l += 0.001) {
            assertTrue(Math.abs(ClimateZones.zoneRain(l + 0.001) - ClimateZones.zoneRain(l)) < 0.02, "a step at " + l);
        }
    }

    /** The temperature the list is asked with climbs with the warmth and never steps, whatever the rain. */
    @Test
    void theTableIsAskedWithoutAStep() {
        for (double w = -1.5; w <= 1.5; w += 0.05) {
            double before = ClimateZones.temperature(-1.5, w);
            for (double t = -1.5; t <= 1.8; t += 0.002) {
                double now = ClimateZones.temperature(t, w);
                assertTrue(now >= before - 1e-12 && now - before < 0.02, "at " + t + ", " + w);
                assertTrue(Math.abs(ClimateZones.temperature(t, w + 0.002) - now) < 0.03, "across the rain at " + t + ", " + w);
                before = now;
            }
        }
    }

    @Test
    void onlyDryCountryIsDesertHoweverHot() {
        assertTrue(ClimateZones.temperature(0.7, -0.5) > 0.55);
        assertTrue(ClimateZones.temperature(0.45, -0.5) > 0.55);
        assertTrue(ClimateZones.temperature(1.1, 0.2) < 0.55);
        assertTrue(ClimateZones.temperature(1.1, 0.2) > 0.2);
        // Snow and cold country is as cold as it is, wet or dry.
        for (double w = -1; w <= 1; w += 0.25) assertEquals(-0.6, ClimateZones.temperature(-0.6, w), 0.0);
    }

    private static double[] way(double here, double... upwind) {
        double[] w = new double[29];
        for (int i = 0; i < w.length; i++) w[i] = i == 0 ? here : upwind[Math.min(i - 1, upwind.length - 1)];
        return w;
    }

    @Test
    void theWindBringsRainOffTheSeaAndLosesItOnTheWay() {
        double coast = WindRain.rain(way(50, -200));
        double[] inland = new double[29];
        Arrays.fill(inland, 200);
        double deep = WindRain.rain(inland);
        assertTrue(coast > 0.8, "coast " + coast);
        assertTrue(deep < 0.6 * coast, "inland " + deep);
    }

    @Test
    void aRangeIsWetToTheWindAndDryBehindIt() {
        double front = WindRain.rain(way(1500, 800, 200, -200));
        double behind = WindRain.rain(way(300, 800, 2500, 2500, 1200, 200, -200));
        double without = WindRain.rain(way(300, 300, 300, 300, 300, 200, -200));
        assertTrue(front > 1.0, "front " + front);
        assertTrue(behind < 0.5 * without, "behind " + behind + " of " + without);
    }

    /** A range far from any sea takes rain off the air too, and the land beyond brings it back to its own damp. */
    @Test
    void anInlandRangeHasItsRainShadow() {
        double plain = WindRain.rain(way(200, 200));
        double behind = WindRain.rain(way(200, 200, 200, 1800, 3500, 3500, 1800, 200));
        double[] far = new double[29];
        Arrays.fill(far, 200);
        far[26] = far[27] = 3500;
        assertTrue(behind < 0.75 * plain, "behind " + behind + " of " + plain);
        assertTrue(WindRain.rain(far) > 0.85 * plain, "far behind " + WindRain.rain(far) + " of " + plain);
        assertTrue(behind > 0.0);
    }

    /** The list's deserts are asked over its whole width: wooded badlands in the wetter half, eroded ones in the driest. */
    @Test
    void theDesertsOfTheListAreAskedAtEveryHumidity() {
        boolean[] band = new boolean[5];
        double before = Double.NEGATIVE_INFINITY;
        for (double h = -1.2; h <= 0.2; h += 0.01) {
            double asked = ClimateZones.listed(0.6, h);
            assertTrue(asked >= before, "at " + h);
            before = asked;
            band[asked < -0.35 ? 0 : asked < -0.1 ? 1 : asked < 0.1 ? 2 : asked < 0.3 ? 3 : 4] = true;
        }
        for (int i = 0; i < band.length; i++) assertTrue(band[i], "humidity band " + i);
        // Any other country asks with its own.
        assertEquals(-0.3, ClimateZones.listed(0.54, -0.3), 0.0);
    }

    /** What is read as degrees is the place's warmth: the rainy equator is no colder than a desert short of it. */
    @Test
    void theRainyEquatorIsAsWarmAsItIs() {
        double[] wet = new double[5], dry = new double[5];
        ClimateZones.climate(12345L, 0, ClimateZones.TO_POLE, 0.1, 0.4, 0.0, 1.0, 0.0, wet);
        ClimateZones.climate(12345L, 0, ClimateZones.TO_POLE, 0.1, -0.9, 1.0, 0.1, 0.0, dry);
        assertTrue(wet[0] < 0.55, "asked as " + wet[0]);
        assertEquals(wet[2], wet[3], 0.0);
        assertTrue(wet[3] > wet[0] + 0.1);
        assertTrue(dry[3] >= dry[2] && dry[3] >= dry[0]);
        // The soils and glaciers read the true wetness, not the one a desert's list is asked with.
        assertTrue(ClimateZones.desert(dry[0]) && dry[4] < -0.4 && dry[1] >= -0.6, "true " + dry[4] + " asked " + dry[1]);
    }
}
