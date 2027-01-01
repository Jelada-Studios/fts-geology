// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PillowRuleTest {

    @Test
    void shallowWaterGetsNone() {
        for (double h = 0; h < 1; h += 0.05) {
            assertEquals(0, PillowRule.high(0, 0, h));
            assertEquals(0, PillowRule.high(1, 0, h));
        }
    }

    @Test
    void waterAlwaysLeftOnTop() {
        for (int depth = 0; depth <= 10; depth++) {
            for (int row = 0; row < PillowRule.ROWS; row++) {
                for (double h = 0; h < 1; h += 0.01) {
                    int n = PillowRule.high(depth, row, h);
                    assertTrue(n >= 0 && (n == 0 || n < depth), "depth " + depth + " row " + row + " got " + n);
                }
            }
        }
    }

    @Test
    void shoreRowTallerThanOuterRow() {
        for (double h = 0; h < 1; h += 0.01) {
            int first = PillowRule.high(6, 0, h), second = PillowRule.high(6, 1, h);
            assertTrue(first >= 1 && first <= 2);
            assertTrue(second >= 0 && second <= 1);
        }
        assertEquals(0, PillowRule.high(6, PillowRule.ROWS, 0.1));
    }
}
