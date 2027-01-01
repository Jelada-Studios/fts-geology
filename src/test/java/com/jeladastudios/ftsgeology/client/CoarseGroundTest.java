// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The coarse ground under a summit eruption's cloud (ClientCalderaPreview.leastRound). */
class CoarseGroundTest {

    /** A cone told as the highest ground round each height comes back near its own flanks, never under them by much. */
    @Test
    void highestGroundComesBackToTheFlank() {
        int size = 21;
        int[] real = new int[size * size], told = new int[size * size];
        for (int r = 0; r < size; r++) {
            for (int c = 0; c < size; c++) real[r * size + c] = Math.max(100, 300 - 25 * Math.max(Math.abs(r - 10), Math.abs(c - 10)));
        }
        for (int r = 0; r < size; r++) {
            for (int c = 0; c < size; c++) {
                int most = 0;
                for (int j = Math.max(0, r - 1); j <= Math.min(size - 1, r + 1); j++) {
                    for (int i = Math.max(0, c - 1); i <= Math.min(size - 1, c + 1); i++) most = Math.max(most, real[j * size + i]);
                }
                told[r * size + c] = most;
            }
        }
        int[] back = ClientCalderaPreview.leastRound(told, size);
        for (int k = 0; k < back.length; k++) {
            assertTrue(back[k] >= real[k], "the real ground is not dug into");
            assertTrue(back[k] <= told[k]);
        }
        assertEquals(300, back[10 * size + 10], "the summit keeps its height");
        assertEquals(real[10 * size + 14], back[10 * size + 14], "a flank is its own again");
    }

    /** A height not known stays not known, and lowers none of its neighbours. */
    @Test
    void unknownStaysUnknown() {
        int[] tops = {5, 5, 5, 5, 0, 5, 5, 5, 5};
        int[] back = ClientCalderaPreview.leastRound(tops, 3);
        assertEquals(0, back[4]);
        assertEquals(5, back[0]);
    }
}
