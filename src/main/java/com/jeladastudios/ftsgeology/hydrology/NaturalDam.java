// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;

/**
 * How long a dam of a lahar's or a landslide's own debris holds a river, and how it goes (round 409). Pure numbers, so
 * they can be tested; {@link Reservoirs} does the rest.
 *
 * <p>Half of such dams are gone within some ten days and most within a year, by catalogues of the ones that formed
 * (Costa and Schuster 1988 and later ones): a lognormal, its median eleven and a half days, spread so wide that some go
 * in an hour and some stand for good. The commonest end is the lake running over the top and cutting its way down:
 * slowly at first while the water finds its course, then fast. The gap ends about twice as wide as it is deep. A game
 * day stands for a day here, held between {@link #SOONEST} and {@link #LATEST}, so that a dam can be seen to fill and
 * to go.</p>
 */
public final class NaturalDam {

    private NaturalDam() {}

    /** The median life in days, the spread of its logarithm, and the share of the dams that stand for good. */
    static final double MEDIAN = 11.5, SPREAD = 3.43, STANDS = 0.15;
    /** The shortest and the longest life given, days. */
    static final double SOONEST = 0.2, LATEST = 60.0;
    /** What of the height is cut slowly before the breach runs away, and ticks to a block then and after. */
    static final double SLOW_SHARE = 0.6;
    static final int SLOW_TICKS = 2400, FAST_TICKS = 600;

    /**
     * Days a dam stands once its lake is full; infinite for one that stands for good.
     *
     * @param roll  a number from 0 to 1
     * @param gauss a number of the normal distribution
     */
    static double days(double roll, double gauss) {
        if (roll < STANDS) return Double.POSITIVE_INFINITY;
        return Math.max(SOONEST, Math.min(LATEST, MEDIAN * Math.exp(SPREAD * gauss)));
    }

    /** Ticks to the next block of the cut, {@code cut} of a height of {@code height} blocks being gone. */
    static int ticksToNext(int cut, int height) {
        return fast(cut, height) ? FAST_TICKS : SLOW_TICKS;
    }

    /** Whether the breach has begun to run away. */
    static boolean fast(int cut, int height) {
        return cut >= SLOW_SHARE * height;
    }

    /** How far to each side of its middle a gap reaches in a dam this high: twice as wide as high in all, three at least. */
    static int halfWidth(int height) {
        return Math.max(1, height);
    }

    // ------------------------------------------------------------------ where it cuts the river

    /** No height. */
    static final int NONE = Integer.MIN_VALUE;
    /** Most columns of debris taken for one dam, and most of the river followed to each side of it. */
    static final int LOBE_MOST = 4096, BODY_MOST = 1500;
    /** Least of the river there has to be to each side, columns: less is a puddle left between the mud. */
    static final int BODY_LEAST = 6;
    private static final int[] DX = {1, -1, 0, 0}, DZ = {0, 0, 1, -1};

    /** The river's topmost water in a column, looked for round a height; {@link #NONE} where there is none. */
    interface Water {
        int top(int x, int z, int near);
    }

    static long key(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }

    static int kx(long k) {
        return (int) (k >> 32);
    }

    static int kz(long k) {
        return (int) k;
    }

    /**
     * The way over a dam that asks the water to rise least.
     *
     * @param crest the highest block on that way: water standing over it runs out
     * @param path  its columns, from the lake's side down the river
     */
    record Way(int crest, long[] path) {}

    /**
     * Debris that cuts a river in two.
     *
     * @param lobe the debris's columns, all that hang together
     * @param up   of those, the ones the river upstream stands against, and {@code down} the ones downstream
     * @param seed the upstream water's column beside the dam that stands highest, its surface at {@code base}
     * @param below the river's surface at the foot of the dam
     * @param river the river's columns downstream, each with its topmost water
     */
    record Cut(LongOpenHashSet lobe, long[] up, long[] down, long seed, int base, int below, Long2IntOpenHashMap river, Way way) {}

    /** A stretch of the river that stands against the debris. */
    private static final class Body {
        final Long2IntOpenHashMap water = new Long2IntOpenHashMap();
        final LongOpenHashSet edge = new LongOpenHashSet();
        long seed;
        int high = NONE;
        double sum;

        /** How high its water stands taken all together: a level reach is told up from down by what lies further along it. */
        double mean() {
            return sum / water.size();
        }
    }

    /**
     * Whether debris cuts a river in two, and the dam it is then. The river's stretches that stand against it are
     * followed each along the water; where the debris lies in the river's own bed all the way from a higher one to a
     * lower, the river is cut, whatever its slope and however long the debris is: a wall a player builds is thin and
     * its water nearly level on both sides, a lahar's mud lies tens of blocks down a falling stream.
     *
     * @param tops  each column of the debris to its topmost block
     * @param inBed those of its columns that lie in the river's bed
     * @param least blocks its lowest place has to stand over the water upstream
     * @return the largest river so cut, or null
     */
    static Cut find(Long2IntMap tops, LongOpenHashSet inBed, Water water, int least) {
        List<Body> bodies = new ArrayList<>();
        for (long k : inBed) {
            int top = tops.get(k);
            for (int d = 0; d < 4; d++) {
                int x = kx(k) + DX[d], z = kz(k) + DZ[d];
                long n = key(x, z);
                if (tops.containsKey(n)) continue;
                Body b = null;
                for (Body o : bodies) if (o.water.containsKey(n)) b = o;
                if (b == null) {
                    int w = water.top(x, z, top);
                    if (w == NONE || bodies.size() >= 24) continue;
                    b = follow(n, w, tops, water);
                    bodies.add(b);
                }
                int w = b.water.get(n);
                b.edge.add(k);
                if (w > b.high) {
                    b.high = w;
                    b.seed = n;
                }
            }
        }
        Cut best = null;
        int most = 0;
        for (Body up : bodies) {
            if (up.water.size() < BODY_LEAST || up.water.size() <= most) continue;
            LongOpenHashSet bed = joined(up.edge, inBed);
            Body down = null;
            for (Body b : bodies) {
                if (b == up || b.water.size() < BODY_LEAST || b.high > up.high || b.mean() > up.mean()) continue;
                boolean meets = false;
                for (long k : b.edge) meets |= bed.contains(k);
                if (meets && (down == null || b.water.size() > down.water.size())) down = b;
            }
            if (down == null) continue;
            LongOpenHashSet lobe = joined(up.edge, tops.keySet());
            long[] from = up.edge.toLongArray(), to = down.edge.toLongArray();
            Way way = way(tops, lobe, from, to);
            if (way == null || way.crest() - up.high < least) continue;
            most = up.water.size();
            best = new Cut(lobe, from, to, up.seed, up.high, down.high, down.water, way);
        }
        return best;
    }

    /** The river from one of its columns, along its water up and down, but not over the debris. */
    private static Body follow(long from, int top, Long2IntMap tops, Water water) {
        Body b = new Body();
        LongArrayFIFOQueue todo = new LongArrayFIFOQueue();
        b.water.put(from, top);
        b.sum = top;
        todo.enqueue(from);
        while (!todo.isEmpty() && b.water.size() < BODY_MOST) {
            long k = todo.dequeueLong();
            for (int d = 0; d < 4; d++) {
                int x = kx(k) + DX[d], z = kz(k) + DZ[d];
                long n = key(x, z);
                if (b.water.containsKey(n) || tops.containsKey(n)) continue;
                int w = water.top(x, z, b.water.get(k));
                if (w == NONE) continue;
                b.water.put(n, w);
                b.sum += w;
                todo.enqueue(n);
            }
        }
        return b;
    }

    /** What of {@code all} hangs together with {@code from}, side by side. */
    private static LongOpenHashSet joined(LongOpenHashSet from, LongCollection all) {
        LongOpenHashSet out = new LongOpenHashSet(from);
        LongArrayFIFOQueue todo = new LongArrayFIFOQueue();
        for (long k : from) todo.enqueue(k);
        while (!todo.isEmpty() && out.size() < LOBE_MOST) {
            long k = todo.dequeueLong();
            for (int d = 0; d < 4; d++) {
                long n = key(kx(k) + DX[d], kz(k) + DZ[d]);
                if (all.contains(n) && out.add(n)) todo.enqueue(n);
            }
        }
        return out;
    }

    /**
     * The lowest way over the debris from its upper edge to its lower: of all ways the one whose highest block is
     * lowest, and of those the shortest. Null where the two do not hang together.
     */
    static Way way(Long2IntMap tops, LongOpenHashSet lobe, long[] up, long[] down) {
        Long2IntOpenHashMap high = new Long2IntOpenHashMap();
        high.defaultReturnValue(Integer.MAX_VALUE);
        Long2LongOpenHashMap from = new Long2LongOpenHashMap();
        LongOpenHashSet done = new LongOpenHashSet(), ends = new LongOpenHashSet(down);
        PriorityQueue<long[]> todo = new PriorityQueue<>((a, b) -> a[0] != b[0] ? Long.compare(a[0], b[0]) : Long.compare(a[1], b[1]));
        for (long k : up) {
            if (!lobe.contains(k)) continue;
            high.put(k, tops.get(k));
            todo.add(new long[] {tops.get(k), 0, k});
        }
        while (!todo.isEmpty()) {
            long[] at = todo.poll();
            long k = at[2];
            if (!done.add(k)) continue;
            if (ends.contains(k)) {
                LongArrayList path = new LongArrayList();
                path.add(k);
                while (from.containsKey(k)) path.add(k = from.get(k));
                long[] p = new long[path.size()];
                for (int i = 0; i < p.length; i++) p[i] = path.getLong(p.length - 1 - i);
                return new Way((int) at[0], p);
            }
            for (int d = 0; d < 4; d++) {
                long n = key(kx(k) + DX[d], kz(k) + DZ[d]);
                if (!lobe.contains(n) || done.contains(n)) continue;
                int h = Math.max((int) at[0], tops.get(n));
                if (h >= high.get(n)) continue;
                high.put(n, h);
                from.put(n, k);
                todo.add(new long[] {h, at[1] + 1, n});
            }
        }
        return null;
    }
}
