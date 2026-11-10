package com.jeladastudios.ftsgeology.eruption;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Food in a hot spring cooks in half a minute of the game's time (round 235). */
class SpringCookingTest {

    @Test
    void halfAMinuteOfGameTime() {
        assertFalse(SpringCooking.cookedBy(1000, 1599));
        assertTrue(SpringCooking.cookedBy(1000, 1600));
    }
}
