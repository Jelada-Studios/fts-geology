// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** The arrival field worked out on the server for the client's edge (round 306, client-smooth 2.1 and 2.4). */
class LavaArrivalsTest {

    /** A straight front over flat ground, one block every {@code pace} ticks along x, eight blocks wide. */
    private static Map<Long, Long> run(LavaArrivals a, int pace, long until, Map<Long, Long> ring) {
        Map<Long, Long> live = new HashMap<>();
        for (long tick = 0; tick <= until; tick += 5) {
            a.begin(tick, 5);
            int front = (int) (tick / pace);
            for (int x = 0; x <= front; x++) {
                for (int z = 0; z < 8; z++) {
                    long liveTick = (long) x * pace;
                    live.put(LavaArrivals.key(x, z), a.live(x, z, liveTick, true));
                }
            }
            ring.clear();
            a.ring((x, z) -> x >= 0 && z >= 0 && z < 8, (x, z, at) -> ring.put(LavaArrivals.key(x, z), at));
        }
        return live;
    }

    @Test
    void aSteadyFrontGetsArrivalsAPaceApartAndAhead() {
        LavaArrivals a = new LavaArrivals();
        Map<Long, Long> ring = new HashMap<>();
        Map<Long, Long> live = run(a, 40, 800, ring);
        // Every block a pace on from the last, once the pace is measured.
        for (int x = 3; x < 20; x++) {
            long d = live.get(LavaArrivals.key(x, 4)) - live.get(LavaArrivals.key(x - 1, 4));
            assertEquals(40, d, 1, "step at " + x);
        }
        // The edge reaches a column's centre when its cell holds lava, and its block waits for the far side and lobes.
        long at = live.get(LavaArrivals.key(10, 4));
        assertEquals(10 * 40, at);
        assertEquals(at + Math.round((0.5 + LavaArrivals.LOBE) * 40), a.showAt(10, 4));
        assertEquals(Long.MAX_VALUE, a.showAt(30, 4));
        assertEquals(40, a.pace(), 4);
        assertEquals(Math.round(LavaArrivals.LOBE * a.pace()), a.lobe());
        // The ring: two columns ahead, foretold at the front's pace, never before the next snapshot can say.
        assertEquals(16, ring.size());
        long r1 = ring.get(LavaArrivals.key(21, 4)), r2 = ring.get(LavaArrivals.key(22, 4));
        assertTrue(r1 >= 800 + 5 + 2, "first ring " + r1);
        assertTrue(r2 >= r1 + 39, "second ring " + r2 + " after " + r1);
        assertTrue(a.fronts() > 0);
    }

    /**
     * The driver is asked once a snapshot whether a ring column is open, though the rings of neighbouring front cells
     * overlap (round 340); what is foretold is what a fresh look at every column gives: the arrivals of a wide front
     * whose ring has a shut column in it.
     */
    @Test
    void aRingColumnIsAskedOnceASnapshot() {
        LavaArrivals a = new LavaArrivals();
        Map<Long, Integer> asked = new HashMap<>();
        Map<Long, Long> ring = new HashMap<>();
        a.begin(0, 5);
        for (int x = 0; x <= 3; x++) {
            for (int z = 0; z < 8; z++) a.live(x, z, x * 10L, true);
        }
        a.ring((x, z) -> {
            asked.merge(LavaArrivals.key(x, z), 1, Integer::sum);
            return !(x == 4 && z == 3);
        }, (x, z, at) -> ring.put(LavaArrivals.key(x, z), at));
        assertFalse(asked.isEmpty());
        for (Map.Entry<Long, Integer> e : asked.entrySet()) assertEquals(1, e.getValue(), "asked twice: " + e.getKey());
        assertFalse(ring.containsKey(LavaArrivals.key(4, 3)), "a shut column is not foretold");
        assertTrue(ring.containsKey(LavaArrivals.key(4, 4)));
        assertTrue(ring.containsKey(LavaArrivals.key(5, 3)), "a column behind a shut one still is");
        // Asked again at the next snapshot.
        a.begin(5, 5);
        for (int x = 0; x <= 3; x++) {
            for (int z = 0; z < 8; z++) a.live(x, z, x * 10L, true);
        }
        int before = asked.size();
        a.ring((x, z) -> {
            asked.merge(LavaArrivals.key(x, z), 1, Integer::sum);
            return true;
        }, (x, z, at) -> { });
        assertEquals(before, asked.size());
        for (int v : asked.values()) assertEquals(2, v);
    }

    @Test
    void aSleepingFrontForetellsNothing() {
        LavaArrivals a = new LavaArrivals();
        a.begin(0, 5);
        a.live(0, 0, 0, false);
        a.live(1, 0, 0, false);
        Map<Long, Long> ring = new HashMap<>();
        a.ring((x, z) -> true, (x, z, at) -> ring.put(LavaArrivals.key(x, z), at));
        assertTrue(ring.isEmpty());
        // Awake again, it does.
        a.begin(5, 5);
        a.live(0, 0, 0, true);
        a.live(1, 0, 0, false);
        a.ring((x, z) -> true, (x, z, at) -> ring.put(LavaArrivals.key(x, z), at));
        assertFalse(ring.isEmpty());
    }

    @Test
    void aLateColumnIsNeverSetBeforeTheSnapshotWhenItsForetoldArrivalWasStillToCome() {
        LavaArrivals a = new LavaArrivals();
        Map<Long, Long> ring = new HashMap<>();
        a.begin(0, 5);
        a.live(0, 0, 0, true);
        a.ring((x, z) -> z == 0, (x, z, at) -> ring.put(LavaArrivals.key(x, z), at));
        long told = ring.get(LavaArrivals.key(1, 0));
        assertTrue(told >= 7);
        // It goes live at once, far ahead of the pace: its arrival is not put in the past.
        a.begin(5, 5);
        a.live(0, 0, 0, true);
        long got = a.live(1, 0, 1, true);
        assertTrue(got >= 5 && got <= told, "arrival " + got + ", foretold " + told);
        // Columns that are no longer live are let go.
        a.ring((x, z) -> z == 0, (x, z, at) -> { });
        a.begin(10, 5);
        a.live(1, 0, 1, true);
        a.ring((x, z) -> z == 0, (x, z, at) -> { });
        assertEquals(1, a.liveColumns());
    }

    @Test
    void aHeldRingIsNotToldAgainEverySnapshot() {
        // A front that stays put but awake: its ring is held, and the held arrival steps only every STEP ticks.
        LavaArrivals a = new LavaArrivals();
        Map<Long, Long> ring = new HashMap<>();
        int changes = 0;
        long last = -1;
        for (long tick = 0; tick <= 200; tick += 5) {
            a.begin(tick, 5);
            a.live(0, 0, 0, true);
            ring.clear();
            a.ring((x, z) -> x == 1 && z == 0, (x, z, at) -> ring.put(LavaArrivals.key(x, z), at));
            long r = ring.get(LavaArrivals.key(1, 0));
            assertTrue(r >= tick + 7, "held ring " + r + " at " + tick);
            if (r != last) changes++;
            last = r;
        }
        assertTrue(changes <= 200 / LavaArrivals.STEP + 3, changes + " changes");
    }

    @Test
    void speedClassesStepOnALogScale() {
        // Class k is 2^(k - 8) blocks a second.
        assertEquals(8, LavaField.speedClass(1.0));
        assertEquals(9, LavaField.speedClass(2.0));
        assertEquals(1, LavaField.speedClass(1.0 / 128.0));
        assertEquals(1, LavaField.speedClass(1.0 / 400.0));
        assertEquals(0, LavaField.speedClass(0.0001));
        assertEquals(0, LavaField.speedClass(Double.NaN));
        assertEquals(15, LavaField.speedClass(1e6));
    }
}
