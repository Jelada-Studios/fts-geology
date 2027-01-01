// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldSettingsStepsTest {

    /** Each ladder climbs and stays inside the range GeyserConfig's definition of its setting allows. */
    @Test
    void laddersClimbInsideTheSettingsRanges() {
        inside(WorldSettingsSteps.QUAKE_DAYS, 0.01, 1000.0);
        inside(WorldSettingsSteps.SMALL_QUAKE_RATE, 0.0, 50.0);
        inside(WorldSettingsSteps.FELT_FLOOR, 1.0, 3.0);
        inside(WorldSettingsSteps.PLINIAN_PERCENT, 0.0, 100.0);
        inside(WorldSettingsSteps.FLANK_PERCENT, 0.0, 100.0);
        inside(WorldSettingsSteps.LAVA_REACH, 0.0, 10000.0);
        inside(WorldSettingsSteps.DORMANT_MINUTES, 200 / 1200.0, 720000 / 1200.0);
        for (double m : WorldSettingsSteps.DORMANT_MINUTES) {
            int t = WorldSettingsSteps.ticks(m);
            assertTrue(t >= 200 && t <= 720000);
        }
    }

    private static void inside(double[] steps, double min, double max) {
        for (int i = 0; i < steps.length; i++) {
            assertTrue(steps[i] >= min && steps[i] <= max, "step " + steps[i]);
            if (i > 0) assertTrue(steps[i] > steps[i - 1]);
        }
    }

    /** The defaults stand on a step of their own, so an untouched page shows them exactly. */
    @Test
    void theDefaultsAreSteps() {
        double[][] ladders = {WorldSettingsSteps.QUAKE_DAYS, WorldSettingsSteps.SMALL_QUAKE_RATE,
                WorldSettingsSteps.FELT_FLOOR, WorldSettingsSteps.DORMANT_MINUTES, WorldSettingsSteps.DORMANT_MINUTES,
                WorldSettingsSteps.PLINIAN_PERCENT, WorldSettingsSteps.LAVA_REACH, WorldSettingsSteps.FLANK_PERCENT};
        double[] defaults = {16, 0.5, 2.5, 10, 30, 8, 0, 50};
        for (int i = 0; i < ladders.length; i++) {
            int at = WorldSettingsSteps.nearest(ladders[i], defaults[i]);
            assertEquals(defaults[i], ladders[i][at], 1e-9);
        }
    }

    @Test
    void positionAndStepAreInverse() {
        double[] steps = WorldSettingsSteps.QUAKE_DAYS;
        for (int i = 0; i < steps.length; i++) {
            assertEquals(i, WorldSettingsSteps.stepAt(steps, WorldSettingsSteps.positionOf(steps, i)));
        }
        assertEquals(0, WorldSettingsSteps.stepAt(steps, -1.0));
        assertEquals(steps.length - 1, WorldSettingsSteps.stepAt(steps, 2.0));
    }

    @Test
    void aValueOffTheLadderGetsTheNearestStep() {
        assertEquals(10, WorldSettingsSteps.QUAKE_DAYS[WorldSettingsSteps.nearest(WorldSettingsSteps.QUAKE_DAYS, 9.2)], 1e-9);
        assertEquals(1, WorldSettingsSteps.QUAKE_DAYS[WorldSettingsSteps.nearest(WorldSettingsSteps.QUAKE_DAYS, 0.01)], 1e-9);
    }

    @Test
    void minutesAndTicks() {
        assertEquals(10.0, WorldSettingsSteps.minutes(12000), 1e-9);
        assertEquals(36000, WorldSettingsSteps.ticks(30));
        assertEquals(200, WorldSettingsSteps.ticks(0.01));
        assertEquals(720000, WorldSettingsSteps.ticks(10000));
    }

    @Test
    void theQuietTimesStayInOrder() {
        assertArrayEquals(new int[]{12000, 36000}, WorldSettingsSteps.ordered(12000, 36000, true));
        // The shortest moved past the longest: the longest follows it up.
        assertArrayEquals(new int[]{48000, 48000}, WorldSettingsSteps.ordered(48000, 36000, true));
        // The longest moved under the shortest: the shortest follows it down.
        assertArrayEquals(new int[]{6000, 6000}, WorldSettingsSteps.ordered(12000, 6000, false));
    }

    @Test
    void numbersReadPlainly() {
        assertEquals("16", WorldSettingsSteps.text(16.0));
        assertEquals("0.5", WorldSettingsSteps.text(0.5));
        assertEquals("1.25", WorldSettingsSteps.text(1.25));
        assertEquals("0.17", WorldSettingsSteps.text(200 / 1200.0));
        assertEquals("8", WorldSettingsSteps.text(0.08 * 100.0));
        assertEquals("0", WorldSettingsSteps.text(0.0));
        assertEquals("1000", WorldSettingsSteps.text(1000.0));
    }

    @Test
    void oresRoundTripThroughText() {
        assertEquals("", WorldSettingsSteps.oresText(List.of()));
        assertEquals("iron, minecraft:diamond_ore", WorldSettingsSteps.oresText(List.of("iron", "minecraft:diamond_ore")));
        assertEquals(List.of("iron", "minecraft:diamond_ore"),
                WorldSettingsSteps.ores(" iron,, \"minecraft:diamond_ore\" ; iron "));
        assertEquals(List.of(), WorldSettingsSteps.ores("  , ;"));
        assertEquals(List.of("copper", "gold"), WorldSettingsSteps.ores("copper gold"));
        List<String> list = List.of("copper", "lead");
        assertEquals(list, WorldSettingsSteps.ores(WorldSettingsSteps.oresText(list)));
    }
}
