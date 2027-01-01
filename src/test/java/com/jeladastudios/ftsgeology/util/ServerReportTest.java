// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ServerReportTest {

    @Test
    void theReportIsCutIntoWholePartsThatJoinBackToIt() {
        String text = "x".repeat(70_001);
        List<String> parts = ServerReport.split(text, 30_000, 40);
        assertEquals(3, parts.size());
        assertEquals(text, String.join("", parts));
        for (String p : parts) assertTrue(p.length() <= 30_000);
    }

    @Test
    void aPairOfSurrogatesIsNeverCutInTwo() {
        String emoji = new String(Character.toChars(0x1F30B));
        String text = "a".repeat(9) + emoji + "b".repeat(20);
        List<String> parts = ServerReport.split(text, 10, 40);
        assertEquals(text, String.join("", parts));
        for (String p : parts) {
            assertFalse(Character.isHighSurrogate(p.charAt(p.length() - 1)));
            assertFalse(Character.isLowSurrogate(p.charAt(0)));
        }
    }

    @Test
    void noMoreThanTheMostPartsAndNeverNone() {
        assertEquals(2, ServerReport.split("y".repeat(100), 10, 2).size());
        assertEquals(1, ServerReport.split("", 10, 2).size());
    }

    @Test
    void theNewestWholeLinesAreKeptOldestFirstAndAHalfWrittenOneLeftOut(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws java.io.IOException {
        java.nio.file.Files.writeString(dir.resolve("report-2026-11-20.jsonl"), "{\"a\":1}\n{\"a\":2}\n");
        java.nio.file.Files.writeString(dir.resolve("report-2026-11-21.jsonl"), "{\"a\":3}\n{\"a\":4}\n{\"half\":");
        String all = ServerReport.lines(dir, 10_000);
        assertTrue(all.indexOf("{\"a\":1}") < all.indexOf("{\"a\":2}"));
        assertTrue(all.indexOf("{\"a\":2}") < all.indexOf("{\"a\":3}"));
        assertTrue(all.indexOf("{\"a\":3}") < all.indexOf("{\"a\":4}"));
        assertFalse(all.contains("half"));
        // Room for the heading and two lines only: the two newest whole ones.
        String some = ServerReport.lines(dir, 64 + 2 * 8);
        assertTrue(some.contains("{\"a\":3}") && some.contains("{\"a\":4}"));
        assertFalse(some.contains("{\"a\":2}"));
    }

    @Test
    void longMessagesAreClipped() {
        assertEquals("abc...", ServerReport.clip("abcdef", 3));
        assertEquals("ab", ServerReport.clip("ab", 3));
        assertEquals("", ServerReport.clip(null, 3));
    }
}
