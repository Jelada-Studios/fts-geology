// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.eruption;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The block geysers' clocks under Yellowstone's unrest (round 230): faster, without a jump. */
class GeyserClockUnrestTest {

    private static final GeyserClock.Window W = new GeyserClock.Window(10_000, 58_000, 7875, 9055, 4.07f);

    private static long key(int x, int z) {
        // As BlockPos.asLong: x in the top 26 bits, z in the next 26, y in the low 12.
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | 64;
    }

    @AfterEach
    void clear() {
        GeyserClock.window(null);
    }

    @Test
    void noLeadBeforeTheWindowOrFarOff() {
        long onIt = key(7875, 9055), farOff = key(7875 + 4000, 9055);
        assertEquals(9_000, GeyserClock.clock(onIt, 9_000, W));
        assertEquals(30_000, GeyserClock.clock(farOff, 30_000, W));
        assertEquals(30_000, GeyserClock.clock(onIt, 30_000, null));
        assertEquals(0.0, GeyserClock.share(4000, 0, 4.07), 1e-9);
        assertEquals(1.0, GeyserClock.share(0, 0, 4.07), 1e-9);
        // A basin 880 blocks along the caldera's long axis, laid out as ReliefYellowstone.world lays it: all of it.
        double c = Math.cos(4.07), s = Math.sin(4.07), u = -880, v = -60;
        assertEquals(1.0, GeyserClock.share(u * c + v * s, -u * s + v * c, 4.07), 1e-9);
        // The same distance across the short axis is off the caldera.
        assertTrue(GeyserClock.share(1100 * s, 1100 * c, 4.07) < 0.5);
    }

    @Test
    void runsFasterAndFasterWithoutAJump() {
        long onIt = key(7875, 9055);
        long last = GeyserClock.clock(onIt, W.from() - 1, W);
        for (long t = W.from(); t <= W.end() + 2_000; t++) {
            long now = GeyserClock.clock(onIt, t, W);
            long step = now - last;
            // Never back, never more than the end's rate (and a tick of rounding).
            assertTrue(step >= 0 && step <= (long) Math.ceil(GeyserClock.UNREST_RATE) + 1, "step " + step + " at " + t);
            last = now;
        }
        // At the end it has gained half the window times the extra rate, and keeps that after.
        long length = W.end() - W.from();
        long lead = GeyserClock.clock(onIt, W.end(), W) - W.end();
        assertEquals((GeyserClock.UNREST_RATE - 1) * length / 2.0, lead, 2.0);
        assertEquals(lead, GeyserClock.clock(onIt, W.end() + 50_000, W) - (W.end() + 50_000));
    }

    @Test
    void cyclesComeOftenerNearTheEnd() {
        int cls = GeyserClass.SMALL;
        long from = W.end() - (W.end() - W.from()) / 4;
        // Water phases started in the window's last quarter by twenty geysers on the caldera, with and without it.
        int with = 0, without = 0;
        for (int i = 0; i < 20; i++) {
            long k = key(7875 + 37 * i, 9055 - 23 * i);
            GeyserClock.window(W);
            with += starts(k, cls, from, W.end() - GeyserClock.FINALE);
            GeyserClock.window(null);
            without += starts(k, cls, from, W.end() - GeyserClock.FINALE);
        }
        assertTrue(with > 1.6 * without, with + " vs " + without);
    }

    @Test
    void theLastTwoMinutesPlayWithoutAStopOnTheCalderaOnly() {
        long onIt = key(7875, 9055), farOff = key(7875 + 4000, 9055);
        GeyserClock.window(W);
        for (long t = W.end() - GeyserClock.FINALE; t < W.end(); t++) {
            assertEquals(GeyserClock.WATER, GeyserClock.at(onIt, GeyserClass.SMALL, t)[0], "at " + t);
            assertEquals(GeyserClock.WATER, GeyserClock.at(onIt, GeyserClass.MEDIUM, t)[0], "at " + t);
        }
        assertEquals(GeyserClock.FINALE, GeyserClock.finaleLeft(W, 7875.5, 9055.5, W.end() - GeyserClock.FINALE));
        assertEquals(1, GeyserClock.finaleLeft(W, 7875.5, 9055.5, W.end() - 1));
        assertEquals(-1, GeyserClock.finaleLeft(W, 7875.5, 9055.5, W.end() - GeyserClock.FINALE - 1));
        assertEquals(-1, GeyserClock.finaleLeft(W, 7875.5, 9055.5, W.end()));
        assertEquals(-1, GeyserClock.finaleLeft(W, 7875.5 + 4000, 9055.5, W.end() - 100));
        assertEquals(-1, GeyserClock.finaleLeft(null, 7875.5, 9055.5, W.end() - 100));
        // Off the caldera the clock runs on as it did.
        boolean quietSeen = false;
        for (long t = W.end() - GeyserClock.FINALE; t < W.end(); t++) {
            quietSeen |= GeyserClock.at(farOff, GeyserClass.SMALL, t)[0] != GeyserClock.WATER;
        }
        assertTrue(quietSeen);
        // A window shorter than two minutes plays from its start.
        GeyserClock.Window shortOne = new GeyserClock.Window(100_000, 101_000, 7875, 9055, 4.07f);
        assertEquals(-1, GeyserClock.finaleLeft(shortOne, 7875.5, 9055.5, 99_999));
        assertEquals(1_000, GeyserClock.finaleLeft(shortOne, 7875.5, 9055.5, 100_000));
    }

    @Test
    void theRateIsTheClocksOwn() {
        long onIt = key(7875, 9055), farOff = key(7875 + 4000, 9055);
        assertEquals(1.0, GeyserClock.rate(onIt, 9_000, W), 1e-9);
        assertEquals(1.0, GeyserClock.rate(onIt, W.end() + 5, W), 1e-9);
        assertEquals(1.0, GeyserClock.rate(onIt, 30_000, null), 1e-9);
        assertEquals(1.0, GeyserClock.rate(farOff, 40_000, W), 1e-9);
        assertEquals(GeyserClock.UNREST_RATE, GeyserClock.rate(onIt, W.end() - 1, W), 1e-3);
        // What the clock gains over a stretch is its rate over it.
        for (long t = 12_000; t < 56_000; t += 4_000) {
            double gained = (GeyserClock.clock(onIt, t + 1_000, W) - GeyserClock.clock(onIt, t - 1_000, W)) / 2_000.0;
            assertEquals(gained, GeyserClock.rate(onIt, t, W), 2e-3, "at " + t);
        }
    }

    private static int starts(long key, int cls, long from, long to) {
        int n = 0, before = GeyserClock.at(key, cls, from - 1)[0];
        for (long t = from; t < to; t++) {
            int stage = GeyserClock.at(key, cls, t)[0];
            if (stage == GeyserClock.WATER && before != GeyserClock.WATER) n++;
            before = stage;
        }
        return n;
    }
}
