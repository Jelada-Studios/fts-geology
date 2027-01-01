// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CalderaLightningTest {

    @Test
    void noStrokeBeforeTheColumnStands() {
        for (int i = 0; i < 400; i++) {
            float age = i * 0.37f;
            assertFalse(CalderaLightning.at(age, CalderaLightning.AFTER_BLAST, 4711, 1.2f).struck());
            assertFalse(CalderaLightning.at(age, -3f, 4711, 1.2f).struck());
        }
    }

    @Test
    void theSameMomentGivesTheSameStroke() {
        CalderaLightning.Stroke a = CalderaLightning.at(123.4f, 90f, 99, 1.0f);
        CalderaLightning.Stroke b = CalderaLightning.at(123.4f, 90f, 99, 1.0f);
        assertEquals(a, b);
        // Through one turn of the clock the stroke is one stroke: only the phase moves on.
        CalderaLightning.Stroke c = CalderaLightning.at(123.4f + 0.2f, 90.2f, 99, 1.0f);
        if (c.burst() == a.burst()) {
            assertEquals(a.strength(), c.strength());
            assertEquals(a.x(), c.x());
            assertTrue(c.phase() > a.phase());
        }
    }

    @Test
    void mostTurnsStrikeAndAFewStrikeHard() {
        int struck = 0, strong = 0, turns = 4000;
        for (int burst = 0; burst < turns; burst++) {
            // The middle of each turn of the clock.
            CalderaLightning.Stroke s = CalderaLightning.at((burst + 0.5f) / CalderaLightning.RATE, 100f, 31337, 1.0f);
            assertEquals(burst, s.burst());
            assertTrue(s.phase() >= 0f && s.phase() < 1f);
            if (s.struck()) {
                struck++;
                assertTrue(s.strength() >= CalderaLightning.FAINT && s.strength() <= CalderaLightning.STRONG_LIGHT);
                if (s.strong()) strong++;
            }
        }
        assertTrue(struck > turns * 0.64 && struck < turns * 0.76, "struck " + struck);
        assertTrue(strong > struck * 0.15 && strong < struck * 0.25, "strong " + strong + " of " + struck);
    }

    @Test
    void aStrokeStandsInTheColumn() {
        float top = 1.6f;
        for (int burst = 0; burst < 2000; burst++) {
            CalderaLightning.Stroke s = CalderaLightning.at((burst + 0.1f) / CalderaLightning.RATE, 100f, 7, top);
            assertTrue(s.y() >= 0.4f * top - 1e-4f && s.y() <= 0.9f * top + 1e-4f);
            float reach = 0.5f * (0.4f + top * 0.3f) + 1e-4f;
            assertTrue(Math.abs(s.x()) <= reach && Math.abs(s.z()) <= reach);
        }
        // A column still low: the strokes stand no lower than half a unit's share.
        assertTrue(CalderaLightning.at(50f, 100f, 7, 0.1f).y() >= 0.2f - 1e-4f);
    }
}
