// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.tree;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How the trees thin out from a forest's edge into the open. */
class ForestEdgeTest {

    @Test
    void noTreeStandsWhereNoForestIsNear() {
        assertEquals(0.0, ForestEdge.chance(0.0));
        assertEquals(0.0, ForestEdge.chance(0.01));
    }

    @Test
    void theyThinSteadilyOutwards() {
        double last = 0;
        for (double share = 0.02; share <= 0.5; share += 0.02) {
            double c = ForestEdge.chance(share);
            assertTrue(c > last, "share " + share);
            last = c;
        }
        assertTrue(ForestEdge.chance(0.25) < 0.5 * ForestEdge.chance(0.5));
    }

    @Test
    void ofTwoTooCloseTheSameOneGivesWayWhicheverIsAsked() {
        ForestEdge.Spot a = at(15, 0, 0.2), b = at(16, 0, 0.4), same = at(17, 1, 0.2), far = at(19, 0, 0.1);
        assertTrue(ForestEdge.givesWay(b, a) && !ForestEdge.givesWay(a, b));
        assertTrue(ForestEdge.givesWay(same, a) && !ForestEdge.givesWay(a, same));
        assertTrue(!ForestEdge.givesWay(a, far) && !ForestEdge.givesWay(far, a));
    }

    private static ForestEdge.Spot at(int x, int z, double lot) {
        return new ForestEdge.Spot(x, 70, z, ForestEdge.Wood.OAK, true, 0, lot);
    }

    @Test
    void aGladeIsNoCloserThanAnEdge() {
        assertEquals(ForestEdge.chance(0.5), ForestEdge.chance(0.9));
    }
}
