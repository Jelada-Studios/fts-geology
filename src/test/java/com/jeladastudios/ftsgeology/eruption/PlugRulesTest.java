// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.eruption;

import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class PlugRulesTest {
    private static int[] column(int... kinds) {
        return PlugRules.column(dy -> dy <= kinds.length ? kinds[dy - 1] : PlugRules.EMPTY);
    }

    @Test void coversAtOneTwoAndThreeIncludeTheGaps() {
        assertArrayEquals(new int[]{1}, column(1));
        assertArrayEquals(new int[]{2}, column(0, 1));
        assertArrayEquals(new int[]{3}, column(0, 0, 1));
        assertArrayEquals(new int[]{1, 3, 4}, column(1, 0, 1, 1));
        assertArrayEquals(new int[0], column(0, 0, 0, 1));
        assertArrayEquals(new int[0], column(0, 0, 0));
    }

    @Test void protectedCellsAndThickRoofsRejectTheWholeThrow() {
        assertArrayEquals(new int[0], column(1, 0, 2));
        assertArrayEquals(new int[0], column(0, 0, 2));
        assertArrayEquals(new int[]{3, 4, 5, 6, 7, 8}, column(0, 0, 1, 1, 1, 1, 1, 1));
        assertArrayEquals(new int[0], column(0, 0, 1, 1, 1, 1, 1, 1, 1));
        AtomicInteger reads = new AtomicInteger();
        PlugRules.column(dy -> { reads.incrementAndGet(); return PlugRules.LOOSE; });
        assertTrue(reads.get() <= PlugRules.REACH + PlugRules.MOST);
    }

    @Test void leavesAndWaterloggedCoversAreBlocksWhileAirAndLiquidAreNot() {
        assertEquals(PlugRules.EMPTY, PlugRules.kind(true, false, false));
        assertEquals(PlugRules.EMPTY, PlugRules.kind(false, true, false));
        // Both plain and waterlogged leaves are non-air, non-liquid blocks. Neither a replaceable
        // flag nor a heightmap category can turn a cover into empty space.
        assertEquals(PlugRules.LOOSE, PlugRules.kind(false, false, false));
        assertEquals(PlugRules.PROTECTED, PlugRules.kind(false, false, true));
    }

    @Test void phasesAndRidersStayBelowTheExistingWaterCeiling() {
        assertEquals(0.0, PlugRules.force(GeyserClock.QUIET));
        assertEquals(1.0, PlugRules.force(GeyserClock.WATER));
        assertEquals(PlugRules.STEAM_FORCE, PlugRules.force(GeyserClock.PREPLAY));
        assertEquals(PlugRules.STEAM_FORCE, PlugRules.force(GeyserClock.STEAM));
        for (int magnitude = 5; magnitude <= 20; magnitude++) {
            for (double config : new double[]{0, 0.2, 1, 10}) {
                double water = PlugRules.livingSpeed(magnitude, config, 1);
                double steam = PlugRules.livingSpeed(magnitude, config, PlugRules.STEAM_FORCE);
                assertTrue(water <= 1.3 && steam <= water);
                assertEquals(water * PlugRules.STEAM_FORCE, steam, 1e-10);
            }
        }
    }
}
