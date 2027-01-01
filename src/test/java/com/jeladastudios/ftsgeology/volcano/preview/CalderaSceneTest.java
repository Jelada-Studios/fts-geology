// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CalderaSceneTest {

    @Test
    void ventsStandRoundTheRingAndDoNotMove() {
        for (long seed = 0; seed < 20; seed++) {
            for (int i = 0; i < CalderaScene.VENTS; i++) {
                double[] v = CalderaScene.vent(seed, i);
                double r = Math.hypot(v[0], v[1] / 0.7);
                assertTrue(r > 0.74 * CalderaScene.RING && r < 1.16 * CalderaScene.RING, "vent " + i + " at " + r);
                assertArrayEquals(v, CalderaScene.vent(seed, i));
            }
            // The ring vents open after the main blast, all within the two minutes their bursts last.
            for (int i = 0; i < CalderaScene.VENTS; i++) {
                double opens = CalderaScene.ventOpens(seed, i, 1, 0);
                assertTrue(opens >= CalderaScene.firstVentOpens(), "vent " + i + " opens at " + opens);
                assertTrue(opens <= CalderaScene.firstVentOpens() + CalderaScene.UNZIP + 1e-9, "vent " + i + " opens at " + opens);
            }
            assertEquals(CalderaScene.firstVentOpens(), CalderaScene.ventOpens(seed, 0, 1, 0), 1e-9);
        }
    }

    @Test
    void bombsFlyArcsAndLandBack() {
        double ignition = CalderaTimeline.IGNITION_TICK / 20.0;
        List<CalderaScene.Bomb> bombs = CalderaScene.bombs(42, ignition);
        assertTrue(bombs.size() > 120, "bombs: " + bombs.size());
        assertEquals(bombs, CalderaScene.bombs(42, ignition));
        double highest = 0, farthest = 0;
        for (CalderaScene.Bomb b : bombs) {
            assertTrue(b.start() > 0 && b.start() < ignition + 270);
            double[] top = b.at(b.flight() / 2), end = b.at(b.flight());
            assertEquals(0, end[1], 1e-6);
            highest = Math.max(highest, top[1]);
            farthest = Math.max(farthest, Math.hypot(end[0] - b.x(), end[2] - b.z()));
        }
        // Up a kilometre and more, and down as far as two kilometres off.
        assertTrue(highest > 1_200 && highest < 1_800, "highest " + highest);
        assertTrue(farthest > 1_200 && farthest < 2_500, "farthest " + farthest);
    }

    @Test
    void mainBombsLandAKilometreOffAndAFewTwo() {
        assertEquals(700, CalderaScene.reach(0), 1e-9);
        assertEquals(1_300, CalderaScene.reach(0.7), 1e-9);
        assertEquals(1_800, CalderaScene.reach(0.95), 1e-9);
        assertEquals(2_300, CalderaScene.reach(1), 1e-9);
        double ignition = CalderaTimeline.IGNITION_TICK / 20.0;
        int far = 0, kilo = 0, main = 0;
        for (long seed = 0; seed < 10; seed++) {
            for (CalderaScene.Bomb b : CalderaScene.bombs(seed, ignition)) {
                if (b.start() < ignition) continue;
                double[] end = b.at(b.flight());
                double d = Math.hypot(end[0] - b.x(), end[2] - b.z());
                if (d < 500) continue;
                main++;
                if (d > 800) kilo++;
                if (d > 1_700) far++;
            }
        }
        assertTrue(kilo > main * 0.6, kilo + " of " + main + " past 800");
        assertTrue(far > main * 0.03 && far < main * 0.25, far + " of " + main + " past 1700");
    }
}
