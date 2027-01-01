// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.instrument;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The day's record as the volcano page's small charts read it: blanks passed over, the scale kept from collapsing. */
class DayTrendTest {

    private static final float N = Float.NaN;

    @Test
    void blanksArePassedOver() {
        DayTrend t = DayTrend.of(new float[]{N, 3, N, 1, 7, N});
        assertEquals(1f, t.lo());
        assertEquals(7f, t.hi());
        assertEquals(3f, t.first());
        assertEquals(7f, t.last());
        assertEquals(3, t.count());
        assertEquals(4f, t.change());
        assertEquals("rising", t.direction(0.5f));
    }

    @Test
    void anEmptyRecordHasNoScaleAndNoChange() {
        DayTrend t = DayTrend.of(new float[]{N, N, N});
        assertEquals(0, t.count());
        assertTrue(Float.isNaN(t.change()));
        assertEquals("steady", t.direction(0.1f));
        assertNull(t.scale(1f, false));
        assertNull(DayTrend.of(new float[0]).scale(1f, true));
    }

    @Test
    void oneReadingTellsNoDirection() {
        DayTrend t = DayTrend.of(new float[]{N, 420});
        assertTrue(Float.isNaN(t.change()));
        assertEquals("steady", t.direction(20f));
    }

    @Test
    void smallMovesAreSteadyAndFallsAreFalling() {
        assertEquals("steady", DayTrend.of(new float[]{420, 425, 430}).direction(20f));
        assertEquals("falling", DayTrend.of(new float[]{4400, 3000, 900}).direction(20f));
    }

    @Test
    void aQuietReadingIsDrawnFlatInTheMiddle() {
        // A tenth of a microradian of earth tide under a scale at least one microradian tall.
        assertArrayEquals(new float[]{-0.4f, 0.6f}, DayTrend.of(new float[]{0.05f, 0.15f, 0.1f}).scale(1f, false), 1e-6f);
        // Wide enough already: the record's own.
        assertArrayEquals(new float[]{10f, 90f}, DayTrend.of(new float[]{10, 90}).scale(1f, false), 1e-6f);
    }

    @Test
    void aGasScaleStartsAtNought() {
        assertArrayEquals(new float[]{0f, 4420f}, DayTrend.of(new float[]{420, 4420}).scale(40f, true), 1e-3f);
        // No SO2 all day: nought to the least span, the line along the bottom.
        assertArrayEquals(new float[]{0f, 1f}, DayTrend.of(new float[]{0, 0, 0}).scale(1f, true), 1e-6f);
    }

    @Test
    void changeTextIsShortAndNeverMinusZero() {
        assertEquals("+0.4", DayTrend.changeText("%+.1f", 0.4f));
        assertEquals("0.0", DayTrend.changeText("%+.1f", -0.01f));
        assertEquals("0", DayTrend.changeText("%+.0f", -0.2f));
        assertEquals("+467", DayTrend.changeText("%+.1f", 467.3f));
        assertEquals("-2979", DayTrend.changeText("%+.0f", -2979f));
    }
}
