// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.ObjectIterator;

import java.util.Arrays;

/**
 * The arrival field the client draws a flow's edge from (client-smooth design section 2.1), worked out on the server
 * from when the model's cells first held lava. Nothing of the game in it.
 *
 * <h2>Arrivals of live columns</h2>
 * A column's lava comes as a whole cell: the model has none in it, then a layer over all of it. Its arrival is the
 * tick its cell first held lava: the drawn edge, the contour {@code arrive = now} between column centres, passes the
 * column's centre then, and its far side half a pace later, delayed per pixel by up to {@link #lobe} ticks of noise.
 * The column's block must not stand ahead of the drawn edge (design 2.4, rule 2), so the driver writes a column's
 * first lava no sooner than {@link #showAt}: its arrival, half a pace and the lobes. The pace is the ticks a block the
 * front took to get there: the most of the ticks a block from each neighbour that had lava before it (the steepest way
 * across the arrivals; a straight front seen from a diagonal neighbour would seem faster by the root of two). Once a
 * column has an arrival it keeps it.
 *
 * <h2>The ring ahead</h2>
 * For one and two columns ahead of the awake front cells, the arrival is foretold from the front's pace: a front
 * cell's arrival plus its pace times the distance. So the edge moves on between snapshots at the front's own speed.
 * No foretold arrival is earlier than the next snapshot can come in time to say otherwise ({@code tick + nextIn + 2},
 * stepped up to a multiple of {@link #STEP} ticks, and a pace more for the second column): a front that is late holds
 * at the ring's first column, it does not run on. A foretold arrival still beyond the next snapshot is kept as it was
 * told unless the new one is sooner, so that a ring held back is not sent again every snapshot.
 * A column ahead of sleeping cells only (a stalled front) is not foretold at all, and the edge holds where it is.
 * When a ring column then goes live, its arrival is never set earlier than this snapshot if the one foretold was
 * still to come, so the edge catches up within a tick or two rather than at once.
 *
 * <h2>Cost</h2>
 * A snapshot looks at every live column and at the ring round every front cell, and the rings of neighbouring front
 * cells overlap, each ring column met by up to 24 of them: a thin sheet of 1600 live columns has 800 front cells and
 * 19 000 such meetings a snapshot. So the ring works on sheets of 16 by 16 columns, plain arrays marking the live
 * columns, the ones the driver has called open or shut (it is asked once a column a snapshot) and the soonest arrival
 * so far, and the map of what was told last time is read once a column, not once a meeting. Round 340: with {@code
 * java.util.HashMap} a boxed key {@code x << 32 | z} hashed to {@code x ^ z}, every column on a diagonal fell in one
 * bucket and the buckets turned into trees that compare keys by reflection; a flow of 760 front cells spent 0.66 ms a
 * tick on its field, most of it here.
 */
public final class LavaArrivals {

    /** How far ahead of the noise-free edge the lobes reach, as a share of a block's pace: {@link #lobe}. */
    public static final double LOBE = 0.35;
    /** Ticks a block the front is held to, at the fastest and the slowest. */
    public static final double FASTEST = 2.0, SLOWEST = 12000.0;
    /** The pace taken before any is measured, ticks a block. */
    public static final double FIRST_PACE = 100.0;
    /** How many columns ahead of the front the ring reaches. */
    public static final int RING = 2;
    /** Ticks the hold at the ring is stepped by, so that a held ring column is sent again only now and then. */
    public static final long STEP = 20;

    /** Whether lava could go into a column at all (ground known and not water, not a trunk), for the ring. */
    public interface Open {
        boolean open(int x, int z);
    }

    /** Where the ring's arrivals go. */
    public interface Sink {
        void ring(int x, int z, long arrive);
    }

    private static final class Col {
        long liveTick, arrive, seen;
        double pace;
        boolean awake;
    }

    /** No arrival told: the maps' default. */
    private static final long NONE = Long.MIN_VALUE;

    private final Long2ObjectOpenHashMap<Col> live = new Long2ObjectOpenHashMap<>();
    private Long2LongOpenHashMap lastRing = newRing();

    /** What the ring marks on a column: live, found open, found shut, given an arrival. */
    private static final byte LIVE = 1, OPEN = 2, SHUT = 4, MADE = 8;
    /** The ring's offsets round a front cell, its distance and which ring it is in (1 or 2). */
    private static final int[] RDX, RDZ, RING_OF;
    private static final double[] RDIST;

    static {
        int n = (2 * RING + 1) * (2 * RING + 1) - 1;
        RDX = new int[n];
        RDZ = new int[n];
        RING_OF = new int[n];
        RDIST = new double[n];
        int i = 0;
        for (int dz = -RING; dz <= RING; dz++) {
            for (int dx = -RING; dx <= RING; dx++) {
                if (dx == 0 && dz == 0) continue;
                RDX[i] = dx;
                RDZ[i] = dz;
                RING_OF[i] = Math.max(Math.abs(dx), Math.abs(dz));
                RDIST[i] = Math.sqrt(dx * dx + dz * dz);
                i++;
            }
        }
    }

    /** The ring's marks on a sheet of 16 by 16 columns; cleared when first used in a snapshot. */
    private static final class Sheet {
        final byte[] mark = new byte[256];
        final long[] best = new long[256];
        long stamp = Long.MIN_VALUE;
    }

    private final Long2ObjectOpenHashMap<Sheet> sheets = new Long2ObjectOpenHashMap<>();
    private long stamp;
    private Sheet lastSheet;
    private long lastSheetKey = Long.MIN_VALUE;
    /** Columns given an arrival this snapshot, in the order they were first given one. */
    private final LongArrayList madeCols = new LongArrayList();
    private long tick;
    private int nextIn = 5;
    private double flowPace = FIRST_PACE;
    private long fronts;

    private static Long2LongOpenHashMap newRing() {
        Long2LongOpenHashMap m = new Long2LongOpenHashMap();
        m.defaultReturnValue(NONE);
        return m;
    }

    public static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    /** Ticks the edge's noise may hold a pixel back: {@link #LOBE} of the front's pace. */
    public int lobe() {
        return (int) Math.round(LOBE * flowPace);
    }

    /** The front's pace over the flow, ticks a block, a running mean of the cells that went live. */
    public double pace() {
        return flowPace;
    }

    /** Awake front cells at the last ring. */
    public long fronts() {
        return fronts;
    }

    public void begin(long tick, int nextIn) {
        this.tick = tick;
        this.nextIn = nextIn;
    }

    /**
     * A live column at this snapshot; {@code liveTick} the game tick its cell first held lava (for one already known,
     * not looked at). Its arrival, absolute ticks.
     */
    public long live(int x, int z, long liveTick, boolean awake) {
        long k = key(x, z);
        Col c = live.get(k);
        if (c == null) {
            c = new Col();
            c.liveTick = Math.min(liveTick, tick);
            double pace = Double.NaN;
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    if (dx == 0 && dz == 0) continue;
                    Col n = live.get(key(x + dx, z + dz));
                    if (n == null || n.liveTick >= c.liveTick) continue;
                    double p = (c.liveTick - n.liveTick) / (dx != 0 && dz != 0 ? Math.sqrt(2.0) : 1.0);
                    if (Double.isNaN(pace) || p > pace) pace = p;
                }
            }
            if (Double.isNaN(pace)) pace = flowPace;
            pace = Math.max(FASTEST, Math.min(SLOWEST, pace));
            c.pace = pace;
            flowPace += (pace - flowPace) * 0.05;
            long a = c.liveTick;
            long told = lastRing.get(k);
            if (told != NONE) {
                if (told > tick) a = Math.max(a, tick);
                a = Math.min(a, told);
            }
            c.arrive = a;
            live.put(k, c);
        }
        c.seen = tick;
        c.awake = awake;
        return c.arrive;
    }

    /**
     * After every live column of the snapshot: the ring's arrivals to {@code sink}, and the columns not live any more
     * forgotten.
     */
    public void ring(Open open, Sink sink) {
        ObjectIterator<Col> it = live.values().iterator();
        while (it.hasNext()) if (it.next().seen != tick) it.remove();
        stamp++;
        lastSheet = null;
        lastSheetKey = Long.MIN_VALUE;
        madeCols.clear();
        for (ObjectIterator<Long2ObjectMap.Entry<Col>> ei = live.long2ObjectEntrySet().fastIterator(); ei.hasNext(); ) {
            long ck = ei.next().getLongKey();
            int x = (int) (ck >> 32), z = (int) ck;
            sheet(x, z).mark[cell(x, z)] |= LIVE;
        }
        long n = 0;
        long soonest = tick + nextIn + 2;
        long held = (soonest + STEP - 1) / STEP * STEP;
        for (ObjectIterator<Long2ObjectMap.Entry<Col>> ei = live.long2ObjectEntrySet().fastIterator(); ei.hasNext(); ) {
            Long2ObjectMap.Entry<Col> e = ei.next();
            Col c = e.getValue();
            if (!c.awake) continue;
            long ck = e.getLongKey();
            int x = (int) (ck >> 32), z = (int) ck;
            boolean front = false;
            for (int dz = -1; dz <= 1 && !front; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    if ((dx != 0 || dz != 0) && (sheet(x + dx, z + dz).mark[cell(x + dx, z + dz)] & LIVE) == 0) {
                        front = true;
                        break;
                    }
                }
            }
            if (!front) continue;
            n++;
            long floor2 = held + Math.round(c.pace);
            for (int i = 0; i < RDX.length; i++) {
                int rx = x + RDX[i], rz = z + RDZ[i];
                Sheet s = sheet(rx, rz);
                int ci = cell(rx, rz);
                int mk = s.mark[ci];
                if ((mk & (LIVE | SHUT)) != 0) continue;
                if ((mk & OPEN) == 0) {
                    if (!open.open(rx, rz)) {
                        s.mark[ci] = (byte) (mk | SHUT);
                        continue;
                    }
                    mk |= OPEN;
                }
                long a = Math.round(c.arrive + c.pace * RDIST[i]);
                a = Math.max(a, RING_OF[i] == 1 ? held : floor2);
                if ((mk & MADE) == 0) {
                    s.best[ci] = a;
                    mk |= MADE;
                    madeCols.add(key(rx, rz));
                } else if (a < s.best[ci]) {
                    s.best[ci] = a;
                }
                s.mark[ci] = (byte) mk;
            }
        }
        fronts = n;
        // Still ahead of the next snapshot: kept as told unless it comes sooner, so it is not sent again (the soonest
        // of the told one and every front's, as asking the told one at each meeting gave).
        Long2LongOpenHashMap made = newRing();
        for (int i = 0; i < madeCols.size(); i++) {
            long k = madeCols.getLong(i);
            int x = (int) (k >> 32), z = (int) k;
            long a = sheet(x, z).best[cell(x, z)];
            long told = lastRing.get(k);
            if (told != NONE && told >= soonest && a > told) a = told;
            made.put(k, a);
            sink.ring(x, z, a);
        }
        // Sheets this snapshot did not use are let go.
        for (ObjectIterator<Sheet> si = sheets.values().iterator(); si.hasNext(); ) if (si.next().stamp != stamp) si.remove();
        // What was foretold this time is what a column going live next time is held to.
        lastRing = made;
    }

    private static int cell(int x, int z) {
        return (x & 15) | ((z & 15) << 4);
    }

    /** The sheet holding a column, made or cleared for this snapshot as needed. */
    private Sheet sheet(int x, int z) {
        long k = key(x >> 4, z >> 4);
        if (k == lastSheetKey) return lastSheet;
        Sheet s = sheets.get(k);
        if (s == null) {
            s = new Sheet();
            sheets.put(k, s);
        }
        if (s.stamp != stamp) {
            Arrays.fill(s.mark, (byte) 0);
            s.stamp = stamp;
        }
        lastSheet = s;
        lastSheetKey = k;
        return s;
    }

    /**
     * The first tick a live column's block may be written: when the drawn edge, noise and all, has passed the block's
     * far side. {@code Long.MAX_VALUE} for a column not yet in the field (it gets its arrival at the next snapshot).
     */
    public long showAt(int x, int z) {
        Col c = live.get(key(x, z));
        return c == null ? Long.MAX_VALUE : c.arrive + Math.round((0.5 + LOBE) * c.pace);
    }

    /** Live columns known. */
    public int liveColumns() {
        return live.size();
    }
}
