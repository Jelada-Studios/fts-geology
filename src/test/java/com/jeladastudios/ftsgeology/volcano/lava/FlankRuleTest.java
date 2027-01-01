// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import com.jeladastudios.ftsgeology.volcano.VolcanoType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A flank eruption's rules (round 418): how often, on what, how its row and its cone run their course. */
class FlankRuleTest {

    @Test
    void aShieldOftenAStratovolcanoSeldomACalderaNever() {
        assertEquals(0.5, FlankRule.chance(VolcanoType.SHIELD, 0.5), 1e-9);
        assertEquals(0.1, FlankRule.chance(VolcanoType.STRATOVOLCANO, 0.5), 1e-9);
        assertEquals(0.0, FlankRule.chance(VolcanoType.CALDERA, 1.0), 0.0);
        assertEquals(0.0, FlankRule.chance(VolcanoType.FISSURE, 1.0), 0.0);
        assertEquals(0.0, FlankRule.chance(null, 1.0), 0.0);
        for (VolcanoType t : VolcanoType.values()) assertEquals(0.0, FlankRule.chance(t, 0.0), 0.0);
    }

    @Test
    void aSmallShieldHasNoRoomAndALargeOneHas() {
        assertFalse(FlankRule.roomy(VolcanoType.SHIELD, 5, 35));
        assertFalse(FlankRule.roomy(VolcanoType.STRATOVOLCANO, 18, 22));
        assertTrue(FlankRule.roomy(VolcanoType.STRATOVOLCANO, 48, 60));
        assertTrue(FlankRule.roomy(VolcanoType.SHIELD, 24, 120));
        assertFalse(FlankRule.roomy(VolcanoType.CALDERA, 60, 200));
    }

    @Test
    void theRowIsThreeToSixAndUnzipsAndClosesToOne() {
        for (double w : new double[]{44, 80, 160, 400}) {
            for (double r = 0; r <= 1; r += 0.1) {
                int n = FlankRule.vents(w, r);
                assertTrue(n >= 3 && n <= 6);
            }
        }
        int of = 7200;
        for (int n = 3; n <= 6; n++) {
            assertEquals(1, FlankRule.open(n, 0, of));
            assertEquals(n, FlankRule.open(n, 0.2 * of > 60 * n ? (long) (0.2 * of) : 60L * n, of));
            int last = n;
            for (long t = (long) (0.2 * of); t <= of; t += 20) {
                int open = FlankRule.open(n, t, of);
                assertTrue(open <= last && open >= 1);
                last = open;
            }
            assertEquals(1, FlankRule.open(n, of / 2, of));
        }
    }

    @Test
    void theConeGrowsKeepsItsMouthAndItsGap() {
        double full = FlankRule.coneHeight(24);
        assertTrue(full >= 3 && full <= 6);
        assertEquals(0.0, FlankRule.coneNow(full, 0.2), 0.0);
        assertEquals(full, FlankRule.coneNow(full, 1.0), 1e-9);
        assertEquals(0.0, FlankRule.coneAt(0, 0, full, 0), 0.0);
        // Downhill is east: none that way, the lip behind, nothing past the foot.
        assertEquals(0.0, FlankRule.coneAt(5, 0, full, 0), 0.0);
        assertTrue(FlankRule.coneAt(-3, 0, full, 0) > full - 1);
        assertTrue(FlankRule.coneAt(-3, 0, full, 0) > FlankRule.coneAt(-7, 0, full, 0));
        assertTrue(FlankRule.coneAt(-20, 0, full, 0) <= 0);
    }

    @Test
    void theHeightAskedForLiesOnTheFlank() {
        assertEquals(0.5, FlankRule.outAt(VolcanoType.SHIELD, 0.5), 1e-9);
        assertTrue(FlankRule.outAt(VolcanoType.STRATOVOLCANO, 0.5) < 0.5);
        assertEquals(1.0, FlankRule.outAt(VolcanoType.STRATOVOLCANO, 1.0), 1e-9);
        assertEquals(0.5, FlankRule.down(150, 200, 100), 1e-9);
    }

    @Test
    void itAlwaysPoursAFlow() {
        for (long s = 0; s < 200; s++) {
            for (VolcanoType t : new VolcanoType[]{VolcanoType.SHIELD, VolcanoType.STRATOVOLCANO}) {
                EruptionLava.Plan p = FlankRule.plan(t, 24, s * 7919);
                assertTrue(p.pours());
                assertEquals(EruptionLava.Crater.FLOW, p.crater());
                assertTrue(p.minutes() >= 4 && p.minutes() <= 12, "" + p.minutes());
            }
        }
    }
}
