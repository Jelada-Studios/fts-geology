// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** LavaTouch's job queue: the soonest due comes out first, whatever order the jobs went in. */
class LavaTouchQueueTest {

    @Test
    void aSlowJobAtTheFrontDoesNotHoldBackQuickerOnes() {
        LavaTouch.Queue q = new LavaTouch.Queue(8);
        q.push(1, 10, 900);
        q.push(2, 20, 40);
        q.push(3, 30, 60);
        assertEquals(40, q.due());
        assertEquals(2, q.pos());
        assertEquals(20, q.src());
        q.pop();
        assertEquals(60, q.due());
        assertEquals(3, q.pos());
        q.pop();
        assertEquals(900, q.due());
        assertEquals(1, q.pos());
        assertEquals(10, q.src());
        q.pop();
        assertTrue(q.empty());
    }

    @Test
    void manyJobsComeOutInOrderOfTheirDueTick() {
        int n = 512;
        LavaTouch.Queue q = new LavaTouch.Queue(n);
        long seed = 12345;
        for (int i = 0; i < n; i++) {
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            long d = (seed >>> 40) % 5000;
            q.push(i, d * 7, d);
        }
        assertTrue(q.full());
        long last = Long.MIN_VALUE;
        int out = 0;
        while (!q.empty()) {
            long d = q.due();
            assertTrue(d >= last);
            assertEquals(d * 7, q.src());
            last = d;
            q.pop();
            out++;
        }
        assertEquals(n, out);
    }

    @Test
    void itTakesNewJobsAgainAfterSomeLeft() {
        LavaTouch.Queue q = new LavaTouch.Queue(3);
        q.push(1, 0, 5);
        q.push(2, 0, 3);
        q.push(3, 0, 4);
        q.pop();
        q.push(4, 0, 1);
        assertEquals(4, q.pos());
        q.pop();
        assertEquals(3, q.pos());
        q.pop();
        assertEquals(1, q.pos());
    }
}
