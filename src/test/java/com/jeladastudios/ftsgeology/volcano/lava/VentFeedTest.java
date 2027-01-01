// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which volcanoes still have lava under them: their own crust is a lid, a dug-out vent is not. */
class VentFeedTest {

    @Test
    void aCrustedLakeStillFeedsItsVolcano() {
        assertTrue(VentFeed.fed(true, false, false, false));
        assertTrue(VentFeed.fed(false, true, false, false));
        assertTrue(VentFeed.fed(false, false, true, false));
    }

    @Test
    void aDugOutOrBuiltOverVentDoesNot() {
        assertFalse(VentFeed.fed(false, false, false, false));
        assertFalse(VentFeed.fed(false, true, true, true));
    }

    @Test
    void anOldSaveIsReadFromItsLastEruption() {
        assertTrue(VentFeed.pouredBefore(123456L));
        assertFalse(VentFeed.pouredBefore(0L));
    }
}
