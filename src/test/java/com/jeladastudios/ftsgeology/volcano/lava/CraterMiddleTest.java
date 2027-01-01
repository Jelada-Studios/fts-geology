// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import com.jeladastudios.ftsgeology.volcano.BombFlight;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CraterMiddleTest {

    private static final int N = 61;

    private static boolean[] disc(int cx, int cz, double r) {
        boolean[] in = new boolean[N * N];
        for (int x = 0; x < N; x++) for (int z = 0; z < N; z++) in[x * N + z] = Math.hypot(x - cx, z - cz) <= r;
        return in;
    }

    @Test
    void aRoundLakeOffTheCoreGivesItsOwnMiddle() {
        CraterMiddle.Found f = CraterMiddle.of(disc(38, 21, 15), N, -1);
        assertEquals(38 * N + 21, f.cell());
        assertFalse(f.kept());
        assertNull(CraterMiddle.of(new boolean[N * N], N, -1));
    }

    @Test
    void theLargestPartIsTaken() {
        boolean[] in = disc(12, 12, 5), big = disc(42, 42, 12);
        for (int i = 0; i < in.length; i++) in[i] |= big[i];
        assertEquals(42 * N + 42, CraterMiddle.of(in, N, 12 * N + 12).cell());
    }

    @Test
    void aHornIsAnsweredOnItsLavaWellFromTheShore() {
        boolean[] in = disc(30, 30, 24), out = disc(38, 30, 17);
        for (int i = 0; i < in.length; i++) in[i] &= !out[i];
        CraterMiddle.Found f = CraterMiddle.of(in, N, -1);
        assertTrue(in[f.cell()]);
        int most = 0;
        for (int a : f.part()) most = Math.max(most, a);
        assertTrue(f.part()[f.cell()] >= 0.6 * most);
    }

    @Test
    void aPlaceStillWellInsideIsKeptAsTheLakeSpreads() {
        CraterMiddle.Found f = CraterMiddle.of(disc(30, 30, 20), N, 24 * N + 30);
        assertTrue(f.kept());
        assertEquals(24 * N + 30, f.cell());
        assertFalse(CraterMiddle.of(disc(30, 30, 20), N, 12 * N + 30).kept());
    }

    @Test
    void theFlowSpilledOverTheRimIsNotTheLake() {
        // Forty columns at one height, and a flow of ninety going down a block every third.
        int[] count = new int[129];
        count[90] = 34;
        count[91] = 6;
        for (int k = 0; k < 30; k++) count[89 - k] += 3;
        assertEquals(88, CraterMiddle.lowest(count));
        assertEquals(0, CraterMiddle.lowest(new int[129]));
    }

    @Test
    void aBombsWayCrossesTheRimWhereTheCraterDoes() {
        // From the middle, the two circles themselves.
        assertArrayEquals(new int[]{36, 46}, BombFlight.rimBand(0, 0, 0.6, 0.8, 36, 46));
        // From twenty blocks along its way, twenty sooner; the other way, twenty later.
        assertArrayEquals(new int[]{16, 26}, BombFlight.rimBand(20, 0, 1, 0, 36, 46));
        assertArrayEquals(new int[]{56, 66}, BombFlight.rimBand(20, 0, -1, 0, 36, 46));
        // From outside the inner circle and away from it: from the first block on.
        assertArrayEquals(new int[]{1, 6}, BombFlight.rimBand(40, 0, 1, 0, 36, 46));
    }
}
