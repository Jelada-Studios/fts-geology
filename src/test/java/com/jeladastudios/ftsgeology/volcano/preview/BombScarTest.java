// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The marks a caldera bomb leaves, and the heap a razed timber column keeps (round 234). */
class BombScarTest {

    @Test
    void biggerBombsLeaveBiggerMarks() {
        BombScar.Shape last = BombScar.Shape.of(0.15);
        for (double s = 0.2; s <= 1.0001; s += 0.05) {
            BombScar.Shape now = BombScar.Shape.of(s);
            assertTrue(now.crater() >= last.crater(), "crater at " + s);
            assertTrue(now.burn() > now.crater(), "ring past the crater at " + s);
            assertTrue(now.core() >= last.core(), "ball at " + s);
            assertTrue(now.depth() < now.crater(), "shallower than wide at " + s);
            last = now;
        }
        assertEquals(3, BombScar.Shape.of(0.15).crater());
        assertEquals(10, BombScar.Shape.of(1.0).crater());
        assertEquals(0, BombScar.Shape.of(0.29).core());
        assertEquals(1, BombScar.Shape.of(0.4).core());
        assertEquals(3, BombScar.Shape.of(1.0).core());
    }

    @Test
    void theBowlIsDeepestInTheMiddleAndTheScorchThinsOut() {
        BombScar.Shape sh = BombScar.Shape.of(0.7);
        assertEquals(sh.depth(), sh.floorAt(0), 1e-12);
        assertEquals(0, sh.floorAt(sh.crater()), 1e-12);
        assertTrue(sh.floorAt(1) > sh.floorAt(sh.crater() - 1));
        assertEquals(1, sh.scorchAt(sh.crater()));
        assertTrue(sh.scorchAt(sh.crater() + 1) < 1);
        assertTrue(sh.scorchAt(sh.burn()) > 0);
        assertEquals(0, sh.scorchAt(sh.burn() + 1));
    }

    @Test
    void theBallIsRoughButAlwaysThere() {
        for (int c = 0; c <= 3; c++) {
            for (long seed = 1; seed < 40; seed++) {
                int cells = 0;
                for (int dx = -c - 1; dx <= c + 1; dx++)
                    for (int dy = -c - 1; dy <= c + 1; dy++)
                        for (int dz = -c - 1; dz <= c + 1; dz++)
                            if (BombScar.inBall(c, dx, dy, dz, seed)) cells++;
                assertTrue(cells >= 1, "c " + c);
                assertTrue(cells <= 4.0 / 3 * Math.PI * Math.pow(c + 0.8, 3) + 1, "c " + c + " cells " + cells);
                assertEquals(cells, count(c, seed), "the same ball for the same bomb");
            }
        }
        assertTrue(BombScar.skin(0, 0, 0, 0), "a one-block bomb is all skin");
        assertFalse(BombScar.skin(3, 0, 0, 0), "a big one has an inside");
    }

    private static int count(int c, long seed) {
        int n = 0;
        for (int dx = -c - 1; dx <= c + 1; dx++)
            for (int dy = -c - 1; dy <= c + 1; dy++)
                for (int dz = -c - 1; dz <= c + 1; dz++)
                    if (BombScar.inBall(c, dx, dy, dz, seed)) n++;
        return n;
    }

    @Test
    void burntTimberLeavesALowHeap() {
        assertEquals(0, CalderaFallout.charred(0));
        assertEquals(0, CalderaFallout.charred(3));
        assertEquals(1, CalderaFallout.charred(4));
        assertEquals(3, CalderaFallout.charred(40));
        assertEquals(0, CalderaFallout.charred(-5));
    }

    @Test
    void scarsHealInStages() {
        assertEquals(0, BombScar.stageDue(3, 4));
        assertEquals(1, BombScar.stageDue(4, 4));
        assertEquals(1, BombScar.stageDue(15, 4));
        assertEquals(2, BombScar.stageDue(16, 4));
        assertEquals(3, BombScar.stageDue(40, 4));
        // Off: never.
        assertEquals(0, BombScar.stageDue(10_000, 0));
    }

    @Test
    void theRingIsReadBackFromTheCrater() {
        for (double s = 0; s <= 1.0001; s += 0.05) {
            BombScar.Shape sh = BombScar.Shape.of(s);
            assertEquals(sh.burn(), BombScar.burnFor(sh.crater()), 1, "size " + s);
        }
    }

    @Test
    void theCraterHealsLaterThanMostOfTheRing() {
        assertEquals(2, BombScar.stageOf(0, 6, 0.1));
        assertEquals(2, BombScar.stageOf(7, 6, 0.1));
        assertEquals(1, BombScar.stageOf(9, 6, 0.1));
        assertEquals(2, BombScar.stageOf(9, 6, 0.9));
    }

    @Test
    void everyColumnOfAScarLiesInOneOfItsChunks() {
        for (int[] at : new int[][] {{0, 0}, {15, 15}, {7, 8}, {-1, -17}, {-9130, 3010}, {31, 16}}) {
            for (double size : new double[] {0.15, 0.5, 1.0}) {
                int r = BombScar.Shape.of(size).burn();
                long[] chunks = BombScar.chunksOf(at[0], at[1], r);
                assertEquals(net.minecraft.world.level.ChunkPos.asLong(at[0] >> 4, at[1] >> 4), chunks[0], "its own chunk first");
                java.util.Set<Long> touched = new java.util.HashSet<>();
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (dx * dx + dz * dz <= r * r) {
                            touched.add(net.minecraft.world.level.ChunkPos.asLong((at[0] + dx) >> 4, (at[1] + dz) >> 4));
                        }
                    }
                }
                java.util.Set<Long> kept = new java.util.HashSet<>();
                for (long c : chunks) assertTrue(kept.add(c), "a chunk is owed once");
                assertEquals(touched, kept);
            }
        }
    }

    @Test
    void whatIsOwedComesBackAsItWasKept() {
        var owed = new it.unimi.dsi.fastutil.longs.Long2IntLinkedOpenHashMap();
        owed.put(5L, 0);
        owed.put(-7L, 143);
        owed.put(9L, BombScar.COLUMNS);
        var back = new it.unimi.dsi.fastutil.longs.Long2IntLinkedOpenHashMap();
        BombScar.Store.unpack(BombScar.Store.pack(owed), back);
        assertEquals(owed, back);
        assertArrayEquals(owed.keySet().toLongArray(), back.keySet().toLongArray(), "in the same order");
        // A chunk that was done is never dug again.
        back.clear();
        BombScar.Store.unpack(new long[] {3, BombScar.WHOLE, 4, 12}, back);
        assertFalse(back.containsKey(3L));
        assertEquals(12, back.get(4L));
    }
}
