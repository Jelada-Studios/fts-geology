// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Round 378: a crusted lid blows wherever a new flow starts under it, and a flow still setting there is taken over. */
class LidRuleTest {

    @Test
    void aFlatCrustedLakeBlows() {
        // A lake's face set or crusted over, flat: 49 columns in the ring, all lid.
        assertTrue(LidRule.blows(49, 49, 49));
        // Six in ten is enough, of both.
        assertTrue(LidRule.blows(30, 30, 49));
        assertFalse(LidRule.blows(29, 49, 49));
    }

    @Test
    void openLavaBareGroundAndSlopesDoNot() {
        // An open molten lake: no lid; the new lava wells up in it.
        assertFalse(LidRule.blows(0, 49, 49));
        // An old flow's rock on a slope: lid enough, but not a lake's flat face.
        assertFalse(LidRule.blows(49, 12, 49));
        assertFalse(LidRule.blows(0, 0, 0));
    }

    @Test
    void aLidNeedsALakeUnderIt() {
        // Review of round 378. A flat basalt plain (an old flow on flat ground, a caldera floor, basalt deltas): all
        // lid, all flat, but no pit, no lake and nothing molten under it: it does not blow.
        assertFalse(LidRule.blows(49, 49, 49, 0, false, false));
        // A crusted lake: most of the ring still molten under its crust.
        assertTrue(LidRule.blows(49, 49, 49, 30, false, false));
        assertTrue(LidRule.blows(49, 49, 49, 15, false, false));
        assertFalse(LidRule.blows(49, 49, 49, 14, false, false));
        // A lake let go or a flow taken over there, or the vent at a crater's floor: a set lid blows.
        assertTrue(LidRule.blows(49, 49, 49, 0, false, true));
        assertTrue(LidRule.blows(40, 49, 49, 0, true, false));
        // A player's lava pool, or a natural lava lake: its top is lava, no lid, whatever is under it.
        assertFalse(LidRule.blows(0, 49, 49, 0, false, true));
        assertFalse(LidRule.blows(0, 49, 49, 0, true, true));
        // A lake under it, but the old flow's rock on a slope: no flat face.
        assertFalse(LidRule.blows(49, 10, 49, 49, true, true));
    }

    @Test
    void aFlowStillSettingInTheCraterIsTakenOver() {
        // The old flow filled the crater, the new vent asked beside its vent, its read ring there: taken over.
        assertTrue(LidRule.takesOver(8426, 1951, 8428, 1953, 48, true, true, false, false));
        // Its lava under the new vent, crater or not: taken over.
        assertTrue(LidRule.takesOver(8426, 1951, 8428, 1953, 48, false, false, true, false));
        // A flow down an open flank whose read ring alone reaches the new vent: it runs on (review of round 378).
        assertFalse(LidRule.takesOver(8426, 1951, 8434, 1951, 48, false, true, false, false));
        // A crater flow not in the new vent's way, or its vent beyond the pit search: it runs on.
        assertFalse(LidRule.takesOver(8426, 1951, 8428, 1953, 48, true, false, false, false));
        assertFalse(LidRule.takesOver(8484, 1956, 8426, 1951, 48, true, true, true, false));
        // One let go once is not taken over again.
        assertFalse(LidRule.takesOver(8426, 1951, 8428, 1953, 48, true, true, true, true));
    }

    @Test
    void aFlowTakenOverLeavesRoomForTheNewOne() {
        // One flow at most (the default): the first one setting in the crater, the second started over it.
        assertFalse(LidRule.busy(1, 1, 0, 1));
        // A flow elsewhere still fills the only place.
        assertTrue(LidRule.busy(1, 0, 0, 1));
        assertTrue(LidRule.busy(2, 1, 0, 1));
        assertFalse(LidRule.busy(1, 0, 0, 2));
        // A third flow over the second while the first, let go before, still writes its rock: room.
        assertFalse(LidRule.busy(2, 1, 1, 1));
        // But no more than three let go and writing at once.
        assertFalse(LidRule.busy(4, 1, 2, 2));
        assertTrue(LidRule.busy(5, 1, 3, 2));
    }

    @Test
    void aRestingPondHoldsNoSlot() {
        // Round 394 Y2: one slot, one volcano's crater pond resting (vent stopped, nothing awake): the next one starts.
        assertFalse(LidRule.busy(1, 1, 0, 0, 1));
        // A flow still pouring or running holds it.
        assertTrue(LidRule.busy(1, 0, 0, 0, 1));
        assertTrue(LidRule.busy(2, 1, 0, 0, 1));
        // Still no more than three let go at once, resting or not.
        assertTrue(LidRule.busy(5, 3, 1, 3, 2));
    }

    @Test
    void aKnownLakeBlowsThoughItsRingTakesInTheWalls() {
        // Round 389: 49 of 49 lid, 21 flat over a lake a taken-over flow left; it did not blow.
        assertFalse(LidRule.blows(49, 21, 49, 0, true, false));
        assertTrue(LidRule.blows(49, 21, 49, 0, true, true));
        // Still no blast over a lake that is mostly wall or slope.
        assertFalse(LidRule.blows(49, 15, 49, 0, true, true));
        assertFalse(LidRule.blows(25, 49, 49, 0, true, true));
    }

    @Test
    void flatIsCountedAboutTheMedianFace() {
        // A lake face at 476 with the vent's column sunk to 472 and two wall columns high.
        int[] tops = {476, 476, 477, 476, 475, 472, 480, 481, 476};
        assertEquals(6, LidRule.flatAboutMedian(tops, 9));
        assertEquals(0, LidRule.flatAboutMedian(new int[0], 0));
    }

    @Test
    void aFlowLeftBehindHoldsNoSlot() {
        assertTrue(LidRule.holdsSlot(false, 0));
        assertTrue(LidRule.holdsSlot(false, LidRule.LEFT_AFTER - 1));
        // Half a minute at ground nobody is near: its slot is free for the next eruption.
        assertFalse(LidRule.holdsSlot(false, LidRule.LEFT_AFTER));
        assertFalse(LidRule.holdsSlot(true, 0));
        assertEquals(0, LidRule.letGo(0));
        assertEquals(0, LidRule.letGo(LidRule.LEFT_MOST));
        assertEquals(3, LidRule.letGo(LidRule.LEFT_MOST + 3));
    }

    @Test
    void onlyTheLakeInItsWayIsTakenOver() {
        // In the lake or at its shore: taken over, pit or none.
        assertTrue(LidRule.takesLake(0, false, 0));
        assertTrue(LidRule.takesLake(LidRule.RING * LidRule.RING, false, 0));
        // On the outer flank, thirty columns off, with no pit there: the lake stays.
        assertFalse(LidRule.takesLake(30 * 30, false, 0));
        // A lake in the same pit (a crater of 300 columns, ten in radius): its own. In the crater beside: not.
        assertTrue(LidRule.takesLake(12 * 12, true, 300));
        assertFalse(LidRule.takesLake(30 * 30, true, 300));
        assertFalse(LidRule.takesLake(Double.POSITIVE_INFINITY, true, 300));
    }

    @Test
    void aLakeLiesOpenWhileAnEruptionPoursIntoIt() {
        for (double u = 0.0; u < 1.0; u += 0.1) {
            assertTrue(LidRule.pouring(0, 1000, u));
            assertTrue(LidRule.pouring(740, 1000, u));
            assertFalse(LidRule.pouring(1160, 1000, u));
        }
        // Not the whole lake at once.
        assertFalse(LidRule.pouring(900, 1000, 0.1));
        assertTrue(LidRule.pouring(900, 1000, 0.9));
        assertFalse(LidRule.pouring(0, 0, 0.5));
    }

    @Test
    void theOldCrustFoundersOutwardsFromTheVent() {
        // Over the vent at once, a plate that lags a few seconds later; none of it before.
        assertTrue(LidRule.foundered(0, 0, 0.0));
        assertFalse(LidRule.foundered(0, 0, 0.5));
        assertTrue(LidRule.foundered(0, 5, 0.99));
        // Further out later, and a wide crater's far shore within a minute.
        assertFalse(LidRule.foundered(20, 5, 0.0));
        assertTrue(LidRule.foundered(8, 9, 0.99));
        assertTrue(LidRule.foundered(48, 30, 0.99));
        // Broken up once, it stays so.
        for (int t = 9; t < 60; t++) assertTrue(LidRule.foundered(8, t, 0.99));
    }
}
