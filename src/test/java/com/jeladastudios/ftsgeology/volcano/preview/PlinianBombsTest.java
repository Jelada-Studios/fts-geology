// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** A Plinian eruption's own bombs (round 241): many, for minutes, from the summit vent. */
class PlinianBombsTest {

    @Test
    void manyAndForMinutes() {
        double ignition = EruptionProfile.PLINIAN.ignitionSeconds();
        List<CalderaScene.Bomb> real = CalderaScene.plinian(7L, ignition, 1, false);
        assertEquals(250 + 300 + 5 * 20, real.size());
        double last = 0;
        int near = 0;
        for (CalderaScene.Bomb b : real) {
            assertTrue(b.start() >= ignition - 1e-9);
            assertEquals(0, b.x(), 1e-12);
            assertEquals(0, b.z(), 1e-12);
            assertTrue(b.size() > 0 && b.size() <= 1);
            last = Math.max(last, b.start() + b.flight());
            // Within the scene, falling a little past the vent's height as summit bombs do.
            assertTrue(b.start() + b.flight() + EruptionProfile.PLINIAN.fallMore() < EruptionProfile.PLINIAN.duration() / 20.0);
            double[] down = b.at(b.flight());
            double range = Math.hypot(down[0], down[2]);
            assertTrue(range >= 119 && range <= 1201, "range " + range);
            if (range < 200) near++;
        }
        // Out over the country, not onto the summit's own flank: few land within two hundred blocks.
        assertTrue(near * 5 < real.size(), near + " of " + real.size() + " within 200 blocks");
        // Still throwing five minutes after the blast.
        assertTrue(last > ignition + 300);
    }

    @Test
    void farForAsLongAsTheColumnStands() {
        double ignition = EruptionProfile.PLINIAN.ignitionSeconds();
        List<CalderaScene.Bomb> real = CalderaScene.plinian(7L, ignition, 1, false);
        // After the opening blast: some land 400 blocks out and more in every minute of the column, to its end.
        int[] farByMinute = new int[6];
        int after = 0, far = 0;
        for (CalderaScene.Bomb b : real) {
            double since = b.start() - ignition;
            if (since < 30) continue;
            after++;
            double[] down = b.at(b.flight());
            if (Math.hypot(down[0], down[2]) < 400) continue;
            far++;
            int minute = (int) Math.min(5, since / 60);
            farByMinute[minute]++;
        }
        assertTrue(far * 10 >= after * 3, far + " of " + after + " far after the opening");
        for (int m = 0; m < 6; m++) assertTrue(farByMinute[m] > 0, "no far bomb in minute " + m);
        // Turned far down, the few far bombs are spread to the column's end, not all in its first volleys.
        double lastFar = 0;
        for (CalderaScene.Bomb b : CalderaScene.plinian(7L, ignition, 0.05, false)) {
            double[] down = b.at(b.flight());
            if (b.start() - ignition > 30 && Math.hypot(down[0], down[2]) >= 400) lastFar = Math.max(lastFar, b.start() - ignition);
        }
        assertTrue(lastFar > 240, "last far bomb at " + lastFar);
    }

    @Test
    void theShowerIsThreeAndAHalfTimesAndTheSameEachTime() {
        double ignition = EruptionProfile.PLINIAN.ignitionSeconds();
        List<CalderaScene.Bomb> a = CalderaScene.plinian(7L, ignition, 1, true), b = CalderaScene.plinian(7L, ignition, 1, true);
        assertEquals(a, b);
        assertEquals(Math.round(250 * 3.5) + Math.round(300 * 3.5) + 5 * Math.round(20 * 3.5), a.size());
        assertTrue(CalderaScene.plinian(7L, ignition, 2, false).size() > 1200);
        assertEquals(0, CalderaScene.plinian(7L, ignition, 0, false).size());
    }
}
