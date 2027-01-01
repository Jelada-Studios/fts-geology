// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the mod's own thaw of a volcanic winter may take (WinterThaw): only what the winter laid. */
class WinterThawTest {

    @Test
    void whereItIsColdNothingIsTaken() {
        // Cold enough for snow by the place's climate and what is left of the winter: the snow belongs there.
        for (int y = -60; y <= 400; y += 20) {
            assertFalse(WinterThaw.winters(true, y, 250));
            assertFalse(WinterThaw.winters(true, y, Integer.MIN_VALUE));
        }
    }

    @Test
    void theLandsOwnSnowOverItsSummerLineIsNeverTaken() {
        // A mountain belt is warm to the game without the seasons kept, yet its snow and its glaciers lie there by the
        // mod's own line: at the line and over it nothing is the winter's, nor in the few blocks just under it.
        int line = 250;
        for (int y = line - WinterThaw.UNDER_LINE; y <= line + 150; y++) assertFalse(WinterThaw.winters(false, y, line), "taken at " + y);
        assertTrue(WinterThaw.winters(false, line - WinterThaw.UNDER_LINE - 1, line));
        assertTrue(WinterThaw.winters(false, 70, line));
    }

    @Test
    void withNoLineToTellTheGamesOwnColdDecides() {
        // Not the mod's world: snow lies only where the game finds it cold enough, so warm ground's snow is the winter's.
        assertTrue(WinterThaw.winters(false, 70, Integer.MIN_VALUE));
        assertTrue(WinterThaw.winters(false, 300, Integer.MIN_VALUE));
    }
}
