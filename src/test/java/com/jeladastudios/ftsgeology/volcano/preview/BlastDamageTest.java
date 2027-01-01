// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BlastDamageTest {

    private static final BlastDamage CALDERA = new BlastDamage(BlastDamage.CALDERA_FELL, BlastDamage.CALDERA_STRIP,
            BlastDamage.CALDERA_REACH);

    @Test
    void theCurveGoesThroughItsThreeDistancesAndOnlyFalls() {
        assertEquals(5, CALDERA.psi(900), 1e-9);
        assertEquals(2, CALDERA.psi(1_600), 1e-9);
        assertEquals(1, CALDERA.psi(2_499.999), 1e-3);
        assertEquals(0, CALDERA.psi(2_500), 0);
        assertEquals(BlastDamage.MOST, CALDERA.psi(0), 0);
        assertEquals(10, CALDERA.psi(450), 1e-9);
        for (EruptionProfile p : new EruptionProfile[]{EruptionProfile.CALDERA, EruptionProfile.PLINIAN}) {
            BlastDamage d = new BlastDamage(p.shockFell(), p.shockStrip(), p.shockReach());
            double was = Double.MAX_VALUE;
            for (double r = 0; r < 3_000; r += 5) {
                double psi = d.psi(r);
                assertTrue(psi <= was && Double.isFinite(psi), "at " + r);
                was = psi;
            }
        }
    }

    @Test
    void anEruptionWithoutAWaveHasNone() {
        assertEquals(0, new BlastDamage(0, 0, 0).psi(0), 0);
        assertEquals(0, new BlastDamage(0, 0, 0).psi(100), 0);
    }

    @Test
    void theBeltsAreWhatTheyShouldBe() {
        double inner = CALDERA.psi(500), middle = CALDERA.psi(1_250), outer = CALDERA.psi(2_100);
        // Seven trees in eight down inside, none to speak of further out.
        assertEquals(0.875, BlastDamage.treesDown(inner), 0.02);
        assertTrue(BlastDamage.treesDown(middle) < 0.1);
        assertTrue(BlastDamage.treesDown(outer) < 0.002);
        // Leaves: nearly all, about half, a few, none.
        assertTrue(BlastDamage.leavesOff(inner) > 0.9);
        assertEquals(0.5, BlastDamage.leavesOff(middle), 0.12);
        assertTrue(BlastDamage.leavesOff(outer) > 0.005 && BlastDamage.leavesOff(outer) < 0.1);
        assertEquals(0, BlastDamage.leavesOff(CALDERA.psi(2_499)), 0.001);
        assertTrue(BlastDamage.plantsOff(middle) > 0.95);
        assertTrue(BlastDamage.turfTorn(inner) > 0.7 && BlastDamage.turfTorn(middle) < 0.1);
        assertEquals(0, BlastDamage.fittingsBroken(CALDERA.psi(1_700)), 0);
    }

    @Test
    void aBodyIsHurtLessTheFartherAndNotAtTheEnd() {
        assertEquals(30, BlastDamage.blow(CALDERA.psi(10)), 1e-9);
        assertTrue(BlastDamage.blow(CALDERA.psi(900)) > 4 && BlastDamage.blow(CALDERA.psi(900)) < 10);
        assertTrue(BlastDamage.blow(CALDERA.psi(2_400)) < 1);
        assertEquals(0, BlastDamage.blow(CALDERA.psi(2_600)), 0);
        assertEquals(0, BlastDamage.shove(CALDERA.psi(2_600)), 0);
        assertTrue(BlastDamage.shove(30) < 2);
    }

    @Test
    void aPlacesLotsAreItsOwnAndFallEvenly() {
        assertEquals(BlastDamage.lot(5, 60, -7, 1), BlastDamage.lot(5, 60, -7, 1), 0);
        assertNotEquals(BlastDamage.lot(5, 60, -7, 1), BlastDamage.lot(5, 60, -7, 2));
        int n = 0;
        int[] lots = new int[10], patches = new int[10];
        for (int x = -60; x < 60; x++) {
            for (int z = -60; z < 60; z++) {
                for (int y = 60; y < 70; y++) {
                    lots[(int) (10 * BlastDamage.lot(x, y, z, 3))]++;
                    patches[(int) (10 * BlastDamage.patchy(x, y, z, 3, 3))]++;
                    n++;
                }
            }
        }
        for (int k = 0; k < 10; k++) {
            assertEquals(0.1, lots[k] / (double) n, 0.005);
            assertEquals(0.1, patches[k] / (double) n, 0.01);
        }
    }

    @Test
    void theWaveIsThroughItsLandInHalfAMinute() {
        assertTrue(CalderaTimeline.waveReaches(BlastDamage.CALDERA_REACH) < 30);
    }
}
