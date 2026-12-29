package com.jeladastudios.ftsgeology.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TestSettingsTest {

    @Test
    void anOldDefaultIsReplacedAndAHandSetValueKept() {
        assertEquals(0.08, TestSettings.settled(0.0, 0.0, 0.08));
        assertEquals(30.0, TestSettings.settled(3.0, 3.0, 30.0));
        // Set by hand to something else: left alone.
        assertEquals(0.2, TestSettings.settled(0.2, 0.0, 0.08));
        assertEquals(10.0, TestSettings.settled(10.0, 3.0, 30.0));
    }
}
