// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A level river bed is one height in every column (LEVEL_BEDS), though it is a weighted mean of the lengths near. */
class LevelBedTest {
    /** The bed at a column as RiverNetwork reads it: the mean of a line of lengths, the nearest counting most. */
    private static double mean(double bed, double slope, int x, int z) {
        double weight = 0, sum = 0;
        for (int k = 0; k < 9; k++) {
            double dx = k * 6.7 + 0.3 - x, dz = 11.1 + 0.37 * k - z, d2 = dx * dx + dz * dz, w = 1.0 / ((d2 + 1.0) * (d2 + 1.0));
            weight += w;
            sum += w * (bed + slope * k * 6.7);
        }
        return sum / weight;
    }

    @Test
    void aLevelBedIsOneBlock() {
        int raw = 0;
        for (double bed : new double[]{59.5, 60.0, 143.5, 201.5, -12.5}) {
            for (int x = 0; x < 48; x++) {
                for (int z = 0; z < 24; z++) {
                    double y = mean(bed, 0, x, z);
                    if (Math.round(y) != Math.round(bed) || Math.floor(y) != Math.floor(bed)) raw++;
                    assertEquals(bed, BedProfile.settled(y), 0.0);
                }
            }
        }
        assertTrue(raw > 100, "the bare mean is off in many columns: " + raw);
    }

    @Test
    void aSlopingBedKeepsItsShape() {
        for (int x = 0; x < 48; x++) {
            double y = mean(80.2, 0.013, x, 9);
            assertEquals(y, BedProfile.settled(y), 0.5 / BedProfile.FINEST);
        }
        assertTrue(Double.isNaN(BedProfile.settled(Double.NaN)));
    }
}
