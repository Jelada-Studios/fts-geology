// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Periodic work spread over the ticks by position. */
class StaggerTest {

    /** Packs a position the way BlockPos.asLong does (26 bits x, 26 bits z, 12 bits y). */
    private static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    @Test
    void theGapIsInRangeAndTheSameEachTime() {
        for (int x = -40; x <= 40; x++) {
            for (int z = -40; z <= 40; z += 3) {
                long p = pack(x, 64, z);
                int g = Stagger.gap(p, 100);
                assertTrue(g >= 1 && g <= 100, "gap " + g);
                assertEquals(g, Stagger.gap(p, 100));
            }
        }
        assertEquals(1, Stagger.gap(pack(5, 5, 5), 1));
        assertEquals(1, Stagger.gap(pack(5, 5, 5), 0));
    }

    @Test
    void aBaseIsSpreadOverTheTicks() {
        // A dozen machines in a row and a few stacked: no tick holds more than a few of them.
        int[] perTick = new int[101];
        int n = 0;
        for (int x = 0; x < 12; x++) {
            for (int y = 60; y < 64; y++) {
                perTick[Stagger.gap(pack(100 + x, y, -200), 100)]++;
                n++;
            }
        }
        int most = 0, used = 0;
        for (int c : perTick) {
            most = Math.max(most, c);
            if (c > 0) used++;
        }
        assertTrue(most <= 4, "most on one tick " + most);
        assertTrue(used >= n / 2, "ticks used " + used + " of " + n);
    }
}
