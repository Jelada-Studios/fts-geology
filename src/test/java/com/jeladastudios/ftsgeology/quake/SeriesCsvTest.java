// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SeriesCsvTest {

    @Test
    void stepZeroAndEveryWholeStep() {
        assertEquals(7, SeriesCsv.steps(5, 30));
        assertEquals(7, SeriesCsv.steps(5, 34), "the last step is the last whole one before the total");
        assertEquals(2, SeriesCsv.steps(10, 10));
        assertEquals(0, SeriesCsv.steps(0, 10));
    }

    @Test
    void stepsFallDueEveryStepFromTheGroundMoving() {
        long start = 10_000;
        assertEquals(10_000, SeriesCsv.dueAt(start, 5, 0));
        assertEquals(10_000 + 5 * 1200, SeriesCsv.dueAt(start, 5, 1));
        assertEquals(-1, SeriesCsv.due(start, start - 1, 5, 30, 0), "nothing before the ground moves");
        assertEquals(0, SeriesCsv.due(start, start, 5, 30, 0));
        assertEquals(-1, SeriesCsv.due(start, start + 5 * 1200 - 1, 5, 30, 1));
        assertEquals(1, SeriesCsv.due(start, start + 5 * 1200, 5, 30, 1));
        // A server that fell behind: the missed steps one after another.
        assertEquals(2, SeriesCsv.due(start, start + 60 * 1200, 5, 30, 2));
        assertEquals(-1, SeriesCsv.due(start, start + 60 * 1200, 5, 30, 7), "all written");
        assertTrue(SeriesCsv.done(5, 30, 7));
        assertFalse(SeriesCsv.done(5, 30, 6));
    }

    @Test
    void refusesWhatCannotRun() {
        assertNull(SeriesCsv.refuse(5, 30));
        assertEquals("every", SeriesCsv.refuse(0, 30));
        assertEquals("short", SeriesCsv.refuse(10, 5));
        assertEquals("long", SeriesCsv.refuse(10, SeriesCsv.MOST_MINUTES + 1));
        assertEquals("many", SeriesCsv.refuse(1, SeriesCsv.MOST_STEPS));
    }

    @Test
    void aRowFollowsTheHeader() {
        Map<String, Object> row = new HashMap<>();
        row.put("point", "epicentre");
        row.put("series_minute", 15L);
        row.put("aftershock_share", 0.123456);
        row.put("clock_fill", Double.NaN);
        String[] cells = SeriesCsv.line(row).split(",", -1);
        assertEquals(SeriesCsv.COLUMNS.size(), cells.length);
        assertEquals(SeriesCsv.COLUMNS.size(), SeriesCsv.header().split(",").length);
        assertEquals("epicentre", cells[SeriesCsv.COLUMNS.indexOf("point")]);
        assertEquals("15", cells[SeriesCsv.COLUMNS.indexOf("series_minute")]);
        assertEquals("0.1235", cells[SeriesCsv.COLUMNS.indexOf("aftershock_share")]);
        assertEquals("", cells[SeriesCsv.COLUMNS.indexOf("clock_fill")]);
    }

    @Test
    void theFileIsNamedByWorldAndTime() {
        assertEquals("w-series-20261214-090507.csv",
                SeriesCsv.fileName("w", java.time.LocalDateTime.of(2026, 12, 14, 9, 5, 7)));
    }
}
