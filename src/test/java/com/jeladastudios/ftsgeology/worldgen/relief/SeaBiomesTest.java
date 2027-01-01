// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The open sea's continentalness kept off vanilla's border with the mushroom fields (SEA_BIOMES). */
class SeaBiomesTest {

    private static final double[] FIELDS = new double[LargeForm.FIELDS];

    @AfterEach
    void back() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    @Test
    void theAbyssStaysInsideTheDeepOceans() {
        assertEquals(-1.02, ReliefGround.continents(FIELDS, -4200, true), 1e-12);
        assertEquals(-1.02, ReliefGround.continents(FIELDS, -2501, true), 1e-12);
        // Vanilla's deep oceans begin at -1.05; quantised as the climate is, -1.02 is well inside them.
        assertTrue((long) (-1.02f * 10000f) > (long) (-1.05f * 10000f));
    }

    @Test
    void anOldWorldKeepsTheBorder() {
        assertEquals(-1.05, ReliefGround.continents(FIELDS, -4200, false), 1e-12);
        assertEquals(-1.05, ReliefGround.continents(FIELDS, -2501, false), 1e-12);
        assertEquals(-1.05, ReliefGround.abyss(false), 0);
    }

    @Test
    void theSlopeLerpsFromTheNewAbyssAndMeetsTheShelfAsBefore() {
        assertEquals(-1.02, ReliefGround.continents(FIELDS, -2500, true), 1e-12);
        assertEquals((-1.02 - 0.3) / 2, ReliefGround.continents(FIELDS, -1350, true), 1e-12);
        // From the shelf up nothing changes.
        for (double m = -200; m <= 2000; m += 37) {
            assertEquals(ReliefGround.continents(FIELDS, m, false), ReliefGround.continents(FIELDS, m, true), 0);
        }
        // Continuous where the abyss meets the slope, and never under the abyss.
        double last = -2;
        for (double m = -4200; m < -200; m += 10) {
            double c = ReliefGround.continents(FIELDS, m, true);
            assertTrue(c >= -1.02 - 1e-12);
            assertTrue(c >= last - 1e-12);
            last = c;
        }
    }
}
