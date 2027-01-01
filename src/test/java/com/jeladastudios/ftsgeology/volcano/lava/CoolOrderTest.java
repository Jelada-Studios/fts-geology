// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Round 422: a stopped flow's lava goes cold from its edges in, the vent last, and never along the chunks. */
class CoolOrderTest {

    /** A pond of radius 24 round the vent with a tongue 90 columns long and 13 wide running out of it to the east. */
    private static final int VX = 7, VZ = -5;

    private static boolean melt(int x, int z) {
        int dx = x - VX, dz = z - VZ;
        return dx * dx + dz * dz <= 24 * 24 || dx > 0 && dx <= 110 && Math.abs(dz) <= 6;
    }

    private final List<int[]> cells = new ArrayList<>();
    private final float[] share;

    CoolOrderTest() {
        for (int x = -200; x <= 200; x++) for (int z = -200; z <= 200; z++) if (melt(x, z)) cells.add(new int[]{x, z});
        int n = cells.size();
        int[] x = new int[n], z = new int[n], t = new int[n];
        for (int i = 0; i < n; i++) {
            x[i] = cells.get(i)[0];
            z[i] = cells.get(i)[1];
            t[i] = 16;
        }
        share = CoolOrder.shares(x, z, t, new boolean[n], VX, VZ, 422L);
    }

    @Test
    void everyColumnSetsOnceAndEvenlyOverTheTime() {
        int[] tenth = new int[10];
        for (float s : share) {
            assertTrue(s > 0 && s <= 1);
            tenth[Math.min(9, (int) (s * 10))]++;
        }
        for (int c : tenth) assertEquals(share.length / 10.0, c, 3);
        assertEquals(0, CoolOrder.shares(new int[0], new int[0], new int[0], new boolean[0], 0, 0, 1L).length);
        assertEquals(1f, CoolOrder.shares(new int[]{3}, new int[]{4}, new int[]{1}, new boolean[1], 0, 0, 1L)[0]);
    }

    @Test
    void edgesGoFirstAndTheVentLast() {
        double edge = 0, inside = 0, vent = 0;
        int ne = 0, ni = 0, nv = 0;
        for (int i = 0; i < share.length; i++) {
            int x = cells.get(i)[0], z = cells.get(i)[1];
            boolean rim = !melt(x + 1, z) || !melt(x - 1, z) || !melt(x, z + 1) || !melt(x, z - 1);
            if (rim) { edge += share[i]; ne++; } else { inside += share[i]; ni++; }
            if (Math.hypot(x - VX, z - VZ) <= 5) { vent += share[i]; nv++; }
        }
        assertTrue(edge / ne < 0.4 && inside / ni > 0.5, edge / ne + " " + inside / ni);
        assertTrue(vent / nv > 0.93, "vent at " + vent / nv);
        // The toe of the tongue before its root.
        double toe = 0, root = 0;
        int nt = 0, nr = 0;
        for (int i = 0; i < share.length; i++) {
            int dx = cells.get(i)[0] - VX;
            if (dx > 95) { toe += share[i]; nt++; }
            if (dx > 28 && dx < 43) { root += share[i]; nr++; }
        }
        assertTrue(toe / nt < root / nr - 0.1);
    }

    @Test
    void thinLavaGoesBeforeThick() {
        int n = 20 * 60;
        int[] x = new int[n], z = new int[n], t = new int[n];
        for (int i = 0; i < n; i++) {
            x[i] = i % 60;
            z[i] = i / 60;
            t[i] = x[i] < 30 ? 2 : 40;
        }
        // The vent as far from the one half as from the other.
        float[] s = CoolOrder.shares(x, z, t, new boolean[n], 30, 500, 1L);
        double thin = 0, thick = 0;
        for (int i = 0; i < n; i++) if (x[i] < 30) thin += s[i]; else thick += s[i];
        assertTrue(thin < 0.75 * thick, thin + " " + thick);
    }

    /** The share of the border between rock and melt that lies on chunk borders is what chance gives, one in sixteen. */
    @Test
    void theBorderKeepsOffTheChunks() {
        java.util.Map<Long, Float> at = new java.util.HashMap<>();
        for (int i = 0; i < share.length; i++) at.put((long) cells.get(i)[0] << 32 | cells.get(i)[1] & 0xFFFFFFFFL, share[i]);
        for (float time = 0.2f; time < 0.9f; time += 0.2f) {
            int border = 0, onChunk = 0;
            for (int[] c : cells) {
                boolean rock = at.get((long) c[0] << 32 | c[1] & 0xFFFFFFFFL) <= time;
                for (int d = 0; d < 2; d++) {
                    Float o = at.get((long) (c[0] + 1 - d) << 32 | (c[1] + d) & 0xFFFFFFFFL);
                    if (o == null || o <= time == rock) continue;
                    border++;
                    if (((d == 0 ? c[0] : c[1]) & 15) == 15) onChunk++;
                }
            }
            assertTrue(border > 40);
            assertTrue(onChunk < 0.16 * border, onChunk + " of " + border + " at " + time);
        }
    }

    @Test
    void distancesFromTheEdge() {
        int[] x = new int[49], z = new int[49];
        for (int i = 0; i < 49; i++) {
            x[i] = i % 7 - 3;
            z[i] = i / 7 - 3;
        }
        int[] d = CoolOrder.edges(x, z);
        assertEquals(3, d[0]);
        assertEquals(12, d[24]);
    }

    /** The one-off a stop costs, for a flow of the most cells an island had: logged, and far under a tick. */
    @Test
    void aStopIsQuick() {
        int n = 160 * 100;
        int[] x = new int[n], z = new int[n], t = new int[n];
        for (int i = 0; i < n; i++) {
            x[i] = i % 160;
            z[i] = i / 160;
            t[i] = i % 23;
        }
        long best = Long.MAX_VALUE;
        for (int k = 0; k < 12; k++) {
            long t0 = System.nanoTime();
            CoolOrder.shares(x, z, t, new boolean[n], 80, 50, k);
            best = Math.min(best, System.nanoTime() - t0);
        }
        System.out.println("CoolOrder of " + n + " columns: " + best / 1e6 + " ms");
        assertTrue(best < 50_000_000L);
    }
}
