// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A structure kept under the ground is not built where a piece reaches up to the sea's floor (SEA_STRUCTURES). */
class SeaStructuresTest {

    @BeforeAll
    static void bootstrap() {
        // The generator's codec reads the registries when its class is loaded.
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    /** The relief world's open sea: its floor at y -54. */
    private static final GeologyChunkGenerator.Ground ABYSS = (x, z) -> -54;
    /** Land at y 80. */
    private static final GeologyChunkGenerator.Ground LAND = (x, z) -> 80;

    private static BoundingBox box(int x0, int y0, int z0, int x1, int y1, int z1) {
        return new BoundingBox(x0, y0, z0, x1, y1, z1);
    }

    @Test
    void aChamberOverTheAbyssIsNotBuilt() {
        BoundingBox hall = box(0, -30, 0, 20, -20, 20);
        assertTrue(GeologyChunkGenerator.reachesSeaFloor(List.of(hall), hall, ABYSS));
    }

    @Test
    void aChamberUnderLandIsBuilt() {
        BoundingBox hall = box(0, -40, 0, 20, 10, 20);
        assertFalse(GeologyChunkGenerator.reachesSeaFloor(List.of(hall), hall, LAND));
    }

    @Test
    void aChamberDeepUnderTheShelfIsBuilt() {
        // The floor at y 30, the chamber's top at y -10: forty blocks of rock over it.
        BoundingBox hall = box(0, -40, 0, 20, -10, 20);
        assertFalse(GeologyChunkGenerator.reachesSeaFloor(List.of(hall), hall, (x, z) -> 30));
    }

    @Test
    void twoBlocksUnderTheFloorIsStillTheSeaThreeIsNot() {
        BoundingBox two = box(0, -40, 0, 10, 28, 10);
        BoundingBox three = box(0, -40, 0, 10, 27, 10);
        assertTrue(GeologyChunkGenerator.reachesSeaFloor(List.of(two), two, (x, z) -> 30));
        assertFalse(GeologyChunkGenerator.reachesSeaFloor(List.of(three), three, (x, z) -> 30));
    }

    @Test
    void oneCorridorOutOfManyUnderTheSeaTakesTheWholeStart() {
        // The coast at x 200: land west of it, the sea's floor at y -20 east of it.
        GeologyChunkGenerator.Ground coast = (x, z) -> x < 200 ? 70 : -20;
        BoundingBox a = box(0, -30, 0, 40, -10, 40);
        BoundingBox b = box(60, -30, 0, 100, -10, 40);
        BoundingBox corridor = box(100, -25, 10, 203, -20, 14);
        BoundingBox whole = box(0, -30, 0, 203, -10, 40);
        assertFalse(GeologyChunkGenerator.reachesSeaFloor(List.of(a, b), whole, coast));
        assertTrue(GeologyChunkGenerator.reachesSeaFloor(List.of(a, b, corridor), whole, coast));
    }

    @Test
    void aBoxsFarEdgeIsReadToo() {
        // Only the last column of the box is over the sea: x 13 is no multiple of four.
        GeologyChunkGenerator.Ground edge = (x, z) -> x >= 13 ? -30 : 70;
        BoundingBox hall = box(0, -30, 0, 13, -20, 13);
        assertTrue(GeologyChunkGenerator.reachesSeaFloor(List.of(hall), hall, edge));
    }

    @Test
    void farFromTheSeaNoPieceIsLookedAt() {
        AtomicInteger reads = new AtomicInteger();
        GeologyChunkGenerator.Ground high = (x, z) -> {
            reads.incrementAndGet();
            return 120;
        };
        BoundingBox a = box(0, -40, 0, 31, -20, 31);
        BoundingBox whole = box(0, -40, 0, 231, -20, 231);
        assertFalse(GeologyChunkGenerator.reachesSeaFloor(List.of(a), whole, high));
        // The coarse look alone: 16 columns either way (every 16 blocks over 231, the edge too).
        assertEquals(16 * 16, reads.get());
    }

    @Test
    void anUnreadableGroundIsNeverTheSea() {
        BoundingBox hall = box(0, -30, 0, 20, -20, 20);
        assertFalse(GeologyChunkGenerator.reachesSeaFloor(List.of(hall), hall, (x, z) -> Double.NaN));
        assertFalse(GeologyChunkGenerator.reachesSeaFloor(List.of(), hall, ABYSS));
    }

    @Test
    void columnsFollowTheWorldsGrid() {
        assertEquals(4, GeologyChunkGenerator.nextColumn(1, 100));
        assertEquals(8, GeologyChunkGenerator.nextColumn(4, 100));
        assertEquals(-4, GeologyChunkGenerator.nextColumn(-7, 100));
        assertEquals(10, GeologyChunkGenerator.nextColumn(8, 10));
    }
}
