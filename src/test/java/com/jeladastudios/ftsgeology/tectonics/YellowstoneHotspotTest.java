// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.tectonics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class YellowstoneHotspotTest {

    @Test
    void domeIsOneInTheMiddleAndNothingPastTheSwell() {
        double r = YellowstoneHotspot.RADIUS;
        assertEquals(1.0, YellowstoneHotspot.dome(0, r), 1e-9);
        assertEquals(0.5, YellowstoneHotspot.dome(r / 2, r), 1e-9);
        assertEquals(0.0, YellowstoneHotspot.dome(r, r), 1e-9);
        assertEquals(0.0, YellowstoneHotspot.dome(r * 3, r), 1e-9);
        assertEquals(0.0, YellowstoneHotspot.dome(10, 0), 1e-9);
        // The find spiral's threshold (0.35) and the maps' (0.25) take in the whole caldera, 1200 blocks out at most.
        assertTrue(YellowstoneHotspot.dome(1_300, r) > 0.35);
    }

    @Test
    void theStrongerReadingWins() {
        HotspotMap.Hotspot plume = new HotspotMap.Hotspot(0.6, 300, 0.0, false);
        assertSame(plume, YellowstoneHotspot.merge(plume, 0.4, 1_500));
        assertSame(plume, YellowstoneHotspot.merge(plume, 0.6, 1_000));
        HotspotMap.Hotspot ys = YellowstoneHotspot.merge(plume, 0.8, 500);
        assertEquals(0.8, ys.strength(), 1e-9);
        assertEquals(500, ys.distance(), 1e-9);
        assertFalse(ys.onTrail());
        assertEquals(0.0, ys.trailAge(), 1e-9);
    }

    @Test
    void aTrailIsKeptOffTheSwell() {
        HotspotMap.Hotspot trail = new HotspotMap.Hotspot(0.0, 900, 0.4, true);
        assertSame(trail, YellowstoneHotspot.merge(trail, 0.0, 4_000));
        assertSame(HotspotMap.Hotspot.NONE, YellowstoneHotspot.merge(HotspotMap.Hotspot.NONE, 0.0, 9_000));
        assertTrue(YellowstoneHotspot.merge(trail, 0.2, 2_000).strength() > 0);
    }
}
