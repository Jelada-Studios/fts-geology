// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The arithmetic of {@code /geology volcano}: when a commanded waking erupts, and how its times are told. */
class VolcanoClockTest {

    private static final int RUMBLE = 600;

    @Test
    void commandedUnrestEruptsAtTheAskedTime() {
        for (int minutes = 1; minutes <= 60; minutes++) {
            int asked = minutes * VolcanoClock.MINUTE;
            int quiet = VolcanoClock.unrestTimer(asked, RUMBLE);
            assertEquals(asked, VolcanoClock.ticksToEruption(0, quiet, RUMBLE), "minutes " + minutes);
        }
    }

    @Test
    void aRumbleLongerThanTheAskLeavesOneSecondOfQuiet() {
        assertEquals(20, VolcanoClock.unrestTimer(1200, 12000));
        assertEquals(20, VolcanoClock.unrestTimer(600, 600));
        assertEquals(20, VolcanoClock.unrestTimer(0, 0));
        assertEquals(1200, VolcanoClock.unrestTimer(1200, -5));
    }

    @Test
    void timeToEruptionByPhase() {
        assertEquals(3000, VolcanoClock.ticksToEruption(0, 2400, RUMBLE));
        assertEquals(RUMBLE, VolcanoClock.ticksToEruption(0, -40, RUMBLE));
        assertEquals(240, VolcanoClock.ticksToEruption(1, 240, RUMBLE));
        assertEquals(0, VolcanoClock.ticksToEruption(1, -20, RUMBLE));
        assertEquals(0, VolcanoClock.ticksToEruption(2, 900, RUMBLE));
    }

    @Test
    void minutesAndSecondsAsTold() {
        assertEquals(1, VolcanoClock.minutes(0));
        assertEquals(1, VolcanoClock.minutes(700));
        assertEquals(2, VolcanoClock.minutes(1800));
        assertEquals(30, VolcanoClock.minutes(36000));
        assertEquals(0, VolcanoClock.seconds(0));
        assertEquals(1, VolcanoClock.seconds(1));
        assertEquals(1, VolcanoClock.seconds(20));
        assertEquals(2, VolcanoClock.seconds(21));
        assertEquals(0, VolcanoClock.seconds(-40));
    }
}
