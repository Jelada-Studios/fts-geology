package com.jeladastudios.ftsgeology.compat.pmweather;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** Which storm a station warns of, and in which order: tornado, severe, hail, thunder. */
class StormWarningTest {

    private static PmWeatherReadings.StormSeen storm(String type, int stage, boolean tornadic, double x, double z, double vx, double vz) {
        return new PmWeatherReadings.StormSeen("pmweather:" + type, stage, false, tornadic, x, z, vx, vz, 120, 50f);
    }

    @Test
    void nothingNearNoWarning() {
        assertNull(StormWarning.pick(List.of(), 0, 0, 912, false, false));
        // Far off and moving away.
        assertNull(StormWarning.pick(List.of(storm("supercell", 3, true, 5000, 0, 1, 0)), 0, 0, 912, false, false));
    }

    @Test
    void tornadoBeforeSevereBeforeHailBeforeThunder() {
        var severe = storm("supercell", 2, false, 300, 0, 0, 0);
        var tornado = storm("supercell", 3, true, 800, 0, 0, 0);
        assertSame(tornado, StormWarning.pick(List.of(severe, tornado), 0, 0, 912, true, true).storm());
        assertEquals(StormWarning.Kind.SEVERE, StormWarning.pick(List.of(severe), 0, 0, 912, true, true).kind());
        assertEquals(StormWarning.Kind.HAIL, StormWarning.pick(List.of(), 0, 0, 912, true, true).kind());
        assertEquals(StormWarning.Kind.THUNDER, StormWarning.pick(List.of(), 0, 0, 912, false, true).kind());
        // A thunderstorm of the first stage near is thunder, not severe.
        assertEquals(StormWarning.Kind.THUNDER, StormWarning.pick(List.of(storm("supercell", 1, false, 100, 0, 0, 0)), 0, 0, 912, false, false).kind());
    }

    @Test
    void stormOnItsWayCountsWithinTheLookAhead() {
        // 2000 blocks off, coming at one block a tick: within 912 after 1088 ticks.
        var coming = storm("supercell", 3, true, 2000, 0, -1, 0);
        assertEquals(StormWarning.Kind.TORNADO, StormWarning.pick(List.of(coming), 0, 0, 912, false, false).kind());
        // Coming at a tenth of that: 10880 ticks, past the look ahead.
        assertNull(StormWarning.pick(List.of(storm("supercell", 3, true, 2000, 0, -0.1, 0)), 0, 0, 912, false, false));
    }

    @Test
    void typesAndCyclones() {
        assertEquals("supercell", StormWarning.typeKey("pmweather:supercell"));
        assertEquals("other", StormWarning.typeKey("someaddon:derecho"));
        assertEquals(StormWarning.Kind.SEVERE, StormWarning.pick(List.of(storm("cyclone", 0, false, 100, 0, 0, 0)), 0, 0, 912, false, false).kind());
    }
}
