// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which leaves a dead tree takes does not depend on which of two neighbouring trees is done first. */
class DeadTreesTest {

    /** A small wood: logs by tree, leaves anywhere round them. */
    private static final class Wood {
        final List<LongOpenHashSet> trees = new ArrayList<>();
        final LongOpenHashSet leaves = new LongOpenHashSet();

        Wood copy() {
            Wood w = new Wood();
            for (LongOpenHashSet t : trees) w.trees.add(new LongOpenHashSet(t));
            w.leaves.addAll(leaves);
            return w;
        }

        /** The pass over one dead tree, as {@link DeadTrees#kill} does it: the leaves in its box that are its own go. */
        void kill(int t) {
            kill(t, false);
        }

        /**
         * The same, and on acid ground ({@code remove}) its logs go too; then every leaf no log holds any more, by vanilla's
         * rule (a log within six steps through leaves), goes.
         */
        void kill(int t, boolean remove) {
            long[] own = trees.get(t).toLongArray();
            LongArrayList others = new LongArrayList();
            for (int i = 0; i < trees.size(); i++) if (i != t) others.addAll(trees.get(i));
            int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
            for (long k : own) {
                minX = Math.min(minX, BlockPos.getX(k)); maxX = Math.max(maxX, BlockPos.getX(k));
                minZ = Math.min(minZ, BlockPos.getZ(k)); maxZ = Math.max(maxZ, BlockPos.getZ(k));
                maxY = Math.max(maxY, BlockPos.getY(k));
            }
            int r = DeadTrees.REACH;
            LongArrayList taken = new LongArrayList();
            for (long k : leaves) {
                int x = BlockPos.getX(k), y = BlockPos.getY(k), z = BlockPos.getZ(k);
                if (x < minX - r || x > maxX + r || z < minZ - r || z > maxZ + r || y > maxY + r) continue;
                if (DeadTrees.owns(own, others, x, y, z)) taken.add(k);
            }
            for (int i = 0; i < taken.size(); i++) leaves.remove(taken.getLong(i));
            if (remove) trees.get(t).clear();
            LongOpenHashSet logs = new LongOpenHashSet();
            trees.forEach(logs::addAll);
            LongArrayList loose = new LongArrayList();
            for (long k : leaves) if (!held(k, logs)) loose.add(k);
            for (int i = 0; i < loose.size(); i++) leaves.remove(loose.getLong(i));
        }

        boolean held(long start, LongOpenHashSet logs) {
            LongOpenHashSet seen = new LongOpenHashSet();
            LongArrayList front = new LongArrayList();
            front.add(start);
            seen.add(start);
            int[][] d = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
            for (int step = 0; step < 6 && !front.isEmpty(); step++) {
                LongArrayList next = new LongArrayList();
                for (int i = 0; i < front.size(); i++) {
                    long p = front.getLong(i);
                    for (int[] o : d) {
                        long q = BlockPos.asLong(BlockPos.getX(p) + o[0], BlockPos.getY(p) + o[1], BlockPos.getZ(p) + o[2]);
                        if (!seen.add(q)) continue;
                        if (logs.contains(q)) return true;
                        if (leaves.contains(q)) next.add(q);
                    }
                }
                front = next;
            }
            return false;
        }
    }

    /** Two to four trees a few blocks apart, their crowns run into one another. */
    private static Wood wood(Random rng) {
        Wood w = new Wood();
        int n = 2 + rng.nextInt(3);
        for (int t = 0; t < n; t++) {
            int tx = rng.nextInt(9), tz = rng.nextInt(9), h = 4 + rng.nextInt(5);
            LongOpenHashSet logs = new LongOpenHashSet();
            for (int y = 1; y <= h; y++) logs.add(BlockPos.asLong(tx, y, tz));
            // a limb now and then
            if (rng.nextBoolean()) logs.add(BlockPos.asLong(tx + 1, h - 1, tz + 1));
            w.trees.add(logs);
        }
        LongOpenHashSet allLogs = new LongOpenHashSet();
        w.trees.forEach(allLogs::addAll);
        for (int x = -4; x <= 13; x++) {
            for (int z = -4; z <= 13; z++) {
                for (int y = 3; y <= 12; y++) {
                    long k = BlockPos.asLong(x, y, z);
                    if (!allLogs.contains(k) && rng.nextInt(10) < 7) w.leaves.add(k);
                }
            }
        }
        return w;
    }

    @Test
    void deadTreesTakeTheSameLeavesInEitherOrder() {
        Random rng = new Random(218);
        for (int trial = 0; trial < 200; trial++) {
            Wood w = wood(rng);
            int a = 0, b = 1;
            Wood ab = w.copy();
            ab.kill(a);
            ab.kill(b);
            Wood ba = w.copy();
            ba.kill(b);
            ba.kill(a);
            assertEquals(ab.leaves, ba.leaves, "trial " + trial);
        }
    }

    @Test
    void acidGroundTakesTheSameLeavesInEitherOrder() {
        Random rng = new Random(4242);
        for (int trial = 0; trial < 200; trial++) {
            Wood w = wood(rng);
            boolean both = trial % 2 == 0;
            Wood ab = w.copy();
            ab.kill(0, true);
            ab.kill(1, both);
            Wood ba = w.copy();
            ba.kill(1, both);
            ba.kill(0, true);
            assertEquals(ab.leaves, ba.leaves, "trial " + trial);
            assertEquals(ab.trees.get(1), ba.trees.get(1), "trial " + trial);
        }
    }

    @Test
    void aLivingTreeKeepsTheLeavesNearestIt() {
        Random rng = new Random(53);
        for (int trial = 0; trial < 100; trial++) {
            Wood w = wood(rng);
            long[] dead = w.trees.get(0).toLongArray(), living = w.trees.get(1).toLongArray();
            LongArrayList others = new LongArrayList();
            for (int i = 1; i < w.trees.size(); i++) others.addAll(w.trees.get(i));
            for (long k : w.leaves) {
                int x = BlockPos.getX(k), y = BlockPos.getY(k), z = BlockPos.getZ(k);
                int dLiving = Integer.MAX_VALUE, dDead = Integer.MAX_VALUE;
                for (long l : living) dLiving = Math.min(dLiving, d2(l, x, y, z));
                for (long l : dead) dDead = Math.min(dDead, d2(l, x, y, z));
                if (dLiving < dDead) assertTrue(!DeadTrees.owns(dead, others, x, y, z), "trial " + trial);
            }
        }
    }

    private static int d2(long k, int x, int y, int z) {
        int dx = BlockPos.getX(k) - x, dy = BlockPos.getY(k) - y, dz = BlockPos.getZ(k) - z;
        return dx * dx + dy * dy + dz * dz;
    }
}
