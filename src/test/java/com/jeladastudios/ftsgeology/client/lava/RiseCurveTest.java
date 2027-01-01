// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** A molten block's drawn rise between the server's writes (round 399). */
class RiseCurveTest {

    @Test
    void aRiseTakesTheTimeSinceTheLastChangeWithinItsBounds() {
        assertEquals(RiseCurve.NEW_TICKS, RiseCurve.ticks(-1));
        assertEquals(RiseCurve.MIN_TICKS, RiseCurve.ticks(1));
        assertEquals(20, RiseCurve.ticks(20));
        assertEquals(RiseCurve.MAX_TICKS, RiseCurve.ticks(400));
    }

    @Test
    void aLevelRisesInAStraightLineAndEndsOnTheWrittenLevel() {
        float from = 2 / 8f, to = 4 / 8f;
        assertEquals(from, RiseCurve.at(from, to, 0, 20, false), 1e-6);
        assertEquals(from + (to - from) / 2, RiseCurve.at(from, to, 10, 20, false), 1e-6);
        assertEquals(to, RiseCurve.at(from, to, 20, 20, false), 1e-6);
        assertEquals(to, RiseCurve.at(from, to, 99, 20, false), 1e-6);
        // Each tick the same step: the eighth-pair jump is cut into twenty.
        assertEquals((to - from) / 20, RiseCurve.largestStep(from, to, 20, false), 1e-6);
    }

    @Test
    void aNewBlockStartsAsAFilmAndEasesOut() {
        float to = 3 / 8f;
        float s = RiseCurve.start(Float.NaN, 0f, to, true);
        assertEquals(RiseCurve.FILM, s, 1e-6);
        // A front thinner than the film starts at its own height.
        assertEquals(0.03f, RiseCurve.start(Float.NaN, 0f, 0.03f, true), 1e-6);
        float prev = s, prevStep = Float.MAX_VALUE;
        for (int t = 1; t <= RiseCurve.NEW_TICKS; t++) {
            float h = RiseCurve.at(s, to, t, RiseCurve.NEW_TICKS, true);
            float step = h - prev;
            assertTrue(step > 0, "rises every tick");
            assertTrue(step <= prevStep + 1e-6, "slows as it goes");
            prev = h;
            prevStep = step;
        }
        assertEquals(to, prev, 1e-6);
        // Its largest step is the first tick's, well under the whole height.
        float big = RiseCurve.largestStep(s, to, RiseCurve.NEW_TICKS, true);
        assertEquals(RiseCurve.at(s, to, 1, RiseCurve.NEW_TICKS, true) - s, big, 1e-6);
        assertTrue(big < (to - s) / 4, "first step " + big);
    }

    @Test
    void aRiseUnderWayGoesOnFromWhereItIsDrawn() {
        // Halfway through 2/8 -> 4/8 the server writes 6/8: the new rise starts at 3/8, not at 4/8 or 2/8.
        float shown = RiseCurve.at(2 / 8f, 4 / 8f, 10, 20, false);
        assertEquals(3 / 8f, RiseCurve.start(shown, 4 / 8f, 6 / 8f, false), 1e-6);
        assertEquals(4 / 8f, RiseCurve.start(Float.NaN, 4 / 8f, 6 / 8f, false), 1e-6);
    }

    @Test
    void tinyChangesAreNotEased() {
        assertFalse(RiseCurve.eases(0.5f, 0.505f));
        assertTrue(RiseCurve.eases(0.5f, 0.625f));
        assertTrue(RiseCurve.eases(0.625f, 0.5f));
        assertTrue(RiseCurve.over(100, 10, 110));
        assertFalse(RiseCurve.over(100, 10, 109.5));
    }
}
