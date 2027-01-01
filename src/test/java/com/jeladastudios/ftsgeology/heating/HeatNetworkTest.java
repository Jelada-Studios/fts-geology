// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.heating;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The walk along a heating network's pipe (round 277), on a made-up grid. */
class HeatNetworkTest {

    /** A grid of cells, nothing where nothing is set; whole chunks can be marked not loaded. */
    private static final class Grid implements HeatNetwork.Cells {
        final Map<Long, Integer> cells = new HashMap<>();
        final java.util.Set<Long> unloaded = new java.util.HashSet<>();

        Grid set(int x, int y, int z, int code) {
            cells.put(BlockPos.asLong(x, y, z), code);
            return this;
        }

        Grid pipe(int x0, int x1, int y, int z) {
            for (int x = x0; x <= x1; x++) set(x, y, z, HeatNetwork.PIPE);
            return this;
        }

        @Override
        public int at(int x, int y, int z) {
            if (unloaded.contains(ChunkPos.asLong(x >> 4, z >> 4))) return HeatNetwork.UNLOADED;
            return cells.getOrDefault(BlockPos.asLong(x, y, z), HeatNetwork.NONE);
        }
    }

    /** A radiator whose front faces up (it joins on every side), so the tests need not care which way it looks. */
    private static final int RAD = HeatNetwork.radiator(1);

    @Test
    void aStraightPipeEndsInOneRadiator() {
        Grid g = new Grid().pipe(1, 10, 64, 0).set(11, 64, 0, RAD);
        HeatNetwork.Walk w = HeatNetwork.walk(g, 0, 64, 0, 64);
        assertEquals(1, w.radiators().length);
        assertEquals(BlockPos.asLong(11, 64, 0), w.radiators()[0]);
        assertEquals(11, w.distances()[0]);
        assertEquals(11, w.length());
        assertFalse(w.capped());
        assertEquals(0, w.blockedChunks().length);
    }

    @Test
    void theLengthCapStopsTheWalk() {
        Grid g = new Grid().pipe(1, 100, 64, 0).set(101, 64, 0, RAD);
        HeatNetwork.Walk w = HeatNetwork.walk(g, 0, 64, 0, 64);
        assertEquals(64, w.length());
        assertTrue(w.capped());
        assertEquals(0, w.radiators().length);
    }

    @Test
    void anUnloadedChunkIsNotedAndNotSteppedInto() {
        Grid g = new Grid().pipe(1, 20, 64, 0).set(21, 64, 0, RAD);
        g.unloaded.add(ChunkPos.asLong(1, 0));
        HeatNetwork.Walk w = HeatNetwork.walk(g, 0, 64, 0, 64);
        assertEquals(15, w.length());
        assertEquals(0, w.radiators().length);
        assertArrayEquals(new long[]{ChunkPos.asLong(1, 0)}, w.blockedChunks());
        assertArrayEquals(new long[]{ChunkPos.asLong(0, 0)}, w.chunks());
    }

    @Test
    void anotherExchangerIsNotCrossed() {
        Grid g = new Grid().pipe(1, 3, 64, 0).set(4, 64, 0, HeatNetwork.EXCHANGER).pipe(5, 7, 64, 0).set(8, 64, 0, RAD)
                .set(2, 65, 0, RAD);
        HeatNetwork.Walk w = HeatNetwork.walk(g, 0, 64, 0, 64);
        assertArrayEquals(new long[]{BlockPos.asLong(2, 65, 0)}, w.radiators());
        assertEquals(4, w.length());
    }

    @Test
    void aBranchedNetworkComesOutNearestFirstTheSameEveryTime() {
        Grid g = new Grid().pipe(1, 6, 64, 0).set(7, 64, 0, RAD)
                .set(3, 64, 1, HeatNetwork.PIPE).set(3, 64, 2, RAD)
                .set(1, 65, 0, RAD);
        HeatNetwork.Walk a = HeatNetwork.walk(g, 0, 64, 0, 64), b = HeatNetwork.walk(g, 0, 64, 0, 64);
        assertArrayEquals(new long[]{BlockPos.asLong(1, 65, 0), BlockPos.asLong(3, 64, 2), BlockPos.asLong(7, 64, 0)},
                a.radiators());
        assertArrayEquals(new int[]{2, 5, 7}, a.distances());
        assertArrayEquals(a.radiators(), b.radiators());
        assertArrayEquals(a.distances(), b.distances());
    }

    @Test
    void radiatorsInARowPassTheHeatOn() {
        Grid g = new Grid().set(1, 64, 0, HeatNetwork.PIPE).set(2, 64, 0, RAD).set(3, 64, 0, RAD).set(4, 64, 0, RAD);
        HeatNetwork.Walk w = HeatNetwork.walk(g, 0, 64, 0, 64);
        assertArrayEquals(new int[]{2, 3, 4}, w.distances());
    }

    @Test
    void aRadiatorTakesNoPipeOnItsFront() {
        // Front north (face 2): the pipe from the north does not join it; from the south it does.
        int northFront = HeatNetwork.radiator(2);
        assertFalse(HeatNetwork.joins(northFront, 2));
        assertTrue(HeatNetwork.joins(northFront, 3));
        assertTrue(HeatNetwork.joins(HeatNetwork.PIPE, 2));
        Grid fromNorth = new Grid().set(0, 64, 1, HeatNetwork.PIPE).set(0, 64, 2, northFront);
        assertEquals(0, HeatNetwork.walk(fromNorth, 0, 64, 0, 64).radiators().length);
        Grid fromSouth = new Grid().set(0, 64, -1, HeatNetwork.PIPE).set(0, 64, -2, northFront);
        assertEquals(1, HeatNetwork.walk(fromSouth, 0, 64, 0, 64).radiators().length);
        // And a radiator passes nothing on out of its front.
        Grid bank = new Grid().set(0, 64, -1, northFront).set(0, 64, -2, RAD);
        assertEquals(1, HeatNetwork.walk(bank, 0, 64, 0, 64).radiators().length);
    }
}
