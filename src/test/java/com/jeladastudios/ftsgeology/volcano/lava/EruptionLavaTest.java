// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import com.jeladastudios.ftsgeology.volcano.EruptionStyle;
import com.jeladastudios.ftsgeology.volcano.VolcanoType;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What lava a natural eruption pours through the flow model, and a crater's lid. */
class EruptionLavaTest {

    @Test
    void sameSeedSamePlan() {
        long s = EruptionLava.seed(42L, 100, 120, -300, 5000L);
        assertEquals(EruptionLava.plan(VolcanoType.SHIELD, 20, EruptionStyle.HAWAIIAN, s),
                EruptionLava.plan(VolcanoType.SHIELD, 20, EruptionStyle.HAWAIIAN, s));
        assertTrue(s != EruptionLava.seed(42L, 100, 120, -300, 5001L));
    }

    @Test
    void shieldsPourFastAndLong() {
        for (int i = 0; i < 200; i++) {
            EruptionLava.Plan p = EruptionLava.plan(VolcanoType.SHIELD, 22, EruptionStyle.HAWAIIAN, i * 7919L);
            assertTrue(p.pours());
            assertEquals(EruptionLava.Kind.FAST, p.kind());
            assertTrue(p.minutes() >= 6 * 0.8 - 1e-9 && p.minutes() <= 10 * 1.2 + 1e-9, "minutes " + p.minutes());
            assertTrue(p.q() >= 20 * EruptionLava.LOW - 1e-9 && p.q() <= 40 * EruptionLava.HIGH + 1e-9, "q " + p.q());
        }
    }

    @Test
    void smallStratoPoursNormalAndShort() {
        EruptionLava.Plan p = EruptionLava.plan(VolcanoType.STRATOVOLCANO, 10, EruptionStyle.STROMBOLIAN, 99L);
        assertEquals(EruptionLava.Kind.NORMAL, p.kind());
        assertTrue(p.minutes() <= 3 * 1.2 + 1e-9);
    }

    @Test
    void largeStratoAlwaysPushesADome() {
        for (int i = 0; i < 2000; i++) {
            EruptionLava.Plan p = EruptionLava.plan(VolcanoType.STRATOVOLCANO, 26, EruptionStyle.VULCANIAN, i * 104729L + 3);
            assertTrue(p.pours());
            assertEquals(EruptionLava.Kind.SLOW, p.kind());
            assertEquals(EruptionLava.Crater.DOME, p.crater());
            assertTrue(p.q() <= EruptionLava.DOME_Q_HIGH * EruptionLava.HIGH + 1e-9, "q " + p.q());
        }
    }

    @Test
    void everyEruptionPoursAndEachStyleHasItsCraterRule() {
        for (VolcanoType t : VolcanoType.values()) {
            for (EruptionStyle st : EruptionStyle.values()) {
                for (int i = 0; i < 300; i++) {
                    EruptionLava.Plan p = EruptionLava.plan(t, 4 + i % 37, st, i * 7727L + 5);
                    assertTrue(p.pours(), t + " " + st);
                    if (t == VolcanoType.STRATOVOLCANO) {
                        EruptionLava.Crater want = st == EruptionStyle.VULCANIAN ? EruptionLava.Crater.DOME
                                : st == EruptionStyle.STROMBOLIAN ? EruptionLava.Crater.LAKE : EruptionLava.Crater.FLOW;
                        assertEquals(want, p.crater(), st.name());
                    }
                    if (t == VolcanoType.SHIELD || t == VolcanoType.FISSURE) assertEquals(EruptionLava.Crater.FLOW, p.crater());
                }
            }
        }
    }

    @Test
    void calderaFlowsOnTwoInThreeElseADome() {
        int flows = 0;
        for (int i = 0; i < 3000; i++) {
            EruptionLava.Plan p = EruptionLava.plan(VolcanoType.CALDERA, 20, EruptionStyle.VULCANIAN, i * 31L + 7);
            if (p.crater() == EruptionLava.Crater.FLOW) flows++;
            else assertEquals(EruptionLava.Crater.DOME, p.crater());
        }
        assertTrue(flows > 1850 && flows < 2150, "flows " + flows);
    }

    private static int toFill(EruptionLava.Crater mode, double plan, double hold) {
        double held = 0;
        int n = 0;
        while (held < hold && n < 50) {
            held += EruptionLava.craterPour(mode, plan, hold, held);
            n++;
        }
        return n;
    }

    @Test
    void aSmallCraterFillsInOneOrTwoEruptionsALargeInThreeOrFour() {
        for (double hold : new double[] {4e5, 1.2e6, 2.1e6, 3e6}) {
            for (double plan : new double[] {2e4, 9e4, 3e5}) {
                assertTrue(toFill(EruptionLava.Crater.LAKE, plan, hold) <= 2, "lake " + hold);
                assertTrue(toFill(EruptionLava.Crater.FLOW, plan, hold) <= 2, "flow " + hold);
                assertTrue(toFill(EruptionLava.Crater.DOME, plan, hold) <= 3, "dome " + hold);
            }
        }
        for (EruptionLava.Crater mode : EruptionLava.Crater.values()) {
            int n = toFill(mode, 9e4, 5.02e7);
            assertTrue(n == 3 || n == 4, mode + " " + n);
        }
    }

    @Test
    void aDomeIsAClearShareOfItsCrater() {
        assertEquals(EruptionLava.SMALL_DOME * 1.2e6, EruptionLava.craterPour(EruptionLava.Crater.DOME, 5e4, 1.2e6, 0), 1e-3);
        assertEquals(EruptionLava.LARGE_SHARE * 5e7, EruptionLava.craterPour(EruptionLava.Crater.DOME, 9.3e4, 5e7, 0), 1e-3);
    }

    @Test
    void aFullCraterSpillsButDoesNotDrownTheCone() {
        // Full: only what the rim may spill, never less than the plan.
        assertEquals(0.3 * 1.2e6, EruptionLava.craterPour(EruptionLava.Crater.LAKE, 3e4, 1.2e6, 1.2e6), 1e-3);
        assertEquals(EruptionLava.SPILL_MOST, EruptionLava.craterPour(EruptionLava.Crater.DOME, 9e4, 5e7, 5e7), 1e-3);
        assertEquals(2.5e6, EruptionLava.craterPour(EruptionLava.Crater.FLOW, 2.5e6, 1.2e6, 1.3e6), 1e-3);
        assertEquals(0.1 * 1.2e6, EruptionLava.craterPour(EruptionLava.Crater.DOME, 3e4, 1.2e6, 1.2e6), 1e-3);
        // Nearly full: the room that is left and the spill.
        assertEquals(2e5 + 0.3 * 1.2e6, EruptionLava.craterPour(EruptionLava.Crater.LAKE, 3e4, 1.2e6, 1e6), 1e-3);
        // A caldera's floor is not filled in one go, and with no crater the plan stands.
        assertEquals(EruptionLava.POUR_MOST, EruptionLava.craterPour(EruptionLava.Crater.FLOW, 1e6, 1e9, 0), 1e-3);
        assertEquals(700, EruptionLava.craterPour(EruptionLava.Crater.DOME, 700, 0, 0), 1e-9);
        assertEquals(700, EruptionLava.craterPour(null, 700, -1, 0), 1e-9);
    }

    @Test
    void aFlowPoursNoLessThanItsPlan() {
        for (double held = 0; held <= 2.4e6; held += 3e5) {
            assertTrue(EruptionLava.craterPour(EruptionLava.Crater.FLOW, 2.7e5, 1.2e6, held) >= 2.7e5);
        }
    }

    @Test
    void wideCratersOpenMoreVentsForMoreLava() {
        assertEquals(1, EruptionLava.vents(700, 60));
        assertEquals(1, EruptionLava.vents(90, 4900));
        assertEquals(EruptionLava.VENTS_MOST, EruptionLava.vents(5000, 4900));
        assertTrue(EruptionLava.vents(700, 4900) >= 4);
    }

    @Test
    void smallEruptionsCommonLargeRare() {
        double[] q = new double[2001];
        for (int i = 0; i < q.length; i++) q[i] = EruptionLava.plan(VolcanoType.FISSURE, 22, null, i * 31L + 11).q();
        Arrays.sort(q);
        double median = q[q.length / 2], top = q[q.length * 95 / 100];
        // Log-normal: the mean above the median, a long upper tail.
        double mean = Arrays.stream(q).average().orElse(0);
        assertTrue(mean > median, "mean " + mean + " median " + median);
        assertTrue(top > 1.9 * median, "95th " + top + " median " + median);
    }

    @Test
    void magnitudeRaisesTheMiddle() {
        double small = 0, big = 0;
        for (int i = 0; i < 500; i++) {
            small += EruptionLava.plan(VolcanoType.SHIELD, 6, null, i).q();
            big += EruptionLava.plan(VolcanoType.SHIELD, 38, null, i).q();
        }
        assertTrue(big > 1.6 * small);
    }

    @Test
    void lidCrustsWithTimeAndBlowsHarderTheLongerItSat() {
        assertFalse(EruptionLava.crusts(5999, 6000));
        assertTrue(EruptionLava.crusts(6000, 6000));
        assertFalse(EruptionLava.crusts(1_000_000, 0));
        assertEquals(4, EruptionLava.lidBombs(6000, 6000));
        assertEquals(8, EruptionLava.lidBombs(12000, 6000));
        assertEquals(24, EruptionLava.lidBombs(1_000_000, 6000));
        assertTrue(EruptionLava.lidBombs(18000, 6000) > EruptionLava.lidBombs(12000, 6000));
    }

    @Test
    void anEruptionWaitsForAFlowOnlyWhenTheSlotsAreFullOrUnloaded() {
        assertTrue(EruptionLava.waitsFor("busy"));
        assertTrue(EruptionLava.waitsFor("unloaded"));
        assertFalse(EruptionLava.waitsFor("no_ground"));
        assertFalse(EruptionLava.waitsFor(null));
    }

    @Test
    void aLateFlowPoursWhatIsLeftOfItsPlan() {
        assertEquals(2.0, EruptionLava.minutesLeft(2.0, 0), 1e-9);
        assertEquals(1.5, EruptionLava.minutesLeft(2.0, 600), 1e-9);
        // Less than a quarter of a minute left: none.
        assertEquals(0.0, EruptionLava.minutesLeft(2.0, 2200), 1e-9);
        assertEquals(0.0, EruptionLava.minutesLeft(2.0, 5000), 1e-9);
    }

    @Test
    void anEruptionCutShortByTheServerPoursTheRest() {
        EruptionLava.Plan flow = new EruptionLava.Plan(EruptionLava.Kind.NORMAL, 5.0, 3.0);
        assertEquals(2.0, EruptionLava.resumeMinutes(flow, 1200), 1e-9);
        assertEquals(0.0, EruptionLava.resumeMinutes(flow, 3600), 1e-9);
        // A lake is sized by its crater: the whole plan if it was cut short, nothing once it was done.
        EruptionLava.Plan lake = new EruptionLava.Plan(EruptionLava.Kind.NORMAL, 5.0, 3.0, EruptionLava.Crater.LAKE);
        assertEquals(3.0, EruptionLava.resumeMinutes(lake, 1200), 1e-9);
        assertEquals(0.0, EruptionLava.resumeMinutes(lake, 3600), 1e-9);
        assertEquals(0.0, EruptionLava.resumeMinutes(EruptionLava.NONE, 0), 1e-9);
    }

    @Test
    void aLidThrowsBombsByTheServersSetting() {
        assertEquals(8, EruptionLava.bombShare(8, 40, 24));
        assertEquals(0, EruptionLava.bombShare(8, 0, 24));
        assertEquals(4, EruptionLava.bombShare(8, 20, 24));
        assertEquals(1, EruptionLava.bombShare(4, 1, 24));
        assertEquals(24, EruptionLava.bombShare(8, 400, 24));
        assertEquals(0, EruptionLava.bombShare(0, 40, 24));
    }
}
