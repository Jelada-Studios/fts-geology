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
            assertTrue(CalderaScene.ventOpens(CalderaScene.VENTS - 1) < CalderaTimeline.IGNITION_TICK / 20.0);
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
        // Up some hundreds of blocks and down within about a kilometre of where they were thrown: the five to ten
        // kilometres the largest real bombs reach, at ten metres a block.
        assertTrue(highest > 700 && highest < 1_200, "highest " + highest);
        assertTrue(farthest > 500 && farthest < 1_100, "farthest " + farthest);
    }
}
