// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static com.jeladastudios.ftsgeology.volcano.lava.ShowRule.*;
import static org.junit.jupiter.api.Assertions.*;

/** Round 391: a running flow sets column by column, takes its own rock down only where its lava sank away, and keeps its edge crusted. */
class ShowRuleTest {

    private static final double C = 0.04, H = 0.25;

    @Test
    void aStoppedColumnShowsCrustThenRock() {
        assertEquals(OPEN, live(true, false, false, 0.01, C, H, -1));
        assertEquals(HOT, live(true, false, false, 0.01, C, H, HOT));
        assertEquals(ROCK, live(true, false, false, 0.05, C, H, -1));
        // stopped wins over a torn skin or a channel: the lava there no longer moves
        assertEquals(ROCK, live(true, true, false, 0.05, C, H, -1));
    }

    @Test
    void aMovingColumnShowsItsSkin() {
        assertEquals(OPEN, live(false, true, false, 0.30, C, H, -1));
        assertEquals(OPEN, live(false, false, false, 0.01, C, H, -1));
        assertEquals(CRUSTED, live(false, false, false, 0.05, C, H, -1));
        assertEquals(HOT, live(false, false, false, 0.30, C, H, -1));
    }

    @Test
    void theEdgeIsCrustedNotOpen() {
        assertEquals(CRUSTED, live(false, false, true, 0.0, C, H, -1));
        assertEquals(HOT, live(false, false, true, 0.30, C, H, -1));
        // a channel at the edge stays open: it is moving lava
        assertEquals(OPEN, live(false, true, true, 0.0, C, H, -1));
    }

    @Test
    void aCrustOnlyThickensUnlessTorn() {
        assertEquals(CRUSTED, live(false, false, false, 0.0, C, H, CRUSTED));
        assertEquals(HOT, live(false, false, false, 0.05, C, H, HOT));
        assertEquals(HOT, live(false, false, false, 0.30, C, H, CRUSTED));
        assertEquals(OPEN, live(false, true, false, 0.30, C, H, HOT));
    }

    @Test
    void rockReopensOnlyUnderFreshLava() {
        assertFalse(reopens(true, 20, 30));
        assertFalse(reopens(false, 20, 21));
        assertFalse(reopens(false, 20, 12));
        assertTrue(reopens(false, 20, 20 + RISE));
    }

    @Test
    void setRockNeverShrinksAndLeavesNoHole() {
        assertEquals(1, setEighths(0, true, false, 0));
        assertEquals(0, setEighths(0, false, false, 0));
        assertEquals(9, setEighths(6, true, true, 9));
        assertEquals(12, setEighths(12, true, true, 9));
        // but not under rock its lava has drained from
        assertEquals(14 * 8, setEighths(14 * 8, true, true, 23 * 8));
        assertEquals(1, setEighths(0, true, true, 3 * 8));
    }

    @Test
    void rockSinksWithLavaThatDrainsFromUnderIt() {
        assertTrue(sinks(23 * 8, 14 * 8));
        assertTrue(sinks(20, 20 - SINK));
        assertFalse(sinks(20, 21 - SINK));
        assertFalse(sinks(20, 30));
    }

    /**
     * A column of an island's vent (round 409) as it was found: it stopped 23 blocks up and showed rock, woke as the lake
     * went down and drained with it to 14, a little at a time. Its rock stood on, a post; it goes down with the lake.
     */
    @Test
    void noPostStandsWhereTheLakeWentDown() {
        int shown = 23 * 8;
        byte stage = live(true, false, false, 0.05, C, H, -1);
        assertEquals(ROCK, stage);
        for (int lava = 23 * 8; lava >= 14 * 8; lava--) {
            // Asleep for one look and awake for the next, as a cell on the brink of standing still is.
            boolean asleep = lava % 2 == 0;
            if (stage == ROCK && staysRock(asleep, shown, lava, lava)) continue;
            stage = live(asleep, false, false, 0.05, C, H, stage == ROCK ? -1 : stage);
            shown = lava;
        }
        assertTrue(shown - 14 * 8 < SINK, "a post of " + (shown - 14 * 8) + " eighths");
    }

    @Test
    void rockStaysOverLavaThatOnlyStirs() {
        assertTrue(staysRock(false, 20, 21, 21));
        assertTrue(staysRock(true, 20, 40, 40));
        assertTrue(staysRock(false, 20, 15, 15));
        // thinned at the sheet's edge only: its lava is as deep as it was
        assertTrue(staysRock(false, 20, 2, 20));
        assertFalse(staysRock(false, 20, 22, 22));
        assertFalse(staysRock(true, 20, 12, 12));
    }

    @Test
    void theMarginThinsToItsEdge() {
        assertEquals(12, edgeEighths(12, false));
        assertEquals(6, edgeEighths(12, true));
        assertEquals(3, edgeEighths(5, true));
        assertEquals(2, edgeEighths(3, true));
        assertEquals(2, edgeEighths(2, true));
        assertEquals(1, edgeEighths(1, true));
    }

    /** Round 394, T2: two eighths at the edge, four and six the next rings in. */
    @Test
    void theSheetTapersByRings() {
        assertEquals(2, under(20, edgeCap(1, 0)));
        assertEquals(4, under(20, edgeCap(2, 0)));
        assertEquals(6, under(20, edgeCap(3, 0)));
        assertEquals(20, under(20, Integer.MAX_VALUE));
        assertEquals(3, under(3, edgeCap(2, 0)));
        assertEquals(1, under(1, edgeCap(1, 0)));
    }

    /** Round 428: ground that falls away thins it no more than level ground, a bank holds it as high as it stands. */
    @Test
    void theSheetLiesLevelAgainstABank() {
        assertEquals(2, under(20, edgeCap(1, -30)));
        assertEquals(20, under(20, edgeCap(1, 20)), "against a bank as high as the lava");
        assertEquals(10, under(20, edgeCap(1, 8)), "over a bank a block high it thins to its edge up there");
        for (int ring = 1; ring < TAPER_RINGS; ring++) {
            for (int rise = 0; rise < 24; rise++) {
                assertTrue(edgeCap(ring + 1, rise) - edgeCap(ring, rise) <= 2);
                assertTrue(edgeCap(ring, rise + 1) - edgeCap(ring, rise) == 1);
            }
        }
    }

    @Test
    void tornMarginOfAWideSheetShowsItsLevee() {
        assertEquals(CRUSTED, live(false, true, true, true, 0.0, C, H, -1));
        assertEquals(HOT, live(false, true, true, true, 0.30, C, H, -1));
        // a stream with no inner column keeps its open lava; an inner column is open as before
        assertEquals(OPEN, live(false, true, true, false, 0.0, C, H, -1));
        assertEquals(OPEN, live(false, true, false, true, 0.0, C, H, -1));
    }

    @Test
    void aCurtainRunsOpenWhileTheLavaOverItMoves() {
        // round 400 (L3): a crusted tread or levee over the lip still pours open lava down the face
        assertTrue(curtainOpen(true, OPEN, true));
        assertTrue(curtainOpen(true, CRUSTED, true));
        assertTrue(curtainOpen(true, HOT, true));
        // stopped, set, or the flow no longer running: the curtain crusts
        assertFalse(curtainOpen(true, CRUSTED, false));
        assertFalse(curtainOpen(true, ROCK, true));
        assertFalse(curtainOpen(false, OPEN, true));
    }
}
