// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Round 378 (plan item 359-4): a crater a flow filled keeps its lid's lake on record, through a restart. */
class CraterBookTest {

    @Test
    void aSolidBrimFullCraterOfAKnownVolcanoBlows() {
        // Seed 12345's crater: radius about 6, the vent at its middle, the lake set to basalt to its brim: all lid, all
        // flat, no pit left, nothing molten, no flow live there. In the volcano's crater: it blows.
        boolean known = LidRule.insideCrater(1, -2, 6 + 2);
        assertTrue(LidRule.blows(49, 49, 49, 0, false, LidRule.lakeUnder(false, false, known, false)));
    }

    @Test
    void aFlatBasaltSheetFarFromAnyVolcanoDoesNot() {
        CraterBook book = new CraterBook();
        book.add(8426, 1951, 10, 469, 476);
        // 140 blocks off the crater, no core or planned crater there: no lake under the sheet.
        boolean known = LidRule.insideCrater(8298 - 8426, 1884 - 1951, 6 + 2);
        boolean recorded = book.holds(8298, 1884, 383);
        assertFalse(known);
        assertFalse(recorded);
        assertFalse(LidRule.blows(49, 49, 49, 0, false, LidRule.lakeUnder(false, false, known, recorded)));
    }

    @Test
    void aRecordedCraterLakeBlowsAfterARestart() {
        CraterBook book = new CraterBook();
        book.add(8426, 1951, 10, 469, 476);
        CompoundTag saved = book.save(new CompoundTag());
        CraterBook again = CraterBook.load(saved);
        assertEquals(1, again.size());
        // The lake set to its brim (476) or a little over it: on record.
        boolean recorded = again.holds(8426, 1951, 476);
        assertTrue(recorded);
        assertTrue(again.holds(8430, 1955, 479));
        assertTrue(LidRule.blows(49, 49, 49, 0, false, LidRule.lakeUnder(false, false, false, recorded)));
        // Off the crater, or far over its spill level (a flow on its outer rim, a build on top): not.
        assertFalse(again.holds(8440, 1951, 476));
        assertFalse(again.holds(8426, 1951, 480));
        assertFalse(again.holds(8426, 1951, 467));
    }

    @Test
    void theBookStaysSmall() {
        CraterBook book = new CraterBook();
        book.add(0, 0, 10, 60, 70);
        // The same crater poured into again: one entry.
        book.add(3, 2, 10, 60, 71);
        assertEquals(1, book.size());
        for (int i = 0; i < CraterBook.MOST + 20; i++) book.add(i * 100, 5000, 8, 60, 70);
        assertEquals(CraterBook.MOST, book.size());
    }
}
