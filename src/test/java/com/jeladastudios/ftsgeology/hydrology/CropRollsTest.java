// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Other mods' plants with a roll of their own (round 276): the soil's extra chance reckoned from the real roll. */
class CropRollsTest {

    private static final Map<String, Double> EXPECTED = Map.ofEntries(
            Map.entry("farmersdelight:rice", 1.0 / 3),
            Map.entry("farmersdelight:tomatoes", 1.0 / 6),
            Map.entry("farmersdelight:tomatoes_on_rope", 1.0 / 6),
            Map.entry("farmersrespite:small_tea_bush", 1.0 / 20),
            Map.entry("farmersrespite:tea_bush", 1.0 / 12),
            Map.entry("farmersrespite:coffee_stem", 0.5),
            Map.entry("farmersrespite:coffee_stem_middle", 0.5),
            Map.entry("farmersrespite:coffee_stem_double", 0.5),
            Map.entry("farmersrespite:coffee_bush", 0.5),
            Map.entry("farmersrespite:coffee_bush_top", 0.5));

    @Test
    void theTenFixedRolls() {
        assertEquals(EXPECTED.size(), CropRolls.FIXED.size());
        for (Map.Entry<String, Double> e : EXPECTED.entrySet()) {
            Double p = CropRolls.FIXED.get(e.getKey());
            assertNotNull(p, e.getKey());
            assertEquals(e.getValue(), p, 1e-12, e.getKey());
        }
    }

    @Test
    void eachGrowsTheSetTimesAsOften() {
        // p + (1 - p) q = m p, and where that would pass every tick (coffee at m 2 and up), every tick.
        for (Map.Entry<String, Double> e : CropRolls.FIXED.entrySet()) {
            double p = e.getValue();
            for (double m : new double[]{1.5, 2.0, 2.5}) {
                double q = CropRate.extraChance(m, p);
                assertTrue(q >= 0 && q <= 1.0, e.getKey());
                assertEquals(Math.min(m * p, 1.0), p + (1 - p) * q, 1e-12, e.getKey() + " at " + m);
                if (m * p < 1.0) assertTrue(q < 1.0, e.getKey() + " at " + m);
            }
        }
    }

    @Test
    void theTomatoIsNoLongerOverBoosted() {
        // Taken at the game's roll on moist farmland (one in three) a tomato grew 3.5 times as fast at m = 2; at its
        // own roll, one in six, twice.
        double real = 1.0 / 6;
        double wrongQ = CropRate.extraChance(2.0, 1.0 / 3);
        assertEquals(3.5, (real + (1 - real) * wrongQ) / real, 1e-12);
        double q = CropRate.extraChance(2.0, CropRolls.FIXED.get("farmersdelight:tomatoes"));
        assertEquals(2.0, (real + (1 - real) * q) / real, 1e-12);
    }

    @Test
    void theSlowestRollIsTheGamesAtSpeedOne() {
        assertEquals(1.0 / ((int) (25.0F / 1.0F) + 1), CropRolls.SLOWEST, 1e-12);
    }
}
