// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** How hard a slope is shaken for a slide: the chunk's shaking and the hilltop term at the slope. */
class LandslidesTest {

    private static final double E = 1e-9;

    /** The hilltop term in intensity for a relief, with the default most of 0.6 Mercalli units. */
    private static double hill(double relief) {
        return Topography.mercalliIncrease(relief, 0.6) / ShakingMeasures.MMI_PER_INTENSITY;
    }

    @Test
    void flatGroundKeepsTheOldOnset() {
        assertEquals(0.0, Landslides.strength(Landslides.ONSET, hill(0)), E);
        assertTrue(Landslides.strength(Landslides.ONSET - 0.1, hill(Topography.FLAT)) < 0, "flat ground below the onset holds");
        assertEquals(1.0, Landslides.strength(Landslides.ONSET + 1.0, hill(-10)), E, "a hollow adds nothing");
    }

    @Test
    void aCrestGoesWhereItsFootHolds() {
        double shaking = Landslides.ONSET - 0.3;
        assertTrue(Landslides.strength(shaking, hill(0)) < 0, "the foot of the hill holds");
        assertTrue(Landslides.strength(shaking, hill(Topography.FULL)) > 0, "the crest goes");
        assertEquals(0.6 / ShakingMeasures.MMI_PER_INTENSITY - 0.3, Landslides.strength(shaking, hill(Topography.FULL)), E);
    }

    @Test
    void noSlopeIsShakenHarderThanTheMostAHillAdds() {
        // The chunk is passed over when even the most a hill adds leaves it short of the onset: no relief may add more.
        double most = hill(Topography.FULL);
        for (double relief = -20; relief <= 60; relief += 0.25) {
            assertTrue(hill(relief) <= most + E, "relief " + relief);
        }
        assertEquals(most, hill(1000), E);
    }
}
