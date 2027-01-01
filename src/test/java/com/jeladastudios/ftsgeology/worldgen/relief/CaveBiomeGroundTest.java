// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Which blocks the walk laying Alex's Caves' ground asks about (round 352): the game's biome at a block is one of the
 * eight quarts round the point two blocks under and west and north of it, so each quart's biome reaches two blocks
 * under its own and five over.
 */
class CaveBiomeGroundTest {

    @Test
    void nearQuartIsTheGamesLowerCorner() {
        assertEquals(-1, CaveBiomeGround.nearQuart(0));
        assertEquals(-1, CaveBiomeGround.nearQuart(1));
        assertEquals(0, CaveBiomeGround.nearQuart(2));
        assertEquals(0, CaveBiomeGround.nearQuart(5));
        assertEquals(1, CaveBiomeGround.nearQuart(6));
        assertEquals(-2, CaveBiomeGround.nearQuart(-3));
        assertEquals(-17, CaveBiomeGround.nearQuart(-64));
    }

    @Test
    void blocksCoverEveryBlockWhoseQuartsTouchTheRun() {
        int lo = -3, hi = 5;
        int[] span = CaveBiomeGround.blocks(lo, hi);
        assertArrayEquals(new int[] {-14, 25}, span);
        // Every block whose two quarts along the height take in one of the run lies in the span, and no other.
        for (int y = -40; y <= 50; y++) {
            int q = CaveBiomeGround.nearQuart(y);
            boolean touches = q + 1 >= lo && q <= hi;
            assertEquals(touches, y >= span[0] && y <= span[1], "block " + y);
        }
    }
}
