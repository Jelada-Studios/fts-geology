// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Round 406: the rim a molten flow scorches, one to three columns and ragged. */
class ScorchRuleTest {

    @Test
    void theReachIsOneToThreeAndTheSameForAPatch() {
        int[] seen = new int[ScorchRule.MOST + 1];
        for (int z = -64; z < 64; z++) {
            for (int x = -64; x < 64; x++) {
                int r = ScorchRule.reach(x, z);
                assertTrue(r >= 1 && r <= ScorchRule.MOST);
                assertEquals(ScorchRule.reach(x & ~1, z & ~1), r);
                seen[r]++;
            }
        }
        for (int r = 1; r <= ScorchRule.MOST; r++) assertTrue(seen[r] > 128 * 128 / 5, r + ": " + seen[r]);
    }

    @Test
    void theRoundIsADiscWithoutItsMiddle() {
        assertFalse(ScorchRule.within(0, 0, 3));
        assertTrue(ScorchRule.within(3, 0, 3));
        assertFalse(ScorchRule.within(3, 1, 3));
        int n = 0;
        for (int z = -3; z <= 3; z++) for (int x = -3; x <= 3; x++) if (ScorchRule.within(x, z, 3)) n++;
        assertEquals(28, n);
    }

    @Test
    void groundFarOverOrUnderTheLavaIsNotScorched() {
        // Lava on the ground at 64, its foot block 65 and its top 66.
        assertTrue(ScorchRule.level(64, 65, 66));
        assertTrue(ScorchRule.level(61, 65, 66));
        assertFalse(ScorchRule.level(60, 65, 66));
        assertTrue(ScorchRule.level(69, 65, 66));
        assertFalse(ScorchRule.level(70, 65, 66));
    }
}
