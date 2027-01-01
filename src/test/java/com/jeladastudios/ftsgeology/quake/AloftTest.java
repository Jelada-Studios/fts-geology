// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AloftTest {

    @Test
    void flyingOrGlidingIsAloft() {
        assertTrue(Aloft.aloft(true, false, false));
        assertTrue(Aloft.aloft(false, true, false));
        assertTrue(Aloft.aloft(true, true, false));
    }

    @Test
    void anythingElseIsShaken() {
        // Walking, jumping, falling, riding: neither flag is set.
        assertFalse(Aloft.aloft(false, false, false));
    }

    @Test
    void spectatorsAreAloft() {
        // A spectator is always flying (vanilla sets it); aloft even without the flag.
        assertTrue(Aloft.aloft(true, false, true));
        assertTrue(Aloft.aloft(false, false, true));
    }

    @Test
    void noPlayerIsNotAloft() {
        assertFalse(Aloft.of(null));
    }
}
