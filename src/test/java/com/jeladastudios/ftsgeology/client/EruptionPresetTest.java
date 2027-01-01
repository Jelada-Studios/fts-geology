// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EruptionPresetTest {

    @Test
    void eachReadySettingAsksMoreOfTheMachineThanTheOneBefore() {
        EruptionPreset[] all = EruptionPreset.values();
        for (int i = 1; i < all.length; i++) {
            assertTrue(all[i].quality.ordinal() > all[i - 1].quality.ordinal());
            assertTrue(all[i].budget > all[i - 1].budget);
            assertTrue(all[i].detail > all[i - 1].detail);
        }
        assertFalse(EruptionPreset.PERFORMANCE.smallClouds);
        assertFalse(EruptionPreset.BALANCED.smallClouds);
        assertTrue(EruptionPreset.QUALITY.smallClouds);
    }

    @Test
    void everyReadySettingShowsTheSignsBeforeAnEruption() {
        for (EruptionPreset p : EruptionPreset.values()) assertTrue(p.precursor, p.name());
    }

    @Test
    void balancedIsWhatANewInstallHas() {
        assertEquals(4, EruptionPreset.BALANCED.budget);
        assertEquals(1.0, EruptionPreset.BALANCED.detail, 1e-9);
    }

    @Test
    void theSlidersPercentStaysInTheSettingsRange() {
        assertEquals(0.25, EruptionPreset.detail(0), 1e-9);
        assertEquals(0.25, EruptionPreset.detail(10), 1e-9);
        assertEquals(1.0, EruptionPreset.detail(100), 1e-9);
        assertEquals(2.0, EruptionPreset.detail(200), 1e-9);
        assertEquals(2.0, EruptionPreset.detail(400), 1e-9);
    }
}
