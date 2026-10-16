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
     */
    private static final double FLATTEN = 6.0;
    /**
     * How the fill rises away from the hollow's outlet at the outlet, blocks a block: two metres a kilometre, as a plain
     * the rivers built up falls to where they leave it. Filled dead level, the plain drained nowhere, and the rivers that
     * crossed it began full grown in the middle of it; let down below the brim towards the outlet instead, the old lake
     * came back.
     */
    private static final double TILT = 0.002;
    /**
     * How far from the outlet, in blocks, the plain's fall has halved: a long plain falls ever more gently down its
     * length, as a river's own bed does. Rising evenly, the far end of a great plain stood two hundred metres over its
     * outlet.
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
        Double known = LIFTS.get(k);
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
        LIFTS.putIfAbsent(k, most);
        return most;
    }

    /** Whether a node lies under a lake that could be filled: water over it, and over the sea's own level. */
    private static boolean fillable(DrainageLattice l, long k) {
        double f = l.fill(k);
        return f > l.g(k) + 1e-3 && f >= ReliefGround.SEA + 1;
    }

    /** A hollow to fill: how much it raises each node it raises, in blocks. */
    private record Basin(it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap lifts) {}

    /** What {@link #basin} keeps for a lake something holds open. */
    private static final Basin KEPT_OPEN = new Basin(new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap());

    /** The hollow over a node as one to fill, or null where it is a lake something keeps open, or no lake at all. */
    private static Basin basin(DrainageLattice l, long k) {
        DrainageLattice.Lake lake = l.lakeOf(k);
        if (lake == null) return null;
        Basin b = BASINS.computeIfAbsent(lake.owner, o -> kept(l, o) ? KEPT_OPEN : fill(l, lake));
        return b == KEPT_OPEN ? null : b;
    }

    /** A node on the way out from a hollow's outlets, by how far along the ground it lies from them. */
    private record Step(double d, long k) implements Comparable<Step> {
        @Override
        public int compareTo(Step o) {
            return d != o.d ? Double.compare(d, o.d) : Long.compare(k, o.k);
        }
    }

    /** The rise of the plain at a distance from its outlet, in blocks. */
    private static double rise(double d) {
        return TILT * REACH * Math.log1p(d / REACH);
    }

    /**
     * The plain a hollow is filled to: out from its outlets along the ground, at the brim there and rising away from them,
     * over every node under the lake and up onto the ground round it while that ground climbs and the plain stands over
     * it. Not over ground that falls away again: past a crest the plain spills into the next valley, and does not fill
     * it.
     */
    private static Basin fill(DrainageLattice l, DrainageLattice.Lake lake) {
        double brim = lake.level;
        it.unimi.dsi.fastutil.longs.LongOpenHashSet in = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(lake.members);
        it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap far = new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap();
        far.defaultReturnValue(Double.MAX_VALUE);
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap out = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
        java.util.PriorityQueue<Step> open = new java.util.PriorityQueue<>();
        for (long m : lake.members) {
            long next = l.receiver(m);
            if (next != Long.MIN_VALUE && in.contains(next)) continue;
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
            lifts.put(k, brim + rise(d) - gk);
            int beyond = out.get(k);
            int i = DrainageLattice.ki(k), j = DrainageLattice.kj(k);
            for (int di = -1; di <= 1; di++) {
                for (int dj = -1; dj <= 1; dj++) {
                    if (di == 0 && dj == 0) continue;
                    long n = DrainageLattice.key(i + di, j + dj);
                    if (lifts.containsKey(n)) continue;
                    double nd = d + Math.hypot(l.x(n) - l.x(k), l.z(n) - l.z(k));
                    if (nd >= far.get(n)) continue;
                    if (!in.contains(n)) {
                        if (beyond >= ONLAP) continue;
                        double gn = l.g(n);
                        // Onto ground that climbs from here and that the plain stands over, and no other lake's.
                        if (gn < brim || gn < gk || gn >= brim + rise(nd) || l.fill(n) > gn + 1e-3) continue;
                        out.put(n, beyond + 1);
                    }
                    far.put(n, nd);
                    open.add(new Step(nd, n));
                }
            }
        }
        return new Basin(lifts);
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
