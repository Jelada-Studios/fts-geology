// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The current keeps chunks by x in the high half, the game by z: a far village's chunks are turned over (round 237). */
class CalderaQueueKeyTest {

    @Test
    void theGamesKeyComesOverWithXHigh() {
        for (int[] c : new int[][]{{84, 365}, {-3, 7}, {12, -40}, {-2000, -1}}) {
            long key = CalderaFallout.queueKey(ChunkPos.asLong(c[0], c[1]));
            assertEquals(c[0], (int) (key >> 32));
            assertEquals(c[1], (int) key);
        }
    }

    @Test
    void theEdgeLiesOutNearTheWall() {
        assertEquals(1.0, CalderaFallout.BURN);
        assertEquals(0.9, CalderaFallout.BEHIND);
        assertEquals(0.75, CalderaFallout.BEHIND_236);
    }
}
