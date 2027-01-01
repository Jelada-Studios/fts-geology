// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The heap a lava delta builds under water, and the pulses its lava comes in (round 420). */
class DeltaRuleTest {

    /** Builds toe after toe straight out from a shore at x = 0 over a floor, and gives the ground it leaves. */
    private static Map<Long, Integer> build(int out, DeltaRule.Floor bed) {
        Map<Long, Integer> h = new HashMap<>();
        DeltaRule.Floor now = (x, z) -> h.getOrDefault((long) x << 32 | z & 0xFFFFFFFFL, bed.at(x, z));
        for (int x = 1; x <= out; x++) {
            for (int z = -12; z <= 12; z++) {
                int[] todo = DeltaRule.heap(77, x, z, now);
                if (todo == null) continue;
                int last = Integer.MIN_VALUE;
                for (int c : todo) {
                    int cx = x + DeltaRule.dx(c), cz = z + DeltaRule.dz(c), to = DeltaRule.level(c);
                    assertTrue(to >= last, "a block came before one lower down");
                    last = to;
                    // Each block stands on the column's own top: nothing hangs and nothing is left hollow.
                    assertEquals(now.at(cx, cz) + 1, to);
                    h.put((long) cx << 32 | cz & 0xFFFFFFFFL, to);
                }
                assertEquals(0, now.at(x, z));
            }
        }
        return h;
    }

    @Test
    void theHeapRestsAtItsSlope() {
        Map<Long, Integer> h = build(12, (x, z) -> x <= 0 ? 0 : -13);
        int[] at = new int[60];
        for (int x = 0; x < 60; x++) at[x] = h.getOrDefault((long) (13 + x) << 32, -13);
        System.out.println("DELTA profile " + java.util.Arrays.toString(java.util.Arrays.copyOf(at, 32)));
        for (int x = 0; x + 5 < 40; x++) assertTrue(at[x] - at[x + 5] <= 5, "steeper than one in one at " + x);
        int foot = 0;
        while (at[foot] > -13) foot++;
        double slope = Math.toDegrees(Math.atan(13.0 / (foot + 1)));
        assertTrue(slope > 22 && slope < 37, "slope " + slope);
    }

    @Test
    void noWallOverADrop() {
        assertNull(DeltaRule.heap(77, 5, 0, (x, z) -> x < 5 ? 0 : -60));
        // A drop beyond the heap's foot does not matter.
        assertNotNull(DeltaRule.heap(77, 5, 0, (x, z) -> x < 5 ? 0 : x < 20 ? -4 : -60));
    }

    @Test
    void pulsesBringAThird() {
        for (long seed = 1; seed < 300; seed++) {
            double v = com.jeladastudios.ftsgeology.volcano.IslandLava.volume(1100, 10, 72) * 2 / 3;
            IslandCrater.Pulse[] p = IslandCrater.pulses(seed, v, 72);
            double sum = 0;
            for (IslandCrater.Pulse q : p) {
                sum += com.jeladastudios.ftsgeology.volcano.IslandLava.volume(q.rate(), q.minutes(), 72);
                assertTrue(q.rate() > 60 && q.rate() < 1100 && q.minutes() > 0.5 && q.pause() > 0.2 && q.pause() < 1.5);
            }
            if (seed < 4) System.out.println("PULSES " + java.util.Arrays.toString(p));
            assertEquals(v, sum, v * 1e-9);
            assertTrue(p.length >= 3 && p.length <= IslandCrater.PULSES_MOST, "pulses " + p.length);
        }
    }

    /** A map of rows, # land and . water; what lies past its edge is sea. */
    private static it.unimi.dsi.fastutil.longs.LongOpenHashSet filled(String... rows) {
        it.unimi.dsi.fastutil.longs.LongOpenHashSet land = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (int x = 0; x < rows.length; x++) for (int z = 0; z < rows[x].length(); z++) if (rows[x].charAt(z) == '#') land.add(DeltaRule.at(x - 7, z - 7));
        return DeltaRule.fills(land, (x, z) -> !land.contains(DeltaRule.at(x, z)), (x, z) -> false);
    }

    @Test
    void chinksAndPoolsAreFilledAndCovesStay() {
        var f = filled("###########",
                "#...#######",
                "#...#######",
                "###########",
                "######.####",
                "...........",
                "...........",
                "...........",
                "...........");
        assertEquals(7, f.size(), "the pool and the notch in the straight coast");
        assertTrue(f.contains(DeltaRule.at(4 - 7, 6 - 7)) && f.contains(DeltaRule.at(1 - 7, 1 - 7)));
        assertEquals(0, filled("############", "####....####", "####....####", "####....####", "####....####", "####....####").size(), "a cove four wide");
        assertEquals(9, filled("###########", "####...####", "####...####", "####...####").size(), "one three wide");
        // A pool wide enough for a cove but with no way out, or only a narrow one.
        String all = "##########", in = "##......##";
        assertEquals(36, filled(all, all, in, in, in, in, in, in, all, all).size());
        assertEquals(38, filled(all, all, in, in, in, in, in, in, "####.#####", "####.#####").size());
        assertEquals(0, filled(all, all, in, in, in, in, in, in, "###....###", "###....###").size());
    }

    private static int[] lie(int[] has, byte[] what, int h) {
        return DeltaRule.lie(has.length / h, h, has, what);
    }

    @Test
    void newLandMeetsTheOlderAndStandsAsTheLavaLeftIt() {
        // Rows of one coast: older land, new land, the sea.
        int h = 9, w = 20;
        for (int older : new int[]{4, 12, 20, 30, 90}) {
            int[] has = new int[w * h];
            byte[] what = new byte[w * h];
            for (int i = 0; i < has.length; i++) {
                int x = i / h;
                what[i] = x < 4 ? DeltaRule.OLDER : x < 15 ? DeltaRule.NEW : DeltaRule.SEA;
                has[i] = x < 4 ? older : x < 15 ? 5 : -30;
            }
            int[] t = lie(has, what, h);
            int step = older - t[4 * h + 4];
            if (older <= DeltaRule.CLIFF) assertTrue(step <= DeltaRule.MEETS, "step " + step + " under " + older);
            else assertEquals(5, t[4 * h + 4], "the foot of a cliff stays");
            for (int x = 4; x < 14; x++) {
                int down = t[x * h + 4] - t[(x + 1) * h + 4];
                assertTrue(down >= 0 && down <= DeltaRule.MEETS, "falls gently to the sea: " + down);
            }
            assertEquals(5, t[14 * h + 4], "nothing is lifted at the sea");
        }
    }

    @Test
    void noPillarStandsAndNoPitIsLeft() {
        int h = 15;
        int[] has = new int[h * h];
        byte[] what = new byte[h * h];
        java.util.Arrays.fill(has, 8);
        java.util.Arrays.fill(what, DeltaRule.NEW);
        has[3 * h + 3] = 40;
        has[7 * h + 7] = 36;
        has[7 * h + 8] = 36;
        has[11 * h + 11] = 0;
        what[4 * h + 11] = DeltaRule.GAP;
        has[4 * h + 11] = -40;
        int[] t = lie(has, what, h);
        for (int i = 0; i < t.length; i++) assertTrue(t[i] >= 6 && t[i] <= 16, "at " + i / h + "," + i % h + ": " + t[i]);
        assertEquals(8, t[4 * h + 11], 1);
    }

    /** A basin ten wide closed in by new land is filled, but not when a player's quay stands on one side of it. */
    @Test
    void aPlayersHarbourKeepsItsWater() {
        var land = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (int x = -2; x < 12; x++) for (int z = -2; z < 12; z++) if (x < 0 || z < 0 || x > 9 || z > 9) land.add(DeltaRule.at(x, z));
        DeltaRule.Wet wet = (x, z) -> !land.contains(DeltaRule.at(x, z));
        assertEquals(100, DeltaRule.fills(land, wet, (x, z) -> false).size());
        assertEquals(0, DeltaRule.fills(land, wet, (x, z) -> x >= 8 && x <= 11 && z >= 0 && z <= 9).size());
    }
}
