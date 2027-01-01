// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.util.SetCache;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.LongAdder;

/**
 * The bent lines of the rivers, cell by cell (LOOSE_RIVERS): what {@link RiverSwing} is given and what is made of its
 * answer. {@link RiverPieces} asks for a cell's {@link Way} and lays its lengths along it.
 *
 * <p>A cell's own {@link Stretch} of the base line is the way the network would have drawn it, worked out from the lattice
 * alone. The bent line of a cell is worked out over that stretch and a few either side of it, as far as anything in it
 * can be felt; the last cells of a river that joins another are worked out in one go for all of them, since where the
 * river meets the other decides which of them still have water.</p>
 *
 * <p>Two rivers side by side share the ground between their base lines: neither goes past the middle of it, so they
 * cannot meet however each of them bends, and neither has to know how the other did. Only a river that runs into another
 * near here is let go up to it. It looks at the bigger river's finished line and ends where it first touches it, and what
 * the lattice had it still run beyond that is left dry. A river only ever waits for a bigger one, so nothing goes round
 * in a circle: every answer comes out the same whichever cell is asked first, on however many threads.</p>
 */
final class RiverWays {

    /** How many cells up from its end a river may run into the one it joins, at the most. */
    static final int APPROACH_MOST = 6;
    /** How far along the bigger river, in cells up and down from the join, it may be met. */
    private static final int MET_UP = 12, MET_DOWN = 9;
    /** How far along its own river, either way, a cell looks for its own bends and for the rivers that join it. */
    private static final int KIN = 14;
    /** Blocks kept between two rivers' waters where both have moved toward each other as far as they may. */
    private static final double APART = 6.0;
    /** How far the ground may stand over the valley's floor for a gentle river to go there, and how much more for a steep one, blocks. */
    private static final double RISE = 3.0, RISE_STEEP = 4.0;
    /**
     * How much sooner a river finds its bends again on the ground between two waters of one lake (JOINED_LAKES), where it is
     * seldom longer than what it would keep to its line beside each of them.
     */
    private static final double LAKE_FREE = 2.5;
    /** How often a line that came too near something is worked out again with less of the move there. */
    private static final int GOES = 4;

    private final RiverPieces pieces;
    private final DrainageLattice lat;
    /**
     * What is being worked out just now, for the threads that ask for the same meanwhile to wait for: the generator's
     * workers come to a new country together and up the same rivers, and near half of all of it was worked out twice.
     * Nothing here goes round in a circle: a room asks for stretches, a stretch for the lattice alone, and a slice only
     * for those of bigger rivers.
     */
    private final java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.CompletableFuture<Stretch>> stretchesMaking =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.CompletableFuture<Room>> roomsMaking =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.CompletableFuture<Long2ObjectOpenHashMap<Slice>>>
            slicesMaking = new java.util.concurrent.ConcurrentHashMap<>();
    private final SetCache<Stretch> stretches = new SetCache<>(12);
    private final SetCache<Room> rooms = new SetCache<>(12);
    private final SetCache<Slice> slices = new SetCache<>(12);
    private final SetCache<Way> ways = new SetCache<>(12);
    private final SetCache<long[]> donors = new SetCache<>(12);

    /** For the log and the offline checks: lines worked out, again for coming too near, still too near after that; rivers met early. */
    final LongAdder lines = new LongAdder(), again = new LongAdder(), stuck = new LongAdder(), early = new LongAdder();

    RiverWays(RiverPieces pieces, DrainageLattice lat) {
        this.pieces = pieces;
        this.lat = lat;
    }

    /**
     * What a cell draws of its river's line. The places run from where the river comes in to where it goes on, or, where it
     * ends in another river ({@link #ends}), to the middle of that one: from {@link #split} on it is a join's way in.
     */
    static final class Way {
        double[] x, z, half, bend, slow, slope;
        /** The river met another before this cell: there is no water of it here. */
        boolean gone;
        /** The river ends here in the river the node {@link #onto} draws. */
        boolean ends;
        long onto = Long.MIN_VALUE;
        /** How far along that node's way it is met, 0 to 1, and whether that one ends in the same river as this one does. */
        double onAt;
        boolean sibling;
        int split;

        int size() {
            return x == null ? 0 : x.length;
        }

        /** The places from {@code a} to {@code b}, as the lengths are laid on them. */
        List<double[]> path(int a, int b) {
            List<double[]> out = new ArrayList<>(b - a + 1);
            for (int i = a; i <= b; i++) out.add(new double[]{x[i], z[i]});
            return out;
        }

        /** The place, the turning, the slow turning and the fall at {@code f} places along. */
        double[] at(double f) {
            int i = Math.max(0, Math.min(x.length - 2, (int) f));
            double t = Math.min(1.0, f - i);
            if (t <= 0.0) return new double[]{x[i], z[i], bend[i], slow[i], slope[i]};
            int k = i + 1;
            if (t >= 1.0) return new double[]{x[k], z[k], bend[k], slow[k], slope[k]};
            return new double[]{x[i] + (x[k] - x[i]) * t, z[i] + (z[k] - z[i]) * t, bend[i] + (bend[k] - bend[i]) * t,
                    slow[i] + (slow[k] - slow[i]) * t, slope[i] + (slope[k] - slope[i]) * t};
        }

        /** The way the river goes at its end, a unit vector; null where it has none. */
        double[] heading() {
            int n = size();
            if (n < 3) return null;
            double dx = x[n - 1] - x[n - 3], dz = z[n - 1] - z[n - 3], l = Math.hypot(dx, dz);
            return l < 1e-9 ? null : new double[]{dx / l, dz / l};
        }
    }

    /**
     * One cell's stretch of its river's base line, in even steps a multiple of {@link RiverSwing#KNOT} many, with the
     * river's half width, the valley's floor and the fall a block at either end, and whether it passes that end exactly.
     */
    private record Stretch(double[] x, double[] z, double half0, double half1, double floor0, double floor1,
                           double slope0, double slope1, boolean pin0, boolean pin1) {
        int steps() {
            return x.length - 1;
        }

        double at(double a, double b, int j) {
            return a + (b - a) * j / steps();
        }

        double length() {
            double l = 0;
            for (int j = 1; j < x.length; j++) l += Math.hypot(x[j] - x[j - 1], z[j] - z[j - 1]);
            return l;
        }
    }

    /** The room to either side of a cell's stretch at its knots, and the lines of other rivers it was read against. */
    private record Room(double[] left, double[] right, double[][] walls) {}

    /** A line worked out over several cells of one river, and where it meets the river it joins. */
    private static final class Window {
        RiverSwing.Line line;
        double[] bend, slow;
        /** The place it first touches the other river at (none under 0), that river's node, and the middle of it there. */
        int met = -1;
        long onto = Long.MIN_VALUE;
        double onX, onZ, ontoHalf, onAt;
        boolean sibling;

        /**
         * Lets go of everything but the places {@code from} to {@code to}, those of the cells the window was made for: it
         * is kept for as long as its cells are, and the way either side of them is twenty times as long as they are.
         */
        void keep(int from, int to) {
            RiverSwing.Line l = new RiverSwing.Line();
            l.x = Arrays.copyOfRange(line.x, from, to + 1);
            l.z = Arrays.copyOfRange(line.z, from, to + 1);
            l.half = Arrays.copyOfRange(line.half, from, to + 1);
            l.slope = Arrays.copyOfRange(line.slope, from, to + 1);
            line = l;
            bend = Arrays.copyOfRange(bend, from, to + 1);
            slow = Arrays.copyOfRange(slow, from, to + 1);
            if (met >= 0) met -= from;
        }
    }

    /** A cell's own part of a window. */
    private record Slice(Window window, int start, int end, boolean last) {}

    // === The river through the lattice =======================================

    /** The rivers and lakes that come into a node, biggest first, kept: asked for over and over along a river. */
    private long[] donors(long v) {
        long[] d = donors.get(v);
        if (d == null) {
            d = pieces.riverDonors(v, null);
            donors.put(v, d);
        }
        return d;
    }

    /** The node a river comes from: its biggest donor, or MIN_VALUE at a head. */
    long main(long v) {
        return pieces.mainDonor(v);
    }

    /** Whether the river of {@code a} ends where it comes into {@code b}, a bigger river's node. */
    boolean joins(long a, long b) {
        return pieces.isRiver(b) && main(b) != a;
    }

    /** A crossing the river passes exactly: beside a lake, the sea or a pond it ends in. */
    private boolean pinned(long a, long b) {
        return !pieces.isRiver(a) || !pieces.isRiver(b) || lat.receiver(b) == Long.MIN_VALUE;
    }

    /** How many of its last cells a river that joins {@code trunk} may meet it in. */
    private int approachOf(long trunk) {
        return approachFor(lat.area(trunk));
    }

    private int approachFor(int area) {
        double far = 0.8 * RiverSwing.REACH * RiverSwing.ruler(pieces.halfFor(area));
        return Math.min(APPROACH_MOST, 2 + (int) Math.ceil(far / lat.cell));
    }

    /** By how many cells short of its last a river's cell is, the least area of a river that may be met in it. */
    private volatile int[] metFrom;

    /** Whether a river that joins {@code trunk} may meet it in its cell {@code i} short of its last. */
    private boolean metIn(long trunk, int i) {
        int[] from = metFrom;
        if (from == null) {
            from = new int[APPROACH_MOST];
            for (int k = 0; k < from.length; k++) {
                int cells = k;
                from[k] = pieces.leastArea(a -> cells < approachFor(a));
            }
            metFrom = from;
        }
        return lat.areaUpTo(trunk, from[i]) >= from[i];
    }

    /** The last cell of the river {@code v} is one of the last cells of ({@link #approachOf}), or MIN_VALUE. */
    long lastOf(long v) {
        long cur = v;
        for (int i = 0; i < APPROACH_MOST; i++) {
            long r = lat.receiver(cur);
            if (r == Long.MIN_VALUE || !pieces.isRiver(cur) || pinned(cur, r)) return Long.MIN_VALUE;
            if (joins(cur, r)) return metIn(r, i) ? cur : Long.MIN_VALUE;
            cur = r;
        }
        return Long.MIN_VALUE;
    }

    // === The base line =======================================================

    private double halfAt(long a, long b) {
        return pieces.halfFor(lat.area(pieces.isRiver(b) && !joins(a, b) ? b : a));
    }

    /** The river's fall a block about the crossing from {@code a} into {@code b}: over two cells either way. */
    private double slopeAt(long a, long b) {
        long up = a, down = b;
        double l = Math.hypot(lat.x(a) - lat.x(b), lat.z(a) - lat.z(b));
        for (int i = 0; i < 2; i++) {
            long d = pieces.isRiver(up) ? main(up) : Long.MIN_VALUE;
            if (d == Long.MIN_VALUE) break;
            l += Math.hypot(lat.x(up) - lat.x(d), lat.z(up) - lat.z(d));
            up = d;
        }
        for (int i = 0; i < 2; i++) {
            long r = lat.receiver(down);
            if (r == Long.MIN_VALUE || lat.isSea(down) || pieces.underLake(down)) break;
            l += Math.hypot(lat.x(down) - lat.x(r), lat.z(down) - lat.z(r));
            down = r;
        }
        return Math.max(0.0, pieces.level(up) - pieces.level(down)) / Math.max(1.0, l);
    }

    private Stretch stretch(long u) {
        Stretch s = stretches.get(u);
        return s != null ? s : DrainageLattice.shared(stretchesMaking, u, () -> stretches.get(u), q -> stretches.put(u, q),
                () -> makeStretch(u));
    }

    private Stretch makeStretch(long u) {
        long r = lat.receiver(u), m = main(u);
        List<double[]> way = pieces.baseWay(u, m, r);
        int k = way.size();
        double[] run = new double[k];
        for (int i = 1; i < k; i++) {
            run[i] = run[i - 1] + Math.hypot(way.get(i)[0] - way.get(i - 1)[0], way.get(i)[1] - way.get(i - 1)[1]);
        }
        double len = run[k - 1];
        int n = RiverSwing.KNOT * Math.max(1, (int) Math.ceil(len / (RiverSwing.STEP * RiverSwing.KNOT)));
        double[] x = new double[n + 1], z = new double[n + 1];
        int i = 0;
        for (int j = 0; j <= n; j++) {
            double want = len * j / n;
            while (i < k - 2 && run[i + 1] < want) i++;
            double[] a = way.get(i), b = way.get(Math.min(k - 1, i + 1));
            double span = run[Math.min(k - 1, i + 1)] - run[i], f = span < 1e-9 ? 0.0 : Math.min(1.0, (want - run[i]) / span);
            if (j == n) {
                a = way.get(k - 1);
                f = 0.0;
            }
            x[j] = a[0] + (b[0] - a[0]) * f;
            z[j] = a[1] + (b[1] - a[1]) * f;
        }
        double h1 = halfAt(u, r), s1 = slopeAt(u, r);
        boolean head = m == Long.MIN_VALUE;
        return new Stretch(x, z, head ? pieces.halfFor(lat.area(u)) : halfAt(m, u), h1,
                pieces.near(x[0], z[0]), pieces.near(x[n], z[n]), head ? s1 : slopeAt(m, u), s1,
                head || pinned(m, u), pinned(u, r));
    }

    // === The room ============================================================

    private Room room(long u) {
        Room q = rooms.get(u);
        return q != null ? q : DrainageLattice.shared(roomsMaking, u, () -> rooms.get(u), s -> rooms.put(u, s),
                () -> makeRoom(u));
    }

    /** Cells of the same river as {@code u} by how many cells down it they lie (under 0 up it), as far as {@link #KIN}. */
    private Long2IntOpenHashMap kin(long u, int up, int down) {
        Long2IntOpenHashMap out = new Long2IntOpenHashMap();
        out.defaultReturnValue(Integer.MIN_VALUE);
        out.put(u, 0);
        long v = u;
        for (int i = 1; i <= up; i++) {
            v = main(v);
            if (v == Long.MIN_VALUE || !pieces.isRiver(v)) break;
            out.put(v, -i);
        }
        v = u;
        for (int i = 1; i <= down; i++) {
            long r = lat.receiver(v);
            if (r == Long.MIN_VALUE || !pieces.isRiver(r) || joins(v, r)) break;
            out.put(r, i);
            v = r;
        }
        return out;
    }

    private static double keepOff(double half) {
        return 0.6 * RiverSwing.wet(half);
    }

    private Room makeRoom(long u) {
        Stretch s = stretch(u);
        double half = Math.max(s.half0, s.half1), ruler = RiverSwing.ruler(half);
        double most = (RiverSwing.FIRST + RiverSwing.SECOND) * ruler * 1.1 + ruler;
        List<double[]> walls = new ArrayList<>();
        Long2IntOpenHashMap own = kin(u, KIN, KIN);
        // Its own bends lie within a loop's length of it; further along, its own river is another one beside it.
        int near = 2 + (int) Math.ceil(0.6 * RiverSwing.LOOP * ruler / lat.cell);
        long last = lastOf(u);
        Long2IntOpenHashMap trunk = last == Long.MIN_VALUE ? null : kin(lat.receiver(last), KIN, KIN);
        double bx0 = 1e18, bx1 = -1e18, bz0 = 1e18, bz1 = -1e18;
        for (int j = 0; j < s.x.length; j++) {
            bx0 = Math.min(bx0, s.x[j]);
            bx1 = Math.max(bx1, s.x[j]);
            bz0 = Math.min(bz0, s.z[j]);
            bz1 = Math.max(bz1, s.z[j]);
        }
        DrainageLattice.Lake bare = pieces.bareIn(u);
        double widest = keepOff(half) + keepOff(RiverSwing.RULER_MOST) + APART, look = most + widest;
        int i0 = (int) Math.floor((bx0 - look) / lat.cell) - 1, i1 = (int) Math.floor((bx1 + look) / lat.cell) + 1;
        int j0 = (int) Math.floor((bz0 - look) / lat.cell) - 1, j1 = (int) Math.floor((bz1 + look) / lat.cell) + 1;
        for (int j = j0; j <= j1; j++) {
            for (int i = i0; i <= i1; i++) {
                long q = DrainageLattice.key(i, j);
                if (q == u) continue;
                if (pieces.underLake(q)) {
                    if (bare != null && pieces.memberOf(bare, q)) continue;
                    double w = 0.55 * lat.cell + keepOff(half), x = lat.x(q), z = lat.z(q);
                    if (x > bx0 - most - w && x < bx1 + most + w && z > bz0 - most - w && z < bz1 + most + w) {
                        walls.add(new double[]{x, z, x, z, w});
                    }
                    continue;
                }
                if (!pieces.isRiver(q) || lat.receiver(q) == Long.MIN_VALUE) continue;
                int along = own.get(q);
                if (along != Integer.MIN_VALUE && Math.abs(along) <= near) continue;
                if (trunk != null && trunk.containsKey(q)) continue;
                if (along == Integer.MIN_VALUE) {
                    long ql = lastOf(q);
                    if (ql != Long.MIN_VALUE && own.containsKey(lat.receiver(ql))) continue;
                }
                Stretch t = stretch(q);
                double w = keepOff(half) + keepOff(Math.max(t.half0, t.half1)) + APART, reach = most + w;
                for (int k = 0; k + RiverSwing.KNOT < t.x.length; k += RiverSwing.KNOT) {
                    double ax = t.x[k], az = t.z[k], ex = t.x[k + RiverSwing.KNOT], ez = t.z[k + RiverSwing.KNOT];
                    if (Math.max(ax, ex) < bx0 - reach || Math.min(ax, ex) > bx1 + reach
                            || Math.max(az, ez) < bz0 - reach || Math.min(az, ez) > bz1 + reach) continue;
                    walls.add(new double[]{ax, az, ex, ez, w});
                }
            }
        }
        double[][] ws = walls.toArray(new double[0][]);
        double[][] t = RiverSwing.tangents(s.x, s.z);
        int m = s.steps() / RiverSwing.KNOT;
        double[] left = new double[m + 1], right = new double[m + 1];
        for (int k = 0; k <= m; k++) {
            int j = k * RiverSwing.KNOT;
            double h = s.at(s.half0, s.half1, j), floor = s.at(s.floor0, s.floor1, j), slope = s.at(s.slope0, s.slope1, j);
            left[k] = roomTo(s.x[j], s.z[j], -t[j][1], t[j][0], h, floor, slope, ws, bare);
            right[k] = roomTo(s.x[j], s.z[j], t[j][1], -t[j][0], h, floor, slope, ws, bare);
        }
        return new Room(left, right, ws);
    }

    /** Ground under this has the sea's water over it: the lattice calls only deeper ground the sea ({@link DrainageLattice#sea}). */
    private double shoreline() {
        return lat.sea + 0.8;
    }

    /**
     * How far a river may move from ({@code x}, {@code z}) the way of the unit vector given, blocks; short of the water of
     * {@code lake}, whose dry ground it runs over (null for none): the river may have fallen under that already.
     */
    private double roomTo(double x, double z, double nx, double nz, double half, double floor, double slope, double[][] walls,
                          DrainageLattice.Lake lake) {
        double ruler = RiverSwing.ruler(half), most = (RiverSwing.FIRST + RiverSwing.SECOND) * ruler * 1.1 + ruler;
        double step = Math.max(10.0, 0.6 * ruler), rise = RISE + RISE_STEEP * RiverSwing.steep(slope);
        double off = 1.2 * half + 2.0;
        // Out in the sea a river keeps to its own way: bent there, it came ashore again across the next headland.
        if (pieces.near(x, z) < shoreline()) return 0.0;
        double d = step;
        for (; d <= most; d += step) {
            double px = x + nx * d, pz = z + nz * d;
            double g = pieces.near(px, pz);
            if (g < shoreline()) {
                off = 2.4 * half + 6.0;
                break;
            }
            if (g > floor + rise + 0.01 * d || g < floor - 4.0 || pieces.ground.atFoot(px, pz)) break;
            double edge = d + RiverSwing.wet(half) * 0.5 + APART;
            if (lake != null && pieces.inWater(lake, x + nx * edge, z + nz * edge)) {
                off = 0.0;
                break;
            }
            // Another river's half of the ground between the two.
            if (within(walls, px, pz, d)) {
                off = 0.0;
                break;
            }
        }
        return Math.max(0.0, d - step - off);
    }

    /** Whether a place {@code moved} blocks off its own base line lies in another river's half of the ground between them. */
    private static boolean within(double[][] walls, double x, double z, double moved) {
        for (double[] w : walls) {
            double r = moved + w[4];
            if (distance2(w, x, z) < r * r) return true;
        }
        return false;
    }

    private static double distance2(double[] s, double x, double z) {
        double ax = s[2] - s[0], az = s[3] - s[1], l = ax * ax + az * az;
        double t = l < 1e-12 ? 0.0 : Math.max(0.0, Math.min(1.0, ((x - s[0]) * ax + (z - s[1]) * az) / l));
        double dx = s[0] + ax * t - x, dz = s[1] + az * t - z;
        return dx * dx + dz * dz;
    }

    // === The line ============================================================

    private Slice slice(long u) {
        Slice s = slices.get(u);
        if (s != null) return s;
        long last = lastOf(u);
        // The last cells of a river that joins another all come out of one window, whichever of them is asked for.
        Long2ObjectOpenHashMap<Slice> made = lat.sharedOver(slicesMaking, last == Long.MIN_VALUE ? u : last, () -> null,
                q -> {}, () -> makeSlices(u, last));
        return made.get(u);
    }

    private Long2ObjectOpenHashMap<Slice> makeSlices(long u, long last) {
        LongArrayList cells = new LongArrayList();
        if (last == Long.MIN_VALUE) {
            cells.add(u);
        } else {
            // All the cells the river may meet the other in, up to where a lake runs into it: that way needs its water.
            int most = approachOf(lat.receiver(last));
            long v = last;
            for (int i = 0; i < most && v != Long.MIN_VALUE && pieces.isRiver(v); i++) {
                cells.add(0, v);
                v = main(v);
            }
        }
        Window w = window(cells, last != Long.MIN_VALUE);
        int first = w.line.at.length - 1 - cells.size() - (last != Long.MIN_VALUE ? 1 : downCells(cells.getLong(cells.size() - 1)));
        int[] at = w.line.at;
        int from = at[first];
        w.keep(from, last != Long.MIN_VALUE ? w.line.size() - 1 : at[first + cells.size()]);
        Long2ObjectOpenHashMap<Slice> out = new Long2ObjectOpenHashMap<>();
        for (int i = 0; i < cells.size(); i++) {
            Slice q = new Slice(w, at[first + i] - from, at[first + i + 1] - from, last != Long.MIN_VALUE && i == cells.size() - 1);
            slices.put(cells.getLong(i), q);
            out.put(cells.getLong(i), q);
        }
        return out;
    }

    /** How far, in blocks of base line, a cell's line is worked out past it either way. */
    private double margin(long u) {
        return 60.0 + 20.0 * RiverSwing.ruler(pieces.halfFor(lat.area(u)));
    }

    private int downCells(long u) {
        return downOf(u).size();
    }

    /** The cells on down the river from {@code u} its line is worked out over, no further than its end. */
    private LongArrayList downOf(long u) {
        LongArrayList out = new LongArrayList();
        double far = margin(u), run = 0;
        long v = u;
        while (run < far && out.size() < KIN) {
            long r = lat.receiver(v);
            if (r == Long.MIN_VALUE || pinned(v, r) || joins(v, r)) break;
            out.add(r);
            run += stretch(r).length();
            v = r;
        }
        return out;
    }

    private Window window(LongArrayList cells, boolean joining) {
        lines.increment();
        LongArrayList all = new LongArrayList(cells);
        double far = margin(cells.getLong(0)), run = 0;
        long v = cells.getLong(0);
        int above = 0;
        while (run < far && above < KIN) {
            long m = main(v);
            if (m == Long.MIN_VALUE || pinned(m, v)) break;
            all.add(0, m);
            above++;
            run += stretch(m).length();
            v = m;
        }
        long lastCell = cells.getLong(cells.size() - 1);
        if (!joining) all.addAll(downOf(lastCell));
        // The room of each cell is its own, whoever works it out: idle workers begin at the far end of them.
        try (var shift = com.jeladastudios.ftsgeology.util.IdleHands.from(all.size(), HANDS, i -> room(all.getLong(i)))) {
            return window(cells, joining, all, above, lastCell);
        }
    }

    /** The most idle workers called to a window's rooms, or to the cells of the river it may run into. */
    private static final int HANDS = 6;

    private Window window(LongArrayList cells, boolean joining, LongArrayList all, int above, long lastCell) {
        // The rivers it may run into, and the way across to the nearest of them.
        List<Trunk> trunks = joining ? trunks(lastCell) : List.of();
        Stretch tail = joining ? tail(lastCell, trunks) : null;
        int parts = all.size() + (tail == null ? 0 : 1), n = 1;
        Stretch[] ss = new Stretch[parts];
        for (int i = 0; i < parts; i++) {
            ss[i] = i < all.size() ? stretch(all.getLong(i)) : tail;
            n += ss[i].steps();
        }
        RiverSwing.Line b = new RiverSwing.Line();
        b.x = new double[n];
        b.z = new double[n];
        b.half = new double[n];
        b.slope = new double[n];
        b.pin = new double[n];
        b.from = new double[n];
        b.at = new int[parts + 1];
        double[] floor = new double[n], roomL = new double[(n - 1) / RiverSwing.KNOT + 1], roomR = new double[roomL.length];
        double[][][] walls = new double[parts][][];
        double[] free = new double[n];
        Arrays.fill(b.pin, 1e9);
        Arrays.fill(free, 1.0);
        int at = 0;
        for (int i = 0; i < parts; i++) {
            Stretch s = ss[i];
            b.at[i] = at;
            for (int j = 0; j <= s.steps(); j++) {
                b.x[at + j] = s.x[j];
                b.z[at + j] = s.z[j];
                b.half[at + j] = s.at(s.half0, s.half1, j);
                b.slope[at + j] = s.at(s.slope0, s.slope1, j);
                floor[at + j] = s.at(s.floor0, s.floor1, j);
            }
            if (i < all.size() && pieces.bareIn(all.getLong(i)) != null) Arrays.fill(free, at + 1, at + s.steps() + 1, LAKE_FREE);
            if (s.pin0) b.pin[at] = 0;
            if (s.pin1) b.pin[at + s.steps()] = 0;
            Room q = i < all.size() ? room(all.getLong(i)) : null;
            walls[i] = q == null ? new double[0][] : q.walls;
            int k0 = at / RiverSwing.KNOT, m = s.steps() / RiverSwing.KNOT;
            double[][] t = q == null ? RiverSwing.tangents(s.x, s.z) : null;
            for (int k = 0; k <= m; k++) {
                int j = k * RiverSwing.KNOT;
                roomL[k0 + k] = q != null ? q.left[k]
                        : roomTo(s.x[j], s.z[j], -t[j][1], t[j][0], s.half0, floor[at + j], s.slope0, walls[i], null);
                roomR[k0 + k] = q != null ? q.right[k]
                        : roomTo(s.x[j], s.z[j], t[j][1], -t[j][0], s.half0, floor[at + j], s.slope0, walls[i], null);
            }
            at += s.steps();
        }
        b.at[parts] = at;
        for (int j = 1; j < n; j++) b.pin[j] = Math.min(b.pin[j], b.pin[j - 1] + free[j] * Math.hypot(b.x[j] - b.x[j - 1], b.z[j] - b.z[j - 1]));
        for (int j = n - 2; j >= 0; j--) b.pin[j] = Math.min(b.pin[j], b.pin[j + 1] + free[j + 1] * Math.hypot(b.x[j] - b.x[j + 1], b.z[j] - b.z[j + 1]));
        roomL = RiverSwing.calmed(roomL);
        roomR = RiverSwing.calmed(roomR);
        double[] left = new double[n], right = new double[n], keep = new double[n];
        Arrays.fill(keep, 1.0);
        for (int j = 0; j < n; j++) {
            int k = Math.min(roomL.length - 2, j / RiverSwing.KNOT);
            double f = (j - k * RiverSwing.KNOT) / (double) RiverSwing.KNOT;
            left[j] = roomL[k] + (roomL[k + 1] - roomL[k]) * f;
            right[j] = roomR[k] + (roomR[k + 1] - roomR[k]) * f;
        }
        long seed = lat.seed();
        RiverSwing.Line l = null;
        for (int go = 0; go < GOES; go++) {
            l = RiverSwing.bent(seed, b, left, right, keep);
            boolean bad = tooNear(l, b, floor, walls, keep, go == GOES - 2);
            if (!bad) break;
            if (go == GOES - 1) stuck.increment();
            else again.increment();
        }
        Window w = new Window();
        w.line = l;
        w.bend = RiverSwing.bends(l.x, l.z, l.half, RiverSwing.BEND_OVER);
        w.slow = RiverSwing.tapered(RiverSwing.bends(l.x, l.z, l.half, RiverSwing.SLOW_OVER), l.x, l.z, l.half);
        if (joining) meet(w, trunks, l.at[above + firstOpen(cells)] + 3);
        return w;
    }

    /** The first of a river's last cells it may meet another in: past the last one a lake runs into from the side. */
    private int firstOpen(LongArrayList cells) {
        for (int i = cells.size() - 1; i >= 0; i--) {
            long[] ds = donors(cells.getLong(i));
            for (int k = 1; k < ds.length; k++) if (pieces.underLake(ds[k])) return Math.min(cells.size(), i + 1);
        }
        return 0;
    }

    /**
     * Whether the finished line came too near something the room along the base line did not show -- the sea, another
     * river's half of the ground, a valley's side -- and if so takes some of the move away there, all of it with
     * {@code whole}.
     */
    private boolean tooNear(RiverSwing.Line l, RiverSwing.Line b, double[] floor, double[][][] walls, double[] keep, boolean whole) {
        int n = l.size(), base = b.size(), cell = 0;
        boolean any = false;
        double[] take = null;
        double[][] t = null;
        for (int j = 0; j < n; j++) {
            while (cell < walls.length - 1 && j > l.at[cell + 1]) cell++;
            int f0 = Math.min(base - 2, (int) l.from[j]);
            double f = l.from[j] - f0;
            double bx = b.x[f0] + (b.x[f0 + 1] - b.x[f0]) * f, bz = b.z[f0] + (b.z[f0 + 1] - b.z[f0]) * f;
            double moved = Math.hypot(l.x[j] - bx, l.z[j] - bz);
            if (moved < 2.0 || keep[f0] <= 0.0) continue;
            double half = l.half[j], ruler = RiverSwing.ruler(half);
            boolean bad = within(walls[cell], l.x[j], l.z[j], moved - 0.5 * APART) || pieces.ground.atFoot(l.x[j], l.z[j]);
            if (!bad) {
                double g = pieces.near(l.x[j], l.z[j]);
                bad = g > floor[f0] + 2.0 + 1.5 * (RISE + RISE_STEEP * RiverSwing.steep(l.slope[j]));
            }
            if (!bad && l.pin[j] > 1.5 * ruler) {
                if (t == null) t = RiverSwing.tangents(l.x, l.z);
                double r = 1.3 * half + 5.0, nx = -t[j][1] * r, nz = t[j][0] * r, sea = shoreline();
                bad = (pieces.near(l.x[j] + nx, l.z[j] + nz) < sea || pieces.near(l.x[j] - nx, l.z[j] - nz) < sea
                        || pieces.near(l.x[j], l.z[j]) < sea) && pieces.near(bx, bz) >= sea;
            }
            if (!bad) continue;
            any = true;
            if (take == null) {
                take = new double[base];
                Arrays.fill(take, 1.0);
            }
            int r = (int) Math.ceil(2.0 * ruler / RiverSwing.STEP);
            for (int k = Math.max(0, f0 - r); k <= Math.min(base - 1, f0 + r); k++) {
                double near = RiverSwing.ease(1.5 * (1.0 - Math.abs(k - f0) / (double) r));
                take[k] = Math.min(take[k], 1.0 - (whole ? 1.0 : 0.5) * near);
            }
        }
        if (take != null) for (int k = 0; k < base; k++) keep[k] *= take[k];
        return any;
    }

    // === Where a river ends in another =======================================

    /** A bigger river's drawn line near where another runs into it. */
    private record Trunk(long node, Way way, boolean sibling) {}

    private void trunk(List<Trunk> out, long q, boolean sibling, double x, double z) {
        double reach = RiverSwing.REACH * RiverSwing.ruler(pieces.halfFor(lat.area(q))) + (APPROACH_MOST + 2) * lat.cell;
        if (Math.abs(lat.x(q) - x) > reach || Math.abs(lat.z(q) - z) > reach) return;
        if (lat.receiver(q) == Long.MIN_VALUE) return;
        Way w = way(q);
        if (!w.gone && w.size() > 1) out.add(new Trunk(q, w, sibling));
    }

    /**
     * The lines the river whose last cell is {@code last} may end on: the one it joins, some way up and down from there and
     * on into the one that joins in turn, and of the others that join it close by those bigger than this one.
     */
    private List<Trunk> trunks(long last) {
        List<Trunk> out = new ArrayList<>();
        long v = lat.receiver(last);
        double x = lat.x(v), z = lat.z(v);
        long q = v;
        LongArrayList beside = new LongArrayList();
        LongOpenHashSet seen = new LongOpenHashSet();
        try (var shift = trunksAhead(v, x, z)) {
            trunks(out, v, q, x, z, last, beside, seen);
        }
        return out;
    }

    /**
     * Calls idle workers to the lines of the river that is joined, the cells up it from its join first: each is worked out
     * over some thirty cells of its own, and none of them wants the line it is asked for here.
     */
    private com.jeladastudios.ftsgeology.util.IdleHands.Shift trunksAhead(long v, double x, double z) {
        LongArrayList cells = new LongArrayList();
        long q = v;
        for (int i = 0; i < MET_DOWN && q != Long.MIN_VALUE && pieces.isRiver(q); i++) {
            cells.add(q);
            long r = lat.receiver(q);
            if (r != Long.MIN_VALUE && pieces.isRiver(r) && joins(q, r)) break;
            q = r;
        }
        q = main(v);
        for (int i = 0; i < MET_UP && q != Long.MIN_VALUE && pieces.isRiver(q); i++) {
            cells.add(q);
            q = main(q);
        }
        return com.jeladastudios.ftsgeology.util.IdleHands.from(cells.size(), HANDS, i -> trunk(new ArrayList<>(), cells.getLong(i), false, x, z));
    }

    private void trunks(List<Trunk> out, long v, long q, double x, double z, long last, LongArrayList beside, LongOpenHashSet seen) {
        for (int i = 0; i < MET_DOWN && q != Long.MIN_VALUE && pieces.isRiver(q); i++) {
            if (seen.add(q)) trunk(out, q, false, x, z);
            if (i < 4) beside.add(q);
            long r = lat.receiver(q);
            // Into a bigger one: its cells just above the join too, where this one may come to it instead.
            if (r != Long.MIN_VALUE && pieces.isRiver(r) && joins(q, r)) {
                long up = main(r);
                for (int k = 0; k < 4 && up != Long.MIN_VALUE && pieces.isRiver(up); k++) {
                    if (seen.add(up)) trunk(out, up, false, x, z);
                    up = main(up);
                }
            }
            q = r;
        }
        q = main(v);
        for (int i = 0; i < MET_UP && q != Long.MIN_VALUE && pieces.isRiver(q); i++) {
            if (seen.add(q)) trunk(out, q, false, x, z);
            if (i < 4) beside.add(q);
            q = main(q);
        }
        for (int i = 0; i < beside.size(); i++) {
            long[] ds = donors(beside.getLong(i));
            for (int k = 1; k < ds.length; k++) {
                long d = ds[k];
                if (d == last || !pieces.isRiver(d) || seen.contains(d)) continue;
                if (lat.area(d) < lat.area(last) || lat.area(d) == lat.area(last) && d > last || lastOf(d) != d) continue;
                // One whose own end is drawn far down the river has no level yet to come in at.
                if (Math.abs(lat.x(d) - x) < 6.0 * lat.cell && Math.abs(lat.z(d) - z) < 6.0 * lat.cell && below(v, hang(d)) <= MET_DOWN) {
                    trunk(out, d, true, x, z);
                }
            }
        }
    }

    /** The way across from a river's last crossing to the river it joins: to the nearest of it, a little further down. */
    private Stretch tail(long last, List<Trunk> trunks) {
        Stretch s = stretch(last);
        int n = s.steps();
        double x = s.x[n], z = s.z[n], tx = lat.x(lat.receiver(last)), tz = lat.z(lat.receiver(last)), best = Double.MAX_VALUE;
        Way on = null;
        int at = 0;
        for (Trunk t : trunks) {
            if (t.sibling) continue;
            for (int j = 0; j < t.way.size(); j++) {
                double d = Math.hypot(t.way.x[j] - x, t.way.z[j] - z);
                if (d < best) {
                    best = d;
                    on = t.way;
                    at = j;
                }
            }
        }
        if (on != null) {
            double down = Math.min(0.35 * best, 1.2 * RiverSwing.ruler(s.half1));
            while (at < on.size() - 1 && down > 0) {
                down -= Math.hypot(on.x[at + 1] - on.x[at], on.z[at + 1] - on.z[at]);
                at++;
            }
            tx = on.x[at];
            tz = on.z[at];
        }
        double l = Math.hypot(tx - x, tz - z);
        if (l < 2.0) {
            // The river comes out on the other one's middle: a block or two on, the way it was going.
            double dx = x - s.x[n - 1], dz = z - s.z[n - 1], d = Math.max(1e-6, Math.hypot(dx, dz));
            tx = x + dx / d * 2.0;
            tz = z + dz / d * 2.0;
            l = 2.0;
        }
        List<double[]> c = List.of(new double[]{s.x[0], s.z[0]}, new double[]{x, z}, new double[]{tx, tz});
        int k = RiverSwing.KNOT * Math.max(1, (int) Math.ceil(l / (RiverSwing.STEP * RiverSwing.KNOT)));
        double[] px = new double[k + 1], pz = new double[k + 1];
        for (int j = 0; j <= k; j++) {
            double[] p = RiverPieces.centripetal(c, 1, j / (double) k);
            px[j] = p[0];
            pz[j] = p[1];
        }
        return new Stretch(px, pz, s.half1, s.half1, s.floor1, s.floor1, s.slope1, s.slope1, false, true);
    }

    /** Finds the first place from {@code first} on where the line touches one of the bigger rivers' water. */
    private void meet(Window w, List<Trunk> trunks, int first) {
        RiverSwing.Line l = w.line;
        int n = l.size();
        for (int j = Math.min(first, n - 1); j < n; j++) {
            double best = Double.MAX_VALUE;
            for (Trunk t : trunks) {
                Way q = t.way;
                for (int k = 0; k + 1 < q.size(); k++) {
                    double[] s = {q.x[k], q.z[k], q.x[k + 1], q.z[k + 1]};
                    double edge = 1.11 * q.half[k] + 2.0, d2 = distance2(s, l.x[j], l.z[j]);
                    if (j < n - 1 && d2 >= edge * edge) continue;
                    double d = Math.sqrt(d2) - edge;
                    if (d >= best) continue;
                    best = d;
                    double ax = s[2] - s[0], az = s[3] - s[1], ll = ax * ax + az * az;
                    double f = ll < 1e-12 ? 0.0 : Math.max(0.0, Math.min(1.0, ((l.x[j] - s[0]) * ax + (l.z[j] - s[1]) * az) / ll));
                    w.met = j;
                    w.onto = t.node;
                    w.onX = s[0] + ax * f;
                    w.onZ = s[1] + az * f;
                    w.ontoHalf = q.half[k];
                    w.onAt = (k + f) / (q.size() - 1.0);
                    w.sibling = t.sibling;
                }
            }
            if (w.met >= 0) return;
        }
    }

    // === Which cell draws a river's end =====================================

    /** How far down the river an end may be drawn from the cell the lattice joins it at: both reaches of {@link #trunks} and some. */
    private static final int HANG = 2 * MET_DOWN + 2;
    private static final long[] NO_CELLS = new long[0];
    private final SetCache<long[]> hung = new SetCache<>(12);

    /** How many cells down the river from {@code a} the cell {@code b} lies, or a number past every limit where it does not. */
    private int below(long a, long b) {
        long v = a;
        for (int i = 0; i <= HANG && v != Long.MIN_VALUE; i++) {
            if (v == b) return i;
            v = lat.receiver(v);
        }
        return 1 << 20;
    }

    /** The first cell down the river from both. */
    private long meeting(long a, long b) {
        LongArrayList down = new LongArrayList();
        long v = a;
        for (int i = 0; i <= 2 * HANG && v != Long.MIN_VALUE; i++) {
            down.add(v);
            v = lat.receiver(v);
        }
        v = b;
        for (int i = 0; i <= 2 * HANG && v != Long.MIN_VALUE; i++) {
            if (down.contains(v)) return v;
            v = lat.receiver(v);
        }
        return a;
    }

    /**
     * The cell that draws the end of the river whose last cell is {@code last}, from its own last water into the river it
     * meets: the first cell down the river from both, so the levels of both are known to it before it is asked. The last
     * cell cannot do it, since the river it meets may be further down than where it joins, and that one's level hangs on
     * everything above.
     */
    long hang(long last) {
        Way w = way(endOf(last));
        long t = lat.receiver(last);
        if (!w.ends) return t;
        long out = meeting(t, w.onto);
        Way on = way(w.onto);
        if (on.ends) {
            long l = lastOf(w.onto);
            if (l != Long.MIN_VALUE && l != last) out = meeting(out, hang(l));
        }
        return out;
    }

    /** The cell a river's last water of its own is in: {@code last}, or one above it where it met another early. */
    long endOf(long last) {
        long v = last;
        for (int i = 0; i < APPROACH_MOST && way(v).gone; i++) {
            long m = main(v);
            if (m == Long.MIN_VALUE || !pieces.isRiver(m)) break;
            v = m;
        }
        return v;
    }

    /** The rivers whose ends the cell {@code j} draws, by the cell their last own water is in, biggest first. */
    long[] hung(long j) {
        long[] h = hung.get(j);
        if (h != null) return h;
        LongArrayList found = new LongArrayList(), at = new LongArrayList(), next = new LongArrayList();
        at.add(j);
        for (int i = 0; i <= HANG && !at.isEmpty(); i++) {
            next.clear();
            for (int k = 0; k < at.size(); k++) {
                long v = at.getLong(k);
                long[] ds = donors(v);
                for (int q = 0; q < ds.length; q++) {
                    if (!pieces.isRiver(ds[q])) continue;
                    next.add(ds[q]);
                    if (q > 0 && lastOf(ds[q]) == ds[q] && hang(ds[q]) == j) found.add(ds[q]);
                }
            }
            LongArrayList s = at;
            at = next;
            next = s;
        }
        if (found.isEmpty()) h = NO_CELLS;
        else {
            Long[] order = found.toArray(new Long[0]);
            Arrays.sort(order, (a, b) -> lat.area(a) != lat.area(b) ? Integer.compare(lat.area(b), lat.area(a)) : Long.compare(a, b));
            h = new long[order.length];
            for (int i = 0; i < h.length; i++) h[i] = endOf(order[i]);
        }
        hung.put(j, h);
        return h;
    }

    /** The rivers that end in the cell {@code u}'s own line, wherever their ends are drawn, by the cell of their last own water. */
    List<Long> met(long u) {
        List<Long> out = new ArrayList<>();
        long v = u;
        for (int i = 0; i <= MET_UP + HANG && v != Long.MIN_VALUE && pieces.isRiver(v); i++) {
            for (long e : hung(v)) if (way(e).onto == u) out.add(e);
            v = lat.receiver(v);
        }
        return out;
    }

    // === What a cell draws ===================================================

    Way way(long u) {
        Way w = ways.get(u);
        if (w == null) {
            w = makeWay(u);
            ways.put(u, w);
        }
        return w;
    }

    private Way makeWay(long u) {
        Way out = new Way();
        Slice s = slice(u);
        Window w = s.window;
        RiverSwing.Line l = w.line;
        if (w.met >= 0 && w.met <= s.start + 1) {
            out.gone = true;
            return out;
        }
        out.ends = w.met >= 0 && (w.met <= s.end + 1 || s.last);
        int end = out.ends ? w.met : s.last ? l.size() - 1 : s.end, n = end - s.start + 1;
        if (out.ends && end < s.end) early.increment();
        // To the middle of the river it ends in, where the last place is not there already.
        boolean more = out.ends && Math.hypot(w.onX - l.x[end], w.onZ - l.z[end]) > 0.5;
        int size = n + (more ? 1 : 0);
        out.x = Arrays.copyOf(Arrays.copyOfRange(l.x, s.start, end + 1), size);
        out.z = Arrays.copyOf(Arrays.copyOfRange(l.z, s.start, end + 1), size);
        out.half = Arrays.copyOf(Arrays.copyOfRange(l.half, s.start, end + 1), size);
        out.slope = Arrays.copyOf(Arrays.copyOfRange(l.slope, s.start, end + 1), size);
        out.bend = Arrays.copyOf(Arrays.copyOfRange(w.bend, s.start, end + 1), size);
        out.slow = Arrays.copyOf(Arrays.copyOfRange(w.slow, s.start, end + 1), size);
        if (more) {
            out.x[n] = w.onX;
            out.z[n] = w.onZ;
            out.half[n] = out.half[n - 1];
            out.slope[n] = out.slope[n - 1];
        }
        out.split = size - 1;
        if (out.ends) {
            out.onto = w.onto;
            // The last widths before the other river's water are laid as a way in, never more than the river has here.
            double back = 1.11 * w.ontoHalf + RiverSwing.wet(out.half[n - 1]) + 10.0, run = 0;
            int k = size - 1;
            while (k > 0 && run < back) {
                run += Math.hypot(out.x[k] - out.x[k - 1], out.z[k] - out.z[k - 1]);
                k--;
            }
            // A length of the river's own before it, whatever its last cell is.
            out.split = Math.max(1, k);
            out.onAt = w.onAt;
            out.sibling = w.sibling;
            return out;
        }
        // The end is where the next cell begins, whatever either of them saw of the river further off: the receiving cell
        // has the say, and the difference is taken up over the last few places.
        long r = lat.receiver(u);
        if (pieces.isRiver(r) && lat.receiver(r) != Long.MIN_VALUE) {
            Slice next = slice(r);
            if (next.window != w) {
                RiverSwing.Line q = next.window.line;
                double dx = q.x[next.start] - out.x[n - 1], dz = q.z[next.start] - out.z[n - 1], gap = Math.hypot(dx, dz);
                double db = next.window.bend[next.start] - out.bend[n - 1], ds = next.window.slow[next.start] - out.slow[n - 1];
                widest(gap, out.x[n - 1], out.z[n - 1]);
                int m = Math.min(n - 1, 4 + (int) Math.ceil(4.0 * gap / RiverSwing.STEP));
                for (int k = 0; k < m; k++) {
                    double f = RiverSwing.ease(1.0 - k / (double) m);
                    int j = n - 1 - k;
                    out.x[j] += dx * f;
                    out.z[j] += dz * f;
                    out.bend[j] += db * f;
                    out.slow[j] += ds * f;
                }
                out.x[n - 1] = q.x[next.start];
                out.z[n - 1] = q.z[next.start];
                out.bend[n - 1] = next.window.bend[next.start];
                out.slow[n - 1] = next.window.slow[next.start];
            }
        }
        return out;
    }

    /** The widest difference two cells' windows had where they meet, and where, for the offline checks. */
    volatile double worst, worstX, worstZ;
    final LongAdder seams = new LongAdder(), wideSeams = new LongAdder();

    private void widest(double gap, double x, double z) {
        seams.increment();
        if (gap > 2.0) wideSeams.increment();
        if (gap > worst) {
            worst = gap;
            worstX = x;
            worstZ = z;
        }
    }
}
