// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The flows' slewed clock and the heights between snapshots (round 306, client-smooth 3.2, step 2). */
class LavaClockTest {

    @Test
    void aCorrectionOfTheGameTimeIsTakenUpSlowly() {
        LavaClock c = new LavaClock();
        long t = 1000;
        for (int k = 0; k < 5; k++) c.tick(t++, false);
        double before = c.now(t - 1, 0.99f);
        // The server's time packet moves the game three ticks on at once.
        t += 3;
        c.tick(t, false);
        double after = c.now(t, 0f);
        assertTrue(after - before < 1.2, "clock jumped " + (after - before));
        // Then it runs a little fast, at most a tenth of a tick a tick, until it agrees again.
        double last = after;
        for (int k = 0; k < 40; k++) {
            c.tick(++t, false);
            double now = c.now(t, 0f);
            assertTrue(now - last <= 1.1 + 1e-9 && now - last >= 1.0 - 1e-9, "step " + (now - last));
            last = now;
        }
        assertEquals(0, c.offset(), 1e-9);
    }

    @Test
    void aBigStepOrAPauseIsNotSlewed() {
        LavaClock c = new LavaClock();
        c.tick(100, false);
        c.tick(5000, false);
        assertEquals(0, c.offset(), 1e-9);
        // Paused: the game time stands, the clock with it, and nothing is owed afterwards.
        for (int k = 0; k < 30; k++) c.tick(5000, true);
        c.tick(5001, false);
        assertEquals(0, c.offset(), 1e-9);
    }

    @Test
    void heightsRunStraightThroughThreeSnapshotsAndHoldWhenOneIsLate() {
        short A = LavaContour.ABSENT;
        // Snapshots at 10, 15, 20 with tops 0, 10, 30.
        assertEquals(0, LavaContour.between(8, 10, (short) 0, 15, (short) 10, 20, (short) 30), 1e-9);
        assertEquals(4, LavaContour.between(12, 10, (short) 0, 15, (short) 10, 20, (short) 30), 1e-9);
        assertEquals(10, LavaContour.between(15, 10, (short) 0, 15, (short) 10, 20, (short) 30), 1e-9);
        assertEquals(20, LavaContour.between(17.5, 10, (short) 0, 15, (short) 10, 20, (short) 30), 1e-9);
        // The next is late: the newest is held, not run past.
        assertEquals(30, LavaContour.between(29, 10, (short) 0, 15, (short) 10, 20, (short) 30), 1e-9);
        // A column new in the newest snapshot stands at it at once; new in the middle one, eases from there.
        assertEquals(30, LavaContour.between(12, 10, A, 15, A, 20, (short) 30), 1e-9);
        assertEquals(10, LavaContour.between(12, 10, A, 15, (short) 10, 20, (short) 30), 1e-9);
        // Continuous across a new snapshot: the moment drawn moves on, the values do not jump.
        double before = LavaContour.between(19.999, 10, (short) 0, 15, (short) 10, 20, (short) 30);
        double after = LavaContour.between(19.999, 15, (short) 10, 20, (short) 30, 25, (short) 60);
        assertEquals(before, after, 1e-3);
    }

    @Test
    void aSlowServerDoesNotLetItRunAway() {
        // Ten ticks a second on the server: every forty client ticks its time packet sets the client back by twenty.
        LavaClock c = new LavaClock();
        long t = 1000;
        for (int packet = 0; packet < 100; packet++) {
            for (int k = 0; k < 40; k++) c.tick(++t, false);
            t -= 20;
        }
        assertTrue(Math.abs(c.offset()) <= LavaClock.FURTHEST, "offset " + c.offset());
        // Back to full speed it is even with the game again within a few seconds.
        for (int k = 0; k < 260; k++) c.tick(++t, false);
        assertEquals(0, c.offset(), 1e-9);
    }
}
