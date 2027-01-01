// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.block;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** The setting chance of Roman concrete mix, the ash a light roof carries and the Fortune bonus on pumice from tuff. */
class BuildingMaterialsTest {

    @Test
    void mixSetsInADayOnAverage() {
        double p = BuildingMaterials.cureChance(1.0, 3);
        assertEquals(4096.0 / 72000.0, p, 1e-6);
        assertEquals(0.056889, p, 1e-6);
        // 17.58 random ticks a game day at speed 3: one setting a day on average.
        assertEquals(1.0, p * BuildingMaterials.RANDOM_TICKS_PER_DAY_AT_ONE * 3, 1e-9);
        assertEquals(p / 2, BuildingMaterials.cureChance(2.0, 3), 1e-12);
    }

    @Test
    void mixNeverSetsOutOfWaterWhenOff() {
        assertEquals(0.0, BuildingMaterials.cureChance(0, 3));
        assertEquals(0.0, BuildingMaterials.cureChance(1, 0));
        assertEquals(1.0, BuildingMaterials.cureChance(0.01, 3));
    }

    @Test
    void lightRoofsCarryMoreAsh() {
        assertEquals(8, BuildingMaterials.ashHolds(52, 0.35, false));    // pumice block
        assertEquals(4, BuildingMaterials.ashHolds(52, 0.35, true));
        assertEquals(7, BuildingMaterials.ashHolds(80, 0.6, false));     // tuff bricks
        assertEquals(3, BuildingMaterials.ashHolds(80, 0.6, true));
        assertEquals(6, BuildingMaterials.ashHolds(80, 1, false));       // stone bricks, as before
        assertEquals(4, BuildingMaterials.ashHolds(48, 1, false));       // planks, as before
        assertEquals(4, BuildingMaterials.ashHolds(400, 1, true));       // Roman concrete in the rain
        assertEquals(1, BuildingMaterials.ashHolds(4, 1, true));
    }

    @Test
    void fortuneRaisesThePumiceChanceByHalfALevel() {
        assertEquals(0.04, BuildingMaterials.withFortune(0.04, 0), 1e-12);
        assertEquals(0.06, BuildingMaterials.withFortune(0.04, 1), 1e-12);
        assertEquals(0.08, BuildingMaterials.withFortune(0.04, 2), 1e-12);
        assertEquals(0.10, BuildingMaterials.withFortune(0.04, 3), 1e-12);
        assertEquals(0.0, BuildingMaterials.withFortune(0.0, 3));
        assertEquals(1.0, BuildingMaterials.withFortune(0.9, 3));
    }
}
