// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The acid part of a silica basin and its steam vents, from the pure fields alone. */
class AcidGroundTest {

    @Test
    void aboutAThirdOfTheGroundIsAcid() {
        int acid = 0, n = 0;
        for (int x = -4000; x < 4000; x += 7) {
            for (int z = -4000; z < 4000; z += 7) {
                n++;
                if (GeothermalBasin.acidField(x, z) >= GeothermalBasin.ACID_EDGE) acid++;
            }
        }
        double share = acid / (double) n;
        assertTrue(share > 0.2 && share < 0.45, "share " + share);
    }

    @Test
    void theChunkGateMissesNoAcidColumn() {
        for (int cx = -150; cx < 150; cx++) {
            for (int cz = -150; cz < 150; cz++) {
                int x0 = cx * 16, z0 = cz * 16;
                if (GeothermalBasin.acidNear(x0, z0)) continue;
                for (int x = x0; x < x0 + 16; x++) {
                    for (int z = z0; z < z0 + 16; z++) {
                        assertTrue(GeothermalBasin.acidField(x, z) < GeothermalBasin.ACID_EDGE - 0.05, "column " + x + "," + z);
                    }
                }
            }
        }
    }

    @Test
    void ventsStandAboutACellApart() {
        long seed = 12345L;
        int vents = 0, n = 0;
        for (int x = 0; x < 1200; x++) {
            for (int z = 0; z < 1200; z++) {
                n++;
                if (GeothermalBasin.ventDistance(seed, x, z) < 0.5) vents++;
            }
        }
        // one in every other cell of VENT_CELL squared columns
        double expected = n / (double) (GeothermalBasin.VENT_CELL * GeothermalBasin.VENT_CELL) / 2.0;
        assertTrue(vents > 0.8 * expected && vents < 1.2 * expected, "vents " + vents + " expected " + expected);
        // and hardly a column has none in the cells round it
        int none = 0, m = 0;
        for (int x = 0; x < 600; x += 3) {
            for (int z = 0; z < 600; z += 3) {
                m++;
                if (GeothermalBasin.ventDistance(seed, x, z) == Double.MAX_VALUE) none++;
            }
        }
        assertTrue(none < 0.01 * m, "none " + none + " of " + m);
    }
}
