// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.eruption;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The hot spring cure's clock (round 231): half a minute's soak, once a game day. */
class SpringCureTest {

    @Test
    void soakCountsOnlyUnbroken() {
        assertEquals(1, SpringCure.soaked(1000, Long.MIN_VALUE, 0));
        assertEquals(6, SpringCure.soaked(1020, 1000, 5));
        assertEquals(6, SpringCure.soaked(1000 + SpringCure.OUT, 1000, 5));
        // Out of the water longer than that: the soak starts again.
        assertEquals(1, SpringCure.soaked(1001 + SpringCure.OUT, 1000, 5));
        // Time set back (a world copied, a command): starts again.
        assertEquals(1, SpringCure.soaked(500, 1000, 5));
    }

    @Test
    void onceAGameDay() {
        assertEquals(0, SpringCure.waitFor(5000, Long.MIN_VALUE));
        assertEquals(SpringCure.AGAIN, SpringCure.waitFor(5000, 5000));
        assertEquals(1200, SpringCure.waitFor(5000 + SpringCure.AGAIN - 1200, 5000));
        assertEquals(0, SpringCure.waitFor(5000 + SpringCure.AGAIN, 5000));
        assertEquals(0, SpringCure.waitFor(100, 5000));
    }

    @Test
    void fiveMinutesTwoOfThemRegeneration() {
        assertEquals(5 * 60 * 20, SpringCure.LENGTH);
        assertEquals(2 * 60 * 20, SpringCure.REGENERATION);
    }
}
