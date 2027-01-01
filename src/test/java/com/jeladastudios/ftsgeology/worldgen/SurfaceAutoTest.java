// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SurfaceAutoTest {
    @Test void waitsForHeadroomWorkAndNoOtherLoader() {
        assertEquals(SurfaceAuto.Reason.READY, SurfaceAuto.reason(true, 1, false, 600, false, false));
        assertEquals(SurfaceAuto.Reason.QUIET, SurfaceAuto.reason(true, 1, false, 599, false, false));
        assertEquals(SurfaceAuto.Reason.CHUNKY, SurfaceAuto.reason(true, 1, false, 600, true, false));
        assertEquals(SurfaceAuto.Reason.BUSY, SurfaceAuto.reason(true, 1, true, 600, false, false));
        assertEquals(SurfaceAuto.Reason.EMPTY, SurfaceAuto.reason(true, 0, false, 600, false, false));
        assertEquals(SurfaceAuto.Reason.STOPPED, SurfaceAuto.reason(true, 1, false, 600, false, true));
        assertEquals(SurfaceAuto.Reason.OFF, SurfaceAuto.reason(false, 1, false, 600, false, false));
    }
}
