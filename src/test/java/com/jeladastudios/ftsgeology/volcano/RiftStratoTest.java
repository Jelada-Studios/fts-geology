// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A rift's stratovolcano (RIFT_STRATO, round 267): its profile and its second summit. */
class RiftStratoTest {

    @Test
    void profileFallsFromRimToFoot() {
        assertEquals(1.0, VolcanoEdifice.riftShare(0.0), 1e-9);
        assertEquals(0.0, VolcanoEdifice.riftShare(1.0), 1e-9);
        double last = 2.0;
        for (int i = 0; i <= 1000; i++) {
            double f = VolcanoEdifice.riftShare(i / 1000.0);
            assertTrue(f <= last + 1e-12, "rises at " + i);
            last = f;
        }
    }

    @Test
    void noSteeperAtTheRimThanAnArcCone() {
        // Slope at the rim: the profile's fall per unit of t, times height over (base radius - crater), base = H x slope.
        double dt = 1e-4;
        double fall = (1.0 - VolcanoEdifice.riftShare(dt)) / dt;
        double rift = fall / VolcanoPlan.RIFT_SLOPE;
        double arc = 1.5 / 2.0;
        assertTrue(rift <= arc, "rift rim slope " + rift);
        // And its base is broad: a quarter of the way down only some half of the height is left.
        assertTrue(VolcanoEdifice.riftShare(0.6) < 0.25);
    }

    @Test
    void secondSummitStaysInsideTheFoot() {
        // Its far edge: where it stands plus its radius, inside the lobed foot's least reach (0.79 of the base radius).
        assertTrue(VolcanoPlan.RIFT_TWIN_AT + VolcanoPlan.RIFT_TWIN_R < 0.79);
    }
}
