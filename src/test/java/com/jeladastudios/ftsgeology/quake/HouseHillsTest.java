// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Each marked house in a chunk shaken by its own hilltop term, every other column by the chunk middle's. */
class HouseHillsTest {

    private static final double E = 1e-9;

    @Test
    void noHousesChangeNothing() {
        assertEquals(0.0, HouseHills.offset(List.of(), 5, 5), E);
        assertEquals(0.0, HouseHills.mostAbove(List.of()), E);
    }

    @Test
    void eachHouseHasItsOwnTerm() {
        // A crest house and one at the foot of the same ridge, in one chunk whose middle reads half the crest's term.
        double crest = Topography.mercalliIncrease(14, 0.6) / ShakingMeasures.MMI_PER_INTENSITY;
        double foot = Topography.mercalliIncrease(1, 0.6) / ShakingMeasures.MMI_PER_INTENSITY;
        double middle = crest / 2;
        List<HouseHills.Hill> hills = List.of(
                new HouseHills.Hill(0, 0, 4, 4, HouseHills.offset(14, crest, middle)),
                new HouseHills.Hill(9, 9, 13, 13, HouseHills.offset(1, foot, middle)));
        assertEquals(crest - middle, HouseHills.offset(hills, 2, 3), E, "inside the crest house");
        assertEquals(foot - middle, HouseHills.offset(hills, 10, 12), E, "inside the foot house");
        assertEquals(0.0, HouseHills.offset(hills, 7, 7), E, "between them, the chunk's own reading");
        assertEquals(crest, middle + HouseHills.offset(hills, 4, 4), E, "the crest house's columns read the crest's term");
        assertEquals(0.0, middle + HouseHills.offset(hills, 13, 9), E, "the foot house's columns read none");
        assertEquals(crest - middle, HouseHills.mostAbove(hills), E);
    }

    @Test
    void anUnknownReliefKeepsTheChunksReading() {
        assertEquals(0.0, HouseHills.offset(Double.NaN, 0.0, 0.3), E);
        assertEquals(-0.3, HouseHills.offset(0.0, 0.0, 0.3), E, "a flat house under a hilly middle is shaken less");
    }

    @Test
    void theMostAboveIsNeverBelowZero() {
        List<HouseHills.Hill> lower = List.of(new HouseHills.Hill(0, 0, 3, 3, -0.4));
        assertEquals(0.0, HouseHills.mostAbove(lower), E);
        assertEquals(-0.4, HouseHills.offset(lower, 1, 1), E);
    }
}
