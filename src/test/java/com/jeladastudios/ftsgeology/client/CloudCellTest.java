// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CloudCellTest {

    @Test
    void cellsAreNearVanillaThickness() {
        assertEquals(4f, CloudCell.thickness(0f, 0f, 0f), 1e-6);
        assertTrue(CloudCell.thickness(1f, 0f, 0f) <= 8f);
        assertTrue(CloudCell.thickness(1.5f, 0.8f, 0f) <= 10f);
        assertTrue(CloudCell.thickness(3f, 0.8f, 1f) <= 40f);
        assertTrue(CloudCell.thickness(1f, 0.8f, 1f) > CloudCell.thickness(1f, 0.8f, 0f));
    }

    @Test
    void onlyThePatchRimIsThinned() {
        assertEquals(1f, CloudCell.edgeAlpha(4), 1e-6);
        assertTrue(CloudCell.edgeAlpha(1) < CloudCell.edgeAlpha(2));
        assertTrue(CloudCell.edgeAlpha(2) < CloudCell.edgeAlpha(3));
        assertTrue(CloudCell.edgeAlpha(3) < 1f);
        assertTrue(CloudCell.edgeAlpha(1) >= 0.5f);
    }
}
