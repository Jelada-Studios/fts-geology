// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The lone massif's shape (ReliefMassifs.rise), worked out with no world: a site along the x axis. */
class ReliefMassifsTest {
    private static final ReliefMassifs.Site SITE =
            new ReliefMassifs.Site(0, 0, 1, 0, 2000, 800, 2000, 1, 0x5EEDL);
    private final double[] share = new double[1];

    private double at(double x, double z) {
        return ReliefMassifs.rise(SITE, x, z, share);
    }

    @Test
    void crestStandsNearItsRise() {
        double top = 0;
        for (int u = -600; u <= 600; u += 50) top = Math.max(top, at(u, 0));
        assertTrue(top > 1500 && top <= 2000, "crest " + top);
        assertTrue(share[0] >= 0 && share[0] <= 1);
    }

    @Test
    void nothingPastTheFoot() {
        assertEquals(0.0, at(0, 2000), 1e-9);
        assertEquals(0.0, at(0, -2000), 1e-9);
        assertEquals(0.0, at(2600, 0), 1e-9);
    }

    @Test
    void faultFaceIsSteeperThanTheBack() {
        // +z is the steep side for this site (axis +x, steep +1: across is (-az, ax) = (0, 1)).
        double steepDrop = 0, backDrop = 0;
        for (int u = -400; u <= 400; u += 100) {
            steepDrop += at(u, 100) - at(u, 300);
            backDrop += at(u, -100) - at(u, -300);
        }
        assertTrue(steepDrop > 2 * backDrop, "steep " + steepDrop + " back " + backDrop);
        // The steep side's foot is reached well before the back's.
        assertTrue(at(0, 600) < 1e-6 || at(0, 600) < 0.05 * at(0, -600), "foot " + at(0, 600) + " " + at(0, -600));
    }

    @Test
    void cellsAreDrawnFromTheSeed() {
        assertEquals(ReliefMassifs.mix(12345L, 3, -4), ReliefMassifs.mix(12345L, 3, -4));
        assertTrue(ReliefMassifs.mix(12345L, 3, -4) != ReliefMassifs.mix(12345L, -4, 3));
        double f = ReliefMassifs.frac(ReliefMassifs.mix(1L, 0, 0), 16);
        assertTrue(f >= 0 && f < 1);
        // A massif and its reach stay inside its cell.
        assertTrue(new ReliefMassifs.Site(0, 0, 1, 0, 2250, 1000, 2400, 1, 0).reach() < ReliefMassifs.MARGIN);
    }

    @Test
    void ownClimateComesInOverTheFoot() {
        assertEquals(0.0, ReliefMassifs.climateWeight(0), 1e-9);
        assertEquals(0.0, ReliefMassifs.climateWeight(ReliefMassifs.CLIMATE_FROM), 1e-9);
        assertEquals(1.0, ReliefMassifs.climateWeight(ReliefMassifs.CLIMATE_FULL), 1e-9);
        double mid = ReliefMassifs.climateWeight(0.5 * (ReliefMassifs.CLIMATE_FROM + ReliefMassifs.CLIMATE_FULL));
        assertTrue(mid > 0.2 && mid < 0.8, "mid " + mid);
        assertTrue(!ReliefMassifs.onFlanks(ReliefMassifs.BELTS_FROM - 0.1) && ReliefMassifs.onFlanks(ReliefMassifs.BELTS_FROM));
    }

    @Test
    void climateFloorIsACoolTemperateSummer() {
        double t = ReliefMassifs.floorTemperature();
        double summer = com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.summer(
                com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.seaLevel(t));
        assertEquals(ReliefMassifs.SUMMER_FLOOR, summer, 0.05);
        // Off the relief world (no world here) the climate is the climate's own.
        assertEquals(-0.9, ReliefMassifs.temperature(0, 0, -0.9), 1e-12);
    }

    @Test
    void massifBeltsAreGreenToTheSnow() {
        // Warm: the climate's own country; then forest, tree line and meadow; no scree on a massif; snow when cold.
        assertEquals(null, com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.massif(20, 16));
        assertEquals(com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.Belt.MONTANE,
                com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.massif(15, 16));
        assertEquals(com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.Belt.SUBALPINE,
                com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.massif(12, 16));
        assertEquals(com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.Belt.MEADOW,
                com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.massif(6, 16));
        assertEquals(com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.Belt.MEADOW,
                com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.massif(2, 16));
        assertEquals(com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.Belt.SNOW,
                com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.massif(0, 16));
    }
}
