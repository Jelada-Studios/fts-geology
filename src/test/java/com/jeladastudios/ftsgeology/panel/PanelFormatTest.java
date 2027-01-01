// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.panel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** How the live panel writes its numbers. */
class PanelFormatTest {

    private static final String TIMES = String.valueOf((char) 0xD7);

    @Test
    void fixedUsesAPointAndADashForUnknown() {
        assertEquals("3.14", PanelFormat.fixed(Math.PI, 2));
        assertEquals("1234", PanelFormat.fixed(1234.4, 0));
        assertEquals("-", PanelFormat.fixed(Double.NaN, 2));
        assertEquals("-", PanelFormat.fixed(Double.POSITIVE_INFINITY, 2));
    }

    @Test
    void fixedNeverWritesMinusZero() {
        assertEquals("0.00", PanelFormat.fixed(-0.001, 2));
        assertEquals("0", PanelFormat.fixed(-0.2, 0));
        assertEquals("-0.01", PanelFormat.fixed(-0.01, 2));
    }

    @Test
    void signedPutsAPlusOnTermsAboveZero() {
        assertEquals("+0.41", PanelFormat.signed(0.406, 2));
        assertEquals("-0.30", PanelFormat.signed(-0.3, 2));
        assertEquals("0.00", PanelFormat.signed(0.0, 2));
        assertEquals("0.00", PanelFormat.signed(-0.0001, 2));
        assertEquals("-", PanelFormat.signed(Double.NaN, 2));
    }

    @Test
    void scientificWritesThePowerRaised() {
        String nineteen = String.valueOf((char) 0xB9) + (char) 0x2079;
        assertEquals("4.0" + TIMES + "10" + nineteen, PanelFormat.scientific(4.03e19, 1));
        // Rounding up to ten carries into the power.
        assertEquals("1.0" + TIMES + "10" + (char) 0xB2 + (char) 0x2070, PanelFormat.scientific(9.97e19, 1));
        assertEquals("2.5" + TIMES + "10" + (char) 0x207B + (char) 0xB3, PanelFormat.scientific(0.0025, 1));
    }

    @Test
    void scientificWritesOrdinaryNumbersPlainly() {
        assertEquals("12.5", PanelFormat.scientific(12.5, 1));
        assertEquals("0.0", PanelFormat.scientific(0.0, 1));
        assertEquals("-", PanelFormat.scientific(Double.NaN, 1));
    }

    @Test
    void superscriptDigits() {
        assertEquals(String.valueOf((char) 0x2070), PanelFormat.superscript(0));
        assertEquals("" + (char) 0xB9 + (char) 0x2074 + (char) 0x2075, PanelFormat.superscript(145));
    }
}
