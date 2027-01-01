// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which standing lava round a summit a sweep takes for the volcano's own. */
class OwnLavaTest {

    @Test
    void theCraterIsItsOwn() {
        assertTrue(VolcanoEruption.ownSource(0, 0, 0, 10));
        assertTrue(VolcanoEruption.ownSource(6, -3, 8, 10));
        assertTrue(VolcanoEruption.ownSource(0, 5, 10, 10));
    }

    @Test
    void lavaDownTheMountainOrInACaveUnderItIsNot() {
        assertFalse(VolcanoEruption.ownSource(30, -20, 5, 10));
        assertFalse(VolcanoEruption.ownSource(8, 0, 8, 10));
        assertFalse(VolcanoEruption.ownSource(0, -19, 0, 10));
    }
}
