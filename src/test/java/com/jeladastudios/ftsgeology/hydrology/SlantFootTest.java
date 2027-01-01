// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** SLANT_JOINS: where down a river's course a way in is moved to, so that it leans downstream. */
class SlantFootTest {

    /** A course running east from the origin in lengths of 25 blocks, its water falling a block in a hundred from 70. */
    private static List<double[]> east(int lengths) {
        List<double[]> segs = new ArrayList<>();
        for (int i = 0; i < lengths; i++) {
            segs.add(new double[]{i * 25.0, 0, (i + 1) * 25.0, 0, 70 - i * 0.25, 70 - (i + 1) * 0.25});
        }
        return segs;
    }

    @Test
    void theAngleBetweenTwoWays() {
        assertEquals(90.0, RiverPieces.angle(0, -1, 1, 0), 1e-9);
        assertEquals(180.0, RiverPieces.angle(-3, 0, 2, 0), 1e-9);
        assertEquals(45.0, RiverPieces.angle(1, 1, 1, 0), 1e-9);
    }

    @Test
    void aPlaceDownTheCourseThroughItsLengths() {
        List<double[]> segs = east(4);
        double[] at = RiverPieces.walkDown(segs, 4, 0, 0.4, 40);
        assertNotNull(at);
        // From 10 blocks along the first length, 40 on: 50 blocks down, at the end of the second length.
        assertEquals(50.0, at[0], 1e-9);
        assertEquals(0.0, at[1], 1e-9);
        assertEquals(69.5, at[2], 1e-9);
        assertEquals(1.0, at[3], 1e-9);
        // Past the course's end: none. Nor past the lengths counted as the course.
        assertNull(RiverPieces.walkDown(segs, 4, 0, 0.0, 101));
        assertNull(RiverPieces.walkDown(segs, 2, 0, 0.0, 60));
        // A course broken off: no further than the break.
        segs.get(2)[0] = 60;
        assertNull(RiverPieces.walkDown(segs, 4, 0, 0.0, 70));
    }

    @Test
    void theWayInIsMovedDownToMeetTheRiverAtFortyFiveDegrees() {
        // The lesser river's crossing 60 blocks north of the course's start: square to it there.
        double[] foot = RiverPieces.slantFoot(0, 60, east(4), 4, 0, 0.0, 4, 8, 12);
        assertNotNull(foot);
        // The first place, every four blocks down, that it meets at 45 degrees or less: 60 blocks down.
        assertEquals(60.0, foot[0], 1e-9);
        assertEquals(69.4, foot[2], 1e-9);
        assertEquals(45.0, foot[5], 1e-6);
        // Leaning already where it starts beside a place further up: the first place far enough off is taken.
        double[] near = RiverPieces.slantFoot(-40, 10, east(4), 4, 0, 0.0, 4, 8, 12);
        assertNotNull(near);
        assertEquals(4.0, near[0], 1e-9);
    }

    @Test
    void whereTheCourseIsShortTheBestItGivesOrNothing() {
        // 60 blocks of course, the last 8 kept: 52 down at the most, which meets it at 49 degrees. Taken.
        List<double[]> segs = east(4);
        segs.get(2)[2] = 60;
        double[] foot = RiverPieces.slantFoot(0, 60, segs, 3, 0, 0.0, 4, 8, 12);
        assertNotNull(foot);
        assertEquals(52.0, foot[0], 1e-9);
        assertEquals(Math.toDegrees(Math.atan2(60, 52)), foot[5], 1e-6);
        // 35 blocks of course left: the best is 57 degrees, over the most a moved way may meet it at. Left as it was.
        assertNull(RiverPieces.slantFoot(0, 60, east(4), 2, 0, 0.6, 4, 8, 12));
    }
}
