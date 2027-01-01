// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CloudRimTest {

    @Test
    void cornersAreLeftOut() {
        assertTrue(CloudRim.keeps(0, 0, 40));
        assertTrue(CloudRim.keeps(40, 0, 40));
        assertTrue(CloudRim.keeps(0, -40, 40));
        assertTrue(CloudRim.keeps(28, 28, 40));
        assertFalse(CloudRim.keeps(29, 29, 40));
        assertFalse(CloudRim.keeps(40, 40, 40));
        assertFalse(CloudRim.keeps(41, 0, 40));
    }

    @Test
    void onlyTheOuterRingThins() {
        assertEquals(1f, CloudRim.alpha(0, 0, 480, 80), 1e-6);
        assertEquals(1f, CloudRim.alpha(400, 0, 480, 80), 1e-6);
        assertEquals(1f, CloudRim.alpha(-240, 320, 480, 80), 1e-6);
        assertEquals(0.5f, CloudRim.alpha(0, 440, 480, 80), 1e-4);
        assertEquals(0.5f, CloudRim.alpha(-264, 352, 480, 80), 1e-4);
        assertEquals(0.25f, CloudRim.alpha(0, -460, 480, 80), 1e-4);
        assertEquals(0f, CloudRim.alpha(480, 0, 480, 80), 1e-6);
        assertEquals(0f, CloudRim.alpha(400, 400, 480, 80), 1e-6);
    }

    @Test
    void thinsEvenlyOutward() {
        float last = 1f;
        for (int d = 380; d <= 500; d += 4) {
            float a = CloudRim.alpha(d * 0.6f, d * 0.8f, 480, 80);
            assertTrue(a <= last + 1e-6f, "at " + d);
            assertTrue(a >= 0f && a <= 1f);
            last = a;
        }
    }
}
