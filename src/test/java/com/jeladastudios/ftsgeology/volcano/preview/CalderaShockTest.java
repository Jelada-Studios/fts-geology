package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CalderaShockTest {

    @Test
    void zonesNestAndTheWaveFadesOutward() {
        assertTrue(CalderaShock.FELL < CalderaShock.STRIP && CalderaShock.STRIP < CalderaShock.REACH);
        assertEquals(1, CalderaShock.strength(0), 1e-9);
        assertEquals(0, CalderaShock.strength(CalderaShock.REACH), 1e-9);
        assertEquals(0, CalderaShock.strength(CalderaShock.REACH * 2), 1e-9);
        assertTrue(CalderaShock.strength(CalderaShock.FELL) > CalderaShock.strength(CalderaShock.STRIP));
        // The wave reaches the edge of its damage within a couple of minutes of the blast.
        assertTrue(CalderaShock.REACH / CalderaTimeline.WAVE_BLOCKS_PER_SECOND < 120);
    }
}
