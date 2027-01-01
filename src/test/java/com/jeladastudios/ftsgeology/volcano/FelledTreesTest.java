// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which way a trunk falls from a blast, and how much of it lies on the ground. */
class FelledTreesTest {

    @Test
    void aTrunkFallsStraightAwayAlongAnAxis() {
        for (double roll = 0; roll < 1; roll += 0.1) {
            assertEquals(Direction.EAST, FelledTrees.away(30, 0, roll));
            assertEquals(Direction.WEST, FelledTrees.away(-30, 0, roll));
            assertEquals(Direction.SOUTH, FelledTrees.away(0, 30, roll));
            assertEquals(Direction.NORTH, FelledTrees.away(0, -30, roll));
        }
    }

    @Test
    void neverTowardTheBlast() {
        for (int dx = -40; dx <= 40; dx += 7) {
            for (int dz = -40; dz <= 40; dz += 7) {
                if (dx == 0 && dz == 0) continue;
                for (double roll = 0.05; roll < 1; roll += 0.1) {
                    Direction way = FelledTrees.away(dx, dz, roll);
                    assertTrue(way.getStepX() * dx + way.getStepZ() * dz > 0, dx + "," + dz + " fell " + way);
                }
            }
        }
    }

    @Test
    void onADiagonalTheStandFallsBothWaysByTheBearing() {
        // Three parts east to one south: three trunks in four fall east.
        int east = 0, n = 1000;
        for (int i = 0; i < n; i++) if (FelledTrees.away(30, 10, (i + 0.5) / n) == Direction.EAST) east++;
        assertEquals(750, east, 2);
    }

    @Test
    void aTrunkLiesAsLongAsItStoodButForItsStump() {
        assertEquals(0, FelledTrees.lying(1));
        assertEquals(0, FelledTrees.lying(FelledTrees.SHORTEST - 1));
        assertEquals(FelledTrees.SHORTEST - 1, FelledTrees.lying(FelledTrees.SHORTEST));
        assertEquals(6, FelledTrees.lying(7));
        assertEquals(FelledTrees.LONGEST, FelledTrees.lying(FelledTrees.TALLEST));
    }
}
