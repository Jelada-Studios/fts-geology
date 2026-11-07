package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CalderaAftermathTest {

    @Test
    void eachPartReachesAsFarAsItDidLive() {
        int all = CalderaAftermath.SHOCK | CalderaAftermath.CURRENT | CalderaAftermath.COLLAPSE | CalderaAftermath.ASH;
        assertEquals(all, CalderaAftermath.parts(0, 0, 8, 8), "at the vent");
        // Two kilometres east: past the ring, inside the wave, the current and the ash.
        int east = CalderaAftermath.parts(125, 0, 8, 8);
        assertEquals(CalderaAftermath.SHOCK | CalderaAftermath.CURRENT | CalderaAftermath.ASH, east);
        // Four kilometres north: the current's ellipse is narrow that way, the wave is spent, the ash still falls.
        assertEquals(CalderaAftermath.ASH, CalderaAftermath.parts(0, -250, 8, 8));
        // Six kilometres off: nothing.
        assertEquals(0, CalderaAftermath.parts(375, 0, 8, 8));
    }
}
