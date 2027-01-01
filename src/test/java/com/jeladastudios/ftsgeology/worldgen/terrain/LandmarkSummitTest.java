// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The named mountains' own summits in their thirty metre crops (round 186): found where they are, the Matterhorn's horn
 * drawn up to its surveyed height to a point, and nothing of it in the worlds made before the thirty metre crops.
 */
class LandmarkSummitTest {

    private static final int EVEREST = 0, K2 = 1, MATTERHORN = 2;

    @AfterEach
    void back() {
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    @Test
    void summitsAreFound() {
        WorldgenRevision.setForTests(WorldgenRevision.SHARP_LANDMARKS);
        // Everest's and K2's are their crops' own highest ground; the Matterhorn's is not (the Dom stands over it).
        assertEquals(DemLibrary.landmarkPeak(EVEREST), DemLibrary.landmarkSummitTop(EVEREST), 15.0);
        assertEquals(DemLibrary.landmarkPeak(K2), DemLibrary.landmarkSummitTop(K2), 15.0);
        assertTrue(DemLibrary.landmarkSummitTop(MATTERHORN) < DemLibrary.landmarkPeak(MATTERHORN));
        double[] at = DemLibrary.landmarkSummitAt(MATTERHORN);
        assertEquals(DemLibrary.landmarkSummitTop(MATTERHORN), DemLibrary.landmark(MATTERHORN, at[0], at[1]), 1.0);
    }

    @Test
    void theMatterhornsHornComesToAPoint() {
        WorldgenRevision.setForTests(WorldgenRevision.SHARP_LANDMARKS);
        double[] at = DemLibrary.landmarkSummitAt(MATTERHORN);
        double top = DemLibrary.landmarkSummitTop(MATTERHORN);
        // The horn stands a hundred and fifty metres over what thirty metres of radar kept of the summit.
        double data = top - 153.0;
        assertTrue(data > 2800 && data < 3100, "the crop's own summit, " + data);
        // Down every side, steeper than thirty-five degrees for its first hundred metres: a horn, not a dome.
        for (int k = 0; k < 8; k++) {
            double a = Math.PI * 2 * k / 8;
            double h50 = DemLibrary.landmark(MATTERHORN, at[0] + Math.cos(a) * 50, at[1] + Math.sin(a) * 50);
            double h100 = DemLibrary.landmark(MATTERHORN, at[0] + Math.cos(a) * 100, at[1] + Math.sin(a) * 100);
            assertTrue(top - h50 > 35.0 && h50 > h100, "side " + k + ": " + top + " " + h50 + " " + h100);
            assertTrue(top - h100 > 70.0, "side " + k + ": " + top + " " + h100);
        }
    }

    @Test
    void olderWorldsHaveNone() {
        WorldgenRevision.setForTests(WorldgenRevision.RIVER_STRUCTURES);
        assertTrue(Double.isNaN(DemLibrary.landmarkSummitTop(MATTERHORN)));
        assertNull(DemLibrary.landmarkSummitAt(K2));
    }
}
