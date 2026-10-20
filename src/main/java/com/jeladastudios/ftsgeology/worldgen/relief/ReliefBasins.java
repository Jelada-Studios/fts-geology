package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.hydrology.DrainageLattice;

import java.util.concurrent.ConcurrentHashMap;

/**
 * The hollows of the broad shape, and which of them hold a lake.
 *
 * <p>A closed hollow in the land holds water only while something keeps it a hollow. A river spilling over its brim cuts
 * the brim down, and the silt it brings fills the floor: a hollow nothing keeps open is a plain in the end, flat as a
 * lake's bed is, which is what it was (the Konya plain was a lake). What keeps one open is the ground sinking under it
 * faster than it fills -- a rift's floor, the bend of a fault (Iznik, Sapanca) -- or a dam -- a volcano's lavas across
 * its outlet (Van) -- or the ice that scoured it in a high range. Those stay lakes; the others are filled to their brim
 * here. Left as the broad shape's noise made them, every one of them stood full to its brim as a lake, and on a plain a
 * hollow a block or two deep and kilometres across was one sheet of water studded with islands.</p>
 *
 * <p>The hollows are found on a lattice of their own over the broad shape alone, unwarped, so a hollow is filled where
 * it lies; the valleys' drainage then reads the filled ground and runs through.</p>
 */
final class ReliefBasins {

    private ReliefBasins() {}

    /** Blocks between the nodes the hollows are found on. */
    private static final double CELL = 128.0;
    /**
     * How much of the texture a filled hollow keeps for each metre it was filled by, as a length: a lake's bed is flat.
     * Only the plain's own lie; a hill the fill did not reach the top of stands out of it whole (ReliefGround.buried).
     * At six metres a plain filled twenty-five deep kept a fifth of the texture and rolled a block up and down.
     */
    private static final double FLATTEN = 3.0;
    /**
     * How the fill rises away from the hollow's outlet at the outlet, blocks a block: two metres a kilometre, as a plain
     * the rivers built up falls to where they leave it. Filled dead level, the plain drained nowhere, and the rivers that
     * crossed it began full grown in the middle of it; let down below the brim towards the outlet instead, the old lake
     * came back.
     */
    private static final double TILT = 0.002;
    /**
     * How far from the outlet, in blocks, the plain's fall has halved: it falls most steeply at the outlet and ever more
     * gently up its length, half a metre a kilometre a hundred kilometres up, as level as the great plains are. Rising
     * evenly, the far end of a great plain stood two hundred metres over its outlet.
     */
    private static final double REACH = 2000.0;
    /**
     * How many of the lattice's cells the fill may run up onto the ground round the hollow where the plain stands over
     * it, as a plain buries the foot of its hills. Stopped at the hollow's edge, the plain's far end stood over the
     * ground beside it in a step, and lakes lay along its foot.
     */
    private static final int ONLAP = 4;

    /** The broad shape's own ground and nothing else, in blocks. */
    private static final DrainageLattice.Ground BROAD = new DrainageLattice.Ground() {
        @Override
        public double heightAt(int x, int z) {
            double[][] s = SCRATCH.get();
            return ReliefGround.blocks(raw(x, z, s));
        }

        @Override
        public boolean wet(int x, int z) {
            return heightAt(x, z) < ReliefGround.SEA - 1;
        }
    };

    /** The fewest nodes a hollow covers to be a closed basin: one smaller is a dimple the rivers fill and pass. */
    private static final int ARID_NODES = 4;
    /** How far under its brim a closed basin is filled, as a share of its depth, in the driest country. */
    private static final double ARID_SHORT = 0.6;
    /**
     * The water balance that decides whether a hollow is closed, in millimetres a year: what a node of the country
     * above it sheds, from a wet country's to a desert's, and what a node of lake loses to the air, more the hotter.
     * A hollow is closed when its whole floor, under water, would lose more than everything above it brings: an arid
     * country's own rivers dry out in it, but a river that comes down from wet mountains crosses the desert to the sea,
     * as the Nile does. Decided by the hollow's dryness alone, the great rivers ended in puddles in the desert.
     */
    private static final double RUNOFF_WET = 600, RUNOFF_DRY = 5, EVAPORATION = 1200, EVAPORATION_HOT = 800;
    /** The most nodes the country above a hollow is followed up for: past that, so much comes down that it spills. */
    private static final int CATCHMENT_MAX = 20000;
    /**
     * How a closed basin's floor rises away from its lowest point, blocks a block: half a metre a kilometre, the floor
     * of a playa all but level, its rim the hollow's own slopes.
     */
    private static final double PLAYA_TILT = 0.0005;

    private static final ThreadLocal<double[][]> SCRATCH =
            ThreadLocal.withInitial(() -> new double[][] {new double[LargeForm.FIELDS], new double[ReliefGround.CLASSES]});
    /** Set while the broad shape is read for the hollows themselves, so it is read unfilled. */
    private static final ThreadLocal<boolean[]> RAW = ThreadLocal.withInitial(() -> new boolean[1]);

    private static volatile DrainageLattice lattice;
    private static volatile long forSeed = Long.MIN_VALUE;
    /** The hollows found so far, by the node that owns each. */
    private static final ConcurrentHashMap<Long, Basin> BASINS = new ConcurrentHashMap<>();
    /** How much each node of the lattice asked about so far is raised, in blocks. */
    private static final ConcurrentHashMap<Long, Double> LIFTS = new ConcurrentHashMap<>();

    /**
     * A node's key as the two maps above keep it: mixed one to one. A node's own key hashes to its two indices'
     * exclusive or, the same for every node along a diagonal, and the maps' bins grew into trees the generator's
     * workers queued on, a tenth of their time in a wide country of hollows.
     */
    private static long spread(long k) {
        return k * 0x9E3779B97F4A7C15L;
    }

    static void clear() {
        synchronized (ReliefBasins.class) {
            lattice = null;
            forSeed = Long.MIN_VALUE;
        }
        BASINS.clear();
        LIFTS.clear();
    }

    private static DrainageLattice lattice() {
        long seed = Relief.seed();
        DrainageLattice l = lattice;
        if (l != null && forSeed == seed) return l;
        synchronized (ReliefBasins.class) {
            if (lattice == null || forSeed != seed) {
                lattice = new DrainageLattice(BROAD, seed ^ 0xB45171L, CELL, ReliefGround.SEA - 2, 16384, 16000);
                forSeed = seed;
                BASINS.clear();
                LIFTS.clear();
            }
            return lattice;
        }
    }

    /** The broad shape, unfilled, in metres. */
    private static double raw(int x, int z, double[][] s) {
        boolean[] r = RAW.get();
        boolean was = r[0];
        r[0] = true;
        try {
            return ReliefGround.metres(Relief.seed(), Relief.params(), x, z, s[0], s[1], false);
        } finally {
            r[0] = was;
        }
    }

    /**
     * The broad shape at a column, in metres, with a hollow that holds no lake filled up to its brim. {@code base} is the
     * broad shape there, unfilled.
     */
    static double filled(int x, int z, double base) {
        if (RAW.get()[0]) return base;
        DrainageLattice l = lattice();
        // Raised by as much as the lattice's own nodes round the column are, read between them. Filled up to a level
        // instead, the fill stood over the ground round the hollow's edge in steps along the lattice's cells, or, let
        // down towards the edge, left a moat round the plain it made that the rivers coming in ended in.
        double fx = x / CELL - 0.5, fz = z / CELL - 0.5;
        int i0 = (int) Math.floor(fx), j0 = (int) Math.floor(fz);
        double tx = fx - i0, tz = fz - j0;
        double lift = 0;
        for (int a = 0; a <= 1; a++) {
            for (int b = 0; b <= 1; b++) {
                double w = (a == 0 ? 1 - tx : tx) * (b == 0 ? 1 - tz : tz);
                if (w > 0) lift += w * lift(l, DrainageLattice.key(i0 + a, j0 + b));
            }
        }
        return base + lift * ReliefGround.METRES_PER_BLOCK;
    }

    /** How much a node of the lattice is raised, in blocks: the most any filled hollow near it raises it. */
    private static double lift(DrainageLattice l, long k) {
        Double known = LIFTS.get(spread(k));
        if (known != null) return known;
        double most = 0;
        int i = DrainageLattice.ki(k), j = DrainageLattice.kj(k);
        java.util.Set<Basin> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (int di = -ONLAP; di <= ONLAP; di++) {
            for (int dj = -ONLAP; dj <= ONLAP; dj++) {
                long n = DrainageLattice.key(i + di, j + dj);
                if (!fillable(l, n)) continue;
                Basin b = basin(l, n);
                if (b != null && seen.add(b)) most = Math.max(most, b.lifts.get(k));
            }
        }
        LIFTS.putIfAbsent(spread(k), most);
        return most;
    }

    /** Whether a node lies under a lake that could be filled: water over it, and over the sea's own level. */
    private static boolean fillable(DrainageLattice l, long k) {
        double f = l.fill(k);
        return f > l.g(k) + 1e-3 && f >= ReliefGround.SEA + 1;
    }

    /**
     * A hollow: how much it raises each node it raises, in blocks (none for a lake something keeps open), and whether
     * it is closed, its water lost to the air before it can spill.
     */
    private record Basin(it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap lifts, boolean closed, double playa) {}

    private static final it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap NONE =
            new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap();

    /** The hollow over a node, or null where there is no lake. */
    private static Basin basin(DrainageLattice l, long k) {
        DrainageLattice.Lake lake = l.lakeOf(k);
        if (lake == null) return null;
        return BASINS.computeIfAbsent(spread(lake.owner), s -> {
            boolean closed = closed(l, lake);
            if (kept(l, lake.owner)) return new Basin(NONE, closed, Double.NaN);
            double brim = brim(l, lake, closed);
            return new Basin(fill(l, lake, closed, brim), closed, closed ? brim : Double.NaN);
        });
    }

    /** The level a hollow is filled to at its outlet, or at a closed basin's lowest point, in blocks. */
    private static double brim(DrainageLattice l, DrainageLattice.Lake lake, boolean closed) {
        if (!closed) return lake.level;
        double floor = l.g(lake.owner);
        double dry = Relief.aridity((int) Math.floor(l.x(lake.owner)), (int) Math.floor(l.z(lake.owner)));
        return floor + (1.0 - ARID_SHORT * ReliefGround.smooth((dry - Relief.ARID_FROM) / 0.5)) * (lake.level - floor);
    }

    /**
     * The level a closed basin's playa floor stands at round a column, in blocks: its fill at its lowest point, the floor
     * all but level from there (see {@link #PLAYA_TILT}). NaN outside a filled closed basin. For the salt on it.
     */
    static double playaAt(int x, int z) {
        double[] p = playa(x, z);
        return p == null ? Double.NaN : p[0];
    }

    /**
     * A closed basin's playa round a column: {level, share}, the share how much of the column's lattice cell (read
     * between its four nodes) lies in the playa, 0 to 1; null outside any. The share is what the salt's edge follows:
     * cut off at the cell's nodes, the crust ended in straight lines a hundred blocks long.
     */
    static double[] playa(int x, int z) {
        DrainageLattice l = lattice();
        double fx = x / CELL - 0.5, fz = z / CELL - 0.5;
        int i0 = (int) Math.floor(fx), j0 = (int) Math.floor(fz);
        double tx = fx - i0, tz = fz - j0;
        double best = Double.NaN, share = 0;
        for (int a = 0; a <= 1; a++) {
            for (int b = 0; b <= 1; b++) {
                long n = DrainageLattice.key(i0 + a, j0 + b);
                if (!(l.fill(n) > l.g(n) + 1e-3)) continue;
                Basin basin = basin(l, n);
                if (basin != null && basin.closed && !Double.isNaN(basin.playa)) {
                    best = Double.isNaN(best) ? basin.playa : Math.max(best, basin.playa);
                    share += (a == 0 ? 1 - tx : tx) * (b == 0 ? 1 - tz : tz);
                }
            }
        }
        return Double.isNaN(best) ? null : new double[] {best, share};
    }

    /**
     * Whether a column lies in a closed basin, one whose lake stands under its brim: the grounds the rivers are traced on
     * hold their hollows' water under the brim only there ({@link Relief#playa}).
     */
    static boolean closedAt(int x, int z) {
        DrainageLattice l = lattice();
        double fx = x / CELL - 0.5, fz = z / CELL - 0.5;
        int i0 = (int) Math.floor(fx), j0 = (int) Math.floor(fz);
        for (int a = 0; a <= 1; a++) {
            for (int b = 0; b <= 1; b++) {
                long n = DrainageLattice.key(i0 + a, j0 + b);
                if (!(l.fill(n) > l.g(n) + 1e-3)) continue;
                Basin basin = basin(l, n);
                if (basin != null && basin.closed) return true;
            }
        }
        return false;
    }

    /**
     * Whether a hollow is closed: dry country, and more lost to the air from its floor, were it all under water, than
     * the whole country above it brings (see {@link #RUNOFF_WET}).
     */
    private static boolean closed(DrainageLattice l, DrainageLattice.Lake lake) {
        if (lake.members.length < ARID_NODES) return false;
        double dry = Relief.aridity((int) Math.floor(l.x(lake.owner)), (int) Math.floor(l.z(lake.owner)));
        if (dry < Relief.ARID_FROM) return false;
        double lost = lake.members.length * (EVAPORATION + EVAPORATION_HOT * dry);
        double brought = 0;
        it.unimi.dsi.fastutil.longs.LongOpenHashSet seen = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(lake.members);
        it.unimi.dsi.fastutil.longs.LongArrayList todo = new it.unimi.dsi.fastutil.longs.LongArrayList(lake.members);
        while (!todo.isEmpty()) {
            long u = todo.removeLong(todo.size() - 1);
            double a = Relief.aridity((int) Math.floor(l.x(u)), (int) Math.floor(l.z(u)));
            brought += RUNOFF_DRY + RUNOFF_WET * (1 - a) * (1 - a);
            if (brought > lost || seen.size() > CATCHMENT_MAX) return false;
            for (long d : l.donors(u)) if (seen.add(d)) todo.add(d);
        }
        return true;
    }

    /** A node on the way out from a hollow's outlets, by how far along the ground it lies from them. */
    private record Step(double d, long k) implements Comparable<Step> {
        @Override
        public int compareTo(Step o) {
            return d != o.d ? Double.compare(d, o.d) : Long.compare(k, o.k);
        }
    }

    /** The rise of the plain at a distance from its outlet, or from a closed basin's lowest point, in blocks. */
    private static double rise(double d, boolean closed) {
        return closed ? PLAYA_TILT * d : TILT * REACH * Math.log1p(d / REACH);
    }

    /**
     * The plain a hollow is filled to: out from its outlets along the ground, at the brim there and rising away from them,
     * over every node under the lake and up onto the ground round it while that ground climbs and the plain stands over
     * it. Not over ground that falls away again: past a crest the plain spills into the next valley, and does not fill
     * it. A closed basin is filled only part way up, the drier the less, out from its lowest point and all but level:
     * its floor a playa, the hollow's own slopes its rim.
     */
    private static it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap fill(DrainageLattice l, DrainageLattice.Lake lake,
                                                                          boolean closed, double brim) {
        it.unimi.dsi.fastutil.longs.LongOpenHashSet in = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(lake.members);
        it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap far = new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap();
        far.defaultReturnValue(Double.MAX_VALUE);
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap out = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
        java.util.PriorityQueue<Step> open = new java.util.PriorityQueue<>();
        // A closed basin, which no water leaves, is filled out from its lowest point, a lake that does from its outlets.
        for (long m : closed ? new long[] {lake.owner} : lake.members) {
            long next = l.receiver(m);
            if (!closed && next != Long.MIN_VALUE && in.contains(next)) continue;
            far.put(m, 0);
            open.add(new Step(0, m));
        }
        it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap lifts = new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap();
        while (!open.isEmpty()) {
            Step top = open.poll();
            long k = top.k();
            double d = top.d();
            if (d > far.get(k) || lifts.containsKey(k)) continue;
            double gk = l.g(k);
            lifts.put(k, brim + rise(d, closed) - gk);
            int beyond = out.get(k);
            int i = DrainageLattice.ki(k), j = DrainageLattice.kj(k);
            for (int di = -1; di <= 1; di++) {
                for (int dj = -1; dj <= 1; dj++) {
                    if (di == 0 && dj == 0) continue;
                    long n = DrainageLattice.key(i + di, j + dj);
                    if (lifts.containsKey(n)) continue;
                    double nd = d + Math.hypot(l.x(n) - l.x(k), l.z(n) - l.z(k));
                    if (nd >= far.get(n)) continue;
                    // A closed basin's floor stops where the hollow's slopes stand over it.
                    if (closed && in.contains(n) && l.g(n) >= brim + rise(nd, true)) continue;
                    if (!in.contains(n)) {
                        if (beyond >= ONLAP) continue;
                        double gn = l.g(n);
                        // Onto ground that climbs from here and that the plain stands over, and no other lake's.
                        if (gn < brim || gn < gk || gn >= brim + rise(nd, closed) || l.fill(n) > gn + 1e-3) continue;
                        out.put(n, beyond + 1);
                    }
                    far.put(n, nd);
                    open.add(new Step(nd, n));
                }
            }
        }
        return lifts;
    }

    /** How much of its texture ground filled by {@code metres} keeps. */
    static double keep(double metres) {
        return metres <= 0 ? 1.0 : 1.0 / (1.0 + metres / FLATTEN);
    }

    /** Whether the lake owned by a node is one something keeps open. */
    private static boolean kept(DrainageLattice l, long owner) {
        int x = (int) Math.floor(l.x(owner)), z = (int) Math.floor(l.z(owner));
        double[][] s = SCRATCH.get();
        double m = raw(x, z, s);
        double[] f = s[0];
        // A rift's floor and a fault's bend sink; plumes and arcs dam with their lavas; a high range's ice scoured.
        return f[LargeForm.GRABEN] > 0.15 || f[LargeForm.TRANSFORM] > 0.3 || f[LargeForm.PLUME] > 0.3
                || f[LargeForm.ARC] > 0.3 || m > 1500.0;
    }
}
