// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.util.ColumnCache;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The rivers and lakes, worked out from where the water on the raw ground goes.
 *
 * <p>The old rivers were traced down from sources, each on its own, with no idea where any other river ran. They
 * crossed one another, and a third of them ran out of ground and simply stopped with a dry trench beyond. Now the
 * ground is read on a lattice of valley points ({@link DrainageLattice}): every hollow fills to its spill level, the
 * water takes the steepest way down over the filled surface, and a river is wherever enough ground drains through
 * ({@link RiverPieces}). So rivers branch and join but never cross, every one of them reaches the sea or a lake, and
 * a river widens with what it drains.</p>
 *
 * <p>What a column is told is unchanged: the nearest channel, its width, and the water and the floor over it.
 * Everything is a pure function of the seed and the ground, worked out lazily in squares and kept.</p>
 */
public final class RiverNetwork {

    private RiverNetwork() {}

    // === Settings ===========================================================

    /** Blocks between lattice nodes, at the normal world's layout. */
    private static final double CELL = 32.0;
    /**
     * How many nodes the search round a hollow may take before it is called closed, and its lake left with no way
     * out. The search stops at the first node lower than the hollow's floor, so it is short everywhere but in the
     * lowest hollow of a wide basin; the audits found no closed lake at this number. It is a guard, not a budget.
     */
    private static final int MAX_POPS = 16384;
    /**
     * Nodes of catchment for a river to begin, and where the count stops. Thirty-two nodes is about a fifth of a
     * square kilometre at the normal world's layout; measured over two four-kilometre squares it puts 0.55 to 0.8 per
     * cent of the ground in a channel, near the old rivers' share, and 64 halved it.
     */
    static final int AREA_MIN = 32, AREA_CAP = 2048;
    /** The smallest river in relief worlds made since SMALL_STREAMS: about ten square kilometres in the tall layout. */
    static final int AREA_MIN_SMALL = 16;
    /**
     * How much bigger a river beside a node has to be to take its water in (relief world), and how big it has to be
     * at least, in nodes: twice what a river begins at.
     */
    private static final double CAPTURE = 4.0;
    private static final int CAPTURE_LEAST = 2 * AREA_MIN;
    /** Sea level. */
    static final int SEA = 63;
    /**
     * How far under sea level the ground has to lie for the network to call it the sea. The ocean fills to the block
     * under sea level, so ground whose top block is that block or the one over it is dry: a beach. Counted as sea, a
     * flat shore two blocks from the water took every river in and ended it in the sand, tens of blocks short of the
     * waves -- the rivers that "come right up to the sea and never meet it". The tall world carries its mouths further
     * out, see {@link RiverPieces#MOUTH_DEEPER}.
     */
    private static final int SHORE = 2;
    /** How far from the middle of a channel the ground still knows about it, for the caves to keep away. */
    public static final double CAVE_REACH = 8.0;
    /** Blocks an index square covers. */
    private static final int BLOCK = 512;
    /**
     * How close to a lake's water, in blocks at the normal world's layout, a river running well below the lake leaves
     * the ground uncut, and how much lower than the lake its water has to be for that.
     */
    private static final double LAKE_KEEP = 2.0, LAKE_UNDER = 2.0;
    /**
     * One length of river, or one disc of a lake: where it runs from and to, the water and the floor at each end,
     * how wide the flat floor is, and how far down its river it lies. {@code cut} is how far under its raw ground
     * the channel may go at each end, where it runs through a hill: 0 everywhere else. {@code node} is the lattice node
     * whose river the length carries: the node's own for its channel, the joining river's for a join, the lake's
     * outlet member for the way out of a lake.
     */
    public record Point(float x, float z, float ex, float ez, float water, float waterEnd,
                        float bed, float bedEnd, float halfWidth, float fromHead, float cut, float cutEnd, byte kind,
                        byte under, long node, Shape shape) {
        public Point(float x, float z, float ex, float ez, float water, float waterEnd, float bed, float bedEnd,
                     float halfWidth, float fromHead, float cut, float cutEnd, byte kind, byte under, long node) {
            this(x, z, ex, ez, water, waterEnd, bed, bedEnd, halfWidth, fromHead, cut, cutEnd, kind, under, node, null);
        }

        public boolean lake() {
            return kind == RiverPieces.LAKE;
        }

        /** A length of the river's own course, not one a joining river is brought in along. */
        public boolean channel() {
            return kind == RiverPieces.CHANNEL;
        }

        /**
         * Whether this length runs underground, through soluble rock ({@link Karst}): the river fell into a swallow hole
         * where its stretch underground starts and comes out where it ends, and the valley over it is left dry and
         * uncut. The cave's water is worked out from the whole stretch ({@code KarstCaves}).
         */
        public boolean sunk() {
            return under > 0;
        }

        public Point withUnder(byte under) {
            return new Point(x, z, ex, ez, water, waterEnd, bed, bedEnd, halfWidth, fromHead, cut, cutEnd, kind, under, node, shape);
        }

        /** The same length with its water no lower than {@code level}, and its bed as far under it as it was. */
        public Point withLeast(float level) {
            if (water >= level && waterEnd >= level) return this;
            float up = Math.max(0, level - water), upEnd = Math.max(0, level - waterEnd);
            return new Point(x, z, ex, ez, water + up, waterEnd + upEnd, bed + up, bedEnd + upEnd, halfWidth, fromHead, cut, cutEnd,
                    kind, under, node, shape);
        }

        /** The part of this length from {@code a} to {@code b} of the way along it, laid between the two places given. */
        Point part(float a, float b, float x, float z, float ex, float ez) {
            return new Point(x, z, ex, ez,
                    water + (waterEnd - water) * a, water + (waterEnd - water) * b, bed + (bedEnd - bed) * a, bed + (bedEnd - bed) * b,
                    halfWidth, fromHead, cut + (cutEnd - cut) * a, cut + (cutEnd - cut) * b, kind, under, node,
                    shape == null ? null : new Shape(shape.at(a), shape.at(b)));
        }

        public Point withHalf(float half) {
            return new Point(x, z, ex, ez, water, waterEnd, bed, bedEnd, half, fromHead, cut, cutEnd, kind, under, node, shape);
        }

        public Point withNode(long node) {
            return new Point(x, z, ex, ez, water, waterEnd, bed, bedEnd, halfWidth, fromHead, cut, cutEnd, kind, under, node, shape);
        }
    }

    /**
     * What a bent river's channel is at either end of a length (LOOSE_RIVERS): how it turns there, how wide it runs over
     * what the network laid, and the islets, bars and gravel in it ({@link RiverBed.Bed}).
     */
    record Shape(RiverBed.Bed from, RiverBed.Bed to) {
        /** The channel {@code t} of the way along the length. */
        RiverBed.Bed at(double t) {
            return from.toward(to, (float) t);
        }
    }

    // === State ==============================================================

    private static volatile DrainageLattice lattice;
    private static volatile RiverPieces pieces;
    private static volatile DrainageLattice.Ground ground;
    private static volatile double horizontal = 1.0;
    /** The seed the network was opened with, for a second network traced beside it ({@link #coneProbe}). */
    private static volatile long openSeed;
    /** Whether a river's bed is shaped across under its water (BED_PROFILES), read once a world as it opens. */
    private static volatile boolean profiled;
    /** BED_EASE: the shaped bed eases to flat toward water laid out by design. */
    private static volatile boolean designEase;
    /** SHALLOW_BEDS: the bed's deep line held within three blocks of the reach's depth and a third of its width. */
    private static volatile boolean shallowBeds;
    /** LAKE_SHELVES: a lake's floor shelves in from its shore (LakeShelf); the relief world, read once as it opens. */
    private static volatile boolean shelves;
    /** CREEK_MOUTHS: a creek runs out over a lake's shelf and digs no trench in it; the relief world only. */
    private static volatile boolean creekMouths;
    /** WIDE_MOUTHS: a wider river's bed comes up to the lake's floor and ends in no pit in it; the relief world only. */
    private static volatile boolean wideMouths;
    /** RIVER_BANKS: a river's dry bank lies back from the water to the valley floor (BankProfile); read once as it opens. */
    private static volatile boolean banked;
    /**
     * RIVER_REACHES: a river's width wanders along its course (ReachWidth), its bank's lip and width with it, and the
     * guard holds a bank up for its own river's water near that water only; read once as the world opens.
     */
    private static volatile boolean reaches;
    /**
     * RIVER_JOINS: near another river the share of the bank the fade toward it takes is laid as a bank both rivers share
     * (BankProfile); read once as the world opens.
     */
    private static volatile boolean joinBanks;
    /**
     * RIVER_FALLS: beside a river fall's lip the water is the nearest length's, a sharp step, and the level piece above the
     * lip holds the banks either side up to its water; read once as the world opens.
     */
    private static volatile boolean sharpFalls;
    /**
     * RIVER_LIPS: a bank's own guard lets its river's linked lengths go at any slope, and lets go water across the river
     * that reaches the bank only through it (BankProfile.shielded).
     */
    private static volatile boolean heldLips;
    /** LOOSE_RIVERS: rivers run in bends, their channels with islets, bars and stones; read once as the world opens. */
    private static volatile boolean looseBeds;
    /** OXBOWS: a gentle, winding river has left a bend here and there beside it (Oxbow); read once as the world opens. */
    private static volatile boolean oxbows;
    /**
     * LEVEL_BEDS: a bed's height is told in very fine steps (BedProfile.settled), so a level bed is one height in
     * every column of it and comes out as one block; read once as the world opens.
     */
    private static volatile boolean levelBeds;
    /**
     * MEETING_BEDS: a river's bed and a lake's run into each other, and a river's sides slope under its water
     * (MeetingBeds); the relief world, read once as it opens.
     */
    private static volatile boolean meetingBeds;

    /**
     * MEETING_BEDS: the floor of a river's column for a reader that has only its flat bed and its water, as the far view
     * between its samples: {@code floor} there, raised to the slope the bed has {@code in} blocks in from the water's edge
     * of a channel {@code wet} blocks from its middle to that edge. As it is where beds do not meet.
     */
    public static double metFloor(double floor, double water, double in, double wet) {
        return bedsMeet() ? Math.max(floor, water - MeetingBeds.sloped(water - floor, in, wet)) : floor;
    }

    /** Whether this world's river beds slope up to their banks and into its lakes (MEETING_BEDS): for the far view. */
    public static boolean bedsMeet() {
        return meetingBeds;
    }

    /** RIVER_FALLS: how far past a river fall's piece's own edge a column takes the nearest length's water, blocks (times the world's width). */
    static final double FALL_SHARP = 4.0;
    /** What lies on a river's bed ({@link At#bedKind}): its own sediment, a bend's point bar, a torrent's rock. */
    public static final byte BED_PLAIN = BedProfile.PLAIN, BED_BAR = BedProfile.BAR, BED_ROCK = BedProfile.ROCK;
    /** Of a low river (LEVEL_BEDS): sand with gravel in it, and the mud of slack water. */
    public static final byte BED_GRAVELLY = BedProfile.GRAVELLY, BED_STILL = BedProfile.STILL;
    /** The bed of a bend left behind (OXBOWS): the mud and clay that settle in still water. */
    public static final byte BED_SILT = 3;
    /** What an index square holds: the lengths that start in it, and the lakes that reach it. */
    static final class Square {
        private final Point[] points;
        private final RiverPieces.LakeMask[] lakes;
        /**
         * For each cell of a grid over the square and round it, the lengths whose start lies within {@code far} of the
         * cell, in their own order (round 180). A column's reading went over every length of every square in reach,
         * hundreds to thousands, to keep the few within reach of it, and a new chunk asks every column: a tenth of its
         * time. Read through the cells, the same lengths are kept in the same order, so every sum comes out the same.
         */
        private volatile Near near;
        /** The bend the square's river has left (OXBOWS), or null: nearly always. */
        private final Oxbow oxbow;

        Square(Point[] points, RiverPieces.LakeMask[] lakes, Oxbow oxbow) {
            this.points = points;
            this.lakes = lakes;
            this.oxbow = oxbow;
        }

        Point[] points() {
            return points;
        }

        RiverPieces.LakeMask[] lakes() {
            return lakes;
        }

        /**
         * The lengths whose start may be within {@code far} of a column, in order; null where the grid does not reach.
         * With {@code close} only those of them that may come within {@code reach} of it.
         */
        int[] near(int bx, int bz, int x, int z, double reach, double far, boolean close) {
            Near n = near;
            if (n == null || n.far != far || n.reach != reach) near = n = new Near(points, bx, bz, reach, far);
            return n.at(x, z, close);
        }
    }

    /** See {@link Square#near}: the grid, a cell {@link #NEAR_CELL} blocks across, out to a column's reach past the square. */
    private static final class Near {
        final double reach, far;
        private final int x0, z0, cells;
        /** By cell, every length whose start is near it, and those of them that reach near it ({@link Square#near}). */
        private final int[][] lists, close;

        Near(Point[] points, int bx, int bz, double reach, double far) {
            this.reach = reach;
            this.far = far;
            int pad = (int) Math.ceil(far) + NEAR_CELL;
            x0 = bx * BLOCK - pad;
            z0 = bz * BLOCK - pad;
            cells = (BLOCK + 2 * pad + NEAR_CELL - 1) / NEAR_CELL;
            it.unimi.dsi.fastutil.ints.IntArrayList[] build = new it.unimi.dsi.fastutil.ints.IntArrayList[cells * cells],
                    reaching = new it.unimi.dsi.fastutil.ints.IntArrayList[cells * cells];
            // A block more than the reach, so a start a hair outside it is passed over by the read anyway.
            double r = far + 1.0;
            // As far as a length may be from the middle of a cell and still within reach of one of its corners.
            double most = reach + 1.0 + NEAR_CELL * Math.sqrt(0.5);
            for (int i = 0; i < points.length; i++) {
                double ax = points[i].ex - points[i].x, az = points[i].ez - points[i].z, len2 = ax * ax + az * az;
                double px = points[i].x, pz = points[i].z;
                int i0 = Math.max(0, (int) Math.floor((px - r - x0) / NEAR_CELL)), i1 = Math.min(cells - 1, (int) Math.floor((px + r - x0) / NEAR_CELL));
                int j0 = Math.max(0, (int) Math.floor((pz - r - z0) / NEAR_CELL)), j1 = Math.min(cells - 1, (int) Math.floor((pz + r - z0) / NEAR_CELL));
                for (int ci = i0; ci <= i1; ci++) {
                    double cx0 = x0 + (double) ci * NEAR_CELL, dx = Math.max(0, Math.max(cx0 - px, px - (cx0 + NEAR_CELL)));
                    for (int cj = j0; cj <= j1; cj++) {
                        double cz0 = z0 + (double) cj * NEAR_CELL, dz = Math.max(0, Math.max(cz0 - pz, pz - (cz0 + NEAR_CELL)));
                        if (dx * dx + dz * dz > r * r) continue;
                        int k = ci * cells + cj;
                        if (build[k] == null) build[k] = new it.unimi.dsi.fastutil.ints.IntArrayList(4);
                        build[k].add(i);
                        double mx = cx0 + NEAR_CELL * 0.5 - px, mz = cz0 + NEAR_CELL * 0.5 - pz;
                        double t = len2 < 1e-9 ? 0.0 : Math.max(0.0, Math.min(1.0, (mx * ax + mz * az) / len2));
                        mx -= ax * t;
                        mz -= az * t;
                        if (mx * mx + mz * mz > most * most) continue;
                        if (reaching[k] == null) reaching[k] = new it.unimi.dsi.fastutil.ints.IntArrayList(4);
                        reaching[k].add(i);
                    }
                }
            }
            lists = new int[cells * cells][];
            close = new int[cells * cells][];
            for (int k = 0; k < lists.length; k++) {
                lists[k] = build[k] == null ? NO_POINTS : build[k].toIntArray();
                close[k] = reaching[k] == null ? NO_POINTS
                        : reaching[k].size() == lists[k].length ? lists[k] : reaching[k].toIntArray();
            }
        }

        int[] at(int x, int z, boolean close) {
            int u = Math.floorDiv(x - x0, NEAR_CELL), v = Math.floorDiv(z - z0, NEAR_CELL);
            if (u < 0 || v < 0 || u >= cells || v >= cells) return null;
            return (close ? this.close : lists)[u * cells + v];
        }
    }

    private static final int NEAR_CELL = 32;
    private static final int[] NO_POINTS = new int[0];

    private static final Square EMPTY = new Square(new Point[0], new RiverPieces.LakeMask[0], null);
    /** Set while a search sweeps far and wide: only squares already worked out are read, none is built for it. */
    private static final ThreadLocal<Boolean> BUILT_ONLY = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final ColumnCache<Square> INDEX = new ColumnCache<>(12);
    /** Raised as a world's rivers are opened or let go: a square begun for the one before is not kept as the next one's. */
    private static volatile int generation;
    /** A square being worked out, so a second thread that asks for it waits for the first instead of repeating it. */
    private static final ConcurrentHashMap<Long, Pending> BUILDING = new ConcurrentHashMap<>();
    /** Squares worked out, the time they took and the longest one, for the log line. */
    private static final java.util.concurrent.atomic.LongAdder SQUARES = new java.util.concurrent.atomic.LongAdder(),
            SQUARE_NANOS = new java.util.concurrent.atomic.LongAdder();
    private static final java.util.concurrent.atomic.AtomicLong SLOWEST = new java.util.concurrent.atomic.AtomicLong();

    /** The ground is handed over once a server, as the noise router is first wired and before any column is asked for. */
    public static void open(DrainageLattice.Ground g, long seed, double h) {
        // In the relief world (round 168) a stream beside a river four times its size falls into it: its valley floors
        // were combed with parallel streams joining at a slant (a fifth of them within 20 degrees of the river, against
        // a tenth on real rivers, HydroRIVERS).
        DrainageLattice l = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()
                ? new DrainageLattice(g, seed, CELL * h, SEA - SHORE, MAX_POPS, AREA_CAP, 0.0, CAPTURE, CAPTURE_LEAST)
                : new DrainageLattice(g, seed, CELL * h, SEA - SHORE, MAX_POPS, AREA_CAP);
        if (seaMouths()) l.ponds();
        generation++;
        INDEX.clear();
        columns = new ColumnCache<>(16);
        RiverFlow.clear();
        horizontal = h;
        // From SMALL_STREAMS on the relief world draws streams from half the catchment: its belts had a quarter fewer
        // rivers of twenty square kilometres and over than real ranges (HydroRIVERS, round 196), the streams between the
        // parallel ones missing, and every stream of ten to twenty left out besides.
        boolean small = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SMALL_STREAMS);
        pieces = new RiverPieces(l, g, h, small ? AREA_MIN_SMALL : AREA_MIN);
        openSeed = seed;
        profiled = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.BED_PROFILES);
        designEase = profiled && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.BED_EASE);
        shallowBeds = profiled && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SHALLOW_BEDS);
        shelves = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.LAKE_SHELVES);
        heldShores = shelves && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.HELD_SHORES);
        creekMouths = shelves && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CREEK_MOUTHS);
        wideMouths = creekMouths && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.WIDE_MOUTHS);
        banked = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIVER_BANKS);
        // RIVER_REACHES: banked already holds the relief world, so the tall world never has it.
        reaches = banked && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIVER_REACHES);
        // RIVER_JOINS: reaches already holds the relief world.
        joinBanks = reaches && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIVER_JOINS);
        // RIVER_FALLS: joinBanks already holds the relief world.
        sharpFalls = joinBanks && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIVER_FALLS);
        // RIVER_LIPS: sharpFalls already holds the relief world.
        heldLips = sharpFalls && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIVER_LIPS);
        // LOOSE_RIVERS: heldLips already holds the relief world.
        looseBeds = BankProfile.loose = heldLips && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.LOOSE_RIVERS);
        // OXBOWS: looseBeds already holds the relief world. Not where another mod draws the streams.
        oxbows = looseBeds && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.OXBOWS);
        levelBeds = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.LEVEL_BEDS);
        // MEETING_BEDS: by the relief world's shelves and river shapes, which looseBeds and shelves already hold to it.
        meetingBeds = looseBeds && shelves && levelBeds && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.MEETING_BEDS);
        ground = g;
        lattice = l;
    }

    /** SEA_MOUTHS: rivers run on through a pond under the sea's level to the sea itself; the relief world only. */
    private static boolean seaMouths() {
        return com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SEA_MOUTHS);
    }

    public static void clear() {
        lattice = null;
        levelBeds = false;
        profiled = false;
        designEase = false;
        shallowBeds = false;
        shelves = false;
        creekMouths = false;
        wideMouths = false;
        banked = false;
        reaches = false;
        joinBanks = false;
        sharpFalls = false;
        heldLips = false;
        looseBeds = BankProfile.loose = false;
        oxbows = false;
        pieces = null;
        generation++;
        INDEX.clear();
        columns = new ColumnCache<>(16);
        RiverFlow.clear();
        BUILDING.clear();
    }

    public static boolean ready() {
        return lattice != null && !HIDDEN.get()[0];
    }

    /** Set on a thread that works out what the rivers are traced on (a large volcano's site): it finds no river anywhere. */
    private static final ThreadLocal<boolean[]> HIDDEN = ThreadLocal.withInitial(() -> new boolean[1]);

    /** Hides the rivers from this thread, or shows them again; what it was. See {@code GeologyBiomeSource.withoutRivers}. */
    public static boolean hide(boolean on) {
        boolean[] h = HIDDEN.get();
        boolean was = h[0];
        h[0] = on;
        return was;
    }

    /** Whether the rivers are hidden from this thread ({@link #hide}). */
    public static boolean hidden() {
        return HIDDEN.get()[0];
    }

    /** The lattice and the drawing over it, for the flow worked out on them ({@link RiverFlow}); null before a server. */
    static DrainageLattice lattice() {
        return lattice;
    }

    static RiverPieces pieces() {
        return pieces;
    }

    /** Whether the asking thread is the server's, which never waits for a square to be worked out (outside the mod's commands). */
    public static boolean serverThread() {
        return mustNotWait();
    }

    /**
     * The query at a column, and whether its answer is only "not worked out yet": on the server thread a square not
     * ready reads as empty and is worked out in the background; on any other thread, with {@code waitMs} of zero or
     * more, a square not ready within that time does the same.
     */
    static Object[] atWithin(int x, int z, long waitMs) {
        long was = DEADLINE.get()[0];
        DEADLINE.get()[0] = waitMs < 0 ? Long.MAX_VALUE : System.nanoTime() + waitMs * 1_000_000L;
        boolean[] short_ = SHORT.get();
        boolean wasShort = short_[0];
        short_[0] = false;
        try {
            At a = look(x, z);
            return new Object[]{a, short_[0]};
        } finally {
            short_[0] = wasShort;
            DEADLINE.get()[0] = was;
        }
    }

    /** Runs {@code work} on this thread waiting no longer than {@code waitMs} for any square (see {@link #atWithin}). */
    static <T> T within(long waitMs, java.util.function.Supplier<T> work) {
        long was = DEADLINE.get()[0];
        DEADLINE.get()[0] = waitMs < 0 ? Long.MAX_VALUE : System.nanoTime() + waitMs * 1_000_000L;
        boolean[] short_ = SHORT.get();
        boolean wasShort = short_[0];
        short_[0] = false;
        try {
            return work.get();
        } finally {
            short_[0] = wasShort;
            DEADLINE.get()[0] = was;
        }
    }

    /** The query at a column, worked out afresh (see {@link #within}). */
    static At lookNow(int x, int z) {
        return look(x, z);
    }

    /** The length nearest a column within the reach a column looks for a channel over, or null. */
    static Point nearest(int x, int z) {
        if (lattice == null) return null;
        double reach = reach(), best = reach * reach;
        Point hit = null;
        for (int bx = Math.floorDiv(x - (int) reach, BLOCK); bx <= Math.floorDiv(x + (int) reach, BLOCK); bx++) {
            for (int bz = Math.floorDiv(z - (int) reach, BLOCK); bz <= Math.floorDiv(z + (int) reach, BLOCK); bz++) {
                for (Point p : block(bx, bz).points()) {
                    if (!Float.isFinite(p.water)) continue;
                    double ax = p.ex - p.x, az = p.ez - p.z, len2 = ax * ax + az * az;
                    double t = len2 < 1e-9 ? 0.0 : Math.max(0.0, Math.min(1.0, ((x - p.x) * ax + (z - p.z) * az) / len2));
                    double dx = p.x + ax * t - x, dz = p.z + az * t - z, d2 = dx * dx + dz * dz;
                    if (d2 < best) {
                        best = d2;
                        hit = p;
                    }
                }
            }
        }
        return hit;
    }

    /**
     * The top block of a lake's water as it is laid (RiverWater): the block its level lies in, and for a lake at the
     * sea's level or under it the sea's own top block, one under that level.
     */
    public static int lakeTop(double water) {
        int w = (int) Math.floor(water);
        return w <= SEA ? SEA - 1 : w;
    }

    /** The drawn lake a column stands in, or null. */
    static RiverPieces.LakeMask lakeAt(int x, int z) {
        if (lattice == null) return null;
        RiverPieces.LakeMask lake = null;
        for (RiverPieces.LakeMask m : block(Math.floorDiv(x, BLOCK), Math.floorDiv(z, BLOCK)).lakes()) {
            if (m.depthAt(x, z) > 0 && (lake == null || m.water < lake.water)) lake = m;
        }
        return lake;
    }

    /** A length of river, by its node and where it starts, and a level of its water. */
    record Level(long node, long joint, int level) {}

    /**
     * A stretch of river at one level, from the steps above it to the step below: the drawn lake it stands level with, or
     * null, and one place on it, the same whichever column asks.
     */
    record Stretch(RiverPieces.LakeMask lake, int x, int z) {}

    /** The most lengths of river gone over for one stretch. */
    private static final int STRETCH_MOST = 400;

    /**
     * The stretch of level water a river's column is of. Whatever takes the river down a block takes the whole stretch, so
     * that the block between it and the next always falls at a step the river has of its own, not across level water. The
     * stretch above a lake and the one out of it are the lake's own water as far as their level goes: where the lake stays
     * and the rivers go down, or the other way round, they go with the lake. Null where no river stands so.
     *
     * <p>Followed length by length, through the rivers that join it level, by the network alone: the same answer from every
     * column of it, from every chunk and after a restart. {@code found} keeps the answers for the lengths gone over.</p>
     */
    static Stretch stretch(int x, int z, int level, Map<Level, Stretch> found) {
        if (lattice == null) return null;
        double best = Double.MAX_VALUE;
        Point from = null;
        for (Point p : block(Math.floorDiv(x, BLOCK), Math.floorDiv(z, BLOCK)).points()) {
            if (!stands(p, level)) continue;
            double d = off(p, x, z);
            if (d < best) {
                best = d;
                from = p;
            }
        }
        if (from == null || best > reach()) return null;
        Stretch s = found.get(key(from, level));
        return s != null ? s : follow(from, level, found);
    }

    /** Whether some of a length of river stands at a level. */
    private static boolean stands(Point p, int level) {
        return !p.lake() && !p.sunk() && Math.floor(p.waterEnd) <= level && level <= Math.floor(p.water);
    }

    private static Level key(Point p, int level) {
        return new Level(p.node, joint(p.x, p.z), level);
    }

    /** How far a place lies off a length's middle line. */
    private static double off(Point p, double x, double z) {
        double ax = p.ex - p.x, az = p.ez - p.z, len2 = ax * ax + az * az;
        double t = len2 < 1e-9 ? 0.0 : Math.max(0.0, Math.min(1.0, ((x - p.x) * ax + (z - p.z) * az) / len2));
        return Math.hypot(p.x + ax * t - x, p.z + az * t - z);
    }

    /** Goes over the stretch at {@code level} that a length is of, and keeps the answer for every length of it. */
    private static Stretch follow(Point from, int level, Map<Level, Stretch> found) {
        RiverPieces.LakeMask lake = null;
        Map<Level, Point> seen = new java.util.LinkedHashMap<>();
        java.util.ArrayDeque<Point> open = new java.util.ArrayDeque<>();
        open.add(from);
        seen.put(key(from, level), from);
        Point one = from;
        while (!open.isEmpty()) {
            Point p = open.poll();
            // One place for the whole of it: the length that starts furthest west, then north.
            if (p.x < one.x || p.x == one.x && p.z < one.z) one = p;
            for (int end = 0; end < 2; end++) {
                float jx = end == 0 ? p.x : p.ex, jz = end == 0 ? p.z : p.ez;
                RiverPieces.LakeMask in = levelLake(jx, jz, end == 0 ? p.water : p.waterEnd, level);
                // The greater of two lakes on one stretch.
                if (in != null && (lake == null || in.area() > lake.area() || in.area() == lake.area() && in.owner < lake.owner)) lake = in;
                for (Point q : block(Math.floorDiv((int) Math.floor(jx), BLOCK), Math.floorDiv((int) Math.floor(jz), BLOCK)).points()) {
                    if (seen.size() >= STRETCH_MOST) break;
                    if (!stands(q, level) || seen.containsKey(key(q, level)) || !(meets(p, q, level) || meets(q, p, level))) continue;
                    seen.put(key(q, level), q);
                    open.add(q);
                }
            }
        }
        Stretch s = new Stretch(lake, (int) Math.floor(one.x), (int) Math.floor(one.z));
        for (Level k : seen.keySet()) found.put(k, s);
        return s;
    }

    /** The drawn lake one end of a length lies in, where both stand at {@code level}; null otherwise. */
    private static RiverPieces.LakeMask levelLake(float x, float z, float water, int level) {
        if (Math.floor(water) != level) return null;
        RiverPieces.LakeMask in = lakeAt((int) Math.floor(x), (int) Math.floor(z));
        return in != null && (int) Math.floor(in.water) == level ? in : null;
    }

    /**
     * Whether a length starts or ends at {@code level} in the channel of another: end to end, or coming in at its side. Not
     * inside a lake, whose far rivers are not this one.
     */
    private static boolean meets(Point p, Point other, int level) {
        double wide = Math.max(0.1, other.halfWidth);
        return Math.floor(p.water) == level && off(other, p.x, p.z) <= wide && levelLake(p.x, p.z, p.water, level) == null
                || Math.floor(p.waterEnd) == level && off(other, p.ex, p.ez) <= wide && levelLake(p.ex, p.ez, p.waterEnd, level) == null;
    }

    /**
     * Whether a drawn lake's water lies at a column or within {@code margin} blocks of it, read at the column and at
     * eight points round it: for a rift's crack, which keeps off the lakes as it does off the channels.
     */
    public static boolean lakeNear(int x, int z, int margin) {
        if (lattice == null) return false;
        int d = (int) Math.round(margin * 0.7);
        return lakeAt(x, z) != null || lakeAt(x + margin, z) != null || lakeAt(x - margin, z) != null
                || lakeAt(x, z + margin) != null || lakeAt(x, z - margin) != null || lakeAt(x + d, z + d) != null
                || lakeAt(x + d, z - d) != null || lakeAt(x - d, z + d) != null || lakeAt(x - d, z - d) != null;
    }

    /**
     * A drawn lake as the biomes see it (LAKE_BIOMES): which lake ({@code owner}, the lattice node it is filled from),
     * its water's level, the surface its grid points under the water cover, blocks squared, the point under its water
     * nearest their middle, and whether it is held under its brim with no way out (an arid basin's lake, a salt lake).
     * The same object for a lake whoever asks, and the same answer in any order: the lake's own drawing, worked out
     * once.
     */
    public record LakeView(long owner, double water, double area, int x, int z, boolean held) {}

    /** {@link #lakeViewAt}'s answer where a square could not be waited for: not known yet, which is not "no lake". */
    public static final LakeView UNSURE = new LakeView(Long.MIN_VALUE, Double.NaN, 0, 0, 0, false);

    /**
     * The drawn lake whose water covers a column (the one {@link #at} calls the column's), or null; {@link #UNSURE} where
     * the square was not worked out and this thread could not wait for it (the server's), so a caller keeps nothing.
     */
    public static LakeView lakeViewAt(int x, int z) {
        RiverPieces pc = pieces;
        if (lattice == null || pc == null) return null;
        boolean[] short_ = SHORT.get();
        boolean was = short_[0];
        short_[0] = false;
        try {
            RiverPieces.LakeMask m = lakeAt(x, z);
            if (short_[0]) return UNSURE;
            return m == null ? null : m.view(pc);
        } finally {
            short_[0] |= was;
        }
    }

    /** Whether a glacier lies on a point of the drainage, given the ground there: see {@link #meltShare}. */
    public interface Ice {
        boolean at(int x, int z, double ground);
    }

    /** How many of the drainage's points above a lake {@link #meltShare} looks at, the nearest to the lake first. */
    private static final int MELT_NODES = 1024;
    /** What is left of a glacier's flour after each point of still water it crosses on its way: the rest sinks there. */
    private static final double MELT_SETTLE = 0.8;

    /**
     * How much of the country that drains to a lake lies under glaciers, 0 to 1, each glacier counting for less by the
     * still water its melt has to cross first: what a lake's rock flour hangs on. The drainage is walked up from the
     * lake over the lattice alone, the nearest points first, so the answer is the lake's own whoever asks; past
     * {@link #MELT_NODES} points the country further up is left out, a great river's lake being told by what lies near.
     * Every other water that joins on the way down thins the flour, and so the share falls with the way from the ice.
     */
    public static double meltShare(LakeView v, Ice ice) {
        DrainageLattice l = lattice;
        if (l == null) return 0;
        it.unimi.dsi.fastutil.longs.LongArrayList near = new it.unimi.dsi.fastutil.longs.LongArrayList(l.lake(v.owner()).members);
        it.unimi.dsi.fastutil.longs.LongOpenHashSet met = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(near);
        it.unimi.dsi.fastutil.doubles.DoubleArrayList left = new it.unimi.dsi.fastutil.doubles.DoubleArrayList();
        int own = near.size();
        for (int i = 0; i < own; i++) left.add(1.0);
        double flour = 0;
        for (int q = 0; q < near.size(); q++) {
            long k = near.getLong(q);
            double w = left.getDouble(q);
            if (q >= own) {
                double g = l.g(k);
                if (l.fill(k) > g) w *= MELT_SETTLE;
                else if (ice.at((int) Math.round(l.x(k)), (int) Math.round(l.z(k)), g)) flour += w;
            }
            if (near.size() >= own + MELT_NODES) continue;
            for (long d : l.donors(k)) {
                if (!met.add(d)) continue;
                near.add(d);
                left.add(w);
            }
        }
        return flour / near.size();
    }

    /** Whether, since {@link #within} began on this thread, a square was read as empty for want of waiting. */
    static boolean cutShort() {
        return SHORT.get()[0];
    }

    /** When a thread asking with a wait gives up on a square, in {@link System#nanoTime()}; MAX_VALUE waits for good. */
    private static final ThreadLocal<long[]> DEADLINE = ThreadLocal.withInitial(() -> new long[]{Long.MAX_VALUE});

    /** How much wider than the normal world's this world is laid out. */
    public static double horizontal() {
        return horizontal;
    }

    /** How far off a river's middle {@link #at} still answers with it, blocks: past that a column has no river. */
    public static double sees() {
        return reach();
    }

    /** Blocks a query looks either side of a channel's middle: the widest channel or sink pond, and the cave reach. */
    private static double reach() {
        DrainageLattice l = lattice;
        double cell = l == null ? CELL * horizontal : l.cell;
        return Math.max(RiverPieces.HALF_GROWN * RiverPieces.POOL_WIDE * horizontal, RiverPieces.SINK_HALF * cell)
                + CAVE_REACH * horizontal + 4.0 * horizontal;
    }

    /** How far from a channel's middle a query still finds it, blocks: past this a column reads as {@link #NOTHING}. */
    public static double queryReach() {
        return reach();
    }

    /**
     * How wide a channel has to be before the river biome follows it, in blocks either side of its middle. A rill a
     * block across is a stream in the meadow, not a river; the biome would have painted a sandy stripe down every one.
     */
    static final double RIVER_BIOME_HALF = 2.5;

    // === Queries ============================================================

    /** What a column knows about the nearest channel or lake. */
    public record At(double distance, double halfWidth, double water, double bed, double fromHead, boolean lake,
                     double cut, double fx, double fz, boolean sunk, double shaped, byte bedKind, float across, float bend,
                     double shelf, BankProfile.Bank bank, double trendHalf, float gravel, float side, double mouth) {
        At(double distance, double halfWidth, double water, double bed, double fromHead, boolean lake,
           double cut, double fx, double fz, boolean sunk, double shaped, byte bedKind, float across, float bend,
           double shelf, BankProfile.Bank bank, double trendHalf, float gravel, float side) {
            this(distance, halfWidth, water, bed, fromHead, lake, cut, fx, fz, sunk, shaped, bedKind, across, bend, shelf, bank,
                    trendHalf, gravel, side, Double.NaN);
        }

        At(double distance, double halfWidth, double water, double bed, double fromHead, boolean lake,
           double cut, double fx, double fz, boolean sunk, double shaped, byte bedKind, float across, float bend,
           double shelf, BankProfile.Bank bank, double trendHalf, float gravel) {
            this(distance, halfWidth, water, bed, fromHead, lake, cut, fx, fz, sunk, shaped, bedKind, across, bend, shelf, bank,
                    trendHalf, gravel, 0f);
        }

        At(double distance, double halfWidth, double water, double bed, double fromHead, boolean lake,
           double cut, double fx, double fz, boolean sunk, double shaped, byte bedKind, float across, float bend,
           double shelf, BankProfile.Bank bank, double trendHalf) {
            this(distance, halfWidth, water, bed, fromHead, lake, cut, fx, fz, sunk, shaped, bedKind, across, bend, shelf, bank,
                    trendHalf, 0f);
        }

        /**
         * How far off the river's middle the column lies, below zero on the one side of it and over it on the other, by the
         * river's own run; NaN where the side is not known. For the far view, which reads it between samples.
         */
        public double offMiddle() {
            return side == 0f || lake ? Double.NaN : side * distance;
        }

        /** True at the few columns a river rises from: where the ground first gives its water up. */
        public boolean isHead() {
            return !lake && distance <= 0.75 && fromHead <= RiverPieces.STEP * horizontal * 0.5;
        }

        public boolean inChannel() {
            return distance <= halfWidth;
        }

        /** Whether the channel or a lake reaches within {@code margin} blocks past its flat bed; never where there is no river. */
        public boolean within(double margin) {
            return distance <= halfWidth + margin;
        }

        /**
         * The channel floor over this column: flat across the bed, then up two blocks for every block out; in a world
         * made since BED_PROFILES, shaped across under the water (BedProfile) where it holds water.
         */
        public double floor() {
            return Double.isNaN(shaped) ? flatFloor() : shaped;
        }

        /** Whether the floor under the water here is the shaped one (BED_PROFILES), not the flat bed or the channel's side. */
        public boolean shapedBed() {
            return !Double.isNaN(shaped) && !lake;
        }

        /** The floor as every world before BED_PROFILES cuts it: flat across the bed, up two blocks a block at the sides. */
        public double flatFloor() {
            return bed + RiverPieces.WALL * Math.max(0.0, distance - halfWidth);
        }

        /** What lies on the bed here (BedProfile.PLAIN, BAR or ROCK, or BED_SILT); PLAIN in a world made before BED_PROFILES. */
        public byte bedKind() {
            return bedKind;
        }

        /**
         * The lowest the top of a lake's floor may stand here, a whole block's height (LAKE_SHELVES): its water's top
         * block less what the shore's shelf allows this far in ({@link LakeShelf}). NaN where there is no such rule: no
         * lake, a world made before, or a river's own channel or pool in the lake's floor.
         */
        public double shelf() {
            return shelf;
        }

        /**
         * The height of the bed a river's mouth has in a lake's floor here (MEETING_BEDS): the floor is dug to it, however
         * shallow the lake's own hollow is. NaN where no river comes into the lake or runs out of it.
         */
        public double mouth() {
            return mouth;
        }

        /**
         * Whether the river's own channel lies dry here (LOOSE_RIVERS): the top of a bar or an islet ({@link #BED_BAR}) or
         * a stone ({@link #BED_ROCK}) standing out of its water, or the last column between a bar and the bank behind it.
         * No water is laid on it, and {@link #floor} is the ground's height.
         */
        public boolean strand() {
            return looseBeds && !lake && !sunk && bedKind != BED_PLAIN && floor() > Math.floor(water) - 0.5;
        }

        /** Whether the river is a quick one that carries gravel here (LOOSE_RIVERS); 0 to 1 how much of one is {@link #gravel}. */
        public boolean quick() {
            return gravel > 0.45f;
        }

        /** Whether the column is a dry top drawn in the channel itself ({@link #strand}), not the ground behind a bar. */
        public boolean dryTop() {
            return !Double.isNaN(shaped) && strand();
        }

        /**
         * The dry bank this column lies on (RIVER_BANKS, BankProfile), its ground laid by {@link #bankAt}; null where there
         * is none: under the water or a lake, past the bank, or in a world made before.
         */
        public BankProfile.Bank bank() {
            return bank;
        }

        /** Whether this column lies on a point bar's dry flat (RIVER_BANKS): gravel or sand on its top. */
        public boolean bankBar() {
            return bank != null && bank.bar(distance);
        }

        /**
         * The river's width as the network laid it, before RIVER_REACHES varied it along the river; the same as
         * {@link #halfWidth} in a world made before. For what must not flicker along a river whose width wanders across
         * a line: the river biome, the sediment's depth.
         */
        public double trendHalf() {
            return trendHalf;
        }
    }

    public static final At NOTHING = new At(Double.MAX_VALUE, 0, 0, 0, 0, false, 0, 0, 0, false, Double.NaN,
            BedProfile.PLAIN, 0f, 0f, Double.NaN, null, 0);
    /** The last column asked about: the offset asks twice for every column, and the water again after. */
    private static final ThreadLocal<long[]> LAST_KEY = ThreadLocal.withInitial(() -> new long[]{Long.MIN_VALUE});
    private static final ThreadLocal<At> LAST = new ThreadLocal<>();
    /**
     * The columns read lately, by every thread: a chunk's fill, its biomes, its surface, its caves and each of the water's
     * own passes ask the same columns again, a stage later and as often as not on another thread. An answer hangs on the
     * column alone, so whichever thread put it there it is the one this thread would work out. A new table for each world,
     * so a column begun in one that has closed since is never put away for the next. 256 chunks of columns.
     */
    private static volatile ColumnCache<At> columns = new ColumnCache<>(16);

    /**
     * Asks the network something without building any of it: a square not yet worked out reads as empty. For a
     * search that sweeps thousands of squares -- /locate -- where working each out would take the server minutes.
     */
    public static <T> T builtOnly(java.util.function.Supplier<T> ask) {
        boolean was = BUILT_ONLY.get();
        BUILT_ONLY.set(Boolean.TRUE);
        LAST_KEY.get()[0] = Long.MIN_VALUE;
        try {
            return ask.get();
        } finally {
            BUILT_ONLY.set(was);
            LAST_KEY.get()[0] = Long.MIN_VALUE;
        }
    }

    public static At at(int x, int z) {
        if (HIDDEN.get()[0]) return NOTHING;
        long key = (((long) x) << 32) ^ (z & 0xFFFFFFFFL);
        long[] k = LAST_KEY.get();
        At hit = LAST.get();
        if (k[0] == key && hit != null) return hit;
        // A search over built squares only reads the rest as empty, whatever is known of them: it stays off the table.
        boolean shared = !BUILT_ONLY.get();
        ColumnCache<At> all = columns;
        if (shared) {
            At known = all.get(key);
            if (known != null) {
                k[0] = key;
                LAST.set(known);
                return known;
            }
        }
        boolean[] short_ = SHORT.get();
        boolean was = short_[0];
        short_[0] = false;
        At made = look(x, z);
        // An answer the server thread could not wait for is not kept: asked again, the square may be ready.
        if (!short_[0]) {
            k[0] = key;
            LAST.set(made);
            if (shared) all.put(key, made);
        }
        short_[0] |= was;
        return made;
    }

    // === The server thread never waits for a square =========================

    /**
     * Set where the server thread may wait for a square to be worked out: the mod's own retrogen, and its commands.
     * Anywhere else on the server thread -- another mod asking the generator for a height to place a structure, or
     * to look for one, every tick -- a square not yet worked out reads as empty and is worked out in the background
     * for the next time. One mod's structure locator asking over and over held the server for seconds at a time.
     */
    private static final ThreadLocal<Boolean> MAY_WAIT = ThreadLocal.withInitial(() -> Boolean.FALSE);
    /** Whether the answer being worked out on this thread read a square as empty for want of waiting. */
    private static final ThreadLocal<boolean[]> SHORT = ThreadLocal.withInitial(() -> new boolean[1]);
    /** The tick during which a command of the mod's may wait. */
    private static volatile int waitTick = Integer.MIN_VALUE;
    /** Squares being worked out in the background for the server thread, and the most at a time. */
    private static final java.util.concurrent.atomic.AtomicInteger AHEAD = new java.util.concurrent.atomic.AtomicInteger();
    private static final int MOST_AHEAD = 4;
    private static final java.util.concurrent.atomic.LongAdder NOT_WAITED = new java.util.concurrent.atomic.LongAdder();

    /** Runs {@code work} on this thread allowed to wait for squares. */
    public static void mayWait(Runnable work) {
        boolean was = MAY_WAIT.get();
        MAY_WAIT.set(Boolean.TRUE);
        try {
            work.run();
        } finally {
            MAY_WAIT.set(was);
        }
    }

    /** Lets the server thread wait for squares for the rest of this tick: a command of the mod's is running. */
    public static void mayWaitThisTick(net.minecraft.server.MinecraftServer server) {
        waitTick = server.getTickCount();
    }

    private static boolean mustNotWait() {
        net.minecraft.server.MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null || !server.isSameThread() || MAY_WAIT.get()) return false;
        return server.getTickCount() != waitTick;
    }

    /** Works a square out in the background, if not too many are being already. */
    /**
     * Whether the river squares round a column (its own and the eight about it) are worked out; those that are not are
     * begun in the background. For work on the server thread that may wait for squares (a chunk's surface pass):
     * held until this is true it finds them made, instead of waiting there while another thread makes one (a 7.7 s
     * stall in a film take, round 291). True where there is no river network.
     */
    public static boolean squaresReady(int x, int z) {
        if (lattice == null) return true;
        int bx = Math.floorDiv(x, BLOCK), bz = Math.floorDiv(z, BLOCK);
        boolean all = true;
        for (int i = -1; i <= 1; i++) {
            for (int k = -1; k <= 1; k++) {
                long key = ColumnCache.key(bx + i, bz + k);
                if (INDEX.get(key) != null) continue;
                all = false;
                ahead(bx + i, bz + k, key);
            }
        }
        return all;
    }

    private static void ahead(int bx, int bz, long key) {
        if (BUILDING.containsKey(key)) return;
        if (AHEAD.incrementAndGet() > MOST_AHEAD) {
            AHEAD.decrementAndGet();
            return;
        }
        CompletableFuture.runAsync(() -> {
            try {
                block(bx, bz);
            } finally {
                AHEAD.decrementAndGet();
            }
        }, net.minecraft.Util.backgroundExecutor());
    }

    /**
     * How far a column is from the water of a lake, or of a river wider than {@code narrow}, in blocks; a weighted reading
     * at a column near both would have the wide river's width come out as the stream's. Off the server thread: it waits
     * for the squares it needs.
     */
    public static double offWater(int x, int z, double narrow) {
        if (lattice == null) return Double.MAX_VALUE;
        At here = at(x, z);
        if (here.lake() && here.distance() == 0.0) return 0.0;
        double reach = reach(), best = Double.MAX_VALUE;
        for (int bx = Math.floorDiv(x - (int) reach, BLOCK); bx <= Math.floorDiv(x + (int) reach, BLOCK); bx++) {
            for (int bz = Math.floorDiv(z - (int) reach, BLOCK); bz <= Math.floorDiv(z + (int) reach, BLOCK); bz++) {
                for (Point p : block(bx, bz).points()) {
                    if (p.sunk() || !p.lake() && p.halfWidth <= narrow) continue;
                    double ax = p.ex - p.x, az = p.ez - p.z, len2 = ax * ax + az * az;
                    double t = len2 < 1e-9 ? 0.0 : Math.max(0.0, Math.min(1.0, ((x - p.x) * ax + (z - p.z) * az) / len2));
                    double dx = p.x + ax * t - x, dz = p.z + az * t - z;
                    best = Math.min(best, Math.max(0.0, Math.sqrt(dx * dx + dz * dz) - p.halfWidth));
                }
            }
        }
        return best;
    }

    /**
     * CREEK_MOUTHS: the lowest the top of a lake's floor may stand where a creek runs over it ({@link At#shelf}): the
     * shore's own {@code shelf}, but never over the top block of the creek's bed {@code bed} (infinite for none).
     */
    static double creekShelf(double shelf, double bed) {
        return bed < Double.POSITIVE_INFINITY && !Double.isNaN(shelf) ? Math.min(shelf, Math.round(bed) - 1.0) : shelf;
    }

    private static At look(int x, int z) {
        if (lattice == null) return NOTHING;
        // A lake is its hollow: a column under a drawn lake's water is the lake's, whatever channel is near.
        RiverPieces.LakeMask lake = null;
        double lakeDepth = 0;
        for (RiverPieces.LakeMask m : block(Math.floorDiv(x, BLOCK), Math.floorDiv(z, BLOCK)).lakes()) {
            double d = m.depthAt(x, z);
            if (d > 0 && (lake == null || m.water < lake.water)) {
                lake = m;
                lakeDepth = d;
            }
        }
        if (lake != null) {
            // A river that runs on into the lake carries its channel, and the pool at the foot of its fall, into the
            // lake's floor: the lake's bed here is the lower of its own and that of any length whose bed it is on.
            double lakeWater = lake.waterAt(x, z);
            double lakeBed = Math.min(lake.bed, lakeWater - lakeDepth);
            boolean ridden = false;
            // CREEK_MOUTHS: a creek only wets the shelf: the lake's floor keeps the shore's shelf under it, but where the
            // creek's own shallow bed lies deeper, so its bed runs out into the lake and no trench is dug along its way.
            double creekBed = Double.POSITIVE_INFINITY;
            double shore = shelves ? Math.max(0.5, lake.shoreAt(x, z)) : 0.5;
            RiverPieces laid = wideMouths ? pieces : null;
            int span = (int) Math.ceil(RiverPieces.HALF_GROWN * RiverPieces.POOL_WIDE * horizontal + RiverPieces.STEP * horizontal);
            for (int bx = Math.floorDiv(x - span, BLOCK); bx <= Math.floorDiv(x + span, BLOCK); bx++)
            for (int bz = Math.floorDiv(z - span, BLOCK); bz <= Math.floorDiv(z + span, BLOCK); bz++)
            for (Point p : block(bx, bz).points()) {
                if (p.lake()) continue;
                double ax = p.ex - p.x, az = p.ez - p.z, len2 = ax * ax + az * az;
                double t = len2 < 1e-9 ? 0.0 : Math.max(0.0, Math.min(1.0, ((x - p.x) * ax + (z - p.z) * az) / len2));
                double dx = p.x + ax * t - x, dz = p.z + az * t - z;
                if (dx * dx + dz * dz > p.halfWidth * p.halfWidth) continue;
                double bed = p.bed + (p.bedEnd - p.bed) * t;
                if (creekMouths && p.water - p.bed <= RiverPieces.CREEK_DEEP + 0.05) {
                    creekBed = Math.min(creekBed, bed);
                    continue;
                }
                // WIDE_MOUTHS: a wider river's bed runs in as deep as it is at the shore, and comes up from there to the
                // lake's floor; it dug its whole depth, and its pool's, as far as its course went on under the lake.
                // MEETING_BEDS: and so does a river's that runs out of the lake, or on through it; it was dug through the
                // lake's floor as a trench with upright sides. Only the pool at a fall's foot, and a length that runs at
                // another level than the lake, a raised part's fall, keep their own.
                if (laid != null && (laid.comesInto(p.node, lake) || meetingBeds && p.under != RiverPieces.FALL_FOOT
                        && Math.abs(p.water + (p.waterEnd - p.water) * t - lakeWater) <= MeetingBeds.LEVEL)) {
                    // LEVEL_MOUTHS: from the river's own water where it stands in the lake's top block a part of a block lower or
                    // higher: told from the lake's, the two beds were as deep and lay a part of a block apart, a step at the shore.
                    double own = p.water + (p.waterEnd - p.water) * t;
                    double from = meetingBeds && Math.floor(own) == Math.floor(lakeWater) ? own : lakeWater;
                    double d = RiverPieces.mouthDepth(from - bed, Math.sqrt(dx * dx + dz * dz) / p.halfWidth, shore);
                    if (d > 1.0) {
                        creekBed = Math.min(creekBed, from - d);
                        lakeBed = Math.min(lakeBed, from - d);
                    }
                    continue;
                }
                lakeBed = Math.min(lakeBed, bed);
                ridden = true;
            }
            // The shore's shelf (LAKE_SHELVES), but for a river's own channel and pool, which keep their depth.
            double shelf = shelves && !ridden
                    ? lakeTop(lakeWater) - LakeShelf.depth(shore) : Double.NaN;
            if (levelBeds) {
                lakeBed = BedProfile.settled(lakeBed);
                creekBed = BedProfile.settled(creekBed);
            }
            shelf = creekShelf(shelf, creekBed);
            return new At(0.0, lake.grid, lakeWater, lakeBed, 1.0e4, true, 0, 0, 0, false, Double.NaN, BedProfile.PLAIN, 0f, 0f,
                    shelf, null, lake.grid, 0f, 0f,
                    meetingBeds && !ridden && creekBed < lakeWater - 1.0 ? creekBed : Double.NaN);
        }
        // A bend the river has left (OXBOWS) is a small lake of its own, its floor the one laid for it.
        Oxbow left = oxbowAt(x, z);
        if (left != null) {
            double bed = levelBeds ? BedProfile.settled(left.floor(x, z)) : left.floor(x, z);
            if (!Double.isNaN(bed)) {
                return new At(0.0, 2.0, left.water + 0.5, bed, 1.0e4, true, 0, 0, 0, false, bed, BED_SILT, 0f, 0f,
                        Math.floor(bed), null, 2.0);
            }
        }
        // RIVER_REACHES: the lengths near, listed as the lengths are read (Near93); given back however the reading ends.
        Near93 near93 = reaches ? Near93.take() : null;
        try {
            return lookRiver(x, z, near93);
        } finally {
            if (near93 != null) near93.release();
        }
    }

    /**
     * What a column off every drawn lake knows about the nearest channel ({@link #look}); {@code near93} lists the lengths
     * near it as they are read, in a world made since RIVER_REACHES, and is null in every world made before.
     */
    private static At lookRiver(int x, int z, Near93 near93) {
        double reach = reach();
        double reach2 = reach * reach;
        double bestD2 = reach2;
        boolean bestLake = false, bestSunk = false;
        double far = reach + RiverPieces.STEP * horizontal + 1.0, far2 = far * far;
        // The surface, the bed and the width are a weighted mean of every length within reach rather than a copy of
        // the nearest one. Weight falls as the fourth power of the distance, so along a lone river the nearest length
        // is all that counts; where two meet, the two blend across the junction instead of swapping there.
        double weight = 0, half = 0, water = 0, bed = 0, head = 0, cut = 0, fx = 0, fz = 0;
        // WIDE_JOINS: how far past the nearest edge of any length's own width this column stands (negative inside).
        double excess = Double.MAX_VALUE;
        // RIVER_JOINS: how far past the nearest edge of any open water this column stands -- no lake's disc, no river gone
        // underground -- and that length's half width: the same whichever river is nearest.
        double open = Double.MAX_VALUE, openHalf = 0;
        double nearestWater = Double.NaN;
        boolean found = false;
        // RIVER_FALLS: whether a piece either side of a river fall's lip lies within FALL_SHARP past its own edge.
        boolean falls = sharpFalls, fallNear = false;
        double fallReach = FALL_SHARP * horizontal;
        // RIVER_FALLS: what the pieces below a fall's lip (FALL_FOOT) add to the means, and how far past the nearest edge
        // of every other length the column stands: a column at the upper water leaves the pool out of its width, bed and
        // cut. Taken into the pool's width, the upper water stood out over the pool's low wall beside the lip.
        double footWeight = 0, footHalf = 0, footWater = 0, footBed = 0, footHead = 0, footCut = 0;
        double excessUp = Double.MAX_VALUE;
        // BED_PROFILES: the nearest length, how far along it, and which side of it the column stands; the squares read.
        Point bestP = null;
        double bestT = 0, bestSide = 0;
        boolean bestEnd = false;
        Square s00 = null, s01 = null, s10 = null, s11 = null;
        // RIVER_BANKS: the highest water of any length or pond's disc within BankProfile.GUARD past its own edge, read a
        // little ahead along a sloping length (BankProfile.guardWater).
        boolean banks = banked;
        // LOOSE_RIVERS: a river runs up to twice as wide as it was laid, so another one is looked for further off.
        double apartLook = (looseBeds ? RiverBed.APART_LOOK : ReachWidth.APART_LOOK) * horizontal;
        double guardReach = BankProfile.GUARD * horizontal, guardWater = Double.NEGATIVE_INFINITY;
        // RIVER_REACHES: the river's middle beside the column, the weighted mean of every length's nearest point but a
        // lake's disc's (the same on both banks, moving smoothly along the river, and never keyed on fromHead, which
        // starts again at every join), and the weight on the river's own course.
        double footW = 0, footX = 0, footZ = 0, chanW = 0;
        int bx0 = Math.floorDiv(x - (int) reach, BLOCK), bx1 = Math.floorDiv(x + (int) reach, BLOCK);
        int bz0 = Math.floorDiv(z - (int) reach, BLOCK), bz1 = Math.floorDiv(z + (int) reach, BLOCK);
        for (int bx = bx0; bx <= bx1; bx++) {
            for (int bz = bz0; bz <= bz1; bz++) {
                Square sq = block(bx, bz);
                if (bx == bx0) {
                    if (bz == bz0) s00 = sq;
                    else s01 = sq;
                } else if (bz == bz0) s10 = sq;
                else s11 = sq;
                Point[] pts = sq.points();
                int[] near = sq.near(bx, bz, x, z, reach, far, true);
                int count = near == null ? pts.length : near.length;
                for (int r = 0; r < count; r++) {
                    Point p = pts[near == null ? r : near[r]];
                    double sx = p.x - x, sz = p.z - z;
                    if (sx * sx + sz * sz > far2) continue;
                    double ax = p.ex - p.x, az = p.ez - p.z;
                    double len2 = ax * ax + az * az;
                    double t = len2 < 1e-9 ? 0.0
                            : Math.max(0.0, Math.min(1.0, ((x - p.x) * ax + (z - p.z) * az) / len2));
                    double dx = p.x + ax * t - x, dz = p.z + az * t - z;
                    double d2 = dx * dx + dz * dz;
                    if (d2 >= reach2) continue;
                    double dist = Math.sqrt(d2), over = dist - p.halfWidth;
                    // The length's own length, worked out once for the guard, the head and the way the water runs.
                    double len = Math.sqrt(len2);
                    if (!p.lake()) excess = Math.min(excess, over);
                    if (falls && p.under < 0 && over <= fallReach) fallNear = true;
                    if (falls && !p.lake() && p.under != RiverPieces.FALL_FOOT) excessUp = Math.min(excessUp, over);
                    if (joinBanks && !p.lake() && !p.sunk() && over < open) {
                        open = over;
                        openHalf = p.halfWidth;
                    }
                    if (banks && !p.sunk() && over <= guardReach) {
                        double gw = BankProfile.guardWater(p.water, p.waterEnd, t, len);
                        if (near93 == null) guardWater = Math.max(guardWater, gw);
                        else near93.guard(p, gw, dist, (p.water + (p.waterEnd - p.water) * t) - (p.bed + (p.bedEnd - p.bed) * t));
                    }
                    if (near93 != null && over <= apartLook) near93.near(p, dist, p.fromHead + len * t);
                    if (d2 < bestD2) {
                        bestD2 = d2;
                        bestLake = p.lake();
                        bestSunk = p.sunk();
                        nearestWater = p.water + (p.waterEnd - p.water) * t;
                        bestP = p;
                        bestT = t;
                        bestSide = az * dx - ax * dz;
                        // Past either end of its nearest length: in the wedge outside a vertex, the bend's outer side.
                        bestEnd = len2 >= 1e-9 && (t <= 0.0 || t >= 1.0);
                    }
                    found = true;
                    double w = 1.0 / ((d2 + 1.0) * (d2 + 1.0));
                    weight += w;
                    half += w * p.halfWidth;
                    water += w * (p.water + (p.waterEnd - p.water) * t);
                    bed += w * (p.bed + (p.bedEnd - p.bed) * t);
                    head += w * (p.fromHead + len * t);
                    cut += w * (p.cut + (p.cutEnd - p.cut) * t);
                    if (falls && p.under == RiverPieces.FALL_FOOT) {
                        footWeight += w;
                        footHalf += w * p.halfWidth;
                        footWater += w * (p.water + (p.waterEnd - p.water) * t);
                        footBed += w * (p.bed + (p.bedEnd - p.bed) * t);
                        footHead += w * (p.fromHead + len * t);
                        footCut += w * (p.cut + (p.cutEnd - p.cut) * t);
                    }
                    if (near93 != null && !p.lake()) {
                        footW += w;
                        footX += w * (p.x + ax * t);
                        footZ += w * (p.z + az * t);
                        if (p.channel()) chanW += w;
                    }
                    // Which way the water runs: the lengths' own directions, a lake's discs having none.
                    double l = len;
                    if (l > 1e-6 && !p.lake()) {
                        fx += w * ax / l;
                        fz += w * az / l;
                    }
                }
            }
        }
        if (!found) return NOTHING;
        // The weight the direction is taken over: every length's, the pool's too.
        double dirWeight = weight;
        double w = water / weight, b = bed / weight;
        // Where the world lays the water out by design (Yellowstone's canyon), the water is the design's, sharp at a
        // fall's lip: the mean of the lengths within reach drew each fall out over some twenty blocks either side, a
        // slope of water in steps. The bed and the banks go up or down with it, as deep under it as they were.
        DrainageLattice.Ground g = ground;
        boolean designedHere = false;
        if (!bestLake && g != null) {
            double designed = g.designedWater(x, z);
            if (!Double.isNaN(designed) && !Double.isNaN(nearestWater)) {
                designedHere = true;
                // Never over what the nearest length was laid at: where its banks held it lower, it stays there.
                double sharp = Math.min(designed, nearestWater);
                b += sharp - w;
                w = sharp;
            }
        }
        // RIVER_FALLS: next to a river fall's lip the water is the nearest length's, as at a designed fall: blended, the
        // fall was drawn out into a slope of one-block steps either side of the lip. The lengths meeting there share their
        // end water, so the nearest length's water jumps only at the lip. The bed and the banks are shaped as anywhere.
        if (fallNear && !bestLake && !designedHere && !Double.isNaN(nearestWater)) {
            // A column whose nearest length stands over a fall's pool -- the piece above the lip, or the river above it
            // -- is the upper water's: the pool is left out of its width, bed and cut, so its channel ends at the upper
            // piece's own edge and its bed is the rock lip's, not a mean with the pool's dug floor.
            if (FallPlan.leavesFootOut(bestP.under == RiverPieces.FALL_FOOT, footWeight, footWater, weight,
                    nearestWater)) {
                weight -= footWeight;
                half -= footHalf;
                water -= footWater;
                bed -= footBed;
                head -= footHead;
                cut -= footCut;
                // The pool's pieces are channel lengths: out of the course's share as they are out of the weight.
                if (near93 != null) chanW = Math.max(0.0, chanW - footWeight);
                excess = excessUp;
                w = water / weight;
                b = bed / weight;
            }
            b += nearestWater - w;
            w = nearestWater;
        }
        double hw = half / weight;
        // A column inside a length's own width is in the channel, and past it the bank rises from that edge: at a
        // junction the narrow river's last length no longer takes the wide one's width down to a waist (WIDE_JOINS).
        // The width is made so the distance past it is never more than past the nearest length's own edge, which
        // changes smoothly: no step in the bank where one length's width takes over from another.
        if (excess < Double.MAX_VALUE && !bestLake && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.WIDE_JOINS)) {
            hw = Math.max(hw, Math.sqrt(bestD2) - Math.max(0.0, excess));
        }
        // RIVER_REACHES: the width wanders along the river (ReachWidth), after the joins' width so a narrowing is not
        // undone by it; it fades out at the sea, toward a join, a lake's way or a pond, near another river, beside a
        // drawn lake (never at all on the rim floorAt keeps against a higher one), over a crack's fall and toward water
        // laid out by design. The lengths keep their own widths, and the river its course. A rill never wanders, so
        // nothing of this is worked out for one.
        double trend = hw;
        // BED_EASE: the share left toward water laid out by design (designEaseAt), worked out once a column, when first
        // asked for: by the wander, the shaped bed and the bank alike.
        double ease = Double.NaN;
        // LOOSE_RIVERS: the channel beside the column as its river's line was given it, and how much of it is laid here.
        RiverBed.Bed loose = bestP == null || bestP.shape == null ? null : bestP.shape.at(bestT);
        double laid = 0;
        if (near93 != null && ReachWidth.wanders(trend, horizontal) && !bestLake && !bestSunk && !designedHere
                && bestP != null && footW > 0 && !com.jeladastudios.ftsgeology.worldgen.terrain.RiverSystem.trunksOnly()) {
            double fade = (loose != null ? RiverBed.seaFade(w - SEA)
                    : BedProfile.smooth((w - SEA - Math.max(BedProfile.SEA_CLEAR, MOUTH_SPAN * horizontal + 2.0))
                    / (BedProfile.SEA_OVER * horizontal)))
                    * ReachWidth.channelFade(chanW / weight)
                    * (loose == null ? ReachWidth.apartFade(near93.apart(bestP, 0, horizontal), horizontal)
                    : RiverBed.apartFade(near93.apart(bestP, bestP.fromHead
                            + Math.hypot(bestP.ex - bestP.x, bestP.ez - bestP.z) * bestT, horizontal), trend, horizontal));
            if (fade > 0) fade *= ReachWidth.apartFade(lakeApart(x, z, w), horizontal);
            if (fade > 0) fade *= com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.bankClear(x, z, trend);
            if (fade > 0) fade *= (ease = designEaseAt(g, x, z, bestP));
            if (fade > 0 && loose != null) {
                laid = fade;
                hw = Math.min(ReachWidth.HALF_MOST * horizontal, RiverBed.half(trend, loose.wide(), fade, x, z));
            } else if (fade > 0) hw = ReachWidth.half(trend, footX / footW, footZ / footW, x, z, fade, horizontal);
        }
        // RIVER_REACHES: the highest water to hold the bank up for, the river's own lengths end to end with the nearest
        // counting only near their own water (BankProfile.linkedSkip).
        if (near93 != null) guardWater = near93.guardWater(bestP, hw, horizontal, x, z);
        // RIVER_JOINS: the shared bank's guard counts every candidate, whichever river is nearest (BankProfile.joinGuard).
        double joinGuard = joinBanks && near93 != null ? near93.guardAll() : guardWater;
        // BED_PROFILES: under the water the bed is shaped across (BedProfile), where the flat floor held water; never
        // under a lake, a river gone underground or a channel laid out by design (Yellowstone's).
        double shaped = Double.NaN;
        byte kind = BedProfile.PLAIN;
        float acrossF = 0f, bendF = 0f;
        if (profiled && !bestLake && !bestSunk && !designedHere && bestP != null) {
            double bax = bestP.ex - bestP.x, baz = bestP.ez - bestP.z, blen = Math.sqrt(bax * bax + baz * baz);
            double d = Math.sqrt(bestD2), mean = w - b, flat = b + RiverPieces.WALL * Math.max(0.0, d - hw);
            int top = (int) Math.floor(w);
            // LEVEL_BEDS: a low river, whose bed used to be flat, has a bed of its own, short of the sea's shore: by
            // {@code upper} (0 to 1) the one goes over into the other as the river comes down to the sea's level.
            double upper = BedProfile.smooth((w - SEA - BedProfile.SEA_CLEAR) / BedProfile.SEA_OVER);
            boolean low = levelBeds && loose != null && upper < 1.0;
            double amp = low ? Math.max(upper, loose.inland()) : upper;
            if (blen > 1e-6 && flat <= top - 0.5 && mean > BedProfile.LEAST_DEPTH && amp > 0) {
                double wet = hw + mean / RiverPieces.WALL;
                double[] tn = TURN.get();
                neighbours(bestP, s00, s01, s10, s11, bx0, bz0, x, z, far, wet, tn);
                // The bend at each end of the length: its turn there over the mean of the two lengths meeting there, so
                // the two lengths agree at the vertex; between, from one to the other.
                double lo = RiverPieces.STEP * horizontal * 0.5, bl = Math.max(blen, lo);
                double kUp = tn[0] / ((Math.max(tn[5], lo) + bl) * 0.5), kDown = tn[1] / ((bl + Math.max(tn[6], lo)) * 0.5);
                double bs = BedProfile.bend(loose != null ? loose.bend() : (kUp + (kDown - kUp) * bestT), 1.0, wet);
                double clear = BedProfile.smooth((tn[2] - BedProfile.APART) / Math.max(BedProfile.APART_OVER, wet));
                // The bed an upper river has here, for a low one: its bend, and how much of it there is.
                double bs0 = bs, amp0 = upper * clear;
                if (low) {
                    bs += (BedProfile.swung(BedProfile.lowBend(loose.slow(), wet), loose.swing()) - bs) * (1.0 - upper);
                    // Beside another river, a join or a lake as the rivers' own bars and widths ease off there, which
                    // goes over smoothly along the river.
                    double c = near93 == null ? clear : BedProfile.smooth((tn[7] - BedProfile.APART) / Math.max(BedProfile.APART_OVER, wet))
                            * ReachWidth.channelFade(chanW / weight)
                            * RiverBed.apartFade(near93.apart(bestP, bestP.fromHead + blen * bestT, horizontal, true), trend, horizontal);
                    clear = c + (clear - c) * upper;
                }
                amp *= clear;
                // BED_EASE: toward water laid out by design (Yellowstone's canyon), whose bed is left flat, the shaping
                // eases off along the river, or the two beds met in a step across the channel where the design began.
                if (designEase && amp > 0 && g != null) {
                    if (Double.isNaN(ease)) ease = designEaseAt(g, x, z, bestP);
                    amp *= ease;
                    amp0 *= ease;
                }
                if (amp > 0) {
                    // The inner bank is the side the river turns toward: there v runs negative.
                    double v = Math.min(1.0, (!bestEnd && bs * bestSide > 0 ? -d : d) / wet);
                    double steep = BedProfile.smooth((tn[3] + (tn[4] - tn[3]) * bestT - BedProfile.STEEP_FROM)
                            / BedProfile.STEEP_OVER);
                    double c = Math.abs(bs);
                    // RIVER_REACHES: a narrowed stretch is a pool, deeper; a widened one a riffle, shallower.
                    double f = BedProfile.floor(w, top, flat, near93 != null ? ReachWidth.depth(mean, trend, hw) : mean,
                            v, wet, c, steep, amp,
                            com.jeladastudios.ftsgeology.util.ValueNoise.noise(x + 7919, z - 3301, BedProfile.ROUGH_SCALE * horizontal),
                            shallowBeds);
                    double along = low ? BedProfile.along(loose.pool(), c) : 1.0, before = f;
                    if (low) {
                        // The rivers' bars, islets and stones are laid on the upper river's bed and stand as high as on it.
                        double v0 = Math.min(1.0, (!bestEnd && bs0 * bestSide > 0 ? -d : d) / wet);
                        before = BedProfile.floor(w, top, flat, near93 != null ? ReachWidth.depth(mean, trend, hw) : mean,
                                v0, wet, Math.abs(bs0), steep, amp0,
                                com.jeladastudios.ftsgeology.util.ValueNoise.noise(x + 7919, z - 3301, BedProfile.ROUGH_SCALE * horizontal),
                                shallowBeds);
                        double under = BedProfile.lowFloor(w, top, flat, mean, along, v, wet, c, amp, w < SEA + 1,
                                com.jeladastudios.ftsgeology.util.ValueNoise.noise(x + 7919, z - 3301, BedProfile.ROUGH_LOW_SCALE * horizontal),
                                com.jeladastudios.ftsgeology.util.ValueNoise.noise(x - 2711, z + 6143, BedProfile.RAGGED_SCALE));
                        f = under + (before - under) * upper;
                    }
                    if (Double.isFinite(f)) {
                        shaped = f;
                        kind = amp < 0.5 ? BedProfile.PLAIN : low && upper < 0.5 ? BedProfile.lowKind(v, c, along, w - f, mean)
                                : BedProfile.kind(v, c, steep, w - f, mean);
                        acrossF = (float) v;
                        bendF = (float) (c * amp);
                        if (loose != null && laid > 0 && d < wet && upper > 0) {
                            double across = (bestSide > 0 ? d : -d) / wet;
                            RiverBed.Laid on = RiverBed.lay(openSeed, x, z, loose, laid, across, w, top, before, mean, wet, hw, kind);
                            if (on != null) {
                                shaped = low ? BedProfile.onLow(f, before, on.y(), top) : on.y();
                                kind = on.kind();
                            }
                        }
                    }
                }
            }
        }
        // MEETING_BEDS: toward a lake the bed goes over into the one its mouth has, and everywhere it slopes up to the
        // water's edge. The sea's mouths, a fall's lip and pool and water laid out by design keep theirs.
        if (meetingBeds && !bestLake && !bestSunk && !designedHere && !fallNear && bestP != null) {
            shaped = meeting(x, z, w, b, hw, bestSide > 0 ? Math.sqrt(bestD2) : -Math.sqrt(bestD2), excess, bestP.halfWidth, shaped, loose, laid);
        }
        // LOOSE_RIVERS: the last columns between a dry bar and the bank behind it are the bar's, and as high: the channel's
        // wall, still under the bar's top there, was left as a row of holes along its back.
        if (loose != null && laid > 0 && Double.isNaN(shaped)) {
            double d = Math.sqrt(bestD2), wet = hw + (w - b) / RiverPieces.WALL, side = bestSide > 0 ? 1.0 : -1.0;
            if (RiverBed.behindBar(loose, laid, side * d / wet, wet)) {
                kind = BedProfile.BAR;
                if (profiled && !bestLake && !bestSunk && !designedHere && d < wet && w > SEA + BedProfile.SEA_CLEAR) {
                    double wall = b + RiverPieces.WALL * Math.max(0.0, d - hw), top = Math.floor(w);
                    double bar = RiverBed.pointBar(1.0, laid * loose.bar(), top + 0.5, b);
                    if (wall > top - 0.5 && bar > wall) shaped = bar;
                }
            }
        }
        // RIVER_BANKS: past the water's edge the dry ground lies back to the valley floor (BankProfile). Never by a lake, a
        // river gone underground, water laid out by design, in a gorge, or in a world whose streams are Streams Reflowing's.
        BankProfile.Bank bank = null;
        if (banks && !bestLake && !bestSunk && !designedHere && bestP != null
                && BankProfile.cutFade(cut / weight, horizontal) > 0
                && !com.jeladastudios.ftsgeology.worldgen.terrain.RiverSystem.trunksOnly()) {
            boolean vary = near93 != null && footW > 0;
            bank = bank(x, z, w, b, hw, Math.sqrt(bestD2), Math.max(w, guardWater), cut / weight, reach, bestP, bestT,
                    bestSide, bestEnd, s00, s01, s10, s11, bx0, bz0, far, g, ease, trend, vary,
                    vary ? (int) Math.floor(footX / footW) : 0, vary ? (int) Math.floor(footZ / footW) : 0, open, openHalf,
                    Math.max(w, joinGuard));
        }
        if (levelBeds) {
            // The flat of the bed alone: moved by a hair, the channel's wall could leave its last wet column dry.
            if (Math.sqrt(bestD2) <= hw) b = BedProfile.settled(b);
            shaped = BedProfile.settled(shaped);
        }
        return new At(Math.sqrt(bestD2), hw, w, b, head / weight, bestLake,
                cut / weight, fx / dirWeight, fz / dirWeight, bestSunk, shaped, kind, acrossF, bendF, Double.NaN, bank, trend,
                loose == null ? 0f : loose.gravel(), bestSide < 0 ? -1f : 1f);
    }

    /**
     * MEETING_BEDS: the floor of a river's column {@code off} blocks from the middle (below zero on its other side) of a channel {@code hw} either side, its
     * water at {@code w} over a bed laid at {@code b}, where it is {@code shaped} by the river's own profile (NaN for the
     * flat bed); {@code excess} blocks past the edge of the length it stands deepest in, {@code half} wide where it is the
     * nearest. The same answer back where the column holds no water, and on the sea's shore.
     */
    private static double meeting(int x, int z, double w, double b, double hw, double off, double excess, double half,
                                  double shaped, RiverBed.Bed loose, double laid) {
        double d = Math.abs(off);
        double mean = w - b, flat = b + RiverPieces.WALL * Math.max(0.0, d - hw), y = Double.isNaN(shaped) ? flat : shaped;
        int top = (int) Math.floor(w);
        if (flat > top - 0.5 || y > top - 0.5 || mean <= BedProfile.LEAST_DEPTH) return shaped;
        double upper = BedProfile.smooth((w - SEA - BedProfile.SEA_CLEAR) / BedProfile.SEA_OVER);
        double amp = Math.max(upper, loose == null ? 0.0 : loose.inland());
        if (!(amp > 0)) return shaped;
        double wall = (top - 0.5 - b) / RiverPieces.WALL, wet = hw + wall;
        // A channel whose width wanders is narrower or wider than its lengths were laid; another one's edge is moved as far.
        double in = MeetingBeds.in(hw - d, Math.min(0.0, hw - half) - excess, wall);
        double way = Double.MAX_VALUE;
        if (loose != null && laid > 0 && upper > 0) {
            // A bar standing out of the water is the river's edge on that side. A river as low as the sea's has none laid.
            double across = off / (hw + mean / RiverPieces.WALL);
            in = Math.min(in, RiverBed.fromBar(loose, laid, across, hw + mean / RiverPieces.WALL, top, b, mean));
            way = RiverBed.offWay(loose, across, hw + mean / RiverPieces.WALL);
        }
        double depth = MeetingBeds.depth(w - y, mean, in, Math.max(wet, 1.0), lakeShare(x, z, w), way);
        double f = Math.min(y + (w - depth - y) * amp, top - 0.5);
        return f == y ? shaped : f;
    }

    /** MEETING_BEDS: how much of a river's bed is its mouth's here, by the nearest shore of a lake its water meets. */
    private static double lakeShare(int x, int z, double water) {
        double near = MeetingBeds.REACH;
        int bx = Math.floorDiv(x, BLOCK), bz = Math.floorDiv(z, BLOCK), far = (int) MeetingBeds.REACH;
        for (int i = -1; i <= 1; i++) {
            if (i != 0 && Math.floorDiv(x + i * far, BLOCK) == bx) continue;
            for (int k = -1; k <= 1; k++) {
                if (k != 0 && Math.floorDiv(z + k * far, BLOCK) == bz) continue;
                for (RiverPieces.LakeMask m : block(bx + i, bz + k).lakes()) {
                    if (water < m.water - MeetingBeds.LEVEL || water > m.highest() + MeetingBeds.LEVEL) continue;
                    double out = m.shoreOut(x, z);
                    if (out < near && Math.abs(m.levelNear(x, z, out) - water) <= MeetingBeds.LEVEL) near = out;
                }
            }
        }
        return near >= MeetingBeds.REACH ? 0.0 : MeetingBeds.share(Math.max(0.0, near));
    }

    /**
     * BED_EASE: the share of the shaping, or of the bank, left at a column toward water laid out by design (Yellowstone's
     * canyon): looked for along the nearest length {@code best} either way, in steps; 1 where there is none near.
     */
    private static double designEaseAt(DrainageLattice.Ground g, int x, int z, Point best) {
        double bax = best.ex - best.x, baz = best.ez - best.z, blen = Math.sqrt(bax * bax + baz * baz);
        if (g == null || blen <= 1e-6 || !g.designNear(x, z, BedProfile.DESIGN_STEPS * BedProfile.DESIGN_STEP)) return 1.0;
        double ux = bax / blen, uz = baz / blen;
        for (int k = 1; k <= BedProfile.DESIGN_STEPS; k++) {
            double r = k * BedProfile.DESIGN_STEP;
            if (Double.isNaN(g.designedWater(x + ux * r, z + uz * r)) && Double.isNaN(g.designedWater(x - ux * r, z - uz * r))) continue;
            return BedProfile.designEase(k);
        }
        return 1.0;
    }

    /**
     * RIVER_REACHES: how far past the nearest drawn lake of the column's own square the column stands, for the wander
     * of a river's width at {@code water} ({@link ReachWidth#lakeApart}); MAX_VALUE for none near. A lake standing well
     * over the river is measured from the rim {@link #floorAt} keeps against it ({@link #besideHigherLake}), so the
     * width there is the network's, as it was; any other from its water less a grid step, as {@link #neighbours} reads it.
     */
    private static double lakeApart(int x, int z, double water) {
        double keep = LAKE_KEEP * horizontal, under = LAKE_UNDER * horizontal, look = ReachWidth.APART_LOOK * horizontal;
        double apart = Double.MAX_VALUE;
        for (RiverPieces.LakeMask m : block(Math.floorDiv(x, BLOCK), Math.floorDiv(z, BLOCK)).lakes()) {
            boolean higher = m.water - water > under;
            double far = ReachWidth.lakeEdge(m.grid, higher, keep) + look;
            double lx0 = (double) m.gi0 * m.grid, lz0 = (double) m.gk0 * m.grid;
            double lx1 = lx0 + (double) m.wi * m.grid, lz1 = lz0 + (double) m.wk * m.grid;
            double ox = Math.max(0, Math.max(lx0 - x, x - lx1)), oz = Math.max(0, Math.max(lz0 - z, z - lz1));
            if (ox * ox + oz * oz > (far + m.grid) * (far + m.grid)) continue;
            double dd = m.distanceToWater(x, z, far);
            if (dd != Double.MAX_VALUE) apart = Math.min(apart, ReachWidth.lakeApart(dd, m.grid, higher, keep));
        }
        return apart;
    }

    /**
     * Whether a listed length is the column's nearest one itself. A length by the edge of two index squares is listed in
     * both, and the two hold it as one object only where its node was worked out once: worked out by two threads at the
     * same time, or again after it left the cache, it is another object that says the same, and the river's own length was
     * taken for another river beside it. In worlds made since LOOSE_RIVERS it is known by where it runs; older worlds keep
     * the reading they were made with.
     */
    private static boolean own(Point p, Point best) {
        return p == best || looseBeds && p.node == best.node && p.kind == best.kind && p.under == best.under
                && p.x == best.x && p.z == best.z && p.ex == best.ex && p.ez == best.ez;
    }

    /**
     * RIVER_REACHES: the lengths within {@link ReachWidth#APART_LOOK} past their own edge of the column being read, and the
     * guard's candidates, listed in the reading {@link #look} already makes: no new query, no block read, nothing kept
     * past the reading. One pair a thread, and a fresh one where a reading starts inside another on the same thread.
     */
    private static final class Near93 {
        private static final ThreadLocal<Near93[]> POOL = ThreadLocal.withInitial(() -> new Near93[]{new Near93(), new Near93()});
        private boolean busy;
        private Point[] np = new Point[32];
        private double[] nd = new double[32], nh = new double[32];
        private int nears;
        private Point[] gp = new Point[32];
        private double[] gw = new double[32], gd = new double[32], gdepth = new double[32];
        private int guards;

        static Near93 take() {
            for (Near93 n : POOL.get()) {
                if (n.busy) continue;
                n.busy = true;
                n.nears = 0;
                n.guards = 0;
                return n;
            }
            Near93 n = new Near93();
            n.busy = true;
            return n;
        }

        void release() {
            busy = false;
        }

        /** A length {@code dist} from the column's middle, past its edge by no more than APART_LOOK, {@code head} blocks along its river. */
        void near(Point p, double dist, double head) {
            if (nears == np.length) {
                np = java.util.Arrays.copyOf(np, nears * 2);
                nd = java.util.Arrays.copyOf(nd, nears * 2);
                nh = java.util.Arrays.copyOf(nh, nears * 2);
            }
            np[nears] = p;
            nh[nears] = head;
            nd[nears++] = dist;
        }

        /** A guard candidate: its water as the guard reads it, its distance and its depth at the column's place on it. */
        void guard(Point p, double water, double dist, double depth) {
            if (guards == gp.length) {
                gp = java.util.Arrays.copyOf(gp, guards * 2);
                gw = java.util.Arrays.copyOf(gw, guards * 2);
                gd = java.util.Arrays.copyOf(gd, guards * 2);
                gdepth = java.util.Arrays.copyOf(gdepth, guards * 2);
            }
            gp[guards] = p;
            gw[guards] = water;
            gd[guards] = dist;
            gdepth[guards++] = depth;
        }

        /**
         * How far past its edge the nearest listed length is that is not of the same river as {@code best} (as the shaped
         * bed tells them apart, {@link #neighbours}): another river, a join, a lake's disc; MAX_VALUE for none. A bent river
         * (LOOSE_RIVERS) come round beside itself counts too ({@link RiverBed#runsOn}), the column {@code head} blocks along it.
         */
        double apart(Point best, double head, double h) {
            return apart(best, head, h, false);
        }

        /**
         * As {@link #apart(Point, double, double)}; with {@code onward} (LEVEL_BEDS) the lengths a river is brought into
         * another along count as the river itself further on. Only the length next to them was let off, so a bed that had
         * eased off toward them came back in a step right before them.
         */
        double apart(Point best, double head, double h, boolean onward) {
            double apart = Double.MAX_VALUE;
            for (int i = 0; i < nears; i++) {
                Point p = np[i];
                if (own(p, best)) continue;
                if (onward && (p.kind == RiverPieces.JOIN) != (best.kind == RiverPieces.JOIN) && Math.abs(p.halfWidth - best.halfWidth) < 0.5
                        && Math.abs(p.fromHead - best.fromHead) < 4.0 * RiverPieces.STEP * h) continue;
                double off = nd[i] - p.halfWidth;
                if (same(p, best)) {
                    if (p.shape == null || best.shape == null) continue;
                    off += RiverBed.runsOn(Math.abs(nh[i] - head), best.halfWidth, h);
                }
                apart = Math.min(apart, off);
            }
            return apart;
        }

        /**
         * The highest water to hold the column's bank up for ({@link BankProfile#held}), the river {@code hw} either side
         * here: a length of the column's own river met end to end with its nearest length {@code best} counts only near
         * its own water ({@link BankProfile#linkedSkip}).
         */
        double guardWater(Point best, double hw, double h, int x, int z) {
            double g = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < guards; i++) {
                Point p = gp[i];
                // RIVER_LIPS: only a river fall's lip piece holds the bank far; a linked length of the river's own is let
                // go past its own water however steeply it falls.
                double fall = heldLips ? 0.0 : fallOf(p);
                if (best != null && !own(p, best) && BankProfile.linkedSkip(linked(p, best) || RiverBed.follows(p, best), same(p, best), p.kind, best.kind,
                        fall, gd[i] - hw - Math.max(0.0, gdepth[i]) / RiverPieces.WALL, h)
                        && !(sharpFalls && BankProfile.guardsFar(p.under == RiverPieces.FALL_TOP, fall))) continue;
                // RIVER_LIPS: another river's water on or past the middle of the column's own river reaches the bank only
                // through that river, whose own lip already holds it.
                if (heldLips && best != null && !own(p, best) && acrossOwn(best, p, gd[i], gdepth[i], x, z, h)) continue;
                g = Math.max(g, gw[i]);
            }
            return g;
        }

        /**
         * RIVER_LIPS: whether a guard candidate {@code p}, {@code dist} from the column and {@code depth} deep at its nearest
         * point, is another river's water lying across the column's own river {@code best} from it (BankProfile.shielded).
         * Its nearest point is worked out again here, as the column's reading found it, so the reading's loop stays small.
         */
        private static boolean acrossOwn(Point best, Point p, double dist, double depth, int x, int z, double h) {
            if (p.under == RiverPieces.FALL_TOP || same(p, best)) return false;
            double ax = p.ex - p.x, az = p.ez - p.z;
            double len2 = ax * ax + az * az;
            double t = len2 < 1e-9 ? 0.0 : Math.max(0.0, Math.min(1.0, ((x - p.x) * ax + (z - p.z) * az) / len2));
            return BankProfile.shielded(across(best, p.x + ax * t, p.z + az * t), across(best, x, z),
                    dist - p.halfWidth - BankProfile.wanderMost(p.halfWidth, h) - Math.max(0.0, depth) / RiverPieces.WALL, h);
        }

        /** Which side of a length's line a place lies: a cross product, its sign the side. */
        private static double across(Point best, double qx, double qz) {
            return (best.ex - best.x) * (qz - best.z) - (best.ez - best.z) * (qx - best.x);
        }

        /**
         * RIVER_JOINS: the highest water of every guard candidate, none let go: the guard of the bank both rivers share
         * ({@link BankProfile#joinGuard}), the same whichever river is nearest.
         */
        double guardAll() {
            return BankProfile.joinGuard(gw, guards);
        }

        private static boolean linked(Point p, Point best) {
            return joint(p.ex, p.ez) == joint(best.x, best.z) || joint(p.x, p.z) == joint(best.ex, best.ez);
        }

        /** The same river further on, as {@link #neighbours} reads it. */
        private static boolean same(Point p, Point best) {
            double ax = p.ex - p.x, az = p.ez - p.z, len = Math.sqrt(ax * ax + az * az);
            return !p.lake() && len > 1e-6
                    && Math.abs(p.halfWidth - best.halfWidth) <= BedProfile.KIN_WIDTH * Math.min(p.halfWidth, best.halfWidth) + 1.0
                    && (linked(p, best) || p.kind != RiverPieces.JOIN && best.kind != RiverPieces.JOIN);
        }

        /** A length's fall a block, as {@link #neighbours} reads it. */
        private static double fallOf(Point p) {
            double ax = p.ex - p.x, az = p.ez - p.z, len = Math.sqrt(ax * ax + az * az);
            return len < 1e-6 ? 0.0 : Math.max(0.0, p.water - p.waterEnd) / len;
        }
    }

    /**
     * RIVER_BANKS: the dry bank a column {@code d} from the middle of its river stands on, or null. The river's water is
     * {@code w} over a flat bed at {@code b}, {@code hw} either side of its middle, the highest water standing near the
     * column {@code guard}, and the gorge the trace allowed {@code cut}; the rest is what {@link #look} found of the
     * nearest length and the squares it read. With {@code vary} (RIVER_REACHES) the lip and the width wander along the
     * river, read at its middle beside the column ({@code fx}, {@code fz}), each bank on its own. {@code ease} is the
     * column's {@link #designEaseAt} where {@link #look} has worked it out already, NaN where not; {@code trend} the
     * river's half width as the network laid it, the same as {@code hw} but where RIVER_REACHES varied it.
     *
     * <p>RIVER_JOINS: the column stands {@code open} blocks past the nearest edge of any open water, a length
     * {@code openHalf} either side of its middle (MAX_VALUE where none is read). Near another river the fade toward it
     * takes the river's own bank away, so the two banks meet without a step where the nearest river changes; it left the
     * channel's cut wall standing there, two blocks for every block out, a step of two beside the water round every
     * junction. The share it takes is laid as a bank both rivers share instead: a straight reach's bank from where the
     * cut wall reaches the nearest water's top block, its lip held for the highest water near, worked out only from what
     * is the same whichever river is nearest -- {@code open}, the column's water, bed and width, its guard and the noise
     * at the river's middle beside it, with no side of its own. Not what a lake's disc, a drawn lake or a river gone
     * underground took: there the bank fades out as it did. Its lip is held for {@code jGuard}, the highest water of
     * every guard candidate with none let go ({@link BankProfile#joinGuard}), and its width is the river's
     * {@code trend}, not the wandered {@code hw}: both the same from either river.</p>
     */
    private static BankProfile.Bank bank(int x, int z, double w, double b, double hw, double d, double guard, double cut,
                                         double reach,
                                         Point best, double bestT, double bestSide, boolean bestEnd,
                                         Square s00, Square s01, Square s10, Square s11, int bx0, int bz0, double far,
                                         DrainageLattice.Ground g, double ease, double trend, boolean vary,
                                         int fx, int fz, double open, double openHalf, double jGuard) {
        int top = (int) Math.floor(w);
        double from = BankProfile.from(hw, b, top, RiverPieces.WALL), out = d - from;
        // Under the water, or between it and the top of its top block: the channel's own wall, as it was.
        if (out < 0) return null;
        double h = horizontal, room = BankProfile.room(reach, from, h), wide = BankProfile.width(hw, h);
        // RIVER_REACHES: each bank its own noise (seedSide), its width wandering along the river.
        int seedSide = bestSide > 0 ? 0 : 7919;
        if (vary) wide *= BankProfile.wideShare(com.jeladastudios.ftsgeology.util.ValueNoise.noise(
                fx - 911 + seedSide, fz + 4243, BankProfile.WIDE_SCALE * h));
        // RIVER_JOINS: where the bank both rivers share would begin and how wide it is, with no side's own noise; none
        // under the water, nor past its width.
        double jOut = Double.NaN, jWide = 0;
        if (joinBanks && open != Double.MAX_VALUE) {
            jOut = BankProfile.joinOut(open, b, top, RiverPieces.WALL);
            jWide = BankProfile.width(trend, h) * (vary ? BankProfile.wideShare(com.jeladastudios.ftsgeology.util.ValueNoise.noise(
                    fx - 911, fz + 4243, BankProfile.WIDE_SCALE * h)) : 1.0);
            jWide = Math.min(jWide, BankProfile.room(reach, openHalf + (open - jOut), h));
            if (jOut < 0 || jWide < BankProfile.LEAST_WIDE || jOut >= jWide) jOut = Double.NaN;
        }
        boolean joinable = !Double.isNaN(jOut);
        boolean ownFar = out >= BankProfile.widest(wide, room) || room < BankProfile.LEAST_WIDE;
        if (ownFar && !joinable) return null;
        // Down at the sea the mouth has its own banks (MOUTH_RAMPS), clear of them as the shaped bed is.
        double amp = BedProfile.smooth((w - SEA - Math.max(BedProfile.SEA_CLEAR, MOUTH_SPAN * h + 2.0))
                / (BedProfile.SEA_OVER * h));
        // A gorge through a hill keeps its walls (the trace's cut): the bank goes as the gorge comes in.
        amp *= BankProfile.cutFade(cut, h);
        if (amp <= 0) return null;
        // A lake standing over the river keeps its rim (as floorAt keeps it), and every drawn lake its shore.
        if (besideHigherLake(x, z, w)) return null;
        amp *= BankProfile.lakeFade(lakeShore(x, z, (int) Math.ceil((BankProfile.LAKE_CLEAR + BankProfile.LAKE_OVER) * h)), h);
        if (amp <= 0) return null;
        // Over a rift's crack a stream falls into, the lip and the crack stay as CRACK_FALLS lays them.
        // By the width the network laid (trend), as the crack itself is asked (ReliefGround.fallsIn).
        amp *= com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.bankClear(x, z, trend);
        if (amp <= 0) return null;
        // Toward water laid out by design (Yellowstone's canyon) the bank eases off along the river, as the bed does.
        double bax = best.ex - best.x, baz = best.ez - best.z, blen = Math.sqrt(bax * bax + baz * baz);
        if (g != null && blen > 1e-6) {
            amp *= Double.isNaN(ease) ? designEaseAt(g, x, z, best) : ease;
            if (amp <= 0) return null;
        }
        // The bend, worked out as the shaped bed works it out, and how far another river or pond stands.
        double bend = 0.0;
        boolean inner = false;
        double joined = 0.0;
        if (blen > 1e-6) {
            double wet = hw + Math.max(0.0, w - b) / RiverPieces.WALL;
            double[] tn = TURN.get();
            neighbours(best, s00, s01, s10, s11, bx0, bz0, x, z, far, wet, tn);
            double lo = RiverPieces.STEP * h * 0.5, bl = Math.max(blen, lo);
            double kUp = tn[0] / ((Math.max(tn[5], lo) + bl) * 0.5), kDown = tn[1] / ((bl + Math.max(tn[6], lo)) * 0.5);
            // LOOSE_RIVERS: by the bend as a whole, not the river's turning just here: the bank lies back all round it.
            double bs = best.shape != null ? RiverBed.bankBend(best.shape.at(bestT).slow(), wet)
                    : BedProfile.bend(kUp + (kDown - kUp) * bestT, 1.0, wet);
            bend = Math.abs(bs) * BedProfile.smooth((tn[2] - BedProfile.APART) / Math.max(BedProfile.APART_OVER, wet));
            inner = !bestEnd && bs * bestSide > 0;
            double apartAmp = BankProfile.apartFade(tn[2], d - hw, wide);
            // RIVER_JOINS: what the fade toward another river takes is the shared bank's.
            if (joinable) joined = BankProfile.joinedShare(amp, apartAmp, BankProfile.apartFade(tn[7], d - hw, wide));
            amp *= apartAmp;
            if (amp <= 0 && joined <= 0) return null;
        }
        double sideWide = BankProfile.sideWidth(wide, bend, inner, room);
        if (ownFar || sideWide < BankProfile.LEAST_WIDE || out >= sideWide) {
            // Past the river's own bank: only the shared one, where there is any.
            if (joined <= 0) return null;
            amp = 0.0;
        } else {
            // A cut bank too narrow for a slope is the wall it was; it comes in over a block.
            amp *= BedProfile.smooth(sideWide - BankProfile.LEAST_WIDE);
            if (amp <= 0 && joined <= 0) return null;
        }
        // The lip stands over the river's own water as its side of the bend lays it, and never under the top block of the
        // highest water near (BankProfile.held): that block closed beside it holds that water in.
        // RIVER_REACHES: the straight reach's lip level with the water on some stretches, a block over it on others, and
        // the rise begun at once from it.
        double lip = vary
                ? BankProfile.lip((int) Math.floor(w), (int) Math.floor(guard), bend, inner, BankProfile.curbShare(
                        com.jeladastudios.ftsgeology.util.ValueNoise.noise(fx + 3011 + seedSide, fz - 7717, BankProfile.CURB_SCALE * h)))
                : BankProfile.lip((int) Math.floor(w), (int) Math.floor(guard), bend, inner);
        // RIVER_JOINS: the shared bank's lip a straight reach's, by the noise at the river's middle with no side's own.
        // Held for the shared guard, which lets no length go: the river's own guard does, and only where its own course
        // is the nearest length.
        double jLip = joined > 0 ? BankProfile.joinLip(top, jGuard, vary
                ? BankProfile.curbShare(com.jeladastudios.ftsgeology.util.ValueNoise.noise(fx + 3011, fz - 7717,
                BankProfile.CURB_SCALE * h)) : 1.0) : 0.0;
        return new BankProfile.Bank(lip, from, sideWide, BankProfile.sideFlat(bend, inner), amp,
                (float) (inner ? bend : -bend), vary ? BankProfile.RAMP_LINEAR : 0.0,
                jLip, joined > 0 ? jOut : 0.0, jWide, joined);
    }

    /**
     * The ground at a column with its river's dry bank laid on {@code ground} (RIVER_BANKS): lowered toward the river,
     * never under the bank's lip, never raised; {@code ground} itself where there is no bank, and in every world made
     * before.
     */
    public static double bankAt(int x, int z, double ground) {
        if (!banked) return ground;
        At a = at(x, z);
        BankProfile.Bank k = a.bank;
        double g = k == null ? ground : BankProfile.height(ground, k, a.distance - k.from(), horizontal);
        return oxbows && !a.lake ? oxbowGround(x, z, g) : g;
    }

    /** Whether rivers run in bends in this world, with bars, islets and stones in their channels (LOOSE_RIVERS). */
    public static boolean loose() {
        return looseBeds;
    }

    /** Whether rivers' dry banks lie back to the valley floor in this world (RIVER_BANKS). */
    public static boolean banked() {
        return banked;
    }

    /** BED_PROFILES: the turns, the gap and the falls {@link #neighbours} hands back, one array a thread. */
    private static final ThreadLocal<double[]> TURN = ThreadLocal.withInitial(() -> new double[8]);

    /**
     * BED_PROFILES: round the nearest length {@code best}, read from the squares the column already read (nothing new is
     * built or waited for), the river's turn where it comes into that length and where it leaves it (from the lengths
     * meeting it end to end), how far the column stands from another river or a lake, and the river's fall a block at
     * either end. Into {@code out}: turn at its start, turn at its end, the gap, fall at its start, fall at its end, and
     * the lengths of the lengths before and after it (its own where there is none); and (RIVER_JOINS) the gap to a lake's
     * disc, a river gone underground or a lake of the column's own square alone.
     */
    private static void neighbours(Point best, Square s00, Square s01, Square s10, Square s11, int bx0, int bz0,
                                   int x, int z, double far, double wet, double[] out) {
        double bax = best.ex - best.x, baz = best.ez - best.z, blen = Math.sqrt(bax * bax + baz * baz);
        double ux = bax / blen, uz = baz / blen;
        long start = joint(best.x, best.z), end = joint(best.ex, best.ez);
        double fall = Math.max(0.0, best.water - best.waterEnd) / blen;
        double upDot = -2, downDot = -2, upTurn = 0, downTurn = 0, upFall = fall, downFall = fall, upLen = blen, downLen = blen;
        double apart = Double.MAX_VALUE, apartNoShare = Double.MAX_VALUE;
        for (int k = 0; k < 4; k++) {
            Square sq = k == 0 ? s00 : k == 1 ? s01 : k == 2 ? s10 : s11;
            if (sq == null) continue;
            int bx = bx0 + (k >> 1), bz = bz0 + (k & 1);
            Point[] pts = sq.points();
            int[] near = sq.near(bx, bz, x, z, reach(), far, false);
            int count = near == null ? pts.length : near.length;
            for (int r = 0; r < count; r++) {
                Point p = pts[near == null ? r : near[r]];
                if (own(p, best)) continue;
                double ax = p.ex - p.x, az = p.ez - p.z, len = Math.sqrt(ax * ax + az * az);
                // The same river further on: near its width (either way round), and either meeting this length end to
                // end or neither of them a join. A river joining another, and the other seen from it, ease to flat.
                boolean linked = joint(p.ex, p.ez) == start || joint(p.x, p.z) == end;
                boolean same = !p.lake() && len > 1e-6
                        && Math.abs(p.halfWidth - best.halfWidth) <= BedProfile.KIN_WIDTH * Math.min(p.halfWidth, best.halfWidth) + 1.0
                        && (linked || p.kind != RiverPieces.JOIN && best.kind != RiverPieces.JOIN);
                if (same) {
                    double vx = ax / len, vz = az / len, dot = vx * ux + vz * uz;
                    if (joint(p.ex, p.ez) == start) {
                        if (dot > upDot) {
                            upDot = dot;
                            upTurn = BedProfile.turn(vx, vz, ux, uz);
                            upFall = Math.max(0.0, p.water - p.waterEnd) / len;
                            upLen = len;
                        }
                    } else if (joint(p.x, p.z) == end && dot > downDot) {
                        downDot = dot;
                        downTurn = BedProfile.turn(ux, uz, vx, vz);
                        downFall = Math.max(0.0, p.water - p.waterEnd) / len;
                        downLen = len;
                    }
                    continue;
                }
                // Another river, a lake's disc, a spring's eye: how far past its edge.
                double t = len < 1e-6 ? 0.0 : BedProfile.clamp(((x - p.x) * ax + (z - p.z) * az) / (len * len), 0.0, 1.0);
                double dx = p.x + ax * t - x, dz = p.z + az * t - z;
                double gap = Math.sqrt(dx * dx + dz * dz) - p.halfWidth;
                apart = Math.min(apart, gap);
                if (p.lake() || p.sunk()) apartNoShare = Math.min(apartNoShare, gap);
            }
        }
        // The lakes of the column's own square, past their drawn water.
        int own = (Math.floorDiv(x, BLOCK) - bx0) * 2 + (Math.floorDiv(z, BLOCK) - bz0);
        Square sq = own == 0 ? s00 : own == 1 ? s01 : own == 2 ? s10 : own == 3 ? s11 : null;
        if (sq != null) {
            double look = wet + BedProfile.APART + BedProfile.APART_OVER;
            for (RiverPieces.LakeMask m : sq.lakes()) {
                double lx0 = (double) m.gi0 * m.grid, lz0 = (double) m.gk0 * m.grid;
                double lx1 = lx0 + (double) m.wi * m.grid, lz1 = lz0 + (double) m.wk * m.grid;
                double ox = Math.max(0, Math.max(lx0 - x, x - lx1)), oz = Math.max(0, Math.max(lz0 - z, z - lz1));
                if (ox * ox + oz * oz > (look + m.grid) * (look + m.grid)) continue;
                // To the nearest point of its grid under water, less a grid step: never past the water's own edge.
                double dd = m.distanceToWater(x, z, look + m.grid);
                if (dd != Double.MAX_VALUE) {
                    apart = Math.min(apart, Math.max(0.0, dd - m.grid));
                    apartNoShare = Math.min(apartNoShare, Math.max(0.0, dd - m.grid));
                }
            }
        }
        out[0] = upTurn;
        out[1] = downTurn;
        out[2] = apart;
        out[3] = (upFall + fall) * 0.5;
        out[4] = (fall + downFall) * 0.5;
        out[5] = upLen;
        out[6] = downLen;
        out[7] = apartNoShare;
    }

    /** How far over the water the cut wall is carried before the hillside is left alone: enough to hold the water. */
    private static final double BANK_RISE = RiverPieces.BANK_RISE;
    /**
     * Banks at the sea (MOUTH_RAMPS): a river whose water is within MOUTH_SPAN blocks of the sea's level (at the normal
     * world's layout) has its wall climb MOUTH_WALL blocks a block, carried MOUTH_RISE blocks further over the water;
     * between, the two blend.
     */
    private static final double MOUTH_SPAN = 2.0, MOUTH_WALL = 0.6, MOUTH_RISE = 4.0;

    /** The floor a channel or lake cuts here, in blocks, or {@link Double#MAX_VALUE} where it cuts nothing. */
    public static double floorAt(int x, int z) {
        At a = at(x, z);
        if (a.distance == Double.MAX_VALUE) return Double.MAX_VALUE;
        double f = a.floor();
        // Over a river gone underground the valley is left as it was: the cave is cut under it afterwards (KarstCaves).
        if (a.sunk) return Double.MAX_VALUE;
        double top = a.water + BANK_RISE * horizontal;
        // Down at the sea the banks lie back (MOUTH_RAMPS). The channel's wall climbs two blocks for every block out
        // and stops a few blocks over the water, which is a river's bank inland; where a river came out through a
        // raised coast it ran to the sea between two cliffs. Near the sea's level the wall climbs gently, and further.
        if (!a.lake && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.MOUTH_RAMPS)) {
            double m = Math.max(0.0, Math.min(1.0, (SEA + MOUTH_SPAN * horizontal - a.water) / (MOUTH_SPAN * horizontal)));
            if (m > 0) {
                // The wall still climbs to a lip a block over the water, so the bank holds the river; only past that
                // does it lie back. Laid back from the bed, the ground beside a river a few blocks over the sea was taken
                // down under its water, and the water stood over the bank.
                double over = Math.max(0.0, a.distance - a.halfWidth);
                double lip = a.water + 1.0;
                if (f > lip) {
                    double wall = RiverPieces.WALL + (MOUTH_WALL - RiverPieces.WALL) * m;
                    f = lip + wall * (over - (lip - a.bed) / RiverPieces.WALL);
                }
                top += MOUTH_RISE * horizontal * m;
            }
        }
        // Through a hill the wall climbs on up the gorge, as far as the cut the trace allowed there.
        if (a.cut > 0) top = Math.max(top, a.bed + a.cut);
        // LEVEL_MOUTHS: where a river was let down to its lake (a gorge under nought) the wall climbs that much further,
        // to where it ended before: left short, the valley's side stood over it in a step as high.
        else if (!a.lake) top -= a.cut;
        if (f > top) return Double.MAX_VALUE;
        // Beside a lake standing well over the river, the river's wall is not cut: the ground between is the lake's rim.
        if (!a.lake && a.distance > a.halfWidth && besideHigherLake(x, z, a.water)) return Double.MAX_VALUE;
        return f;
    }

    /**
     * Whether a lake whose water stands well over {@code water} comes within a couple of blocks of this column. A river
     * running below a lake on a shelf cut its wall into the lake's rim, and the lake was left standing at the lip of the
     * gorge with nothing to hold it: a cliff of water. Left uncut, the ground between is the hillside it was.
     */
    private static boolean besideHigherLake(int x, int z, double water) {
        double keep = LAKE_KEEP * horizontal, under = LAKE_UNDER * horizontal;
        for (RiverPieces.LakeMask m : block(Math.floorDiv(x, BLOCK), Math.floorDiv(z, BLOCK)).lakes()) {
            if (m.water - water <= under) continue;
            if (m.depthAt(x, z) > 0) continue;
            if (m.distanceToWater(x, z, keep + m.grid) <= keep + m.grid * 0.5) return true;
        }
        return false;
    }

    /** The query here and every lake round it, for {@code /geology terrain column}. */
    public static String describe(int x, int z) {
        if (lattice == null) return "no network";
        At a = at(x, z);
        StringBuilder s = new StringBuilder(String.format(java.util.Locale.ROOT,
                "%s %.1f of %.1f, water %.1f, bed %.1f, cut %.1f, floor %s; raw %.1f",
                a.lake ? "lake" : "channel", a.distance, a.halfWidth, a.water, a.bed, a.cut,
                floorAt(x, z) == Double.MAX_VALUE ? "none" : String.format(java.util.Locale.ROOT, "%.1f", floorAt(x, z)),
                ground == null ? Double.NaN : ground.heightAt(x, z)));
        if (a.trendHalf != a.halfWidth) s.append(String.format(java.util.Locale.ROOT, ", trend %.2f", a.trendHalf));
        if (ground != null) {
            s.append(String.format(java.util.Locale.ROOT, ", built %.1f, %s", ground.floor(x, z), ground.wet(x, z) ? "wet" : "dry"));
        }
        if (!Double.isNaN(a.shaped)) {
            s.append(String.format(java.util.Locale.ROOT, "; bed shaped %.1f (flat %.1f), %s, across %.2f, bend %.2f",
                    a.shaped, a.flatFloor(), a.bedKind == BedProfile.BAR ? "bar" : a.bedKind == BedProfile.ROCK ? "rock" : "plain",
                    a.across, a.bend));
        }
        for (RiverPieces.LakeMask m : block(Math.floorDiv(x, BLOCK), Math.floorDiv(z, BLOCK)).lakes()) {
            double d = m.distanceToWater(x, z, 40);
            if (d == Double.MAX_VALUE) continue;
            s.append(String.format(java.util.Locale.ROOT, "; lake water %.1f depth %.1f, %.1f off, shore %.1f",
                    m.water, m.depthAt(x, z), d, m.shoreAt(x, z)));
        }
        if (!Double.isNaN(a.shelf)) s.append(String.format(java.util.Locale.ROOT, "; shelf floor %.0f", a.shelf));
        if (a.bank != null) {
            BankProfile.Bank k = a.bank;
            double raw = ground == null ? Double.NaN : ground.heightAt(x, z);
            s.append(String.format(java.util.Locale.ROOT,
                    "; bank lip %.1f from %.1f wide %.1f (%.2f out), flat %.2f, laid %.2f, %s %.2f%s, bank ground %.1f",
                    k.lip(), k.from(), k.wide(), (a.distance - k.from()) / k.wide(), k.flat(), k.amp(),
                    k.side() > 0 ? "inner" : k.side() < 0 ? "outer" : "straight", Math.abs(k.side()),
                    a.bankBar() ? ", bar" : "", bankAt(x, z, raw)));
            if (k.joinAmp() > 0) {
                s.append(String.format(java.util.Locale.ROOT, ", joined lip %.1f out %.2f wide %.1f laid %.2f",
                        k.joinLip(), k.joinOut(), k.joinWide(), k.joinAmp()));
            }
        } else if (banked) {
            s.append("; no bank");
        }
        return s.toString();
    }

    /**
     * How far under its raw ground the channel may take a column: {@code least} on any ordinary bank, and in a gorge
     * the full cut down the middle, stepping back up the wall at the wall's own slope until it is {@code least} again.
     */
    public static double shaveAt(int x, int z, double least, double lakeLeast) {
        At a = at(x, z);
        // A bend left behind (OXBOWS) was the river's bed: cut to its floor.
        if (a.lake && !Double.isNaN(a.shaped)) return CHANNEL_SHAVE;
        if (a.lake) return inStrait(x, z) ? STRAIT_SHAVE : lakeLeast;
        // Inside the channel itself (CHANNEL_FLOORS) the water's bed is cut to, however little the gorge allows: where a
        // side river meets the main one the allowances of the two lengths were blended, and a ridge of raw ground stood
        // in the main channel between their waters, sixteen blocks high, the side river held back behind it.
        boolean floors = !a.sunk && a.distance != Double.MAX_VALUE && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CHANNEL_FLOORS);
        // Out past the channel's edge the allowance steps down at the wall's own slope, so the bank is not a cliff.
        double shave = a.cut <= 0 ? least : Math.max(least, a.cut - RiverPieces.WALL * Math.max(0.0, a.distance - a.halfWidth));
        if (!floors) return shave;
        return Math.max(shave, CHANNEL_SHAVE - RiverPieces.WALL * Math.max(0.0, a.distance - a.halfWidth));
    }

    /** How far under its raw ground a column inside a river's channel may always be cut (CHANNEL_FLOORS), blocks. */
    static final double CHANNEL_SHAVE = 48.0;

    /**
     * How far a dry column lies from a drawn lake's water, blocks (its shore a little short of the nearest wet point of
     * the lake's grid), within {@code reach}; 0 at the lake, {@link Double#MAX_VALUE} with no lake that near.
     */
    public static double lakeShore(int x, int z, int reach) {
        if (lattice == null) return Double.MAX_VALUE;
        double best = Double.MAX_VALUE;
        int bx = Math.floorDiv(x, BLOCK), bz = Math.floorDiv(z, BLOCK), near = reach + 16;
        for (int i = -1; i <= 1; i++) {
            for (int k = -1; k <= 1; k++) {
                // A lake of the next square counts near its edge (as damAt asks them).
                if (i != 0 && Math.floorDiv(x + i * near, BLOCK) == bx) continue;
                if (k != 0 && Math.floorDiv(z + k * near, BLOCK) == bz) continue;
                for (RiverPieces.LakeMask m : block(bx + i, bz + k).lakes()) {
                    if (m.depthAt(x, z) > 0) return 0.0;
                    double d = m.distanceToWater(x, z, reach + m.grid);
                    if (d != Double.MAX_VALUE) best = Math.min(best, Math.max(0.0, d - m.grid * 0.7));
                }
            }
        }
        return best <= reach ? best : Double.MAX_VALUE;
    }

    /**
     * The nearest drawn lake of a dry column, as {@link #lakeShore} finds it: how far off its water is, blocks, and the
     * level the water stands at. Null with no lake within {@code reach}; the lower of two as near.
     */
    public static double[] lakeBeside(int x, int z, int reach) {
        if (lattice == null) return null;
        double best = Double.MAX_VALUE, water = 0;
        int bx = Math.floorDiv(x, BLOCK), bz = Math.floorDiv(z, BLOCK), near = reach + 16;
        for (int i = -1; i <= 1; i++) {
            for (int k = -1; k <= 1; k++) {
                if (i != 0 && Math.floorDiv(x + i * near, BLOCK) == bx) continue;
                if (k != 0 && Math.floorDiv(z + k * near, BLOCK) == bz) continue;
                for (RiverPieces.LakeMask m : block(bx + i, bz + k).lakes()) {
                    double d = m.depthAt(x, z) > 0 ? 0 : m.distanceToWater(x, z, reach + m.grid);
                    if (d == Double.MAX_VALUE) continue;
                    d = Math.max(0.0, d - m.grid * 0.7);
                    if (d < best || d == best && m.water < water) {
                        best = d;
                        water = m.water;
                    }
                }
            }
        }
        return best <= reach ? new double[] {best, water} : null;
    }

    /**
     * The water of a lake this column stands in a gap of, or NaN. A lake's extent is worked out on a grid, from the raw
     * ground at each grid point; a neck of lower ground between two arms of one lake, narrower than the grid, came out
     * dry between them even where it lay under the lake's water -- and the bank builder then walled it up to the water
     * as a dam across the lake. A column with the same lake's water on two opposite sides, within two grid steps, is
     * the lake's too wherever its ground is under the water.
     */
    public static double lakeGap(int x, int z) {
        if (lattice == null) return Double.NaN;
        if (HIDDEN.get()[0] || BUILT_ONLY.get()) return gapAt(x, z);
        Gaps known = GAPS.get();
        ColumnCache<At> now = columns;
        if (known.of != now) {
            known.of = now;
            java.util.Arrays.fill(known.asked, false);
        }
        int k = (x & Gaps.MASK) << Gaps.BITS | z & Gaps.MASK;
        if (known.asked[k] && known.x[k] == x && known.z[k] == z) return known.water[k];
        boolean[] short_ = SHORT.get();
        boolean was = short_[0];
        short_[0] = false;
        double made = gapAt(x, z);
        // As in at(): an answer the server thread could not wait for is not kept.
        if (!short_[0]) {
            known.asked[k] = true;
            known.x[k] = x;
            known.z[k] = z;
            known.water[k] = made;
        }
        short_[0] |= was;
        return made;
    }

    /**
     * The answers {@link #lakeGap} last gave a thread, a chunk's columns and their neighbours' among them. The search walks
     * the lake's grid eight ways from a column, and a chunk near a lake asks each of its columns again for every one beside
     * it, in each of the passes over its water. Good for as long as the network's own answers are.
     */
    private static final class Gaps {
        static final int BITS = 5, MASK = (1 << BITS) - 1;
        final boolean[] asked = new boolean[1 << 2 * BITS];
        final int[] x = new int[1 << 2 * BITS], z = new int[1 << 2 * BITS];
        final double[] water = new double[1 << 2 * BITS];
        Object of;
    }

    private static final ThreadLocal<Gaps> GAPS = ThreadLocal.withInitial(Gaps::new);

    private static double gapAt(int x, int z) {
        for (RiverPieces.LakeMask m : block(Math.floorDiv(x, BLOCK), Math.floorDiv(z, BLOCK)).lakes()) {
            if (m.depthAt(x, z) > 0) continue;
            int reach = 2 * m.grid;
            if (m.distanceToWater(x, z, reach) > reach) continue;
            for (int[] d : GAP_AXES) {
                if (wetAlong(m, x, z, d[0], d[1], reach) && wetAlong(m, x, z, -d[0], -d[1], reach)) return m.water;
            }
        }
        return Double.NaN;
    }

    private static final int[][] GAP_AXES = {{1, 0}, {0, 1}, {1, 1}, {1, -1}};

    /** How far a narrows between two parts of a lake may take the ground down: all the way to its bed. */
    private static final double STRAIT_SHAVE = 64.0;
    /**
     * A dam across a gap in a lake's rim (relief world): a block over the water within this many grid steps of its
     * points, falling a block for every two out, at most this many blocks down.
     */
    private static final double DAM_CORE = 0.75, DAM_SLOPE = 0.5, DAM_DEEPEST = 24.0;
    /** How fast the level ground behind a volcano's lake dies out under its flank, blocks a block: as the flank rises. */
    private static final double FLANK_SINK = 0.42;

    /**
     * The water a tunnel joining two parts of a lake runs at under a column, or NaN where there is none (relief world,
     * LAKE_TUNNELS): the generator cuts the cave at that level under the ground.
     */
    public static double tunnelAt(int x, int z) {
        if (lattice == null) return Double.NaN;
        for (RiverPieces.LakeMask m : block(Math.floorDiv(x, BLOCK), Math.floorDiv(z, BLOCK)).lakes()) {
            if (m.tunnel(x, z)) return m.water;
        }
        return Double.NaN;
    }

    /** Whether a column lies in a narrows joining two parts of a lake. */
    private static boolean inStrait(int x, int z) {
        for (RiverPieces.LakeMask m : block(Math.floorDiv(x, BLOCK), Math.floorDiv(z, BLOCK)).lakes()) {
            if (m.strait(x, z)) return true;
        }
        return false;
    }

    /**
     * The height a dam across a gap in a lake's rim raises the ground to at a column, in blocks, or NaN (relief world).
     * Never on a river's channel or its banks: the water runs there.
     */
    public static double damAt(int x, int z) {
        if (lattice == null) return Double.NaN;
        double best = Double.NaN, filled = Double.NaN;
        int bx = Math.floorDiv(x, BLOCK), bz = Math.floorDiv(z, BLOCK);
        // CONE_RIVERS: between a lake and the mountain that dams it there is no hollow behind a bank. The ground is level
        // with the bank to the volcano's foot, and dies out under its flank.
        double room = com.jeladastudios.ftsgeology.volcano.ConeGround.footRoom(x, z);
        double level = Math.min(room, com.jeladastudios.ftsgeology.volcano.ConeGround.ROOM), under = FLANK_SINK * (room - level);
        int far = room > 0.0 ? 160 : 64;
        for (int i = -1; i <= 1; i++) {
            for (int k = -1; k <= 1; k++) {
                // A dam's foot can lie in the next square from the lake it holds: those squares are asked only near
                // their edge.
                if (i != 0 && Math.floorDiv(x + i * far, BLOCK) == bx) continue;
                if (k != 0 && Math.floorDiv(z + k * far, BLOCK) == bz) continue;
                for (RiverPieces.LakeMask m : block(bx + i, bz + k).lakes()) {
                    if (!m.hasDams()) continue;
                    double core = DAM_CORE * m.grid;
                    if (level > 0.0) {
                        double off = m.damFrom(x, z, core + level + DAM_DEEPEST / DAM_SLOPE);
                        double fill = m.water + 1.0 - DAM_SLOPE * Math.max(0.0, off - core - level) - under;
                        if (!Double.isNaN(fill) && (Double.isNaN(filled) || fill > filled)) filled = fill;
                        if (!(off <= core + DAM_DEEPEST / DAM_SLOPE)) continue;
                    }
                    double top = m.damTop(x, z, core, DAM_SLOPE, core + DAM_DEEPEST / DAM_SLOPE);
                    if (!Double.isNaN(top) && (Double.isNaN(best) || top > best)) best = top;
                }
            }
        }
        if (Double.isNaN(best) && Double.isNaN(filled)) return lipAt(x, z);
        At a = at(x, z);
        RiverPieces pc = pieces;
        int g = pc == null ? 10 : pc.grid;
        if (!a.lake && a.distance != Double.MAX_VALUE && a.distance <= a.halfWidth + 2.0 * g) {
            best = Double.NaN;
            // Outside the volcano's room nothing is laid here: out to its edge it dies out.
            filled -= Math.max(0.0, DAM_DEEPEST - 3.0 * room);
        }
        // The level ground by a volcano is no lake's bed, and comes down to a river that runs through it, not to a wall.
        if (a.inChannel()) {
            filled = Double.NaN;
        } else if (!a.lake && !a.sunk && a.distance != Double.MAX_VALUE) {
            filled = Math.min(filled, a.water + 0.5 + DAM_SLOPE * Math.max(0.0, a.distance - a.halfWidth - 3.0));
        }
        if (Double.isNaN(best) || filled > best) best = filled;
        double lip = lipAt(x, z);
        return Double.isNaN(best) || lip > best ? lip : best;
    }

    /**
     * The bank outside a lake's shore (HELD_SHORES): how far out it is level with the water, over how many blocks it then
     * falls each block, how far down it goes at that and how fast it falls from there, how far out it reaches, and the most
     * it stands over the ground it is laid on, blocks.
     */
    private static final double SHORE_FLAT = 2.0, SHORE_RUN = 3.0, SHORE_EASY = 4.0, SHORE_STEEP = 0.5, SHORE_MOST = 16.0;
    static final double SHORE_OUT = 38.0;
    /** How fast the bank may rise from a river that runs lower beside the lake, blocks a block: as the side of a gorge. */
    private static final double SHORE_GORGE = 1.0;

    /** How far under a lake's water its bank lies {@code out} blocks from the shore (HELD_SHORES). */
    static double shoreFall(double out) {
        double d = Math.max(0.0, out - SHORE_FLAT), easy = SHORE_EASY * SHORE_RUN;
        return d <= easy ? d / SHORE_RUN : SHORE_EASY + (d - easy) * SHORE_STEEP;
    }

    /** The bank's height {@code out} blocks from water that stands to {@code level}, over ground {@code ground}: it thins out to nothing at its end. */
    static double bankTop(int level, double out, double ground) {
        if (level < SEA || out >= SHORE_OUT) return Double.NEGATIVE_INFINITY;   // the sea stands as high beside it
        return Math.min(level + 0.99 - shoreFall(out), ground + Math.min(SHORE_MOST, SHORE_OUT - out));
    }

    /** The most another lake's bank may stand to {@code out} blocks from water that stands to {@code level}: level by it, then rising as a valley's side. */
    static double bankCap(int level, double out) {
        return Math.max(level, SEA - 1) + 0.99 + SHORE_GORGE * Math.max(0.0, out - SHORE_FLAT);
    }

    /**
     * The height the ground outside a lake's shore is raised to where it lies under the lake's water, or NaN where the
     * ground {@code ground} is its own bank (HELD_SHORES). A lake's water is worked out on a grid ten blocks wide, and
     * between two of its points the land beside the shore could lie two or three blocks under the water: the lake's edge
     * was turned to rock there, a wall a block thick with the land lying low behind it. The ground goes on level with the
     * water for a pace or two instead and then falls gently till it meets the land. It is ground like any other, so its
     * soil, its half steps and its plants are the land's own, and every map drawn from the ground has it. Never in a
     * river's channel, and beside a river that runs lower no higher than its valley's side; a volcano's lake keeps the lip
     * it has ({@link #lipAt}). Where the land lies far down the bank is laid
     * no thicker than SHORE_MOST and follows the land under it, and it never stands over a lower lake beside it.
     */
    public static double shoreBankAt(int x, int z, double ground) {
        if (lattice == null || !heldShores) return Double.NaN;
        double best = shoreOver(x, z, ground, false);
        if (!(best > ground) || com.jeladastudios.ftsgeology.volcano.ConeGround.beside(x, z)) return Double.NaN;
        best = Math.min(best, shoreOver(x, z, best, true));
        if (!(best > ground)) return Double.NaN;
        At a = at(x, z);
        if (a.lake || a.inChannel()) return Double.NaN;
        if (a.distance != Double.MAX_VALUE) {
            // A river gone underground keeps the mouth of its cave open; one in the open has its valley's side.
            if (a.sunk && a.distance <= a.halfWidth + 4.0) return Double.NaN;
            if (!a.sunk) best = Math.min(best, a.water + 0.5 + SHORE_GORGE * Math.max(0.0, a.distance - a.halfWidth - 2.0));
        }
        return best > ground ? best : Double.NaN;
    }

    /**
     * The highest bank of the lakes round a column over its {@code ground}, or with {@code cap} the lowest height one of them
     * holds the others' banks to, {@code ground} then being the bank it is asked about.
     */
    private static double shoreOver(int x, int z, double ground, boolean cap) {
        double best = cap ? Double.POSITIVE_INFINITY : Double.NEGATIVE_INFINITY;
        int bx = Math.floorDiv(x, BLOCK), bz = Math.floorDiv(z, BLOCK), far = (int) SHORE_OUT;
        for (int i = -1; i <= 1; i++) {
            if (i != 0 && Math.floorDiv(x + i * far, BLOCK) == bx) continue;
            for (int k = -1; k <= 1; k++) {
                if (k != 0 && Math.floorDiv(z + k * far, BLOCK) == bz) continue;
                for (RiverPieces.LakeMask m : block(bx + i, bz + k).lakes()) {
                    if (!cap && ground >= Math.floor(m.highest()) + 1.0) continue;
                    double out = m.shoreOut(x, z);
                    if (out >= SHORE_OUT) continue;
                    double top = m.shoreTop(x, z, out, ground, cap);
                    if (Double.isNaN(top)) continue;
                    best = cap ? Math.min(best, top) : Math.max(best, top);
                }
            }
        }
        return best;
    }

    /** HELD_SHORES: the ground outside a lake's shore is a bank ({@link #shoreBankAt}); the relief world, read once as it opens. */
    private static boolean heldShores;

    /** How far out from a lake's shore its lip is raised by a volcano's foot, how much of that is level, blocks. */
    private static final double LIP_REACH = 8.0, LIP_FLAT = 2.0;

    /**
     * The height the ground beside a lake is raised to in the room round a large volcano's foot, in blocks, or NaN
     * (CONE_RIVERS). A lake dammed there runs out over a steep way down, and no dam is laid along that: off the river's
     * own channel its water stood as a small wall over the hollow beside it. A lip a little over the water, falling a
     * block a block behind, holds it.
     */
    private static double lipAt(int x, int z) {
        if (!com.jeladastudios.ftsgeology.volcano.ConeGround.beside(x, z)) return Double.NaN;
        double best = Double.NaN;
        for (RiverPieces.LakeMask m : block(Math.floorDiv(x, BLOCK), Math.floorDiv(z, BLOCK)).lakes()) {
            if (m.depthAt(x, z) > 0) return Double.NaN;
            double out = -m.shoreAt(x, z);
            if (out > LIP_REACH) continue;
            double top = m.highestNear(x, z, 1) + 0.5 - Math.max(0.0, out - LIP_FLAT);
            if (Double.isNaN(best) || top > best) best = top;
        }
        if (Double.isNaN(best)) return best;
        At a = at(x, z);
        if (a.lake || a.inChannel()) return Double.NaN;
        return best;
    }

    private static boolean wetAlong(RiverPieces.LakeMask m, int x, int z, int dx, int dz, int reach) {
        for (int k = 1; k <= reach; k++) if (m.depthAt(x + dx * k, z + dz * k) > 0) return true;
        return false;
    }

    /** 1 over a channel and its banks, fading out over a few blocks: where no cave may open. */
    public static double near(int x, int z) {
        At a = at(x, z);
        if (a.distance == Double.MAX_VALUE) return 0.0;
        double over = a.distance - a.halfWidth;
        if (over <= 0) return 1.0;
        return Math.max(0.0, 1.0 - over / (CAVE_REACH * horizontal));
    }

    /** Whether a column is on a river, for the river biome: a lake is not one, and neither is a rill. */
    public static boolean onRiver(int x, int z, double share) {
        At a = at(x, z);
        // A dry valley over a river gone underground is the country round it, not a river.
        // By the width the network laid (RIVER_REACHES): the biome does not blink along a river whose width wanders across
        // the line; the strip itself follows the wider and narrower stretches (near).
        return !a.lake && !a.sunk && a.trendHalf >= RIVER_BIOME_HALF && near(x, z) >= share;
    }

    /** The lengths of river that run underground and pass through a box, for the caves to be cut along. */
    public static List<Point> sunkNear(int x0, int z0, int x1, int z1) {
        List<Point> out = new ArrayList<>();
        if (lattice == null) return out;
        java.util.Set<Point> seen = new java.util.HashSet<>();
        for (int bx = Math.floorDiv(x0, BLOCK); bx <= Math.floorDiv(x1, BLOCK); bx++) {
            for (int bz = Math.floorDiv(z0, BLOCK); bz <= Math.floorDiv(z1, BLOCK); bz++) {
                for (Point p : block(bx, bz).points()) {
                    if (!p.sunk() || p.lake()) continue;
                    if (Math.max(p.x, p.ex) < x0 || Math.min(p.x, p.ex) > x1) continue;
                    if (Math.max(p.z, p.ez) < z0 || Math.min(p.z, p.ez) > z1) continue;
                    if (seen.add(p)) out.add(p);
                }
            }
        }
        return out;
    }

    /**
     * The lengths of river in the open -- a river's own course or one joining another, not a lake, not underground --
     * that start in a box: where the streams draining a piece of ground set out from it.
     */
    public static List<Point> lengthsStartingIn(int x0, int z0, int x1, int z1) {
        List<Point> out = new ArrayList<>();
        if (lattice == null) return out;
        for (int bx = Math.floorDiv(x0, BLOCK); bx <= Math.floorDiv(x1, BLOCK); bx++) {
            for (int bz = Math.floorDiv(z0, BLOCK); bz <= Math.floorDiv(z1, BLOCK); bz++) {
                for (Point p : block(bx, bz).points()) {
                    if (p.lake() || p.sunk()) continue;
                    if (p.x < x0 || p.x > x1 || p.z < z0 || p.z > z1) continue;
                    out.add(p);
                }
            }
        }
        return out;
    }

    /**
     * The length the water goes on into where this one ends: the river further down, or the one it joins. Null where it
     * runs into a lake, goes underground, reaches the sea, or the next length is not known yet.
     */
    public static Point downstream(Point p) {
        if (lattice == null) return null;
        long end = joint(p.ex, p.ez);
        Point next = null;
        for (Point q : block(Math.floorDiv((int) Math.floor(p.ex), BLOCK), Math.floorDiv((int) Math.floor(p.ez), BLOCK)).points()) {
            if (q == p || joint(q.x, q.z) != end) continue;
            // A lake or a cave takes what the river carries: nothing is followed past it.
            if (q.lake() || q.sunk()) return null;
            // Of two lengths leaving one joint, the river's own course before a join brought in along it.
            if (next == null || (q.channel() && !next.channel())) next = q;
        }
        return next;
    }

    /** Where a length starts or ends, to a sixteenth of a block: two lengths joined end to start share it. */
    public static long joint(float x, float z) {
        return ((long) Math.round(x * 16.0f) << 32) ^ (Math.round(z * 16.0f) & 0xFFFFFFFFL);
    }

    /** Of these underground lengths, the ones a stretch starts with, no other of them running into it: its swallow hole. */
    public static List<Point> swallowHeads(List<Point> sunk) {
        java.util.Set<Long> ends = new java.util.HashSet<>();
        for (Point p : sunk) ends.add(joint(p.ex, p.ez));
        List<Point> out = new ArrayList<>();
        for (Point p : sunk) if (!ends.contains(joint(p.x, p.z))) out.add(p);
        return out;
    }

    /**
     * The nearest swallow hole, where a river sinks into soluble rock: the start of an underground length no other
     * underground length runs into. Searched a square of the index at a time, outward, up to so many rings of them.
     */
    public static double[] nearestSwallow(int x, int z, int rings) {
        if (lattice == null) return null;
        int cbx = Math.floorDiv(x, BLOCK), cbz = Math.floorDiv(z, BLOCK);
        for (int ring = 0; ring <= rings; ring++) {
            double best = Double.MAX_VALUE;
            double[] hit = null;
            for (int bx = cbx - ring; bx <= cbx + ring; bx++) {
                for (int bz = cbz - ring; bz <= cbz + ring; bz++) {
                    if (Math.max(Math.abs(bx - cbx), Math.abs(bz - cbz)) != ring) continue;
                    Point[] ps = block(bx, bz).points();
                    for (Point p : ps) {
                        if (!p.sunk() || p.lake()) continue;
                        boolean entry = true;
                        for (Point q : ps) {
                            if (q.sunk() && Math.abs(q.ex - p.x) < 1e-3f && Math.abs(q.ez - p.z) < 1e-3f) {
                                entry = false;
                                break;
                            }
                        }
                        if (!entry) continue;
                        double d = Math.hypot(p.x - x, p.z - z);
                        if (d < best) {
                            best = d;
                            hit = new double[]{p.x, p.z};
                        }
                    }
                }
            }
            if (hit != null) return hit;
        }
        return null;
    }

    /** A spring: where a river rises, which way its water sets off, and the water there. */
    public record Head(double x, double z, double dx, double dz, double water) {}

    /** The springs within reach of a column, for the ice a mountain river rises from. */
    public static List<Head> headsNear(int x, int z, double reach) {
        List<Head> out = new ArrayList<>();
        if (lattice == null) return out;
        double r2 = reach * reach;
        for (int bx = Math.floorDiv(x - (int) reach, BLOCK); bx <= Math.floorDiv(x + (int) reach, BLOCK); bx++) {
            for (int bz = Math.floorDiv(z - (int) reach, BLOCK); bz <= Math.floorDiv(z + (int) reach, BLOCK); bz++) {
                for (Point p : block(bx, bz).points()) {
                    if (p.kind != RiverPieces.CHANNEL || p.fromHead > 1e-3f) continue;
                    double dx = p.x - x, dz = p.z - z;
                    if (dx * dx + dz * dz > r2) continue;
                    double ax = p.ex - p.x, az = p.ez - p.z, len = Math.hypot(ax, az);
                    if (len < 1e-6) continue;
                    out.add(new Head(p.x, p.z, ax / len, az / len, p.water));
                }
            }
        }
        return out;
    }

    // === The index ==========================================================

    static final Point[] NONE = new Point[0];

    private static Square block(int bx, int bz) {
        if (HIDDEN.get()[0]) return EMPTY;
        long key = ColumnCache.key(bx, bz);
        Square hit = INDEX.get(key);
        if (hit != null) return hit;
        if (BUILT_ONLY.get()) return EMPTY;
        if (mustNotWait()) {
            SHORT.get()[0] = true;
            NOT_WAITED.increment();
            ahead(bx, bz, key);
            return EMPTY;
        }
        Pending mine = new Pending();
        Pending other = BUILDING.putIfAbsent(key, mine);
        long deadline = DEADLINE.get()[0];
        if (deadline != Long.MAX_VALUE) {
            // A wait with a limit: the square is worked out in the background, and waited for only so long.
            CompletableFuture<Square> f = other != null ? other : mine;
            if (other == null) {
                net.minecraft.Util.backgroundExecutor().execute(() -> {
                    try {
                        long t0 = System.nanoTime();
                        int begun = generation;
                        callHelp(bx, bz, mine);
                        Square made = buildBlock(bx, bz);
                        long spent = System.nanoTime() - t0;
                        SQUARES.increment();
                        SQUARE_NANOS.add(spent);
                        SLOWEST.accumulateAndGet(spent, Math::max);
                        if (generation == begun) INDEX.put(key, made);
                        mine.complete(made);
                    } catch (Throwable t) {
                        mine.completeExceptionally(t);
                    } finally {
                        BUILDING.remove(key, mine);
                    }
                });
            }
            try {
                return f.get(Math.max(0L, deadline - System.nanoTime()), java.util.concurrent.TimeUnit.NANOSECONDS);
            } catch (java.util.concurrent.TimeoutException e) {
                SHORT.get()[0] = true;
                return EMPTY;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                SHORT.get()[0] = true;
                return EMPTY;
            } catch (java.util.concurrent.ExecutionException e) {
                throw new IllegalStateException("river square " + bx + "," + bz, e.getCause());
            }
        }
        if (other != null) {
            help(bx, bz, other);
            return other.join();
        }
        try {
            long t0 = System.nanoTime();
            int begun = generation;
            callHelp(bx, bz, mine);
            Square made = buildBlock(bx, bz);
            long spent = System.nanoTime() - t0;
            SQUARES.increment();
            SQUARE_NANOS.add(spent);
            SLOWEST.accumulateAndGet(spent, Math::max);
            if (generation == begun) INDEX.put(key, made);
            mine.complete(made);
            return made;
        } catch (Throwable t) {
            mine.completeExceptionally(t);
            throw t;
        } finally {
            BUILDING.remove(key, mine);
        }
    }

    /** For the stall report: how many are being worked out now. */
    public static int pending() {
        return BUILDING.size();
    }

    /** A square being worked out, with how many threads help and how many of its cells they have taken. */
    private static final class Pending extends CompletableFuture<Square> {
        final java.util.concurrent.atomic.AtomicInteger helpers = new java.util.concurrent.atomic.AtomicInteger(),
                taken = new java.util.concurrent.atomic.AtomicInteger();
    }

    /**
     * Draws some of what a square wants while another thread works the square out, instead of standing still until it is
     * there. The first chunk in a new country asks for its square on every worker at once, and all but one of them waited
     * seconds for it. The helpers take the square's cells from its far end, one each at a time, and every river they draw
     * is found drawn when the square's own thread comes to it. Nothing is asked here that the square's own thread would
     * not ask, so a helper waits for nothing that one would not have waited for.
     */
    private static void help(int bx, int bz, Pending square) {
        DrainageLattice l = lattice;
        RiverPieces pc = pieces;
        if (l == null || pc == null) return;
        int turn = square.helpers.incrementAndGet();
        try {
            double[] r = rectangle(bx, bz);
            int[] c = cells(l, pc, r);
            int across = c[1] - c[0] + 1, all = across * (c[3] - c[2] + 1);
            java.util.function.BooleanSupplier enough = square::isDone;
            for (int n; (n = square.taken.getAndIncrement()) < all && !square.isDone(); ) {
                long k = DrainageLattice.key(c[1] - n % across, c[3] - n / across);
                if (farOff(l, pc, k, r)) continue;
                pc.ahead(k, turn, enough);
            }
        } catch (RuntimeException e) {
            // Whatever went wrong goes wrong for the square's own thread too, and is told there.
        }
    }

    /** The most idle workers called to a square ({@link #callHelp}). */
    private static final int HANDS = 8;

    /**
     * Calls idle workers to help with a square one thread is about to work out alone ({@link #help}). Where the game
     * looks for the ground of a structure, only one thread ever asks, and nobody comes by to help.
     */
    private static void callHelp(int bx, int bz, Pending square) {
        com.jeladastudios.ftsgeology.util.IdleHands.call(HANDS, () -> {
            if (!square.isDone()) help(bx, bz, square);
        });
    }

    /** Where a length has to start for a square to list it: {x0, z0, x1, z1}. */
    private static double[] rectangle(int bx, int bz) {
        double edge = reach() + RiverPieces.STEP * horizontal + 1.0;
        return new double[]{bx * (double) BLOCK - edge, bz * (double) BLOCK - edge,
                (bx + 1) * (double) BLOCK + edge, (bz + 1) * (double) BLOCK + edge};
    }

    /** The lattice cells a square asks: {i0, i1, j0, j1}. */
    private static int[] cells(DrainageLattice l, RiverPieces pc, double[] r) {
        // What a node draws stays in its own cell, well inside two lattice cells of it; a lake's water reaches a few
        // grid steps past its own cells.
        double m = 1.7 * l.cell;
        // LOOSE_RIVERS: a bent river strays from its cells, a big one by several of them.
        if (pc.loose) m += RiverSwing.REACH * RiverSwing.RULER_MOST;
        // FILL_EDGES: a lake reaches further where it fills a bay worn into a filled plain.
        m = Math.max(m, 1.7 * l.cell + pc.bayReach());
        return new int[]{(int) Math.floor((r[0] - m) / l.cell), (int) Math.floor((r[2] + m) / l.cell),
                (int) Math.floor((r[1] - m) / l.cell), (int) Math.floor((r[3] + m) / l.cell)};
    }

    /** Whether a cell lies too far off a square for even its bent river to reach it (LOOSE_RIVERS). */
    private static boolean farOff(DrainageLattice l, RiverPieces pc, long k, double[] r) {
        if (!pc.loose) return false;
        int i = DrainageLattice.ki(k), j = DrainageLattice.kj(k);
        double near = 1.7 * l.cell;
        double off = Math.max(Math.max(r[0] - (i + 1) * l.cell, i * l.cell - r[2]), Math.max(r[1] - (j + 1) * l.cell, j * l.cell - r[3]));
        return off > near && !pc.strays(k, off, near);
    }

    /** Every length that starts within reach of this square, and every lake whose water reaches it. */
    private static Square buildBlock(int bx, int bz) {
        DrainageLattice l = lattice;
        RiverPieces pc = pieces;
        if (l == null || pc == null) return EMPTY;
        double[] r = rectangle(bx, bz);
        double x0 = r[0], z0 = r[1], x1 = r[2], z1 = r[3];
        int[] c = cells(l, pc, r);
        int i0 = c[0], i1 = c[1], j0 = c[2], j1 = c[3];
        List<Point> out = new ArrayList<>();
        List<RiverPieces.LakeMask> lakes = new ArrayList<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        double lx0 = bx * (double) BLOCK, lx1 = (bx + 1) * (double) BLOCK;
        double lz0 = bz * (double) BLOCK, lz1 = (bz + 1) * (double) BLOCK;
        // Where Streams draws the streams, only the trunks are the network's (RiverSystem.trunksOnly).
        boolean trunks = com.jeladastudios.ftsgeology.worldgen.terrain.RiverSystem.trunksOnly();
        for (int j = j0; j <= j1; j++) {
            for (int i = i0; i <= i1; i++) {
                long k = DrainageLattice.key(i, j);
                if (pc.bayReach() > 0) {
                    RiverPieces.LakeMask mask = pc.maskOf(k);
                    if (mask != null && mask.covers(lx0, lz0, lx1, lz1) && seen.add(mask.owner)) lakes.add(mask);
                }
                if (pc.loose) {
                    if (farOff(l, pc, k, r)) continue;
                    for (Point p : pc.isRiver(k) ? pc.endOf(k) : NONE) {
                        if (p.x >= x0 && p.x < x1 && p.z >= z0 && p.z < z1) out.add(p);
                    }
                }
                for (Point p : pc.of(k)) {
                    if (trunks && !pc.trunk(p.node)) continue;
                    // A river's end is taken with its own cell, above, whichever cell drew it.
                    if (pc.loose && p.kind == RiverPieces.JOIN && pc.drawnFor(k, p.node)) continue;
                    if (p.x >= x0 && p.x < x1 && p.z >= z0 && p.z < z1) out.add(p);
                }
                RiverPieces.LakeMask mask = pc.maskOf(k);
                if (mask != null && mask.covers(lx0, lz0, lx1, lz1) && seen.add(mask.owner)) lakes.add(mask);
            }
        }
        if (out.isEmpty() && lakes.isEmpty()) return EMPTY;
        // In one order, whichever thread built the square.
        lakes.sort(java.util.Comparator.comparingLong(a -> a.owner));
        Point[] points = out.toArray(NONE);
        RiverPieces.LakeMask[] masks = lakes.toArray(new RiverPieces.LakeMask[0]);
        return new Square(points, masks, oxbows && !trunks ? oxbow(bx, bz, points, masks, null) : null);
    }

    /** How far a bend left behind keeps off a drawn lake, blocks. */
    private static final double OXBOW_LAKE = 24.0;

    /** The bend a square's river has left (OXBOWS), or null. */
    private static Oxbow oxbow(int bx, int bz, Point[] points, RiverPieces.LakeMask[] masks, Oxbow.Tally tally) {
        DrainageLattice.Ground g = ground;
        if (g == null) return null;
        return Oxbow.of(openSeed, bx, bz, BLOCK, points, (x, z) -> {
            for (RiverPieces.LakeMask m : masks) {
                if (m.depthAt(x, z) > 0 || m.distanceToWater(x, z, OXBOW_LAKE) <= OXBOW_LAKE) return true;
            }
            return false;
        }, g, SEA, tally);
    }

    /** The bend left behind that a column belongs to, its water, its banks or its silted ends; null for none. */
    private static Oxbow oxbowAt(int x, int z) {
        if (!oxbows || lattice == null) return null;
        Oxbow o = block(Math.floorDiv(x, BLOCK), Math.floorDiv(z, BLOCK)).oxbow;
        return o != null && o.holds(x, z) ? o : null;
    }

    /** The dry ground at a column with the bank and the silted hollow of a bend left behind in it (OXBOWS); never raised. */
    public static double oxbowGround(int x, int z, double ground) {
        Oxbow o = oxbowAt(x, z);
        return o == null ? ground : o.dry(x, z, ground);
    }

    /** The top block of the water of the bend left behind whose bed or bank a column is (OXBOWS); MIN_VALUE for none. */
    public static int oxbowWater(int x, int z) {
        Oxbow o = oxbowAt(x, z);
        return o == null || !o.owns(x, z) ? Integer.MIN_VALUE : o.water;
    }

    /** Whether a column is the bed or the bank of a bend left behind (OXBOWS): silt and soil, never a face of rock. */
    public static boolean oxbowBank(int x, int z) {
        return oxbowWater(x, z) != Integer.MIN_VALUE;
    }

    /** The bends the rivers round here have left, a line each, and how much river is gentle and winding enough for one. */
    public static List<String> oxbows(int cx, int cz, int half) {
        List<String> out = new ArrayList<>();
        if (!oxbows) {
            out.add("No oxbow lakes in this world: a relief world made since OXBOWS has them.");
            return out;
        }
        Oxbow.Tally t = new Oxbow.Tally();
        long spent = 0;
        int squares = 0;
        for (int bx = Math.floorDiv(cx - half, BLOCK); bx <= Math.floorDiv(cx + half, BLOCK); bx++) {
            for (int bz = Math.floorDiv(cz - half, BLOCK); bz <= Math.floorDiv(cz + half, BLOCK); bz++) {
                Square s = block(bx, bz);
                squares++;
                long t0 = System.nanoTime();
                Oxbow o = oxbow(bx, bz, s.points, s.lakes, t);
                spent += System.nanoTime() - t0;
                if (o != null) out.add(o.toString());
            }
        }
        out.add(String.format(Locale.ROOT, "oxbows within %d of %d,%d: %d in %d squares, %d asked, %.1f km of river fit for one; refused: out of the "
                        + "square %d, by a river %d, too far %d, by a lake %d, ground low %d, high %d; %.2f ms a square", half, cx, cz, t.made, squares,
                t.asked, t.fit / 1000.0, t.square, t.river_, t.far, t.lake, t.low, t.high, spent / 1e6 / Math.max(1, squares)));
        return out;
    }

    // === Reports ============================================================

    /** What the model has done so far, for the log line. */
    public static String summary() {
        DrainageLattice l = lattice;
        RiverPieces pc = pieces;
        if (l == null || pc == null) return "no river network";
        return String.format(Locale.ROOT,
                "%d channel nodes (%d joins, %d with nothing to join, %d not traced, %d dam samples, %d gorge lengths, %d spring eyes, %d inlets cut through a bar (%d open, %d big, %d shut), %d plunge pools, %d backwater points, %d held under a "
                        + "bank, %d swung round to come in at an angle), %d lakes drawn (%d on a plain cut through, %d narrows cut between parts, %d parts left apart, %d tunnel points between parts, %d cascades between parts, %d dam points closing a rim), %d mouths (%d cut through a berm, %d lengths ramped to the sea floor), %d sinks, %d cells sunk into a cave; %d hollows (%d closed), %d lakes, %d ground reads "
                        + "and %d on the grid; %d ways drawn as one curve, %d cornered; %d squares in %.0f ms, slowest %.0f ms; %d points at a designed water, %d designed falls; %d river falls (%d steep runs, %d too low to fall, %d ended at the river they join); %d lake falls laid as a ramp; %d lakes seated at the lip their river leaves over, %.1f blocks down on average (%d left with no hollow of their own, %d that would have lost most of their water); %d falls at a break in the ground, %d cascade steps, %d steps left at a join",
                pc.channels.sum(), pc.joins.sum(), pc.dryJoins.sum(), pc.fallbacks.sum(), pc.dams.sum(), pc.gorges.sum(), pc.eyes.sum(), pc.inlets.sum(), pc.inletOpen.sum(), pc.inletBig.sum(), pc.inletShut.sum(), pc.pools.sum(), pc.backwater.sum(),
                pc.bankClamps.sum(), pc.steered.sum(), pc.lakeMasks.sum(), pc.plainLakes.sum(), pc.lakeStraits.sum(), pc.lakeApart.sum(), pc.lakeTunnels.sum(), pc.cascaded.sum(), pc.lakeDams.sum(), pc.mouths.sum(), pc.berms.sum(), pc.ramped.sum(), pc.sinks.sum(), pc.sunk.sum(), l.pitsFoundCount(),
                l.closedCount(), l.lakesCount(), l.readsCount(), pc.gridReads.sum(), pc.curved.sum(), pc.cornered.sum(), SQUARES.sum(),
                SQUARE_NANOS.sum() / 1e6, SLOWEST.get() / 1e6, pc.designedPoints.sum(), pc.designedFalls.sum(),
                pc.riverFalls.sum(), pc.fallRuns.sum(), pc.fallsShort.sum(), pc.fallEnds.sum(), pc.sillRamps.sum(), pc.lakeSeats.sum(),
                pc.lakeSeats.sum() == 0 ? 0.0 : pc.lakeSeatDrop.sum() / 10.0 / pc.lakeSeats.sum(), pc.lakeSeatNone.sum(),
                pc.lakeSeatLost.sum(), pc.fallBreaksLaid.sum(), pc.fallSteps.sum(), pc.fallSeams.sum());
    }

    /** How much of the ground round here the rivers and lakes hold, and how much of that is under water. */
    public static String report(int cx, int cz, int half, int step) {
        int samples = 0, channel = 0, wet = 0, lake = 0;
        for (int x = cx - half; x <= cx + half; x += step) {
            for (int z = cz - half; z <= cz + half; z += step) {
                samples++;
                At a = at(x, z);
                if (a.distance == Double.MAX_VALUE || !a.inChannel()) continue;
                if (a.lake) lake++; else channel++;
                if (a.water > SEA && a.floor() <= a.water - 0.5) wet++;
            }
        }
        return String.format(Locale.ROOT,
                "rivers within %d of %d,%d every %d: %d samples, %d in a channel (%.2f%%), %d under a lake (%.2f%%), "
                        + "%d under water (wet share %.2f); %s",
                half, cx, cz, step, samples, channel, 100.0 * channel / samples, lake, 100.0 * lake / samples, wet,
                channel + lake == 0 ? 0 : wet / (double) (channel + lake), summary());
    }

    /**
     * A fingerprint of every length and disc that starts in a square round here. The same world has to give the same
     * number whichever order its chunks were made in and however many threads made them.
     */
    public static String hash(int cx, int cz, int half) {
        long h = 0xcbf29ce484222325L;
        int n = 0;
        for (int bx = Math.floorDiv(cx - half, BLOCK); bx <= Math.floorDiv(cx + half, BLOCK); bx++) {
            for (int bz = Math.floorDiv(cz - half, BLOCK); bz <= Math.floorDiv(cz + half, BLOCK); bz++) {
                for (Point p : block(bx, bz).points()) {
                    // A length is listed in every square it reaches; it is counted in the one it starts in.
                    if (Math.floorDiv((int) Math.floor(p.x), BLOCK) != bx || Math.floorDiv((int) Math.floor(p.z), BLOCK) != bz) continue;
                    if (Math.abs(p.x - cx) > half || Math.abs(p.z - cz) > half) continue;
                    n++;
                    for (float v : new float[]{p.x, p.z, p.ex, p.ez, p.water, p.waterEnd, p.bed, p.bedEnd, p.halfWidth, p.fromHead, p.cut, p.cutEnd}) {
                        h = (h ^ Float.floatToIntBits(v)) * 0x100000001b3L;
                    }
                    h = (h ^ p.kind) * 0x100000001b3L;
                    h = (h ^ p.under) * 0x100000001b3L;
                }
                for (RiverPieces.LakeMask m : block(bx, bz).lakes()) h = m.hash((h ^ m.owner) * 0x100000001b3L);
            }
        }
        return String.format(Locale.ROOT, "rivers hash within %d of %d,%d: %d lengths, %016x", half, cx, cz, n, h);
    }

    /**
     * Every length of water that starts in a square round here, as it is laid: its node, its kind (channel, lake disc,
     * join), where it starts and ends, the water and the bed at each end, its half width and whether it runs
     * underground. In the order the squares hold them. For finding where two lengths meet at different waters: the
     * audit follows the nodes, and a step between a lake's own way out and the river that takes it on is in neither.
     */
    public static List<String> points(int cx, int cz, int half) {
        List<String> out = new ArrayList<>();
        if (lattice == null || pieces == null) return out;
        String[] kinds = {"channel", "lake", "join"};
        for (int bx = Math.floorDiv(cx - half, BLOCK); bx <= Math.floorDiv(cx + half, BLOCK); bx++) {
            for (int bz = Math.floorDiv(cz - half, BLOCK); bz <= Math.floorDiv(cz + half, BLOCK); bz++) {
                for (Point p : block(bx, bz).points()) {
                    // A length is listed in every square it reaches; it is written by the one it starts in.
                    if (Math.floorDiv((int) Math.floor(p.x), BLOCK) != bx || Math.floorDiv((int) Math.floor(p.z), BLOCK) != bz) continue;
                    if (Math.abs(p.x - cx) > half || Math.abs(p.z - cz) > half) continue;
                    out.add(String.format(Locale.ROOT, "%d %s %.1f %.1f -> %.1f %.1f water %.2f -> %.2f bed %.2f -> %.2f half %.2f%s",
                            p.node, p.kind >= 0 && p.kind < kinds.length ? kinds[p.kind] : "kind" + p.kind, p.x, p.z, p.ex, p.ez,
                            p.water, p.waterEnd, p.bed, p.bedEnd, p.halfWidth, p.sunk() ? " sunk" : ""));
                }
            }
        }
        return out;
    }

    /** Whether a segment's end lies on another segment, within a block: the two meet there. */
    private static boolean endsOn(double[] a, double[] b) {
        double bx = b[2] - b[0], bz = b[3] - b[1], l2 = bx * bx + bz * bz;
        double t = l2 < 1e-12 ? 0 : Math.max(0, Math.min(1, ((a[2] - b[0]) * bx + (a[3] - b[1]) * bz) / l2));
        return Math.hypot(b[0] + bx * t - a[2], b[1] + bz * t - a[3]) < 1.0;
    }

    /**
     * The rivers round here as lines, for measuring their shapes against real rivers': a line per river node, its
     * channel in the order the water runs. Each line is the node, the node it drains to, the area it drains in square
     * blocks, its half width, then the points. For test commands.
     */
    public static List<String> lines(int cx, int cz, int half) {
        DrainageLattice l = lattice;
        RiverPieces pc = pieces;
        List<String> out = new ArrayList<>();
        if (l == null || pc == null) return out;
        out.add(String.format(Locale.ROOT, "#box %d %d %d %d", cx - half, cz - half, cx + half, cz + half));
        out.add(String.format(Locale.ROOT, "#cell %.3f", l.cell));
        int i0 = (int) Math.floor((cx - half) / l.cell), i1 = (int) Math.floor((cx + half) / l.cell);
        int j0 = (int) Math.floor((cz - half) / l.cell), j1 = (int) Math.floor((cz + half) / l.cell);
        StringBuilder sb = new StringBuilder();
        for (int j = j0; j <= j1; j++) {
            for (int i = i0; i <= i1; i++) {
                long k = DrainageLattice.key(i, j);
                if (l.isSea(k) || !pc.isRiver(k)) continue;
                Point first = null;
                sb.setLength(0);
                float lx = Float.NaN, lz = Float.NaN, hw = 0;
                int n = 0;
                for (Point p : pc.of(k)) {
                    if (p.kind != RiverPieces.CHANNEL || p.sunk()) continue;
                    if (first == null) first = p;
                    if (n == 0 || Math.abs(p.x - lx) > 0.05f || Math.abs(p.z - lz) > 0.05f) {
                        sb.append(String.format(Locale.ROOT, " %.1f %.1f", p.x, p.z));
                        n++;
                    }
                    sb.append(String.format(Locale.ROOT, " %.1f %.1f", p.ex, p.ez));
                    n++;
                    lx = p.ex;
                    lz = p.ez;
                    hw = Math.max(hw, p.halfWidth);
                }
                if (first == null || n < 2) continue;
                long r = l.receiver(k);
                out.add(String.format(Locale.ROOT, "%d %d %.0f %.2f", k, r == Long.MIN_VALUE ? 0 : r,
                        l.area(k) * l.cell * l.cell, hw) + sb);
            }
        }
        return out;
    }

    /**
     * The water each river and lake round a point is laid at, node by node, for test commands: a river node's ground,
     * the level the water is drawn at over it, what it runs into and the water its channel starts and ends at; a lake
     * node's ground, its fill and the water its lake is drawn at.
     */
    public static List<String> levels(int cx, int cz, int half) {
        DrainageLattice l = lattice;
        RiverPieces pc = pieces;
        List<String> out = new ArrayList<>();
        if (l == null || pc == null) return out;
        int i0 = (int) Math.floor((cx - half) / l.cell), i1 = (int) Math.floor((cx + half) / l.cell);
        int j0 = (int) Math.floor((cz - half) / l.cell), j1 = (int) Math.floor((cz + half) / l.cell);
        for (int j = j0; j <= j1; j++) {
            for (int i = i0; i <= i1; i++) {
                long k = DrainageLattice.key(i, j);
                if (l.isSea(k)) continue;
                if (pc.underLake(k)) {
                    RiverPieces.LakeMask m = pc.maskOf(k);
                    out.add(String.format(Locale.ROOT, "lake node %d at %.0f,%.0f: ground %.1f, fill %.1f, drawn at %s, area %d",
                            k, l.x(k), l.z(k), l.g(k), l.fill(k), m == null ? "-" : String.format(Locale.ROOT, "%.1f", m.water), l.area(k)));
                    continue;
                }
                if (!pc.isRiver(k)) continue;
                Point first = null, last = null;
                for (Point p : pc.of(k)) {
                    if (p.kind != RiverPieces.CHANNEL) continue;
                    if (first == null) first = p;
                    last = p;
                }
                long r = l.receiver(k);
                String into = r == Long.MIN_VALUE ? "nothing" : l.isSea(r) ? "the sea"
                        : String.format(Locale.ROOT, "node %d (%s, ground %.1f, level %.1f)", r, pc.underLake(r) ? "lake" : "river", l.g(r), pc.level(r));
                out.add(String.format(Locale.ROOT, "river node %d at %.0f,%.0f: ground %.1f, level %.1f, area %d, into %s; channel %s",
                        k, l.x(k), l.z(k), l.g(k), pc.level(k), l.area(k), into,
                        first == null ? "none" : String.format(Locale.ROOT, "from %.1f at %.0f,%.0f to %.1f at %.0f,%.0f",
                                first.water, first.x, first.z, last.waterEnd, last.ex, last.ez)));
            }
        }
        return out;
    }

    /**
     * Where the rivers round here reach the sea, biggest first: the end of each river's last channel length, its water
     * there and its drainage area in nodes. For test commands.
     */
    public static List<String> mouths(int cx, int cz, int half, int max) {
        DrainageLattice l = lattice;
        RiverPieces pc = pieces;
        List<String> out = new ArrayList<>();
        if (l == null || pc == null) return out;
        int i0 = (int) Math.floor((cx - half) / l.cell), i1 = (int) Math.floor((cx + half) / l.cell);
        int j0 = (int) Math.floor((cz - half) / l.cell), j1 = (int) Math.floor((cz + half) / l.cell);
        List<double[]> found = new ArrayList<>();
        for (int j = j0; j <= j1; j++) {
            for (int i = i0; i <= i1; i++) {
                long k = DrainageLattice.key(i, j);
                if (l.isSea(k) || !pc.isRiver(k)) continue;
                long r = l.receiver(k);
                if (r == Long.MIN_VALUE || !l.isSea(r)) continue;
                Point last = null;
                for (Point p : pc.of(k)) if (p.kind == RiverPieces.CHANNEL) last = p;
                if (last == null) continue;
                found.add(new double[]{last.ex, last.ez, last.waterEnd, l.area(k)});
            }
        }
        found.sort((a, b) -> Double.compare(b[3], a[3]));
        for (int n = 0; n < Math.min(max, found.size()); n++) {
            double[] f = found.get(n);
            out.add(String.format(Locale.ROOT, "%.0f %.0f (water %.1f, area %.0f)", f[0], f[1], f[2], f[3]));
        }
        return out;
    }

    /**
     * The last lengths of the rivers round here that reach the sea, biggest first: the river's own channel through
     * the node before the sea, then on through the sea node as far as it was carried, each length in the order the
     * water runs. For measuring what a mouth looks like once built.
     */
    public static List<List<Point>> mouthPaths(int cx, int cz, int half, int max) {
        DrainageLattice l = lattice;
        RiverPieces pc = pieces;
        List<List<Point>> out = new ArrayList<>();
        if (l == null || pc == null) return out;
        int i0 = (int) Math.floor((cx - half) / l.cell), i1 = (int) Math.floor((cx + half) / l.cell);
        int j0 = (int) Math.floor((cz - half) / l.cell), j1 = (int) Math.floor((cz + half) / l.cell);
        List<long[]> found = new ArrayList<>();
        for (int j = j0; j <= j1; j++) {
            for (int i = i0; i <= i1; i++) {
                long k = DrainageLattice.key(i, j);
                if (l.isSea(k) || !pc.isRiver(k)) continue;
                long r = l.receiver(k);
                if (r == Long.MIN_VALUE || !l.isSea(r)) continue;
                found.add(new long[]{k, r, Double.doubleToLongBits(l.area(k))});
            }
        }
        found.sort((a, b) -> Double.compare(Double.longBitsToDouble(b[2]), Double.longBitsToDouble(a[2])));
        for (long[] f : found) {
            if (out.size() >= max) break;
            List<Point> own = new ArrayList<>();
            for (Point p : pc.of(f[0])) if (p.kind == RiverPieces.CHANNEL && !p.sunk()) own.add(p);
            if (own.isEmpty()) continue;
            // Back from the last length as far as the lengths join up, then on through the sea node's.
            List<Point> path = new ArrayList<>();
            Point last = own.get(own.size() - 1);
            path.add(last);
            for (int n = own.size() - 2; n >= 0; n--) {
                Point p = own.get(n), next = path.get(0);
                if (Math.abs(p.ex - next.x) > 0.05f || Math.abs(p.ez - next.z) > 0.05f) break;
                path.add(0, p);
            }
            Point[] sea = pc.of(f[1]);
            for (int guard = 0; guard < sea.length; guard++) {
                Point end = path.get(path.size() - 1), hit = null;
                for (Point p : sea) {
                    if (Math.abs(p.x - end.ex) <= 0.05f && Math.abs(p.z - end.ez) <= 0.05f
                            && (Math.abs(p.ex - p.x) > 1e-3f || Math.abs(p.ez - p.z) > 1e-3f)) {
                        hit = p;
                        break;
                    }
                }
                if (hit == null) break;
                path.add(hit);
            }
            out.add(path);
        }
        return out;
    }

    /**
     * Where the rivers round here start and end, as drawn (round 209): a head with nothing above it, and each river's
     * last length by what it runs into -- the sea, a drawn lake, another river (all fine), a lake that drew nothing, a
     * node no river was drawn through, nothing at all -- and the lengths sunk into karst. A test of rivers that stop dead.
     */
    public static String endSurvey(int cx, int cz, int half, int worst) {
        DrainageLattice l = lattice;
        RiverPieces pc = pieces;
        if (l == null || pc == null) return "no river network";
        int i0 = (int) Math.floor((cx - half) / l.cell), i1 = (int) Math.floor((cx + half) / l.cell);
        int j0 = (int) Math.floor((cz - half) / l.cell), j1 = (int) Math.floor((cz + half) / l.cell);
        String[] kinds = {"sea", "lake", "river", "lake undrawn", "not drawn", "nothing", "sunk"};
        int[] count = new int[kinds.length];
        List<List<String>> where = new ArrayList<>();
        for (int k = 0; k < kinds.length; k++) where.add(new ArrayList<>());
        int heads = 0, dryEnds = 0, wayEnds = 0;
        String firstDry = "";
        double headHalf = 0, headMin = Double.MAX_VALUE, headMax = 0;
        List<String> wideHeads = new ArrayList<>();
        for (int j = j0; j <= j1; j++) {
            for (int i = i0; i <= i1; i++) {
                long k = DrainageLattice.key(i, j);
                if (l.isSea(k) || !pc.isRiver(k)) continue;
                Point first = null, last = null;
                boolean sunk = false;
                for (Point p : pc.of(k)) {
                    if (p.kind != RiverPieces.CHANNEL) continue;
                    if (first == null) first = p;
                    last = p;
                    sunk |= p.sunk();
                }
                if (last == null) continue;
                if (pc.riverDonors(k, null).length == 0) {
                    heads++;
                    if (first.halfWidth >= 2.0 && wideHeads.size() < worst) wideHeads.add(String.format(java.util.Locale.ROOT,
                            "%.0f,%.0f w%.1f half %.1f", first.x, first.z, first.water, first.halfWidth));
                    headHalf += first.halfWidth;
                    headMin = Math.min(headMin, first.halfWidth);
                    headMax = Math.max(headMax, first.halfWidth);
                }
                long r = l.receiver(k);
                int c;
                if (sunk) c = 6;
                else if (r == Long.MIN_VALUE) c = 5;
                else if (l.isSea(r)) c = 0;
                else if (pc.underLake(r)) {
                    RiverPieces.LakeMask m = pc.maskOf(r);
                    c = m == null || m.wi == 0 ? 3 : 1;
                    if (pc.runsOn(r)) wayEnds++;
                    else if (pc.endsDry(r)) {
                        if (dryEnds++ == 0) firstDry = String.format(java.util.Locale.ROOT, " (first at %.0f,%.0f half %.1f)", last.ex, last.ez, last.halfWidth);
                    }
                } else if (pc.isRiver(r)) c = 2;
                else c = 4;
                count[c]++;
                if (where.get(c).size() < worst) where.get(c).add(String.format(java.util.Locale.ROOT, "%.0f,%.0f w%.1f half %.1f",
                        last.ex, last.ez, last.waterEnd, last.halfWidth));
            }
        }
        StringBuilder sb = new StringBuilder(String.format(java.util.Locale.ROOT,
                "river ends within %d of %d,%d: heads %d (half width at the head %.1f mean, %.1f-%.1f)", half, cx, cz, heads,
                heads == 0 ? 0 : headHalf / heads, heads == 0 ? 0 : headMin, headMax));
        for (int c = 0; c < kinds.length; c++) sb.append("; ").append(kinds[c]).append(' ').append(count[c]);
        for (int c = 3; c < kinds.length; c++) if (!where.get(c).isEmpty()) sb.append(" | ").append(kinds[c]).append(": ").append(String.join("; ", where.get(c)));
        if (!wideHeads.isEmpty()) sb.append(" | heads 2+ half wide: ").append(String.join("; ", wideHeads));
        // A lake's end is only as good as the water near it (DRY_LAKE_WAYS): the lake may stand hundreds of blocks off.
        sb.append(String.format(java.util.Locale.ROOT, " | lake ends with no water in reach %d%s, run on over dry cells %d", dryEnds, firstDry, wayEnds));
        return sb.toString();
    }

    /**
     * How the rivers round here meet, as drawn (round 251): for each river brought into another, the angle between
     * the way it runs over its last blocks and the way the river it joins runs where they meet -- 0 running along with
     * it, 90 square to it, over 90 against it -- and how much of that river's course is left in the cell past the
     * meeting, the room a join would have to slide down it. A test of joins that turn square, or hook back, to meet.
     */
    public static String joinSurvey(int cx, int cz, int half, int worst) {
        DrainageLattice l = lattice;
        RiverPieces pc = pieces;
        if (l == null || pc == null) return "no river network";
        int i0 = (int) Math.floor((cx - half) / l.cell), i1 = (int) Math.floor((cx + half) / l.cell);
        int j0 = (int) Math.floor((cz - half) / l.cell), j1 = (int) Math.floor((cz + half) / l.cell);
        int[] bands = {30, 45, 60, 75, 90, 105};
        int[] count = new int[bands.length + 1];
        int joins = 0, cramped = 0;
        List<double[]> all = new ArrayList<>();
        for (int j = j0; j <= j1; j++) {
            for (int i = i0; i <= i1; i++) {
                long k = DrainageLattice.key(i, j);
                if (l.isSea(k) || !pc.isRiver(k)) continue;
                Point[] ps = pc.of(k);
                for (int q = 0; q < ps.length; q++) {
                    Point p = ps[q];
                    // A join's last length: the next is not the same river's join carried on.
                    if (p.kind != RiverPieces.JOIN) continue;
                    if (q + 1 < ps.length && ps[q + 1].kind == RiverPieces.JOIN && ps[q + 1].node == p.node
                            && same(ps[q + 1].x, ps[q + 1].z, p.ex, p.ez)) continue;
                    // The way it comes in: from some sixteen blocks back along its own lengths to its end.
                    double bx = p.x, bz = p.z;
                    for (int b = q - 1; b >= 0 && Math.hypot(p.ex - bx, p.ez - bz) < 16.0; b--) {
                        if (ps[b].kind != RiverPieces.JOIN || ps[b].node != p.node || !same(ps[b].ex, ps[b].ez, bx, bz)) break;
                        bx = ps[b].x;
                        bz = ps[b].z;
                    }
                    double ax = p.ex - bx, az = p.ez - bz, al = Math.hypot(ax, az);
                    if (al < 1e-6) continue;
                    // The river it joins: the cell's own course, at its length nearest the join's end.
                    Point trunk = null;
                    double best = Double.MAX_VALUE;
                    for (Point c : ps) {
                        if (c.kind != RiverPieces.CHANNEL) continue;
                        double ux = c.ex - c.x, uz = c.ez - c.z, len2 = ux * ux + uz * uz;
                        double t = len2 < 1e-9 ? 0 : Math.max(0, Math.min(1, ((p.ex - c.x) * ux + (p.ez - c.z) * uz) / len2));
                        double d = Math.hypot(c.x + ux * t - p.ex, c.z + uz * t - p.ez);
                        if (d < best) {
                            best = d;
                            trunk = c;
                        }
                    }
                    if (trunk == null) continue;
                    // The room: the course from the meeting on to where it leaves the cell.
                    double room = 0;
                    boolean on = false;
                    for (Point c : ps) {
                        if (c.kind != RiverPieces.CHANNEL) continue;
                        double ux = c.ex - c.x, uz = c.ez - c.z, len = Math.hypot(ux, uz);
                        if (c == trunk) {
                            double t = len < 1e-6 ? 0 : Math.max(0, Math.min(1, ((p.ex - c.x) * ux + (p.ez - c.z) * uz) / (len * len)));
                            room = len * (1 - t);
                            on = true;
                        } else if (on) {
                            room += len;
                        }
                    }
                    double tx = trunk.ex - trunk.x, tz = trunk.ez - trunk.z, tl = Math.hypot(tx, tz);
                    if (tl < 1e-6) continue;
                    double angle = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, (ax * tx + az * tz) / (al * tl)))));
                    joins++;
                    int band = 0;
                    while (band < bands.length && angle >= bands[band]) band++;
                    count[band]++;
                    if (room < 24.0) cramped++;
                    all.add(new double[]{angle, p.ex, p.ez, room, p.halfWidth, trunk.halfWidth});
                }
            }
        }
        all.sort((a, b) -> Double.compare(b[0], a[0]));
        StringBuilder sb = new StringBuilder(String.format(java.util.Locale.ROOT,
                "river joins within %d of %d,%d: %d", half, cx, cz, joins));
        String[] names = {"under 30", "30-45", "45-60", "60-75", "75-90", "90-105", "over 105"};
        for (int b = 0; b < names.length; b++) sb.append("; ").append(names[b]).append(' ').append(count[b]);
        sb.append(String.format(java.util.Locale.ROOT, "; with under 24 blocks of the joined river left in the cell %d", cramped));
        if (!all.isEmpty()) {
            sb.append(" | most against:");
            for (int n = 0; n < Math.min(worst, all.size()); n++) {
                double[] a = all.get(n);
                sb.append(String.format(java.util.Locale.ROOT, " %.0f,%.0f %.0f deg room %.0f half %.1f into %.1f;", a[1], a[2], a[0], a[3], a[4], a[5]));
            }
        }
        return sb.toString();
    }

    /**
     * The rivers out of the lakes round here, as drawn: how far under its lake's water each river stands while it
     * still runs within its own half width and {@code near} blocks of that lake's water, through the lake's own
     * outflow node and the next {@code downstream} nodes. A test of the outlets (round 208): a river that keeps beside
     * its lake but under it leaves the lake standing over it.
     */
    public static String outletSurvey(int cx, int cz, int half, double near, int downstream, int worst) {
        DrainageLattice l = lattice;
        RiverPieces pc = pieces;
        if (l == null || pc == null) return "no river network";
        int i0 = (int) Math.floor((cx - half) / l.cell), i1 = (int) Math.floor((cx + half) / l.cell);
        int j0 = (int) Math.floor((cz - half) / l.cell), j1 = (int) Math.floor((cz + half) / l.cell);
        int outlets = 0, lowOutlets = 0, nearPts = 0, lowPts = 0, laterLow = 0;
        int[] hist = new int[6];
        // Round 243: how far the river out of each lake has come down 60 blocks on, and its biggest steps.
        int[] early = new int[5], steps = new int[5];
        List<double[]> bigSteps = new ArrayList<>();
        String[] earlyBins = {"<2", "2-4", "4-6", "6-10", "10+"}, stepBins = {"<1", "1-2", "2-4", "4-8", "8+"};
        String[] bins = {"0-2", "3-5", "6-10", "11-20", "21-40", ">40"};
        List<double[]> bad = new ArrayList<>();
        for (int j = j0; j <= j1; j++) {
            for (int i = i0; i <= i1; i++) {
                long k = DrainageLattice.key(i, j);
                if (l.isSea(k) || !pc.isRiver(k)) continue;
                long[] ds = pc.riverDonors(k, null);
                if (ds.length == 0 || !pc.underLake(ds[0])) continue;
                RiverPieces.LakeMask mask = pc.maskOf(ds[0]);
                if (mask == null || mask.wi == 0) continue;
                outlets++;
                // Down the outflow and the rivers on from it, across their hand-offs: the water 60 blocks on, and the
                // biggest single step (along a length, or between one length's end and the next's start) in 100.
                double run = 0, at60 = Double.NaN, prev = mask.water, big = 0, bigAt = 0, bigX = 0, bigZ = 0;
                long w0 = k;
                walk:
                for (int hop = 0; hop < 4 && w0 != Long.MIN_VALUE && !l.isSea(w0) && pc.isRiver(w0); hop++) {
                    for (Point p : pc.of(w0)) {
                        if (p.kind != RiverPieces.CHANNEL || p.sunk() || p.node != w0) continue;
                        double ln = Math.hypot(p.ex - p.x, p.ez - p.z);
                        double here = Math.max(prev - p.water, p.water - p.waterEnd);
                        if (here > big) {
                            big = here;
                            bigAt = run;
                            bigX = p.x;
                            bigZ = p.z;
                        }
                        prev = p.waterEnd;
                        if (Double.isNaN(at60) && run + ln >= 60.0) {
                            at60 = p.water + (p.waterEnd - p.water) * (ln < 1e-6 ? 0 : (60.0 - run) / ln);
                        }
                        run += ln;
                        if (run >= 100.0) break walk;
                    }
                    w0 = l.receiver(w0);
                }
                if (Double.isNaN(at60)) at60 = prev;
                double dr = mask.water - at60;
                early[dr < 2 ? 0 : dr < 4 ? 1 : dr < 6 ? 2 : dr < 10 ? 3 : 4]++;
                steps[big < 1 ? 0 : big < 2 ? 1 : big < 4 ? 2 : big < 8 ? 3 : 4]++;
                if (big >= 4) bigSteps.add(new double[]{big, bigX, bigZ, bigAt, mask.water});
                double most = 0, mx = 0, mz = 0;
                long v = k;
                for (int step = 0; step <= downstream && v != Long.MIN_VALUE && !l.isSea(v) && pc.isRiver(v); step++) {
                    for (Point p : pc.of(v)) {
                        if (p.kind != RiverPieces.CHANNEL || p.sunk()) continue;
                        double d = mask.distanceToWater(p.x, p.z, p.halfWidth + near + mask.grid);
                        if (d > p.halfWidth + near) continue;
                        nearPts++;
                        double drop = mask.water - p.water;
                        if (drop >= 3) {
                            lowPts++;
                            if (step > 0) laterLow++;
                        }
                        if (drop > most) {
                            most = drop;
                            mx = p.x;
                            mz = p.z;
                        }
                    }
                    v = l.receiver(v);
                }
                int b = most < 3 ? 0 : most < 6 ? 1 : most < 11 ? 2 : most < 21 ? 3 : most < 41 ? 4 : 5;
                hist[b]++;
                if (most >= 3) {
                    lowOutlets++;
                    bad.add(new double[]{most, mx, mz, mask.water});
                }
            }
        }
        bad.sort((a, b) -> Double.compare(b[0], a[0]));
        StringBuilder sb = new StringBuilder(String.format(java.util.Locale.ROOT,
                "lake outlets within %d of %d,%d (near %.0f, %d nodes on): %d, %d stand 3+ under their lake beside it;"
                        + " near points %d, 3+ under %d (%d past the outflow node); most under:",
                half, cx, cz, near, downstream, outlets, lowOutlets, nearPts, lowPts, laterLow));
        for (int b = 0; b < bins.length; b++) sb.append(' ').append(bins[b]).append('=').append(hist[b]);
        sb.append("; down from the lake 60 blocks on:");
        for (int b = 0; b < earlyBins.length; b++) sb.append(' ').append(earlyBins[b]).append('=').append(early[b]);
        sb.append("; biggest step in 100 blocks:");
        for (int b = 0; b < stepBins.length; b++) sb.append(' ').append(stepBins[b]).append('=').append(steps[b]);
        bigSteps.sort((a, b) -> Double.compare(b[0], a[0]));
        sb.append("; steps of 4+:");
        for (int q = 0; q < Math.min(worst, bigSteps.size()); q++) {
            double[] w = bigSteps.get(q);
            sb.append(String.format(java.util.Locale.ROOT, " %.0f,%.0f lake %.1f step %.1f at %.0f;", w[1], w[2], w[4], w[0], w[3]));
        }
        sb.append("; worst:");
        for (int q = 0; q < Math.min(worst, bad.size()); q++) {
            double[] w = bad.get(q);
            sb.append(String.format(java.util.Locale.ROOT, " %.0f,%.0f lake %.1f under %.1f;", w[1], w[2], w[3], w[0]));
        }
        return sb.toString();
    }

    /** The ground with a mountain added to it, for {@link #coneProbe}: the ground's height at a column in, the new out. */
    public interface Lift {
        double lifted(int x, int z, double ground);
    }

    /**
     * Round 244, a measurement only: what the rivers within {@code reach} blocks of {@code cx, cz} would be if the
     * ground they are traced on had a mountain added to it ({@code lift}: a large volcano's cone), beside what they are
     * now. A second lattice and second pieces are made over the lifted ground, their own and thrown away after: the
     * world's network is not touched. For each: blocks of channel in the mountain's inner half, its middle and its
     * outer fifth; of those, how much runs outward from the middle (radial streams) and how much inward (a river
     * passing under); the lakes within 1.3 times the reach, their area and the deepest. Relief world only.
     */
    public static String coneProbe(int cx, int cz, int reach, Lift lift) {
        DrainageLattice l0 = lattice;
        RiverPieces p0 = pieces;
        DrainageLattice.Ground g0 = ground;
        if (l0 == null || p0 == null || g0 == null) return "no river network";
        if (!com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()) return "the relief world only";
        double h = horizontal;
        DrainageLattice.Ground g2 = new DrainageLattice.Ground() {
            @Override
            public double heightAt(int x, int z) {
                return lift.lifted(x, z, g0.heightAt(x, z));
            }

            @Override
            public double latticeHeight(int x, int z) {
                double raw = g0.heightAt(x, z), up = lift.lifted(x, z, raw);
                return up > raw ? up : g0.latticeHeight(x, z);
            }

            @Override
            public double designedWater(double x, double z) {
                return g0.designedWater(x, z);
            }

            @Override
            public boolean designNear(double x, double z, double far) {
                return g0.designNear(x, z, far);
            }

            @Override
            public boolean wet(int x, int z) {
                double raw = g0.heightAt(x, z);
                return !(lift.lifted(x, z, raw) > raw) && g0.wet(x, z);
            }

            @Override
            public double heldUnder(int x, int z, double floor, double spill, int nodes) {
                return g0.heldUnder(x, z, floor, spill, nodes);
            }

            @Override
            public double floor(int x, int z) {
                double raw = g0.heightAt(x, z), up = lift.lifted(x, z, raw);
                return up > raw ? up : g0.floor(x, z);
            }

            @Override
            public boolean soluble(int x, int z, double groundHere) {
                return g0.soluble(x, z, groundHere);
            }
        };
        long t0 = System.nanoTime();
        double[] now = coneCount(l0, p0, cx, cz, reach);
        long t1 = System.nanoTime();
        DrainageLattice l2 = new DrainageLattice(g2, openSeed, CELL * h, SEA - SHORE, MAX_POPS, AREA_CAP, 0.0, CAPTURE, CAPTURE_LEAST);
        if (seaMouths()) l2.ponds();
        RiverPieces p2 = new RiverPieces(l2, g2, h, p0.areaMin);
        double[] with = coneCount(l2, p2, cx, cz, reach);
        long t2 = System.nanoTime();
        return String.format(Locale.ROOT, "now: %s (%.1f s); with the cone in the ground: %s (%.1f s)",
                coneLine(now), (t1 - t0) / 1e9, coneLine(with), (t2 - t1) / 1e9);
    }

    private static String coneLine(double[] c) {
        return String.format(Locale.ROOT, "channel inner %.0f, middle %.0f, outer %.0f blocks (outward %.0f, inward %.0f); "
                        + "%.0f lakes, %.0f columns, deepest %.1f", c[0], c[1], c[2], c[3], c[4], c[5], c[6], c[7]);
    }

    /** See {@link #coneProbe}: inner, middle, outer, outward, inward, lakes, lake columns, deepest lake. */
    private static double[] coneCount(DrainageLattice l, RiverPieces pc, int cx, int cz, int reach) {
        double[] c = new double[8];
        int wide = (int) Math.ceil(reach * 1.3);
        int i0 = (int) Math.floor((cx - wide) / l.cell), i1 = (int) Math.floor((cx + wide) / l.cell);
        int j0 = (int) Math.floor((cz - wide) / l.cell), j1 = (int) Math.floor((cz + wide) / l.cell);
        java.util.Set<Long> lakes = new java.util.HashSet<>();
        for (int j = j0; j <= j1; j++) {
            for (int i = i0; i <= i1; i++) {
                long k = DrainageLattice.key(i, j);
                if (l.isSea(k)) continue;
                if (pc.underLake(k)) {
                    RiverPieces.LakeMask m = pc.maskOf(k);
                    if (m != null && m.wi > 0 && lakes.add(m.owner)) {
                        c[5]++;
                        c[6] += m.area();
                        c[7] = Math.max(c[7], m.water - m.bed);
                    }
                    continue;
                }
                if (!pc.isRiver(k)) continue;
                for (Point p : pc.of(k)) {
                    if (p.kind != RiverPieces.CHANNEL || p.sunk() || p.node != k) continue;
                    double mx = (p.x + p.ex) * 0.5, mz = (p.z + p.ez) * 0.5;
                    double d = Math.hypot(mx - cx, mz - cz);
                    if (d > reach) continue;
                    double ax = p.ex - p.x, az = p.ez - p.z, len = Math.hypot(ax, az);
                    if (len < 1e-6) continue;
                    double t = d / reach;
                    c[t < 0.5 ? 0 : t < 0.8 ? 1 : 2] += len;
                    if (d > 1e-6) {
                        double dot = (ax * (mx - cx) + az * (mz - cz)) / (len * d);
                        if (dot > 0.3) c[3] += len;
                        else if (dot < -0.3) c[4] += len;
                    }
                }
            }
        }
        return c;
    }

    /**
     * The rivers round here checked against what they promise: no two cross, none ends inland without a lake, the
     * water never rises downstream or stands over its bank, a river is never narrower below a confluence than the
     * widest river that joins it, and every lake drawn has a way out.
     */
    public static String audit(int cx, int cz, int half) {
        return audit(cx, cz, half, null);
    }

    /**
     * As {@link #audit(int, int, int)}, and with the world's own ground to hand -- whether a column holds water once
     * the generator has built it -- also how much of what the lattice calls the sea is dry land in the world, by how
     * far the raw ground lies under sea level, and how many rivers end at a mouth that is dry land.
     */
    public static String audit(int cx, int cz, int half, java.util.function.BiPredicate<Integer, Integer> wet) {
        DrainageLattice l = lattice;
        RiverPieces pc = pieces;
        if (l == null || pc == null) return "no river network";
        int i0 = (int) Math.floor((cx - half) / l.cell), i1 = (int) Math.floor((cx + half) / l.cell);
        int j0 = (int) Math.floor((cz - half) / l.cell), j1 = (int) Math.floor((cz + half) / l.cell);
        int channels = 0, heads = 0, mouths = 0, intoLakes = 0, sinks = 0, rising = 0, narrower = 0, overBank = 0;
        // Water that rises: along one length, from one length to the next of a node, or from a donor's end to this node.
        int risingIn = 0, risingBetween = 0, risingDonor = 0;
        String firstRising = "", firstOverBank = "";
        int lakes = 0, lakesNoWay = 0, land = 0, flooded = 0, mouthsDry = 0;
        List<Double> ratios = new ArrayList<>(), changes = new ArrayList<>(), depths = new ArrayList<>();
        String firstDryMouth = "";
        StringBuilder sinkAt = new StringBuilder();
        int[] byArea = new int[12];
        // The sea the lattice sees against the world's: by depth of the raw ground under the lattice's sea level, 0-1,
        // 1-2, 2-4, 4-8, 8-16 and deeper (sampled one node in four), the nodes and those dry in the world.
        int[] seaNodes = new int[6], seaDry = new int[6];
        if (wet != null) {
            for (int j = j0; j <= j1; j++) {
                for (int i = i0; i <= i1; i++) {
                    long k = DrainageLattice.key(i, j);
                    double under = l.sea - l.g(k);
                    if (under < 0) continue;
                    int b = under < 1 ? 0 : under < 2 ? 1 : under < 4 ? 2 : under < 8 ? 3 : under < 16 ? 4 : 5;
                    if (b >= 4 && ((i ^ j) & 3) != 0) continue;
                    seaNodes[b]++;
                    if (!wet.test((int) Math.floor(l.x(k)), (int) Math.floor(l.z(k)))) seaDry[b]++;
                }
            }
        }
        for (int j = j0; j <= j1; j++) {
            for (int i = i0; i <= i1; i++) {
                long k = DrainageLattice.key(i, j);
                if (l.isSea(k)) continue;
                land++;
                if (l.flooded(k)) { flooded++; continue; }
                int a = l.area(k);
                for (int b = 0; b < byArea.length && a >= (4 << b); b++) byArea[b]++;
            }
        }
        StringBuilder hist = new StringBuilder();
        for (int b = 0; b < byArea.length; b++) hist.append(' ').append(4 << b).append(':').append(byArea[b]);
        // How deep the hollows are: every lake in the square, drawn or not, by the depth of water over its floor.
        int[] byDepth = new int[6];
        int[] nodesByDepth = new int[6];
        java.util.Set<Long> anyLake = new java.util.HashSet<>();
        for (int j = j0; j <= j1; j++) {
            for (int i = i0; i <= i1; i++) {
                long k = DrainageLattice.key(i, j);
                if (l.isSea(k) || !l.flooded(k)) continue;
                DrainageLattice.Lake lake = l.lakeOf(k);
                if (lake == null || !anyLake.add(lake.owner)) continue;
                double floor = Double.MAX_VALUE;
                for (long m : lake.members) floor = Math.min(floor, l.g(m));
                double deep = lake.level - floor;
                int b = deep < 1 ? 0 : deep < 2 ? 1 : deep < 4 ? 2 : deep < 8 ? 3 : deep < 16 ? 4 : 5;
                byDepth[b]++;
                nodesByDepth[b] += lake.members.length;
            }
        }
        hist.append("; lakes by depth <1,<2,<4,<8,<16,more:");
        for (int b = 0; b < 6; b++) hist.append(' ').append(byDepth[b]).append('/').append(nodesByDepth[b]);
        java.util.Set<Long> seen = new java.util.HashSet<>();
        List<double[]> segs = new ArrayList<>();
        List<Long> owner = new ArrayList<>();
        int ends = 0, handed = 0, joinsSeen = 0, joinsDry = 0, dams = 0, gorged = 0;
        int turns = 0, turns45 = 0, turns60 = 0, tight = 0;
        double worstJoin = 0, worstX = 0, worstZ = 0;
        String unhanded = "";
        String firstHead = "";
        double highestHead = Double.NEGATIVE_INFINITY;
        for (int j = j0; j <= j1; j++) {
            for (int i = i0; i <= i1; i++) {
                long k = DrainageLattice.key(i, j);
                Point[] ps = pc.of(k);
                RiverPieces.LakeMask mask = pc.maskOf(k);
                if (mask != null && seen.add(mask.owner)) {
                    lakes++;
                    DrainageLattice.Lake lake = l.lakeOf(k);
                    boolean way = false;
                    for (long m : lake.members) {
                        long out = lake.next.get(m);
                        if (out != Long.MIN_VALUE && java.util.Arrays.binarySearch(lake.members, out) < 0) { way = true; break; }
                    }
                    if (!way) lakesNoWay++;
                }
                if (ps.length == 0) continue;
                widths(ps, ratios, changes, depths);
                for (int q = 0; q < ps.length; q++) {
                    Point p = ps[q];
                    if (p.lake()) continue;
                    boolean continues = q > 0 && same(p.x, p.z, ps[q - 1].ex, ps[q - 1].ez);
                    if (continues && p.kind == RiverPieces.CHANNEL && ps[q - 1].kind == RiverPieces.CHANNEL) {
                        double t = turn(ps[q - 1], p);
                        if (t >= 0) { turns++; if (t > 45) turns45++; if (t > 60) turns60++; if (tight(ps[q - 1], p, t)) tight++; }
                    }
                    boolean risesIn = p.waterEnd > p.water + 1e-3f, risesBetween = continues && p.water > ps[q - 1].waterEnd + 1e-3f;
                    if (risesIn || risesBetween) {
                        rising++;
                        if (risesIn) risingIn++;
                        else risingBetween++;
                        if (firstRising.isEmpty()) firstRising = String.format(Locale.ROOT, "; first at %.0f,%.0f %s %.1f to %.1f",
                                p.x, p.z, risesIn ? "along a length of kind " + p.kind : "between lengths",
                                risesIn ? p.water : ps[q - 1].waterEnd, risesIn ? p.waterEnd : p.water);
                    }
                    segs.add(new double[]{p.x, p.z, p.ex, p.ez, Math.max(p.water, p.waterEnd)});
                    owner.add(k);
                    // A dam is ground the cut does not reach: over the ordinary shave, and over the gorge where there is one.
                    double allowed = Math.max(RiverPieces.MAX_SHAVE, p.cut - (p.water - p.bed));
                    if (p.cut > 0) gorged++;
                    if (readGround(p.x, p.z) > p.water + allowed) dams++;
                    double dx = p.ex - p.x, dz = p.ez - p.z, len = Math.hypot(dx, dz);
                    if (len > 1e-6) {
                        // Where the cut wall reaches the surface: the ground there has to stand over the water.
                        double nx = -dz / len, nz = dx / len;
                        double out = p.halfWidth + (p.water - p.bed) / RiverPieces.WALL + 1.0;
                        double rim = Math.min(readGround(p.x + nx * out, p.z + nz * out),
                                readGround(p.x - nx * out, p.z - nz * out));
                        if (p.water > rim) {
                            overBank++;
                            if (firstOverBank.isEmpty()) firstOverBank = String.format(Locale.ROOT, " (first at %.0f,%.0f: water %.1f over a rim of %.1f)", p.x, p.z, p.water, rim);
                        }
                    }
                    // The end of a join has to be in water: the channel it joins, the lake or the sea.
                    boolean lastOfJoin = p.kind == RiverPieces.JOIN
                            && (q == ps.length - 1 || !same(ps[q + 1].x, ps[q + 1].z, p.ex, p.ez));
                    if (lastOfJoin) {
                        joinsSeen++;
                        double gap = joinGap(pc, k, ps, q, mask, l);
                        if (gap > 1.0) {
                            joinsDry++;
                            if (gap > worstJoin) { worstJoin = gap; worstX = p.ex; worstZ = p.ez; }
                        }
                    }
                }
                // Every river's end, and every lake's way out, has to be taken on by the node it runs into.
                Point last = null;
                for (Point p : ps) if (p.kind == RiverPieces.CHANNEL) last = p;
                long r = l.receiver(k);
                if (pc.isRiver(k) && last != null && r != Long.MIN_VALUE) {
                    ends++;
                    for (Point n : pc.of(r)) {
                        if (n.kind != RiverPieces.CHANNEL || !same(n.x, n.z, last.ex, last.ez)) continue;
                        double t = turn(last, n);
                        if (t >= 0) { turns++; if (t > 45) turns45++; if (t > 60) turns60++; if (tight(last, n, t)) tight++; }
                        break;
                    }
                    if (takenOn(pc.of(r), last.ex, last.ez) || pc.loose && takenOn(pc.endOf(k), last.ex, last.ez)) handed++;
                    else if (unhanded.isEmpty()) unhanded = String.format(Locale.ROOT, " (first at %.0f,%.0f)", last.ex, last.ez);
                }
                if (!pc.isRiver(k)) continue;
                channels++;
                if (ps[0].fromHead < 1e-3f) {
                    heads++;
                    if (ps[0].water > highestHead) {
                        highestHead = ps[0].water;
                        firstHead = String.format(Locale.ROOT, " (the highest at %.0f,%.0f, water %.0f)", ps[0].x, ps[0].z, ps[0].water);
                    }
                }
                double widest = 0;
                for (long d : l.donors(k)) {
                    // LOOSE_RIVERS: a river that joins comes in part of the way down, at its own place.
                    if (l.area(d) < pc.areaMin || pc.drawnFor(k, d) && pc.ways.main(k) != d) continue;
                    double wd;
                    if (pc.underLake(d)) wd = pc.level(d) - 1.0;
                    else {
                        Point end = null;
                        for (Point p : pc.of(d)) if (p.kind == RiverPieces.CHANNEL) end = p;
                        if (end == null) continue;
                        wd = end.waterEnd;
                        widest = Math.max(widest, end.halfWidth);
                    }
                    if (ps[0].water > wd + 1e-3) {
                        rising++;
                        risingDonor++;
                        if (firstRising.isEmpty()) firstRising = String.format(Locale.ROOT, "; first at %.0f,%.0f from a donor's end %.1f to %.1f",
                                ps[0].x, ps[0].z, wd, ps[0].water);
                    }
                }
                if (ps[0].halfWidth + 1e-3 < widest * RiverPieces.STEEP_NARROW) narrower++;
                if (r == Long.MIN_VALUE) {
                    sinks++;
                    if (sinks <= 3) sinkAt.append(String.format(Locale.ROOT, " %.0f,%.0f (ground %.1f%s)", l.x(k), l.z(k), l.g(k),
                            l.pit(k).closed ? ", closed" : ""));
                }
                else if (l.isSea(r)) {
                    mouths++;
                    if (wet != null && last != null) {
                        // Followed on through the sea node to where the river's water stops.
                        double ex = last.ex, ez = last.ez;
                        Point[] on = pc.of(r);
                        for (int step = 0; step < 64; step++) {
                            Point next = null;
                            for (Point n : on) if (!n.lake() && same(n.x, n.z, ex, ez)) { next = n; break; }
                            if (next == null) break;
                            ex = next.ex;
                            ez = next.ez;
                        }
                        if (!wet.test((int) Math.floor(ex), (int) Math.floor(ez))) {
                            mouthsDry++;
                            if (firstDryMouth.isEmpty()) firstDryMouth = String.format(Locale.ROOT, " (first at %.0f,%.0f)", ex, ez);
                        }
                    }
                }
                else if (pc.underLake(r)) intoLakes++;
            }
        }
        int crossings = 0, crossingsAtSea = 0;
        String firstCrossing = "";
        java.util.Map<Long, List<Integer>> grid = new java.util.HashMap<>();
        for (int s = 0; s < segs.size(); s++) {
            double[] a = segs.get(s);
            for (int gx = (int) Math.floor(Math.min(a[0], a[2]) / 16); gx <= (int) Math.floor(Math.max(a[0], a[2]) / 16); gx++) {
                for (int gz = (int) Math.floor(Math.min(a[1], a[3]) / 16); gz <= (int) Math.floor(Math.max(a[1], a[3]) / 16); gz++) {
                    grid.computeIfAbsent(ColumnCache.key(gx, gz), q -> new ArrayList<>()).add(s);
                }
            }
        }
        java.util.Set<Long> tested = new java.util.HashSet<>();
        for (List<Integer> cell : grid.values()) {
            for (int a = 0; a < cell.size(); a++) {
                for (int b = a + 1; b < cell.size(); b++) {
                    int sa = cell.get(a), sb = cell.get(b);
                    if (owner.get(sa).equals(owner.get(sb))) continue;
                    if (!tested.add(((long) Math.min(sa, sb) << 32) | Math.max(sa, sb))) continue;
                    double[] x = segs.get(sa), y = segs.get(sb);
                    if (!crosses(x, y)) continue;
                    // A way in that ends on the next node's course (SLANT_JOINS) meets it there: no crossing either.
                    if (endsOn(x, y) || endsOn(y, x)) continue;
                    // Two ways out through the same lagoon meet in the sea's own water: that is not a river crossing one.
                    if (x[4] <= l.sea + 1e-3 && y[4] <= l.sea + 1e-3) { crossingsAtSea++; continue; }
                    crossings++;
                    if (firstCrossing.isEmpty()) {
                        firstCrossing = String.format(Locale.ROOT, " (first at %.0f,%.0f, water %.1f and %.1f)",
                                x[0], x[1], x[4], y[4]);
                    }
                }
            }
        }
        return String.format(Locale.ROOT,
                "rivers audit within %d of %d,%d: %d channel nodes, %d heads%s, %d mouths, %d into lakes, %d ending inland; "
                        + "%d lakes (%d with no way out); crossings %d%s (%d more in the sea's water), rising %d (%d along a length, %d between lengths, %d from a donor%s), over the bank %d%s, narrower below a join %d; "
                        + "ends taken on %d of %d%s, joins %d (%d ending short of water, the worst %.1f at %.0f,%.0f), "
                        + "dam samples %d (%d lengths in a gorge); turns %d, over 45 degrees %d, over 60 %d, bends tighter than two widths %d; %d land nodes, %d under water, drained area at least%s; %s",
                half, cx, cz, channels, heads, firstHead, mouths, intoLakes, sinks, lakes, lakesNoWay, crossings, firstCrossing, crossingsAtSea, rising, risingIn, risingBetween, risingDonor, firstRising, overBank, firstOverBank,
                narrower, handed, ends, unhanded, joinsSeen, joinsDry, worstJoin, worstX, worstZ, dams, gorged, turns, turns45, turns60, tight, land, flooded,
                hist, summary())
                + (wet == null ? "" : String.format(Locale.ROOT,
                "; dry mouths %d of %d%s; sea nodes dry in the world by depth 0-1,1-2,2-4,4-8,8-16,deeper: %d/%d %d/%d %d/%d %d/%d %d/%d %d/%d",
                mouthsDry, mouths, firstDryMouth + (sinkAt.length() > 0 ? "; sinks at" + sinkAt : ""), seaDry[0], seaNodes[0], seaDry[1], seaNodes[1], seaDry[2], seaNodes[2],
                seaDry[3], seaNodes[3], seaDry[4], seaNodes[4], seaDry[5], seaNodes[5]))
                + shapes(ratios, changes, depths)
                + swallows(cx - half, cz - half, cx + half, cz + half);
    }

    /**
     * For the audit, a node's own channel: how far its width strays (widest over narrowest), the largest change of
     * width between two points per sixteen blocks of river, and the depth of its water over its bed at each point.
     */
    private static void widths(Point[] ps, List<Double> ratios, List<Double> changes, List<Double> depths) {
        double lo = Double.MAX_VALUE, hi = 0, steepest = 0;
        Point prev = null;
        int n = 0;
        for (Point p : ps) {
            if (p.kind != RiverPieces.CHANNEL || p.sunk()) continue;
            n++;
            lo = Math.min(lo, p.halfWidth);
            hi = Math.max(hi, p.halfWidth);
            depths.add((double) (p.water - p.bed));
            if (prev != null) {
                double d = Math.hypot(p.x - prev.x, p.z - prev.z);
                if (d > 1e-3) steepest = Math.max(steepest, 2.0 * Math.abs(p.halfWidth - prev.halfWidth) * 16.0 / d);
            }
            prev = p;
        }
        if (n < 2) return;
        ratios.add(hi / lo);
        changes.add(steepest);
    }

    private static String shapes(List<Double> ratios, List<Double> changes, List<Double> depths) {
        if (ratios.isEmpty()) return "";
        java.util.Collections.sort(ratios);
        java.util.Collections.sort(changes);
        java.util.Collections.sort(depths);
        return String.format(Locale.ROOT,
                "; channel widths over %d courses: widest/narrowest median %.2f, 90%% %.2f, max %.2f; change of width per 16 blocks 90%% %.2f, max %.2f; depth of water median %.1f, 90%% %.1f, max %.1f",
                ratios.size(), at(ratios, 0.5), at(ratios, 0.9), at(ratios, 1.0), at(changes, 0.9), at(changes, 1.0),
                at(depths, 0.5), at(depths, 0.9), at(depths, 1.0));
    }

    private static double at(List<Double> sorted, double q) {
        return sorted.get(Math.min(sorted.size() - 1, (int) Math.floor(q * (sorted.size() - 1) + 0.5)));
    }

    /** How many rivers sink in a box, and where the first few do, for the audit. */
    private static String swallows(int x0, int z0, int x1, int z1) {
        int n = 0;
        StringBuilder at = new StringBuilder();
        for (Point p : swallowHeads(sunkNear(x0, z0, x1, z1))) {
            if (p.x < x0 || p.x > x1 || p.z < z0 || p.z > z1) continue;
            if (n++ < 8) at.append(String.format(Locale.ROOT, " %.0f,%.0f", p.x, p.z));
        }
        return String.format(Locale.ROOT, "; swallow holes %d%s", n, n > 0 ? " at" + at : "");
    }

    /** Whether a turn between two lengths bends on a circle less than two channel widths across. */
    private static boolean tight(Point a, Point b, double degrees) {
        if (degrees < 5) return false;
        double len = 0.5 * (Math.hypot(a.ex - a.x, a.ez - a.z) + Math.hypot(b.ex - b.x, b.ez - b.z));
        double radius = len / Math.toRadians(degrees);
        return radius < 4.0 * Math.max(a.halfWidth, b.halfWidth);
    }

    /** The angle in degrees one length turns from the one before, or -1 where either has no length. */
    private static double turn(Point a, Point b) {
        double ax = a.ex - a.x, az = a.ez - a.z, bx = b.ex - b.x, bz = b.ez - b.z;
        double la = Math.hypot(ax, az), lb = Math.hypot(bx, bz);
        if (la < 1e-6 || lb < 1e-6) return -1;
        double c = Math.max(-1.0, Math.min(1.0, (ax * bx + az * bz) / (la * lb)));
        return Math.toDegrees(Math.acos(c));
    }

    /** Whether the node a river runs into draws something that starts where the river ends. */
    private static boolean takenOn(Point[] next, double x, double z) {
        for (Point p : next) if (same(p.x, p.z, x, z)) return true;
        return false;
    }

    /**
     * How far short of water the join ending at {@code ps[q]} stops: 0 where it ends on the channel it joins, in the
     * lake or under the sea. A lake's way out starts in the lake and ends where the next river takes it on, so it is
     * not a join into anything and counts as 0.
     */
    private static double joinGap(RiverPieces pc, long owner, Point[] ps, int q, RiverPieces.LakeMask mask,
                                  DrainageLattice l) {
        int first = q;
        while (first > 0 && ps[first - 1].kind == RiverPieces.JOIN && same(ps[first].x, ps[first].z, ps[first - 1].ex, ps[first - 1].ez)) {
            first--;
        }
        Point end = ps[q];
        if (mask != null) {
            if (mask.depthAt(ps[first].x, ps[first].z) > 0) return 0.0;
            if (mask.depthAt(end.ex, end.ez) > 0) return 0.0;
        }
        // A way over a lake's dry cells ends where the next member's cell takes it on.
        if (pc.runsOn(owner)) return 0.0;
        double best = l.isSea(owner) ? Math.max(0.0, readGround(end.ex, end.ez) - l.sea) : Double.MAX_VALUE;
        for (int i = 0; i < ps.length; i++) {
            if (i >= first && i <= q) continue;
            Point p = ps[i];
            if (p.lake()) continue;
            double ax = p.ex - p.x, az = p.ez - p.z, len2 = ax * ax + az * az;
            double t = len2 < 1e-12 ? 0 : Math.max(0, Math.min(1, ((end.ex - p.x) * ax + (end.ez - p.z) * az) / len2));
            best = Math.min(best, Math.hypot(p.x + ax * t - end.ex, p.z + az * t - end.ez));
        }
        // LOOSE_RIVERS: a bent river ends in whatever water of another it meets first, drawn by any cell round here.
        if (best > 1.0 && pc.drawnFor(owner, end.node)) {
            for (Point p : block(Math.floorDiv((int) Math.floor(end.ex), BLOCK), Math.floorDiv((int) Math.floor(end.ez), BLOCK)).points()) {
                if (p.lake() || p.node == end.node) continue;
                double ax = p.ex - p.x, az = p.ez - p.z, len2 = ax * ax + az * az;
                double t = len2 < 1e-12 ? 0 : Math.max(0, Math.min(1, ((end.ex - p.x) * ax + (end.ez - p.z) * az) / len2));
                best = Math.min(best, Math.hypot(p.x + ax * t - end.ex, p.z + az * t - end.ez));
            }
        }
        // SLANT_JOINS: a way in may end on the course of the node its river runs on to.
        long on = best > 1.0 && !l.isSea(owner) ? l.receiver(owner) : Long.MIN_VALUE;
        if (on != Long.MIN_VALUE) {
            for (Point p : pc.of(on)) {
                if (p.kind != RiverPieces.CHANNEL) continue;
                double ax = p.ex - p.x, az = p.ez - p.z, len2 = ax * ax + az * az;
                double t = len2 < 1e-12 ? 0 : Math.max(0, Math.min(1, ((end.ex - p.x) * ax + (end.ez - p.z) * az) / len2));
                best = Math.min(best, Math.hypot(p.x + ax * t - end.ex, p.z + az * t - end.ez));
            }
        }
        return best;
    }

    private static double readGround(double x, double z) {
        DrainageLattice.Ground g = ground;
        return g == null ? Double.MAX_VALUE : g.heightAt((int) Math.floor(x), (int) Math.floor(z));
    }

    /** Whether two lengths cross anywhere but at a shared end. */
    private static boolean crosses(double[] a, double[] b) {
        if (same(a[0], a[1], b[0], b[1]) || same(a[0], a[1], b[2], b[3]) || same(a[2], a[3], b[0], b[1])
                || same(a[2], a[3], b[2], b[3])) return false;
        double d1 = orient(b, a[0], a[1]), d2 = orient(b, a[2], a[3]), d3 = orient(a, b[0], b[1]), d4 = orient(a, b[2], b[3]);
        return d1 * d2 < -1e-6 && d3 * d4 < -1e-6;
    }

    private static boolean same(double x1, double z1, double x2, double z2) {
        return Math.abs(x1 - x2) < 1e-3 && Math.abs(z1 - z2) < 1e-3;
    }

    private static double orient(double[] s, double x, double z) {
        return (s[2] - s[0]) * (z - s[1]) - (s[3] - s[1]) * (x - s[0]);
    }
}
