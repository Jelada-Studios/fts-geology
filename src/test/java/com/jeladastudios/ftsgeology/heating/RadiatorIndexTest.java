// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.heating;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The pure rules of the hot radiator index and the springs' records (round 277). */
class RadiatorIndexTest {

    @Test
    void withinKeepsToTheBox() {
        assertTrue(RadiatorIndex.within(0, 0, 0, 3, 3, 1));
        assertTrue(RadiatorIndex.within(3, 0, -3, 3, 3, 1));
        assertFalse(RadiatorIndex.within(4, 0, 0, 3, 3, 1));
        assertFalse(RadiatorIndex.within(0, 0, -4, 3, 3, 1));
        // A radiator up to three under the place, one over it.
        assertTrue(RadiatorIndex.within(0, -3, 0, 3, 3, 1));
        assertFalse(RadiatorIndex.within(0, -4, 0, 3, 3, 1));
        assertTrue(RadiatorIndex.within(0, 1, 0, 3, 3, 1));
        assertFalse(RadiatorIndex.within(0, 2, 0, 3, 3, 1));
    }

    @Test
    void anEntryGoesStaleAfterThreeSurveys() {
        assertTrue(RadiatorIndex.fresh(1000, 1000));
        assertTrue(RadiatorIndex.fresh(1299, 1000));
        assertFalse(RadiatorIndex.fresh(1300, 1000));
        assertFalse(RadiatorIndex.fresh(1301, 1000));
        // Written in the future (a time set back): not to be trusted.
        assertFalse(RadiatorIndex.fresh(999, 1000));
    }

    @Test
    void theLowestExchangerHoldsARadiator() {
        long now = 5000;
        assertTrue(RadiatorIndex.mayClaim(false, RadiatorIndex.NOBODY, 0, 42, now));
        assertTrue(RadiatorIndex.mayClaim(true, 42, now - 10, 42, now));
        assertTrue(RadiatorIndex.mayClaim(true, 50, now - 10, 42, now));
        assertFalse(RadiatorIndex.mayClaim(true, 30, now - 10, 42, now));
        // A stale holder holds nothing.
        assertTrue(RadiatorIndex.mayClaim(true, 30, now - RadiatorIndex.STALE, 42, now));
        // Two exchangers settle it the same way whichever writes first.
        assertTrue(RadiatorIndex.mayClaim(true, 50, now, 42, now) && !RadiatorIndex.mayClaim(true, 42, now, 50, now));
    }

    @Test
    void aSpringCoversItsPoolAndTheGroundJustUnderIt() {
        // Outlet at 0, 0; water line 70; radius 4.
        assertTrue(SpringHeat.covers(0, 0, 70, 4, 0, 69, 0));
        assertTrue(SpringHeat.covers(0, 0, 70, 4, 5, 69, 0));
        assertFalse(SpringHeat.covers(0, 0, 70, 4, 6, 69, 0));
        assertFalse(SpringHeat.covers(0, 0, 70, 4, 4, 69, 4));
        assertTrue(SpringHeat.covers(0, 0, 70, 4, 0, 70, 0));
        assertFalse(SpringHeat.covers(0, 0, 70, 4, 0, 71, 0));
        assertTrue(SpringHeat.covers(0, 0, 70, 4, 0, 70 - SpringHeat.BELOW, 0));
        assertFalse(SpringHeat.covers(0, 0, 70, 4, 0, 69 - SpringHeat.BELOW, 0));
        assertTrue(SpringHeat.fresh(600 - 1, 0));
        assertFalse(SpringHeat.fresh(600, 0));
    }

    @Test
    void aRadiatorKeepsCropsFromTheFloorUnderThemToTheWallOverThem() {
        int r = 6, below = RadiatorIndex.CROP_BELOW, above = RadiatorIndex.CROP_ABOVE;
        // dy is the radiator's height less the crop's: in the floor three under it, on the wall two over it.
        assertTrue(RadiatorIndex.within(0, -3, 0, r, below, above));
        assertFalse(RadiatorIndex.within(0, -4, 0, r, below, above));
        assertTrue(RadiatorIndex.within(6, 2, -6, r, below, above));
        assertFalse(RadiatorIndex.within(0, 3, 0, r, below, above));
        assertFalse(RadiatorIndex.within(7, 0, 0, r, below, above));
    }
}
