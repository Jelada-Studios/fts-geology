// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat.dh;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DhRefreshQueueTest {

    @Test
    void theChunksABoxOfBlocksTouches() {
        // Inside one chunk.
        assertArrayEquals(new int[]{0, 0, 0, 0}, DhRefreshQueue.chunks(8, 8, 4));
        // Over a chunk's edge on every side.
        assertArrayEquals(new int[]{-1, -1, 1, 1}, DhRefreshQueue.chunks(8, 8, 9));
        // West and north of the origin: floors, not truncation.
        assertArrayEquals(new int[]{-3, -7, -1, -5}, DhRefreshQueue.chunks(-32, -96, 16));
        assertArrayEquals(new int[]{533, 126, 536, 129}, DhRefreshQueue.chunks(8557, 2048, 24));
    }

    @Test
    void aLargeSummitsGroundIsWithinWhatABoxMayHold() {
        // A large volcano's summit job reaches some 136 blocks: its box is asked for, not dropped as too big.
        int[] c = DhRefreshQueue.chunks(8557, 2048, 136);
        assertTrue((c[2] - c[0] + 1) * (c[3] - c[1] + 1) <= DhRefreshQueue.MOST);
    }
}
