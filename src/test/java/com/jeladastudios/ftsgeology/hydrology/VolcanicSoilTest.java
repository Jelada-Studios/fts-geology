// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Volcanic soil's growth (round 231): twice as fast out of the box, warm ground a quarter more, never past three. */
class VolcanicSoilTest {

    @Test
    void ratesByShareAndWarmth() {
        assertEquals(1.0, VolcanicSoil.multiplier(2.0, 0.0, false), 1e-12);
        assertEquals(2.0, VolcanicSoil.multiplier(2.0, 1.0, false), 1e-12);
        assertEquals(1.5, VolcanicSoil.multiplier(2.0, 0.5, false), 1e-12);
        assertEquals(2.5, VolcanicSoil.multiplier(2.0, 1.0, true), 1e-12);
        // The default 3 on warm ground: 3.75, under the cap of four.
        assertEquals(3.75, VolcanicSoil.multiplier(3.0, 1.0, true), 1e-12);
        // The most is four, whatever is set and however warm.
        assertEquals(VolcanicSoil.MOST, VolcanicSoil.multiplier(4.0, 1.0, true), 1e-12);
    }

    @Test
    void fadesPastTheApron() {
        assertEquals(1.0, VolcanicSoil.fade(-50), 1e-12);
        assertEquals(1.0, VolcanicSoil.fade(0), 1e-12);
        assertEquals(0.5, VolcanicSoil.fade(VolcanicSoil.FADE / 2), 1e-12);
        assertEquals(0.0, VolcanicSoil.fade(VolcanicSoil.FADE * 2), 1e-12);
    }

    @Test
    void theHammerNeverPromisesMore() {
        assertEquals("2.0", VolcanicSoil.times(2.0));
        assertEquals("2.5", VolcanicSoil.times(2.5));
        assertEquals("1.7", VolcanicSoil.times(1.7999));
        assertEquals("3.0", VolcanicSoil.times(3.0));
        assertEquals("1.5", VolcanicSoil.times(1.5));
    }

    @Test
    void extraRollMakesTheRate() {
        // The game's roll p and the extra q together grow a crop m times as often as p alone: p + (1 - p) q = m p.
        for (double p : new double[]{1.0 / 26, 1.0 / 9, 1.0 / 3}) {
            for (double m : new double[]{1.5, 2.0, 2.5}) {
                double q = CropRate.extraChance(m, p);
                assertEquals(m * p, p + (1 - p) * q, 1e-12);
            }
        }
        assertEquals(0.0, CropRate.extraChance(1.0, 0.1), 1e-12);
        assertTrue(CropRate.extraChance(3.0, 0.6) <= 1.0);
    }
}
