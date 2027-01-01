// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SLANT_JOINS: a way in moved down its river's course crosses none of the water drawn on its way there. */
class SlantCrossTest {

    /** A course running east along z = 0 from the origin, and a join that came down to it from the north at x = 40. */
    private static List<double[]> water() {
        List<double[]> segs = new ArrayList<>();
        for (int i = 0; i < 4; i++) segs.add(new double[]{i * 25.0, 0, (i + 1) * 25.0, 0, 70, 70});
        segs.add(new double[]{40, -60, 40, -30, 72, 71});
        segs.add(new double[]{40, -30, 40, 0, 71, 70});
        return segs;
    }

    @Test
    void aWayAcrossAnEarlierJoinIsSeen() {
        // From the north-west to a place on the course east of the join: across the join on the way.
        assertTrue(RiverPieces.crossesWater(water(), 0, -50, 80, 0, 6));
    }

    @Test
    void aWayToTheNearSideOfTheJoinIsClear() {
        assertFalse(RiverPieces.crossesWater(water(), 0, -50, 30, 0, 6));
    }

    @Test
    void theCourseItComesInToIsNotACrossing() {
        // The way ends on the course: its last blocks are left out, and it does not count as crossing where it joins.
        assertFalse(RiverPieces.crossesWater(water().subList(0, 4), 10, -40, 60, 0, 6));
        // A way right over the course to its far side does.
        assertTrue(RiverPieces.crossesWater(water().subList(0, 4), 10, -40, 60, 30, 6));
    }

    @Test
    void aWayShorterThanWhatIsLeftOutCrossesNothing() {
        assertFalse(RiverPieces.crossesWater(water(), 38, -3, 42, -3, 6));
    }
}
