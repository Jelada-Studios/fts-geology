// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/**
 * The pure rule of which blocks make up the tree a lava flow has touched (round 355, item L5): a tree the lava touches
 * or lights goes entirely, trunk, boughs and crown, rather than burning down in the game's own fire to a few charred
 * logs and floating leaves. No world, no Minecraft: the server's {@code LavaTouch} answers {@link World} and does the
 * removing.
 *
 * <h2>The rule</h2>
 * <ol>
 *   <li><b>The trunk.</b> From a log, every log joined to it edge or corner (a crown's boughs join their trunk at a
 *       corner as often as at a face), at most {@link #MOST_LOGS}. From a leaf, the nearest log the crown leads to,
 *       through leaves only and at most {@link #LEAF_REACH} steps, the way the game counts a leaf's distance.</li>
 *   <li><b>Nothing built.</b> A log with wood a player shapes against one of its faces (planks, stripped logs, stairs,
 *       a door, leaves set to stay) is a post or a beam of something built: the whole find is refused, the tree
 *       included, and nothing is taken. So is one past the log limit, and one reaching land not loaded.</li>
 *   <li><b>The crown.</b> From all the trunk's logs at once, leaves joined face to face, a step at a time, up to
 *       {@link #LEAF_REACH} steps; a leaf is the tree's only where its own distance to a log is no shorter than the
 *       steps taken to it (no other tree's log is nearer). Only natural leaves count: leaves set to stay are never
 *       taken, and stop the walk.</li>
 *   <li><b>A tree, not a pile of logs.</b> Fewer than {@link #FEWEST_LEAVES} of its own leaves and it is no tree (a
 *       log cabin, a log post, a stump): refused.</li>
 *   <li><b>A bound.</b> At most {@code cap} blocks: all the logs, then the crown nearest first. What is left of a
 *       very big crown has lost its logs and rots away in the game's own time.</li>
 * </ol>
 * The blocks come back in the order they go: the crown outermost first, then the trunk top down, so a tree seems to
 * burn from its leaves in and its trunk falls last.
 */
public final class TreeFill {

    private TreeFill() {
    }

    /** What a block is to the rule. */
    public static final int OTHER = 0, LOG = 1, LEAF = 2, BUILT = 3, UNKNOWN = 4;

    /** The most logs one tree has (an old baobab or sequoia with its roots, BIG_TREES), how far a crown reaches. */
    public static final int MOST_LOGS = 384, LEAF_REACH = 6;
    /** The fewest leaves of its own a tree has. */
    public static final int FEWEST_LEAVES = 4;
    /** The most blocks a find takes by default: a great plane has a thousand leaves. */
    public static final int CAP = 1600;

    /** Why a find was refused. */
    public static final int OK = 0, NO_TREE = 1, BUILT_BY = 2, TOO_BIG = 3, BARE = 4, NOT_LOADED = 5;

    /** The world as the rule sees it. */
    public interface World {
        /** {@link #OTHER}, {@link #LOG}, {@link #LEAF} (natural), {@link #BUILT} or {@link #UNKNOWN} (not loaded). */
        int kind(int x, int y, int z);

        /** A natural leaf's own distance to the nearest log, 1 to 7, as the game keeps it; 7 where it has none. */
        int leafDistance(int x, int y, int z);
    }

    /** What a find gives: the blocks in the order they go (packed as {@link #pack}), or why it was refused. */
    public static final class Result {
        public final int why;
        public final long[] blocks;
        public final int logs, leaves;

        Result(int why, long[] blocks, int logs, int leaves) {
            this.why = why;
            this.blocks = blocks;
            this.logs = logs;
            this.leaves = leaves;
        }

        public boolean ok() {
            return why == OK;
        }
    }

    private static final long[] NONE = new long[0];

    private static Result refuse(int why) {
        return new Result(why, NONE, 0, 0);
    }

    /** A block position packed the way the game packs one (26 bits x, 26 bits z, 12 bits y). */
    public static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFFL);
    }

    public static int x(long p) {
        return (int) (p >> 38);
    }

    public static int y(long p) {
        return (int) (p << 52 >> 52);
    }

    public static int z(long p) {
        return (int) (p << 26 >> 38);
    }

    private static final int[] FX = {1, -1, 0, 0, 0, 0}, FY = {0, 0, 1, -1, 0, 0}, FZ = {0, 0, 0, 0, 1, -1};

    /** The tree the block at {@code x, y, z} is part of, at most {@code cap} blocks; refused as the rule says. */
    public static Result find(World w, int x, int y, int z, int cap) {
        int k = w.kind(x, y, z);
        long start;
        if (k == LOG) {
            start = pack(x, y, z);
        } else if (k == LEAF) {
            start = logOf(w, x, y, z);
            if (start == Long.MIN_VALUE) return refuse(NO_TREE);
            if (start == Long.MAX_VALUE) return refuse(NOT_LOADED);
        } else {
            return refuse(k == UNKNOWN ? NOT_LOADED : NO_TREE);
        }

        // 1-2: the trunk and its boughs, edge and corner, none against built wood.
        LongArrayList logs = new LongArrayList();
        LongOpenHashSet seen = new LongOpenHashSet();
        LongArrayFIFOQueue q = new LongArrayFIFOQueue();
        seen.add(start);
        q.enqueue(start);
        while (!q.isEmpty()) {
            long p = q.dequeueLong();
            logs.add(p);
            if (logs.size() > MOST_LOGS) return refuse(TOO_BIG);
            int px = x(p), py = y(p), pz = z(p);
            for (int f = 0; f < 6; f++) {
                int fk = w.kind(px + FX[f], py + FY[f], pz + FZ[f]);
                if (fk == BUILT) return refuse(BUILT_BY);
                if (fk == UNKNOWN) return refuse(NOT_LOADED);
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        long n = pack(px + dx, py + dy, pz + dz);
                        if (seen.contains(n)) continue;
                        int nk = w.kind(px + dx, py + dy, pz + dz);
                        if (nk == UNKNOWN) return refuse(NOT_LOADED);
                        if (nk != LOG) continue;
                        seen.add(n);
                        q.enqueue(n);
                    }
                }
            }
        }

        // 3: the crown, from all the logs at once, a leaf the tree's where no other log is nearer.
        LongArrayList leaves = new LongArrayList();
        Long2IntOpenHashMap step = new Long2IntOpenHashMap();
        for (int i = 0; i < logs.size(); i++) step.put(logs.getLong(i), 0);
        LongArrayFIFOQueue lq = new LongArrayFIFOQueue();
        for (int i = 0; i < logs.size(); i++) lq.enqueue(logs.getLong(i));
        while (!lq.isEmpty()) {
            long p = lq.dequeueLong();
            int d = step.get(p) + 1;
            if (d > LEAF_REACH) continue;
            int px = x(p), py = y(p), pz = z(p);
            for (int f = 0; f < 6; f++) {
                int nx = px + FX[f], ny = py + FY[f], nz = pz + FZ[f];
                long n = pack(nx, ny, nz);
                if (step.containsKey(n)) continue;
                if (w.kind(nx, ny, nz) != LEAF) continue;
                step.put(n, d);
                if (w.leafDistance(nx, ny, nz) < d) continue; // another tree's log is nearer: its leaf, left
                leaves.add(n);
                lq.enqueue(n);
            }
        }

        // 4: a tree has a crown of its own.
        if (leaves.size() < FEWEST_LEAVES) return refuse(BARE);

        // 5: the bound, and the order they go in: the crown outermost first, then the trunk top down.
        int keepLeaves = Math.max(0, Math.min(leaves.size(), cap - logs.size()));
        long[] out = new long[logs.size() + keepLeaves];
        int o = 0;
        for (int i = keepLeaves - 1; i >= 0; i--) out[o++] = leaves.getLong(i);
        long[] trunk = logs.toLongArray();
        sortTopDown(trunk);
        for (long p : trunk) out[o++] = p;
        return new Result(OK, out, logs.size(), keepLeaves);
    }

    /** The tree a leaf hangs from: the nearest log through leaves, MIN_VALUE where none, MAX_VALUE where land is missing. */
    private static long logOf(World w, int x, int y, int z) {
        LongOpenHashSet seen = new LongOpenHashSet();
        LongArrayFIFOQueue q = new LongArrayFIFOQueue();
        Long2IntOpenHashMap step = new Long2IntOpenHashMap();
        long s = pack(x, y, z);
        seen.add(s);
        step.put(s, 0);
        q.enqueue(s);
        while (!q.isEmpty()) {
            long p = q.dequeueLong();
            int d = step.get(p) + 1;
            if (d > LEAF_REACH) continue;
            int px = x(p), py = y(p), pz = z(p);
            for (int f = 0; f < 6; f++) {
                int nx = px + FX[f], ny = py + FY[f], nz = pz + FZ[f];
                long n = pack(nx, ny, nz);
                if (!seen.add(n)) continue;
                int k = w.kind(nx, ny, nz);
                if (k == LOG) return n;
                if (k == UNKNOWN) return Long.MAX_VALUE;
                if (k != LEAF) continue;
                step.put(n, d);
                q.enqueue(n);
            }
        }
        return Long.MIN_VALUE;
    }

    /** Highest first; the same height in packed order, so the result does not hang on hashing. */
    private static void sortTopDown(long[] a) {
        for (int i = 1; i < a.length; i++) {
            long v = a[i];
            int j = i - 1;
            while (j >= 0 && after(a[j], v)) {
                a[j + 1] = a[j];
                j--;
            }
            a[j + 1] = v;
        }
    }

    private static boolean after(long a, long b) {
        int ya = y(a), yb = y(b);
        return ya != yb ? ya < yb : a > b;
    }
}
