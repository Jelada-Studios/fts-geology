// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The great eruptions' profiles: the caldera's is CalderaTimeline unchanged, the Plinian one the same shrunk. */
class EruptionProfileTest {

    @Test
    void theCalderaIsTheTimelineItself() {
        EruptionProfile c = EruptionProfile.CALDERA;
        assertEquals(CalderaTimeline.DURATION, c.duration());
        assertEquals(CalderaTimeline.IGNITION_TICK, c.ignition());
        for (double age : new double[]{0, 300, 600, 3_000, 20_000, 35_999}) {
            assertEquals(CalderaTimeline.at(age), c.frame(age));
        }
    }

    @Test
    void thePlinianOneIsShrunkAndShorter() {
        EruptionProfile p = EruptionProfile.PLINIAN;
        assertEquals(14_400, p.duration());
        assertEquals(240, p.ignition());
        // The same share of its clock as the caldera's: its sizes the space's share, its seconds real.
        CalderaTimeline.Frame c = CalderaTimeline.at(6_000), f = p.frame(6_000 * p.time());
        assertEquals(c.umbrella() * p.space(), f.umbrella(), 1e-9);
        assertEquals(c.front() * p.space(), f.front(), 1e-9);
        assertEquals(c.rise() * p.space(), f.rise(), 1e-9);
        assertEquals(c.opacity(), f.opacity(), 1e-9);
        assertEquals(c.blastSeconds() * p.time(), f.blastSeconds(), 1e-9);
        // Over when its own clock runs out.
        assertEquals(0, p.frame(p.duration()).opacity(), 1e-9);
    }

    @Test
    void aCarriedBombFliesTheSameArcShrunk() {
        EruptionProfile p = EruptionProfile.PLINIAN;
        double ignition = CalderaTimeline.IGNITION_TICK / 20.0;
        CalderaScene.Bomb b = new CalderaScene.Bomb(ignition + 10, 120, -80, 40, 90, -25, 0.7);
        CalderaScene.Bomb q = p.carried(b, ignition);
        assertEquals(p.ignitionSeconds() + 10 * p.time(), q.start(), 1e-9);
        assertEquals(b.flight() * Math.sqrt(p.space()), q.flight(), 1e-9);
        double[] down = b.at(b.flight()), shrunk = q.at(q.flight());
        assertEquals(down[0] * p.space(), shrunk[0], 1e-6);
        assertEquals(down[2] * p.space(), shrunk[2], 1e-6);
        double[] half = b.at(b.flight() / 2), halfShrunk = q.at(q.flight() / 2);
        assertEquals(half[1] * p.space(), halfShrunk[1], 1e-6);
    }

    @Test
    void thePlinianBombsLeaveTheMainVentOnly() {
        List<CalderaScene.Bomb> caldera = CalderaScene.bombs(42L, CalderaTimeline.IGNITION_TICK / 20.0, 1, 0, 1);
        List<CalderaScene.Bomb> plinian = CalderaScene.carried(caldera, EruptionProfile.PLINIAN, 42L);
        assertFalse(plinian.isEmpty());
        assertTrue(plinian.size() < caldera.size());
        for (CalderaScene.Bomb b : plinian) {
            assertTrue(Math.hypot(b.x(), b.z()) <= CalderaScene.MAIN_SPREAD * EruptionProfile.PLINIAN.space() + 1e-9);
            assertTrue(b.start() >= EruptionProfile.PLINIAN.ignitionSeconds() - 1e-9);
            assertTrue(b.start() + b.flight() < EruptionProfile.PLINIAN.duration() / 20.0);
        }
    }
}
