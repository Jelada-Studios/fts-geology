// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Which blocks make up the tree a lava flow touched (round 355, item L5). */
class TreeFillTest {

    /** A small world of kinds; leaf distances counted as the game counts them, through leaves, at most 7. */
    static final class Box implements TreeFill.World {
        final Long2IntOpenHashMap kind = new Long2IntOpenHashMap();
        Long2IntOpenHashMap dist;
        int loadedFromX = Integer.MIN_VALUE;

        void set(int x, int y, int z, int k) {
            kind.put(TreeFill.pack(x, y, z), k);
            dist = null;
        }

        /** A spruce-like tree: a trunk {@code h} tall from y 1, a crown of radius 2 round its upper part, a tip. */
        void tree(int x, int z, int h) {
            for (int y = 1; y <= h; y++) set(x, y, z, TreeFill.LOG);
            for (int y = 3; y <= h; y++) {
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        if (dx == 0 && dz == 0 || Math.abs(dx) + Math.abs(dz) > 3) continue;
                        if (kind.get(TreeFill.pack(x + dx, y, z + dz)) == TreeFill.OTHER) set(x + dx, y, z + dz, TreeFill.LEAF);
                    }
                }
            }
            set(x, h + 1, z, TreeFill.LEAF);
        }

        @Override
        public int kind(int x, int y, int z) {
            if (x < loadedFromX) return TreeFill.UNKNOWN;
            return kind.get(TreeFill.pack(x, y, z));
        }

        @Override
        public int leafDistance(int x, int y, int z) {
            if (dist == null) count();
            int d = dist.get(TreeFill.pack(x, y, z));
            return d == 0 ? 7 : d;
        }

        private void count() {
            dist = new Long2IntOpenHashMap();
            LongArrayFIFOQueue q = new LongArrayFIFOQueue();
            for (var e : kind.long2IntEntrySet()) {
                if (e.getIntValue() == TreeFill.LOG) q.enqueue(e.getLongKey());
            }
            Long2IntOpenHashMap step = new Long2IntOpenHashMap();
            while (!q.isEmpty()) {
                long p = q.dequeueLong();
                int d = step.get(p) + 1;
                if (d > 7) continue;
                int[][] f = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
                for (int[] o : f) {
                    long n = TreeFill.pack(TreeFill.x(p) + o[0], TreeFill.y(p) + o[1], TreeFill.z(p) + o[2]);
                    if (kind.get(n) != TreeFill.LEAF || dist.containsKey(n)) continue;
                    dist.put(n, d);
                    step.put(n, d);
                    q.enqueue(n);
                }
            }
        }

        int count(int k) {
            int n = 0;
            for (int v : kind.values()) if (v == k) n++;
            return n;
        }
    }

    private static LongOpenHashSet set(long[] a) {
        LongOpenHashSet s = new LongOpenHashSet();
        for (long p : a) s.add(p);
        return s;
    }

    @Test
    void packingRoundTrips() {
        long p = TreeFill.pack(-8484, -61, 1956);
        assertEquals(-8484, TreeFill.x(p));
        assertEquals(-61, TreeFill.y(p));
        assertEquals(1956, TreeFill.z(p));
        long q = TreeFill.pack(30_000_000, 640, -30_000_000);
        assertEquals(30_000_000, TreeFill.x(q));
        assertEquals(640, TreeFill.y(q));
        assertEquals(-30_000_000, TreeFill.z(q));
    }

    @Test
    void aWholeTreeFromItsTrunkOrFromALeaf() {
        Box b = new Box();
        b.tree(0, 0, 8);
        int logs = b.count(TreeFill.LOG), leaves = b.count(TreeFill.LEAF);
        TreeFill.Result r = TreeFill.find(b, 0, 1, 0, TreeFill.CAP);
        assertTrue(r.ok());
        assertEquals(logs, r.logs);
        assertEquals(leaves, r.leaves);
        assertEquals(logs + leaves, r.blocks.length);
        // From the outermost leaf the same tree.
        TreeFill.Result fromLeaf = TreeFill.find(b, 2, 5, 1, TreeFill.CAP);
        assertTrue(fromLeaf.ok());
        assertEquals(set(r.blocks), set(fromLeaf.blocks));
        // The crown goes first, the trunk last and top down.
        for (int i = 0; i < leaves; i++) assertEquals(TreeFill.LEAF, b.kind(TreeFill.x(r.blocks[i]), TreeFill.y(r.blocks[i]), TreeFill.z(r.blocks[i])));
        for (int i = leaves; i < r.blocks.length; i++) assertEquals(8 - (i - leaves), TreeFill.y(r.blocks[i]));
    }

    @Test
    void touchingCrownsArePartedAtTheirMiddle() {
        Box b = new Box();
        b.tree(0, 0, 8);
        b.tree(4, 0, 8);   // crowns meet at x 2
        TreeFill.Result r = TreeFill.find(b, 0, 2, 0, TreeFill.CAP);
        assertTrue(r.ok());
        for (long p : r.blocks) {
            assertTrue(TreeFill.x(p) <= 2, "a block of the other tree was taken at x " + TreeFill.x(p));
            if (b.kind(TreeFill.x(p), TreeFill.y(p), TreeFill.z(p)) == TreeFill.LOG) assertEquals(0, TreeFill.x(p));
        }
        // The other trunk and its near crown stay.
        assertFalse(set(r.blocks).contains(TreeFill.pack(4, 2, 0)));
        assertFalse(set(r.blocks).contains(TreeFill.pack(3, 5, 0)));
    }

    @Test
    void aPostOrALogCabinIsNoTree() {
        Box b = new Box();
        for (int y = 1; y <= 4; y++) b.set(0, y, 0, TreeFill.LOG);
        assertEquals(TreeFill.BARE, TreeFill.find(b, 0, 2, 0, TreeFill.CAP).why);
        // Three leaves on it are still too few.
        b.set(1, 4, 0, TreeFill.LEAF);
        b.set(-1, 4, 0, TreeFill.LEAF);
        b.set(0, 5, 0, TreeFill.LEAF);
        assertEquals(TreeFill.BARE, TreeFill.find(b, 0, 2, 0, TreeFill.CAP).why);
        // Leaves set to stay (a hedge on a log frame) are built, not a crown.
        Box h = new Box();
        for (int y = 1; y <= 4; y++) h.set(0, y, 0, TreeFill.LOG);
        for (int dx = -1; dx <= 1; dx += 2) for (int y = 3; y <= 4; y++) h.set(dx, y, 0, TreeFill.BUILT);
        assertEquals(TreeFill.BUILT_BY, TreeFill.find(h, 0, 2, 0, TreeFill.CAP).why);
    }

    @Test
    void aTreeAgainstBuiltWoodIsLeft() {
        Box b = new Box();
        b.tree(0, 0, 8);
        b.set(1, 1, 0, TreeFill.BUILT);   // a plank wall against the foot of the trunk
        TreeFill.Result r = TreeFill.find(b, 2, 5, 1, TreeFill.CAP);
        assertEquals(TreeFill.BUILT_BY, r.why);
        assertEquals(0, r.blocks.length);
    }

    @Test
    void aHutBesideACrownStays() {
        Box b = new Box();
        b.tree(0, 0, 8);
        // A hut two blocks off the trunk: a log corner post with planks, the crown's edge touching the post.
        for (int y = 1; y <= 5; y++) {
            b.set(3, y, 0, TreeFill.LOG);
            b.set(4, y, 0, TreeFill.BUILT);
            b.set(3, y, 1, TreeFill.BUILT);
        }
        TreeFill.Result r = TreeFill.find(b, 0, 2, 0, TreeFill.CAP);
        assertTrue(r.ok());
        LongOpenHashSet got = set(r.blocks);
        for (int y = 1; y <= 5; y++) assertFalse(got.contains(TreeFill.pack(3, y, 0)), "the hut's post was taken");
        // The hut's post seen from the lava is refused.
        assertEquals(TreeFill.BUILT_BY, TreeFill.find(b, 3, 2, 0, TreeFill.CAP).why);
    }

    @Test
    void boughsJoinedAtACornerGoWithTheTrunk() {
        Box b = new Box();
        b.tree(0, 0, 8);
        b.set(1, 6, 1, TreeFill.LOG);   // a bough off the trunk's corner
        b.set(2, 7, 2, TreeFill.LOG);
        TreeFill.Result r = TreeFill.find(b, 0, 1, 0, TreeFill.CAP);
        assertTrue(r.ok());
        assertTrue(set(r.blocks).contains(TreeFill.pack(2, 7, 2)));
        assertEquals(10, r.logs);
    }

    @Test
    void aBigCrownIsCutAtTheCapTrunkFirst() {
        Box b = new Box();
        b.tree(0, 0, 8);
        int logs = b.count(TreeFill.LOG);
        TreeFill.Result r = TreeFill.find(b, 0, 1, 0, logs + 5);
        assertTrue(r.ok());
        assertEquals(logs, r.logs);
        assertEquals(5, r.leaves);
        // The kept leaves are the nearest ones: each touches a log or a kept leaf.
        LongOpenHashSet got = set(r.blocks);
        for (int i = 0; i < r.leaves; i++) {
            long p = r.blocks[i];
            assertEquals(1, b.leafDistance(TreeFill.x(p), TreeFill.y(p), TreeFill.z(p)));
        }
        assertTrue(got.size() == r.blocks.length);
    }

    @Test
    void landNotLoadedRefusesTheFind() {
        Box b = new Box();
        b.tree(0, 0, 8);
        b.loadedFromX = -1;   // the crown's west edge is out of reach: fine; a log next to unloaded land is not
        assertTrue(TreeFill.find(b, 0, 1, 0, TreeFill.CAP).ok());
        b.loadedFromX = 0;
        assertEquals(TreeFill.NOT_LOADED, TreeFill.find(b, 0, 1, 0, TreeFill.CAP).why);
    }

    @Test
    void groundAndOrphanLeavesAreNoTree() {
        Box b = new Box();
        assertEquals(TreeFill.NO_TREE, TreeFill.find(b, 0, 0, 0, TreeFill.CAP).why);
        b.set(0, 5, 0, TreeFill.LEAF);
        b.set(1, 5, 0, TreeFill.LEAF);
        assertEquals(TreeFill.NO_TREE, TreeFill.find(b, 0, 5, 0, TreeFill.CAP).why);
    }
}
