package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** How deep in the eruption's own cloud the eye stands (for the cloud's weather haze, none from inside the ash). */
class CalderaSightTest {

    @Test
    void theEyeIsInTheCloudToFiveBlocksOutsideItsSmoothShape() {
        // A full column 4 km high and an umbrella 5 km across, no wind: 500 blocks up the column is 375 in radius.
        double top = 4_000, umbrella = 5_000;
        CalderaSight.Column c = CalderaSight.Column.CALDERA;
        assertEquals(1f, CalderaSight.inCloud(0, 500, 0, top, 1, umbrella, 0, 0, 1, null, 1_000, c), 1e-6f);
        // Five blocks outside it, still wholly in; fifteen out, partly; twenty-five out, not at all (its lobes, which
        // the bombs' sight reads out to, not counted).
        assertEquals(1f, CalderaSight.inCloud(380, 500, 0, top, 1, umbrella, 0, 0, 1, null, 1_000, c), 1e-6f);
        float partly = CalderaSight.inCloud(390, 500, 0, top, 1, umbrella, 0, 0, 1, null, 1_000, c);
        assertTrue(partly > 0.1f && partly < 0.5f, "partly " + partly);
        assertEquals(0f, CalderaSight.inCloud(400, 500, 0, top, 1, umbrella, 0, 0, 1, null, 1_000, c), 1e-6f);
        // In the umbrella, a kilometre out from the column.
        assertEquals(1f, CalderaSight.inCloud(1_000, 2_820, 0, top, 1, umbrella, 0, 0, 1, null, 1_000, c), 1e-6f);
        // As thin as the cloud is; none when there is none.
        assertEquals(0.5f, CalderaSight.inCloud(0, 500, 0, top, 1, umbrella, 0, 0, 0.5, null, 1_000, c), 1e-6f);
        assertEquals(0f, CalderaSight.inCloud(0, 500, 0, top, 1, umbrella, 0, 0, 0, null, 1_000, c), 1e-6f);
        assertEquals(0f, CalderaSight.inCloud(0, 500, 0, 0, 0, 0, 0, 0, 1, null, 1_000, c), 1e-6f);
    }

    @Test
    void farFromTheCloudTheEyeIsClearOfIt() {
        // Three kilometres off at the ground, as the far views are filmed from.
        assertEquals(0f, CalderaSight.inCloud(0, 0, 3_000, 4_000, 1, 5_000, 0, 0, 1, null, 1_000,
                CalderaSight.Column.CALDERA), 1e-6f);
    }
}
