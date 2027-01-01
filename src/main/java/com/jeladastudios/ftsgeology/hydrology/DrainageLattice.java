// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.util.ColumnCache;
import com.jeladastudios.ftsgeology.util.SetCache;
import com.jeladastudios.ftsgeology.util.SeedHash;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.Arrays;
import java.util.concurrent.atomic.LongAdder;

/**
 * Where water goes, worked out on a lattice of valley points laid over the ground.
 *
 * <p>Every cell of a square grid holds one node: of four points jittered round the cell's quarters, the lowest, so a
 * node sits in whatever valley crosses its cell. Nodes are joined to their four neighbours and, across each square of
 * four nodes, by the one diagonal that lies inside it. That makes a planar triangulation, and since water only ever
 * moves along its edges, two rivers drawn on it cannot cross.</p>
 *
 * <p>Water leaves a node by its steepest way down. A node with none is a pit, and a pit is a lake: it fills until it
 * spills at the lowest point of its rim. The rim is found by a search out from the pit in order of the height the
 * water has to climb to get there, stopping at the first node lower than the pit's floor. Where that node's own water
 * ends in a lake that stands higher still, the two are one lake at the higher level. Worked out this way, pit by pit,
 * the water surface everywhere is the one a filling of the whole map at once would give, and it can be asked for at
 * any place in any order.</p>
 *
 * <p>Nothing here knows about Minecraft: the ground is a function of two coordinates, so the whole model can be
 * checked against an exact global filling on a made-up island.</p>
 */
public final class DrainageLattice {

    /** The ground, in blocks, with no river cut into it. */
    public interface Ground {
        double heightAt(int x, int z);

        /**
         * The ground as the lattice reads it, for its nodes and sills: the ground itself, but where a narrow valley the
         * world means to drain through (Yellowstone's canyon) is narrower than the lattice's own step, that valley read
         * wide enough to be found. Read only by the lattice; the river's own course and its banks read the ground.
         */
        default double latticeHeight(int x, int z) {
            return heightAt(x, z);
        }

        /**
         * The water a river is meant to stand at here, in blocks, where the world lays it out by design (Yellowstone's
         * canyon and its falls); NaN everywhere else, where the river finds its own level.
         */
        default double designedWater(double x, double z) {
            return Double.NaN;
        }

        /** Whether {@link #designedWater} may answer anywhere within {@code far} blocks: one cheap question for many. */
        default boolean designNear(double x, double z, double far) {
            return true;
        }

        /**
         * Whether the world holds water over its ground here. Asked only where the ground above lies a little under sea
         * level, which it reads too smoothly to tell a shallow sea from a plain standing just out of the water.
         */
        default boolean wet(int x, int z) {
            return true;
        }

        /**
         * The level a hollow whose deepest point is here holds its water at, where that is under its brim: an arid
         * basin's lake loses to the air what its rivers bring before it can fill and spill. Given the hollow's floor, the
         * level it would spill at and how many nodes lie under that level; NaN where it fills and spills.
         */
        default double heldUnder(int x, int z, double floor, double spill, int nodes) {
            return Double.NaN;
        }

        /**
         * The top of the ground here as the generator builds it, before any channel is cut, near the sea's level; NaN
         * where it does not know. The raw ground reads a shallow sea's floor a few blocks lower than it is built.
         */
        default double floor(int x, int z) {
            return Double.NaN;
        }

        /**
         * Whether the ground here is a large volcano's body, which carries no river of the network's (CONE_RIVERS): the
         * water that falls on it runs down it to the rivers round its foot.
         */
        default boolean barred(double x, double z) {
            return false;
        }

        /** Whether the ground here is a large volcano's body or lies right beside its foot, where no river's bend goes either. */
        default boolean atFoot(double x, double z) {
            return false;
        }

        /** Whether a lake here is one a large volcano may have turned, whose dammed side is rounded off (CONE_RIVERS). */
        default boolean besideFoot(double x, double z) {
            return false;
        }

        /** Whether the rock under the ground here dissolves, for a river to sink into it. See {@link Karst}. */
        default boolean soluble(int x, int z, double ground) {
            return false;
        }
    }

    // === Settings ===========================================================

    /** Nodes to a side of a cached tile. */
    static final int TILE = 16;
    /** How far a node's four candidates may wander from their quarter, as a share of the cell. */
    private static final double JITTER = 0.08;
    /**
     * How far under sea level the ground has to lie to be the sea whatever the world builds over it. Nearer the surface
     * the ground here is read off the offset alone, and the world's own surface stands up to several blocks over it:
     * measured on both world types, over half the nodes a block under the line and a tenth of those four to eight
     * under were dry land in the world, and from eight down almost none. Taken for the sea, a low plain took every
     * river crossing it in and ended it in the middle of the grass.
     */
    private static final double SURE_SEA = 8.0;
    /**
     * The most nodes a water under the sea line may cover and still be a pond and not the sea, when a lattice is told to
     * look ({@link #ponds}): sixty-four, some four hundred thousand square blocks in the relief world, a water six
     * hundred blocks across.
     */
    static final int POND_MOST = 64;
    /**
     * How far over the sea line the lowest ground between a pond and the sea may stand for the water to be led on over
     * it, in blocks. Past that the pond is a basin of its own behind a hill, and the rivers end in it as they did.
     */
    static final double POND_RIM = 12.0;
    /** How many nodes the search for a pond's way to the sea may take before the pond is left as it is. */
    private static final int POND_POPS = 4096;
    /** How far under the ground half way along an edge the water may still pass there: a channel cuts that much. */
    private static final double SILL_CUT = 8.0;

    private final Ground ground;
    private final long seed;
    /** Blocks between nodes. */
    final double cell;
    /** Sea level: a node this low is the sea. */
    final double sea;
    /** How many nodes the search round a pit may take before the pit is called closed. */
    private final int maxPops;
    /** Where catchment area stops being counted, in nodes. */
    final int areaCap;
    /** Whether a small water under the sea line, closed off from the sea, is a pond the rivers run on through. */
    private volatile boolean ponds;

    /**
     * Up to four thousand tiles of ten kilobytes (round 181): with half as many, a big basin's tiles were thrown out and
     * worked out again while its rivers were still being drawn.
     */
    private final SetCache<Tile> tiles = new SetCache<>(10);
    private final SetCache<Pit> pits = new SetCache<>(10);
    private final SetCache<Lake> lakes = new SetCache<>(8);

    // Counters, for the log line and the audit.
    final LongAdder pitsFound = new LongAdder(), closedPits = new LongAdder(), lakesBuilt = new LongAdder(),
            groundReads = new LongAdder();
    /** Ponds under the sea line found ({@link #ponds}): led on to the sea, and left behind a hill with no way out. */
    final LongAdder pondsLed = new LongAdder(), pondsShut = new LongAdder();

    public long pitsFoundCount() {
        return pitsFound.sum();
    }

    public long closedCount() {
        return closedPits.sum();
    }

    public long lakesCount() {
        return lakesBuilt.sum();
    }

    public long readsCount() {
        return groundReads.sum();
    }

    /**
     * How freely the water picks its way down: 0, the steepest edge always; above 0, any edge down, picked by the
     * node's own hash with a weight of its slope to this power. On a broad even slope the steepest edge is the same one
     * node after node, and a river ran down the lattice's axis for tens of kilometres; picked this way it wanders round
     * the fall line, and the streams beside it run into it at a slant instead of beside it all the way down.
     */
    private final double wander;

    /**
     * How much bigger a river beside a node, lower than it, has to be for the node's water to go into it rather than on
     * down its own slope; 0 for never. Down a broad slope the steepest way down is the slope's own, and every stream
     * ran beside the next down it, joining the big river at a slant kilometres on, a comb of parallel streams on every
     * valley floor; real streams fall into the river beside them (round 168).
     */
    private final double capture;
    /** The least a river taking another in this way drains, in nodes. */
    private final int captureLeast;

    public DrainageLattice(Ground ground, long seed, double cell, double sea, int maxPops, int areaCap) {
        this(ground, seed, cell, sea, maxPops, areaCap, 0.0);
    }

    public DrainageLattice(Ground ground, long seed, double cell, double sea, int maxPops, int areaCap, double wander) {
        this(ground, seed, cell, sea, maxPops, areaCap, wander, 0.0, 0);
    }

    public DrainageLattice(Ground ground, long seed, double cell, double sea, int maxPops, int areaCap, double wander,
                           double capture, int captureLeast) {
        this.ground = ground;
        this.seed = seed;
        this.cell = cell;
        this.sea = sea;
        this.maxPops = maxPops;
        this.areaCap = areaCap;
        this.wander = wander;
        this.capture = capture;
        this.captureLeast = captureLeast;
    }

    /**
     * Tells the lattice to look at every water under the sea line before it calls it the sea (SEA_MOUTHS): a hollow of
     * a coastal plain whose floor lies a few blocks under the line reads as the sea to a node, and a river that reached
     * it ended there, in a pond of its own a hundred blocks short of the waves. A water of no more than
     * {@link #POND_MOST} nodes with a low way to the sea is ground just out of the water instead, as the dry ground
     * under the line is, and the rivers run on through it. Called once, before the lattice is asked anything.
     */
    public DrainageLattice ponds() {
        ponds = true;
        return this;
    }

    long seed() {
        return seed;
    }

    // === Nodes ==============================================================

    public static long key(int i, int j) {
        return ColumnCache.key(i, j);
    }

    public static int ki(long key) {
        return (int) key;
    }

    public static int kj(long key) {
        return (int) (key >>> 32);
    }

    /** Neighbour slots: east, north, west, south, then the four diagonals. */
    static final int[] DI = {1, 0, -1, 0, 1, -1, -1, 1};
    static final int[] DJ = {0, 1, 0, -1, 1, 1, -1, -1};

    private static final byte UNKNOWN = -2, NONE = -1;
    /** A raw receiver that says "pit". */
    private static final byte PIT = -3;
    /** A flow receiver that says "ask the lake". */
    private static final byte LAKE = -4;

    static final class Tile {
        final float[] x = new float[TILE * TILE], z = new float[TILE * TILE], g = new float[TILE * TILE];
        /** Nodes the world leaves dry under the sea line, lifted just out of it as they were placed. */
        final boolean[] lifted = new boolean[TILE * TILE];
        /**
         * Sills of the edges a node owns: east, north, and the diagonal of the square it is the south-west corner of. NaN
         * where not asked yet: a sill is a read of the ground, two fifths of all a tile takes, and most are never wanted.
         */
        final float[] sillE = new float[TILE * TILE], sillN = new float[TILE * TILE], sillD = new float[TILE * TILE];
        /** Which diagonal that square has: south-west to north-east, or south-east to north-west. */
        final boolean[] rising = new boolean[TILE * TILE];
        // What has been worked out so far. Every value is a pure function of the node, so a race only repeats work.
        final byte[] raw = new byte[TILE * TILE], flow = new byte[TILE * TILE], taken = new byte[TILE * TILE];
        final float[] fill = new float[TILE * TILE];
        /** The nodes that drain through a node; under -1 where only so many are known of (that many or more), -1 not asked. */
        final short[] area = new short[TILE * TILE], slopeArea = new short[TILE * TILE];
        /** Whether a node under the sea line is the sea or a pond's: 0 where not asked yet. */
        final byte[] water = new byte[TILE * TILE];

        Tile() {
            Arrays.fill(raw, UNKNOWN);
            Arrays.fill(flow, UNKNOWN);
            Arrays.fill(taken, UNKNOWN);
            Arrays.fill(fill, Float.NaN);
            Arrays.fill(area, (short) -1);
            Arrays.fill(slopeArea, (short) -1);
        }
    }

    /**
     * How far the ground under a node is lifted or lowered by a smooth micro-relief, in blocks, and over how many nodes
     * it rolls.
     *
     * <p>Vanilla's height curves have flat steps, and on one of them the ground is exactly level: node after node the
     * same height to the last bit, so none has a lower neighbour and the water has nowhere to go. A river that reached
     * such a plain stopped in the middle of the grass. A third of a block of gentle roll is what steers a river over
     * a real floodplain too; the hollows it makes are a fraction of a block deep, so they are cut through, not
     * filled into lakes.</p>
     */
    private static final double ROLL = 0.35, ROLL_NODES = 5.0;

    /** Where a node stands and how high: the lowest of four jittered points in its cell. {x, z, height, lifted 1 or 0} */
    private double[] place(int i, int j) {
        long h = SeedHash.hash(seed, i, j, 0x7A3DL);
        double best = Double.MAX_VALUE, bx = 0, bz = 0;
        for (int c = 0; c < 4; c++) {
            long hc = SeedHash.mix(h ^ (0x51L * (c + 1)));
            double ox = ((c & 1) == 0 ? -0.25 : 0.25) + (SeedHash.rand01(hc) * 2 - 1) * JITTER;
            double oz = ((c & 2) == 0 ? -0.25 : 0.25) + (SeedHash.rand01(SeedHash.mix(hc ^ 0x9EL)) * 2 - 1) * JITTER;
            int px = (int) Math.floor((i + 0.5 + ox) * cell), pz = (int) Math.floor((j + 0.5 + oz) * cell);
            double y = read(px, pz);
            if (y < best) {
                best = y;
                bx = px + 0.5;
                bz = pz + 0.5;
            }
        }
        // The roll, and a last hair of the node's own hash so that no two nodes are ever exactly level.
        double roll = ROLL * roll(i, j) + 1e-3 * (SeedHash.rand01(SeedHash.mix(h ^ 0x3C1L)) - 0.5);
        double g = best + roll;
        // Ground just under the line that the world leaves dry stands just out of the water, in the same order it lay
        // in: the sea's own level would take it for the sea, and left under it, it drained nowhere -- the sea stands
        // over it -- and every river that reached it stopped there.
        if (g <= sea && g > sea - SURE_SEA && !ground.wet((int) Math.floor(bx), (int) Math.floor(bz))) {
            g = sea + 1.0 + (g - (sea - SURE_SEA)) / SURE_SEA;
            return new double[]{bx, bz, g, 1.0};
        }
        return new double[]{bx, bz, g, 0.0};
    }

    /** Smooth value noise over the node lattice, in [-1, 1]. */
    private double roll(int i, int j) {
        double fx = i / ROLL_NODES, fz = j / ROLL_NODES;
        int x0 = (int) Math.floor(fx), z0 = (int) Math.floor(fz);
        double tx = fx - x0, tz = fz - z0;
        tx = tx * tx * (3 - 2 * tx);
        tz = tz * tz * (3 - 2 * tz);
        double a = lattice(x0, z0), b = lattice(x0 + 1, z0), c = lattice(x0, z0 + 1), d = lattice(x0 + 1, z0 + 1);
        double top = a + (b - a) * tx, bottom = c + (d - c) * tx;
        return top + (bottom - top) * tz;
    }

    private double lattice(int x, int z) {
        return SeedHash.rand01(SeedHash.hash(seed, x, z, 0x2A11L)) * 2 - 1;
    }

    private double read(int x, int z) {
        groundReads.increment();
        return ground.latticeHeight(x, z);
    }

    /**
     * How deep this lattice lies ({@link com.jeladastudios.ftsgeology.util.IdleHands.Shared#depth}): 0 for the rivers', and
     * more for each whose own ground its ground is read from, the valleys' under the rivers' and the basins' under those.
     * What is worked out for one never waits for one over it.
     */
    private volatile int layer;

    /** This lattice, as one that others' ground is read from ({@link #layer}). */
    public DrainageLattice under(int layer) {
        this.layer = layer;
        return this;
    }

    /** The most idle workers called to a tile one thread is about to work out ({@link TileWork}). */
    private static final int HANDS = 5;

    private Tile tile(int ti, int tj) {
        long k = key(ti, tj);
        Tile t = tiles.get(k);
        if (t != null) return t;
        // Every slow question comes through here before long, so a start map that has been closed is left here.
        com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.previewStep();
        TileWork mine = new TileWork(ti, tj);
        java.util.concurrent.CompletableFuture<Tile> theirs = tilesBuilding.putIfAbsent(k, mine);
        if (theirs == null) {
            // A search round a hollow goes from tile to tile, each wanted before the next is known: idle workers take lines.
            com.jeladastudios.ftsgeology.util.IdleHands.call(HANDS, mine::help);
            com.jeladastudios.ftsgeology.util.IdleHands.share(mine);
            try {
                return once(tilesBuilding, k, tiles, mine, mine::build);
            } finally {
                com.jeladastudios.ftsgeology.util.IdleHands.done(mine);
            }
        }
        if (theirs instanceof TileWork w) w.help();
        return waited(theirs, k, tiles, () -> new TileWork(ti, tj).build());
    }

    // === Once ===============================================================

    /**
     * Something worked out once while every other thread that asks for it waits (round 185). The caches miss the
     * same key on every worker at once: the parallel features' twenty threads at a new basin each ran the whole
     * search round its pit, tens of thousands of steps, and each built the same tiles on the way. Nothing worked out
     * here asks for its own kind on the same lattice while it is being worked out, so no two of these wait on each
     * other; a lake's mask asks for the masks of the lakes above it, which the water's one way down keeps from
     * waiting back. Should a wait outlast a minute all the same, the thread works the thing out itself: the same
     * answer, only later.
     */
    static <T> T once(java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.CompletableFuture<T>> building,
                      long k, SetCache<T> cache, java.util.function.Supplier<T> make) {
        java.util.concurrent.CompletableFuture<T> mine = new java.util.concurrent.CompletableFuture<>();
        java.util.concurrent.CompletableFuture<T> theirs = building.putIfAbsent(k, mine);
        return theirs == null ? once(building, k, cache, mine, make) : waited(theirs, k, cache, make);
    }

    /** What another thread is making, waited for. */
    private static <T> T waited(java.util.concurrent.CompletableFuture<T> theirs, long k, SetCache<T> cache,
                                java.util.function.Supplier<T> make) {
        try {
            return theirs.get(60, java.util.concurrent.TimeUnit.SECONDS);
        } catch (java.util.concurrent.TimeoutException e) {
            waitedOut.increment();
            T made = make.get();
            cache.put(k, made);
            return made;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable c = e.getCause();
            throw c instanceof RuntimeException r ? r : new IllegalStateException(c);
        }
    }

    /**
     * The same for what no cache of its own kind keeps ({@code known} and {@code keep} are its cache): the threads that ask
     * for it while it is being made wait for it. A thread whose maker failed, or took over a minute, makes it itself: the
     * maker may have been stopped for a reason of its own. {@code make} may wait only for what never waits for its own kind,
     * or for its own kind in one direction.
     */
    public static <T> T shared(java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.CompletableFuture<T>> building,
                               long k, java.util.function.Supplier<T> known, java.util.function.Consumer<T> keep,
                               java.util.function.Supplier<T> make) {
        return shared(building, k, known, keep, make, null);
    }

    /**
     * {@link #shared} for something made out of this lattice's nodes: those that wait for it take lines of the tiles it asks
     * for meanwhile ({@link com.jeladastudios.ftsgeology.util.IdleHands#meanwhile}).
     */
    public <T> T sharedOver(java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.CompletableFuture<T>> building,
                            long k, java.util.function.Supplier<T> known, java.util.function.Consumer<T> keep,
                            java.util.function.Supplier<T> make) {
        return shared(building, k, known, keep, make, theirs -> com.jeladastudios.ftsgeology.util.IdleHands.meanwhile(theirs, layer));
    }

    private static <T> T shared(java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.CompletableFuture<T>> building,
                                long k, java.util.function.Supplier<T> known, java.util.function.Consumer<T> keep,
                                java.util.function.Supplier<T> make,
                                java.util.function.Consumer<java.util.concurrent.CompletableFuture<?>> meanwhile) {
        java.util.concurrent.CompletableFuture<T> mine = new java.util.concurrent.CompletableFuture<>();
        java.util.concurrent.CompletableFuture<T> theirs = building.putIfAbsent(k, mine);
        if (theirs != null) {
            if (meanwhile != null) meanwhile.accept(theirs);
            try {
                return theirs.get(60, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException e) {
                waitedOut.increment();
                T made = make.get();
                keep.accept(made);
                return made;
            }
        }
        try {
            // Made and put away between the asker's look at the cache and this: not made again.
            T made = known.get();
            if (made == null) keep.accept(made = make.get());
            mine.complete(made);
            return made;
        } catch (RuntimeException | Error e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            building.remove(k, mine);
        }
    }

    /** The making itself, by the thread whose {@code mine} the others wait on. */
    private static <T> T once(java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.CompletableFuture<T>> building,
                              long k, SetCache<T> cache, java.util.concurrent.CompletableFuture<T> mine,
                              java.util.function.Supplier<T> make) {
        try {
            // Made and put away between the asker's look at the cache and this: not made again.
            T made = cache.get(k);
            if (made == null) cache.put(k, made = make.get());
            mine.complete(made);
            return made;
        } catch (RuntimeException | Error e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            building.remove(k, mine);
        }
    }

    /** How often a thread gave up waiting on another's work and did it itself, for a test to read. */
    static final LongAdder waitedOut = new LongAdder();

    public static long waitedOutCount() {
        return waitedOut.sum();
    }

    private final java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.CompletableFuture<Tile>> tilesBuilding = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.CompletableFuture<Pit>> pitsSearching = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.CompletableFuture<Lake>> lakesBuilding = new java.util.concurrent.ConcurrentHashMap<>();

    /** How many lines apart two threads begin on a tile: no divisor of the lines it has. */
    private static final int APART = 5;

    /**
     * A tile being worked out, a line of nodes at a time. A tile is two thousand reads of the ground, and in a country
     * nobody has been to the whole generator stands waiting for one after another of them; the threads that wait take
     * lines of it themselves. Each line is a function of its place alone, so it does not matter who works it out, and it
     * asks for nothing but the ground.
     */
    private final class TileWork extends java.util.concurrent.CompletableFuture<Tile>
            implements com.jeladastudios.ftsgeology.util.IdleHands.Shared {
        private final int ti, tj;
        private final double[][] ring = new double[(TILE + 1) * (TILE + 1)][];
        private final Tile t = new Tile();
        /** The lines taken and the lines done of the nodes (first) and of their edges, which need the nodes (second). */
        private final java.util.concurrent.atomic.AtomicInteger taken = new java.util.concurrent.atomic.AtomicInteger(),
                edgesTaken = new java.util.concurrent.atomic.AtomicInteger();
        private final java.util.concurrent.CountDownLatch placed = new java.util.concurrent.CountDownLatch(TILE + 1),
                joined = new java.util.concurrent.CountDownLatch(TILE);
        private volatile boolean failed;

        TileWork(int ti, int tj) {
            this.ti = ti;
            this.tj = tj;
        }

        /** Every line of both, by this thread and whoever helps; the tile when the last is done. */
        Tile build() {
            nodes();
            boolean whole = await(placed);
            if (whole) {
                edges();
                whole = await(joined);
            }
            // A line lost to a helper that failed, or that has not come back with it: worked out here, by this thread
            // alone, where what went wrong can be told.
            if (failed || !whole) {
                if (!whole) waitedOut.increment();
                return new TileWork(ti, tj).build();
            }
            return t;
        }

        @Override
        public int depth() {
            return layer;
        }

        /** Whether there is a line left to take. */
        @Override
        public boolean open() {
            return !failed && (taken.get() <= TILE || placed.getCount() == 0 && edgesTaken.get() < TILE);
        }

        /** Takes lines while there are any, instead of waiting; what fails here is worked out again by {@link #build}. */
        @Override
        public void help() {
            try {
                nodes();
                // The edges want every node, and a helper does not stand and wait for the last line of them.
                if (placed.getCount() == 0) edges();
            } catch (RuntimeException e) {
                failed = true;
            }
        }

        private void nodes() {
            // Lines far apart one after another, and every other one from its far end: side by side, two threads stood
            // waiting for the same piece of the ground's own valleys.
            for (int n; (n = taken.getAndIncrement()) <= TILE; ) line(placed, n * APART % (TILE + 1), (n & 1) == 0 ? 1 : -1);
        }

        private void edges() {
            for (int b; (b = edgesTaken.getAndIncrement()) < TILE; ) line(joined, b, 0);
        }

        /** One line, of the nodes from its near ({@code way} 1) or far end (-1), or of the edges (0). */
        private void line(java.util.concurrent.CountDownLatch done, int b, int way) {
            boolean ok = false;
            try {
                if (!failed) {
                    if (way != 0) {
                        int n = TILE + 1;
                        for (int i = 0; i < n; i++) {
                            int a = way > 0 ? i : n - 1 - i;
                            ring[a + n * b] = place(ti * TILE + a, tj * TILE + b);
                        }
                    } else edgeLine(ring, t, b);
                }
                ok = true;
            } finally {
                if (!ok) failed = true;
                done.countDown();
            }
        }

        /** Waits for the lines others took; false where one has not come back in half a minute. */
        private static boolean await(java.util.concurrent.CountDownLatch l) {
            try {
                return l.await(30, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    /** One line of a tile's nodes, with the edges they own, out of the places of its own nodes and the next ones. */
    private void edgeLine(double[][] ring, Tile t, int b) {
        int n = TILE + 1;
        for (int a = 0; a < TILE; a++) {
            int l = a + TILE * b;
            double[] p = ring[a + n * b], e = ring[a + 1 + n * b], no = ring[a + n * (b + 1)],
                    ne = ring[a + 1 + n * (b + 1)];
            t.x[l] = (float) p[0];
            t.z[l] = (float) p[1];
            t.g[l] = (float) p[2];
            t.lifted[l] = p[3] != 0.0;
            // The square's diagonal: whichever lies inside it, and where both do, the lower one, so water crossing
            // the square keeps to the valley.
            boolean ac = inside(p, ne, e, no), bd = inside(e, no, p, ne);
            boolean rising;
            if (ac && bd) rising = Math.max(p[2], ne[2]) <= Math.max(e[2], no[2]);
            else rising = ac || !bd;
            t.rising[l] = rising;
            // Read when first asked for ({@link #sill(int, int, int)}), from the two nodes as the tile keeps them. Along
            // the tile's far sides one of the two is another tile's, and millions of blocks out a place is no longer kept
            // to the block: read here.
            boolean later = a < TILE - 1 && b < TILE - 1 && kept(p) && kept(e) && kept(no) && kept(ne);
            t.sillE[l] = later ? Float.NaN : sill(p[0], p[1], e[0], e[1]);
            t.sillN[l] = later ? Float.NaN : sill(p[0], p[1], no[0], no[1]);
            t.sillD[l] = later ? Float.NaN : rising ? sill(p[0], p[1], ne[0], ne[1]) : sill(e[0], e[1], no[0], no[1]);
        }
    }

    /** Whether a node's place is the same to the last bit as the tile keeps it. */
    private static boolean kept(double[] p) {
        return (float) p[0] == p[0] && (float) p[1] == p[1];
    }

    /** Whether the segment a-c runs inside the square a, b, c, d: b and d lie on opposite sides of it. */
    private static boolean inside(double[] a, double[] c, double[] b, double[] d) {
        double cx = c[0] - a[0], cz = c[1] - a[1];
        double sb = cx * (b[1] - a[1]) - cz * (b[0] - a[0]);
        double sd = cx * (d[1] - a[1]) - cz * (d[0] - a[0]);
        return sb * sd < 0;
    }

    private float sill(double ax, double az, double bx, double bz) {
        int mx = (int) Math.floor((ax + bx) * 0.5), mz = (int) Math.floor((az + bz) * 0.5);
        return (float) (read(mx, mz) - SILL_CUT);
    }

    /** One of a tile's own sills, read now if it was not yet; two threads that both read it get the same. */
    private float sill(Tile t, float[] sills, int l, int from, int to) {
        float known = sills[l];
        if (known == known) return known;
        // A valley's whole run may be read over tiles already made: a closed start map's work stops here too.
        com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.previewStep();
        return sills[l] = sill(t.x[from], t.z[from], t.x[to], t.z[to]);
    }

    private float sillE(Tile t, int l) {
        return sill(t, t.sillE, l, l, l + 1);
    }

    private float sillN(Tile t, int l) {
        return sill(t, t.sillN, l, l, l + TILE);
    }

    private float sillD(Tile t, int l) {
        return t.rising[l] ? sill(t, t.sillD, l, l, l + TILE + 1) : sill(t, t.sillD, l, l + 1, l + TILE);
    }

    // === Node reads =========================================================

    private Tile tileOf(int i, int j) {
        return tile(Math.floorDiv(i, TILE), Math.floorDiv(j, TILE));
    }

    private static int local(int i, int j) {
        return Math.floorMod(i, TILE) + TILE * Math.floorMod(j, TILE);
    }

    public double x(long k) {
        int i = ki(k), j = kj(k);
        return tileOf(i, j).x[local(i, j)];
    }

    public double z(long k) {
        int i = ki(k), j = kj(k);
        return tileOf(i, j).z[local(i, j)];
    }

    public double g(long k) {
        int i = ki(k), j = kj(k);
        Tile t = tileOf(i, j);
        int l = local(i, j);
        double g = t.g[l];
        return ponds && g <= sea && pond(k, t, l) ? overSea(g) : g;
    }

    /**
     * A pond's floor stood just out of the water: between one and two blocks over the sea line, the deeper the lower,
     * so its nodes keep their order and no two are level.
     */
    private double overSea(double g) {
        return sea + 1.0 + SURE_SEA / (SURE_SEA + sea - g);
    }

    // === Ponds ==============================================================

    /**
     * What a node under the sea line lies in: a water bigger than a pond, a pond with a way to the sea, or a pond behind
     * a hill, where the rivers end as they do in the sea.
     */
    private static final byte OPEN_SEA = 1, POND = 2, SHUT = 3;

    /** Whether a node under the sea line lies in a pond the rivers run on through; {@code t} and {@code l} its place. */
    private boolean pond(long k, Tile t, int l) {
        byte known = t.water[l];
        if (known == 0) known = settleWater(k);
        return known == POND;
    }

    /** A node's own ground as it was placed, before any pond is stood out of the water. */
    private double placed(long k) {
        int i = ki(k), j = kj(k);
        return tileOf(i, j).g[local(i, j)];
    }

    private byte waterOf(long k) {
        int i = ki(k), j = kj(k);
        return tileOf(i, j).water[local(i, j)];
    }

    private void setWater(long k, byte v) {
        int i = ki(k), j = kj(k);
        tileOf(i, j).water[local(i, j)] = v;
    }

    /**
     * Whether water runs from one node under the sea line to the next along their edge: the ground half way is under
     * water too. The sill holds that ground less the cut a channel may make.
     */
    private boolean sameWater(int i, int j, int s) {
        double sl = sill(i, j, s);
        return !Double.isNaN(sl) && sl + SILL_CUT <= sea + 1.0;
    }

    /**
     * The nodes of the water a node lies in, or null where they are more than a pond holds, or run into a node already
     * known for the sea. A pure function of the ground, whoever asks first: a water is the same from any of its nodes.
     */
    private LongArrayList waterRound(long k) {
        LongOpenHashSet in = new LongOpenHashSet();
        LongArrayList all = new LongArrayList();
        in.add(k);
        all.add(k);
        for (int h = 0; h < all.size(); h++) {
            long v = all.getLong(h);
            if (waterOf(v) == OPEN_SEA || all.size() > POND_MOST) {
                // Every node reached is in the one water: none of them is asked again.
                for (int n = 0; n < all.size(); n++) setWater(all.getLong(n), OPEN_SEA);
                return null;
            }
            int i = ki(v), j = kj(v);
            for (int s = 0; s < 8; s++) {
                if (!sameWater(i, j, s)) continue;
                long n = step(v, s);
                if (placed(n) <= sea && in.add(n)) all.add(n);
            }
        }
        return all;
    }

    /**
     * Settles what the water a node lies in is, and remembers it for the node, or for every node of a pond. A pond is a
     * small water ({@link #POND_MOST}) with a way to the sea over ground no higher than {@link #POND_RIM} over it, by
     * land and by other ponds.
     */
    private byte settleWater(long k) {
        LongArrayList all = waterRound(k);
        if (all == null) return OPEN_SEA;
        boolean led = wayToSea(all);
        (led ? pondsLed : pondsShut).increment();
        byte is = led ? POND : SHUT;
        for (int n = 0; n < all.size(); n++) setWater(all.getLong(n), is);
        return is;
    }

    /** Whether the sea can be reached from a pond without crossing ground over {@link #POND_RIM}. */
    private boolean wayToSea(LongArrayList pond) {
        double top = sea + POND_RIM;
        // In the nodes' own order, not the order they were reached in: the search's length is bounded, and which of the
        // pond's nodes was asked first must not decide where it stops.
        long[] from = pond.toLongArray();
        Arrays.sort(from);
        LongOpenHashSet done = new LongOpenHashSet(from);
        LongArrayList open = new LongArrayList(from);
        for (int h = 0; h < open.size() && h < POND_POPS; h++) {
            long v = open.getLong(h);
            int i = ki(v), j = kj(v);
            for (int s = 0; s < 8; s++) {
                double sl = sill(i, j, s);
                if (Double.isNaN(sl) || sl > top) continue;
                long n = step(v, s);
                double gn = placed(n);
                if (gn > top || !done.add(n)) continue;
                if (gn <= sea && waterRound(n) == null) return true;
                open.add(n);
            }
        }
        return false;
    }

    /**
     * Whether a node is ground the world leaves dry under the sea line, lifted out of it as it was placed: its height
     * here is a stand-in, and the world's own surface over it stands anywhere up to several blocks higher.
     */
    public boolean lifted(long k) {
        int i = ki(k), j = kj(k);
        Tile t = tileOf(i, j);
        int l = local(i, j);
        return t.lifted[l] || ponds && t.g[l] <= sea && pond(k, t, l);
    }

    /** The sill of the edge from (i, j) in a slot, or NaN where that slot has no edge. */
    private double sill(int i, int j, int s) {
        switch (s) {
            case 0: return sillE(tileOf(i, j), local(i, j));
            case 1: return sillN(tileOf(i, j), local(i, j));
            case 2: return sillE(tileOf(i - 1, j), local(i - 1, j));
            case 3: return sillN(tileOf(i, j - 1), local(i, j - 1));
            case 4: {
                Tile t = tileOf(i, j);
                int l = local(i, j);
                return t.rising[l] ? sillD(t, l) : Double.NaN;
            }
            case 5: {
                Tile t = tileOf(i - 1, j);
                int l = local(i - 1, j);
                return t.rising[l] ? Double.NaN : sillD(t, l);
            }
            case 6: {
                Tile t = tileOf(i - 1, j - 1);
                int l = local(i - 1, j - 1);
                return t.rising[l] ? sillD(t, l) : Double.NaN;
            }
            default: {
                Tile t = tileOf(i, j - 1);
                int l = local(i, j - 1);
                return t.rising[l] ? Double.NaN : sillD(t, l);
            }
        }
    }

    /** Whether a node has an edge in this slot. */
    public boolean has(long k, int s) {
        return has(ki(k), kj(k), s);
    }

    private boolean has(int i, int j, int s) {
        return switch (s) {
            case 0, 1, 2, 3 -> true;
            case 4 -> tileOf(i, j).rising[local(i, j)];
            case 5 -> !tileOf(i - 1, j).rising[local(i - 1, j)];
            case 6 -> tileOf(i - 1, j - 1).rising[local(i - 1, j - 1)];
            default -> !tileOf(i, j - 1).rising[local(i, j - 1)];
        };
    }

    public static long step(long k, int s) {
        return key(ki(k) + DI[s], kj(k) + DJ[s]);
    }

    /** The height water has to reach to pass along an edge: its two ends and its sill. */
    public double weight(long k, int s) {
        return Math.max(Math.max(g(k), g(step(k, s))), sill(ki(k), kj(k), s));
    }

    private double dist(long a, long b) {
        double dx = x(a) - x(b), dz = z(a) - z(b);
        return Math.sqrt(dx * dx + dz * dz);
    }

    // === The raw way down ==================================================

    /** Whether the rock under a node dissolves, for a river crossing it to sink. */
    public boolean soluble(long k) {
        return ground.soluble((int) Math.floor(x(k)), (int) Math.floor(z(k)), g(k));
    }

    /** Whether a node is the sea: every river that reaches it ends there. */
    public boolean isSea(long k) {
        return raw(k) == NONE;
    }

    /** The sea's test for a node: under sea level. Dry ground just under it was lifted over it as it was placed. */
    private boolean seaGround(double gk) {
        return gk <= sea;
    }

    /** The slot of a node's steepest way down over the bare ground, {@link #NONE} for the sea, {@link #PIT}. */
    private byte raw(long k) {
        int i = ki(k), j = kj(k);
        Tile t = tileOf(i, j);
        int l = local(i, j);
        byte hit = t.raw[l];
        if (hit != UNKNOWN) return hit;
        double gk = g(k);
        byte best = seaGround(gk) ? NONE : PIT;
        if (best == PIT) {
            double steep = 0;
            double[] slopes = wander > 0 ? new double[8] : null;
            for (int s = 0; s < 8; s++) {
                if (!has(i, j, s)) continue;
                long n = step(k, s);
                double gn = g(n);
                if (gn >= gk) continue;
                double v = (gk - gn) / dist(k, n);
                // The sill last: a read of the ground, and not one down an edge that is not the steepest where only that one counts.
                if (slopes == null && v <= steep || sill(i, j, s) > gk) continue;
                if (slopes != null) slopes[s] = v;
                if (v > steep) {
                    steep = v;
                    best = (byte) s;
                }
            }
            if (slopes != null && best >= 0) best = pick(i, j, slopes, best);
        }
        t.raw[l] = best;
        return best;
    }

    /**
     * One of the edges down, by the node's hash, each weighted by its slope to the power {@link #wander}; the same
     * draw for the bare ground and the filled surface, so the two ways down agree where both are open.
     */
    private byte pick(int i, int j, double[] slopes, byte steepest) {
        double total = 0;
        for (double v : slopes) if (v > 0) total += Math.pow(v, wander);
        if (!(total > 0)) return steepest;
        double u = SeedHash.rand01(SeedHash.hash(seed, i, j, 0x3A7DE5L)) * total;
        for (int s = 0; s < 8; s++) {
            if (slopes[s] <= 0) continue;
            u -= Math.pow(slopes[s], wander);
            if (u <= 0) return (byte) s;
        }
        return steepest;
    }

    // === Pits ===============================================================

    /**
     * What the search round a pit found: the level it spills at, the first node below its floor, and every node
     * under that level -- the lake it holds, if it keeps its own water.
     */
    static final class Pit {
        final double spill;
        final long below;
        final boolean closed;
        final long[] under;

        Pit(double spill, long below, boolean closed, long[] under) {
            this.spill = spill;
            this.below = below;
            this.closed = closed;
            this.under = under;
        }
    }

    Pit pit(long p) {
        Pit hit = pits.get(p);
        if (hit != null) return hit;
        java.util.concurrent.CompletableFuture<Pit> mine = new java.util.concurrent.CompletableFuture<>();
        java.util.concurrent.CompletableFuture<Pit> theirs = pitsSearching.putIfAbsent(p, mine);
        if (theirs == null) return once(pitsSearching, p, pits, mine, () -> search(p));
        com.jeladastudios.ftsgeology.util.IdleHands.meanwhile(theirs, layer);
        return waited(theirs, p, pits, () -> search(p));
    }

    /** After how many nodes a search round a pit is a wide one, and the most idle workers called at each tile it comes to. */
    private static final int WIDE_SEARCH = 24, AHEAD_HANDS = 5;

    /**
     * What goes before a wide search, by idle workers and those that wait: the tile the search has come to, its sills a line
     * at a time and the tiles round it, all of which the search would do by itself, one after another.
     */
    private final class Ahead implements com.jeladastudios.ftsgeology.util.IdleHands.Shared {
        private static final int ALL = 1 + (TILE - 1) + 8;
        private final int ti, tj;
        private final java.util.concurrent.atomic.AtomicInteger taken = new java.util.concurrent.atomic.AtomicInteger();

        Ahead(int ti, int tj) {
            this.ti = ti;
            this.tj = tj;
        }

        @Override
        public int depth() {
            return layer;
        }

        @Override
        public boolean urgent() {
            return false;
        }

        @Override
        public boolean open() {
            return taken.get() < ALL;
        }

        /** One part of it. */
        @Override
        public void help() {
            int n = taken.getAndIncrement();
            if (n >= ALL) return;
            try {
                if (n >= TILE) {
                    int r = n - TILE + (n - TILE >= 4 ? 1 : 0);
                    tile(ti + r % 3 - 1, tj + r / 3 - 1);
                    return;
                }
                Tile t = tile(ti, tj);
                if (n == 0) return;
                for (int l = (n - 1) * TILE; l < (n - 1) * TILE + TILE - 1; l++) {
                    sillE(t, l);
                    sillN(t, l);
                    sillD(t, l);
                }
            } catch (RuntimeException e) {
                // Whatever went wrong goes wrong for the search too, and is told there.
            }
        }
    }

    private Ahead tilesAhead(int ti, int tj) {
        Ahead ahead = new Ahead(ti, tj);
        com.jeladastudios.ftsgeology.util.IdleHands.share(ahead);
        com.jeladastudios.ftsgeology.util.IdleHands.call(AHEAD_HANDS, () -> {
            while (ahead.open()) ahead.help();
        });
        return ahead;
    }

    /**
     * Out from a pit in order of the level the water must reach, until it finds ground lower than the pit's floor or the
     * sea. The sea's own ground can lie over a pit's floor: a hollow in a plain just out of the water, beside a shallow
     * sea whose floor the raw ground puts higher. Looking only for lower ground, the search ran on across the sea until
     * it gave up, and a river that reached the hollow ended in it.
     */
    private Pit search(long p) {
        java.util.List<Ahead> before = new java.util.ArrayList<>();
        try {
            return search(p, before);
        } finally {
            for (Ahead a : before) com.jeladastudios.ftsgeology.util.IdleHands.done(a);
        }
    }

    private Pit search(long p, java.util.List<Ahead> before) {
        pitsFound.increment();
        double floor = g(p);
        Long2DoubleOpenHashMap best = new Long2DoubleOpenHashMap();
        best.defaultReturnValue(Double.MAX_VALUE);
        LongOpenHashSet done = new LongOpenHashSet();
        Heap open = new Heap();
        LongArrayList under = new LongArrayList();
        best.put(p, floor);
        open.push(floor, p);
        LongOpenHashSet ahead = null;
        int pops = 0;
        while (!open.isEmpty()) {
            double lv = open.topLevel();
            long v = open.pop();
            if (!done.add(v)) continue;
            if (g(v) < floor || v != p && raw(v) == NONE) {
                // The lake holds everything the water reached below its spill level.
                long[] u = under.toLongArray();
                int keep = 0;
                for (long w : u) if (best.get(w) < lv) u[keep++] = w;
                // Unless the hollow holds its water under its brim: then it is closed, at that level.
                double held = ground.heldUnder((int) Math.floor(x(p)), (int) Math.floor(z(p)), floor, lv, keep);
                if (held < lv) {
                    int in = 0;
                    for (int w = 0; w < keep; w++) if (best.get(u[w]) < held) u[in++] = u[w];
                    closedPits.increment();
                    return new Pit(Math.max(floor, held), p, true, Arrays.copyOf(u, in));
                }
                return new Pit(lv, v, false, Arrays.copyOf(u, keep));
            }
            if (++pops > maxPops) break;
            under.add(v);
            if (pops > WIDE_SEARCH) {
                if (ahead == null) ahead = new LongOpenHashSet();
                int ti = Math.floorDiv(ki(v), TILE), tj = Math.floorDiv(kj(v), TILE);
                if (ahead.add(key(ti, tj))) before.add(tilesAhead(ti, tj));
            }
            for (int s = 0; s < 8; s++) {
                if (!has(v, s)) continue;
                long n = step(v, s);
                if (done.contains(n)) continue;
                double had = best.get(n);
                if (Math.max(lv, g(n)) >= had) continue;
                double nl = Math.max(lv, weight(v, s));
                if (nl < had) {
                    best.put(n, nl);
                    open.push(nl, n);
                }
            }
        }
        closedPits.increment();
        return new Pit(floor, p, true, new long[0]);
    }

    // === The filled surface ================================================

    /**
     * How many hollows wait for one another, or nodes lie on one way down, before it is looked whether they go round in a
     * ring. Every one of them lies lower than the last, so in ground that holds still there is none. The broad ground
     * does not hold still round Yellowstone: the search for its place reads it with no caldera on it, a tile thrown out
     * since is read again with it, and the old hollows and the new could each spill into the other. The start map, drawn
     * from far out over the whole table and more, then wrote one ring down until the memory was full, on every thread.
     */
    private static final int RING_FROM = 1024, WAY_LONGEST = 1 << 18;

    /** Rings met and cut ({@link #RING_FROM}), of all lattices. */
    static final LongAdder RINGS = new LongAdder();

    /**
     * The level water stands at over a node once every hollow has filled and spilled: the node's own height where it
     * drains freely, a lake's level where it lies under one, the sea's over the sea.
     */
    public double fill(long k) {
        double known = memoFill(k);
        if (!Double.isNaN(known)) return known;
        LongArrayList todo = new LongArrayList();
        LongArrayList chain = new LongArrayList();
        todo.add(k);
        while (!todo.isEmpty()) {
            long w = todo.getLong(todo.size() - 1);
            com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.previewStep();
            if (!Double.isNaN(memoFill(w))) {
                todo.removeLong(todo.size() - 1);
                continue;
            }
            chain.clear();
            long cur = w;
            double base = Double.NaN;
            while (true) {
                double m = memoFill(cur);
                if (!Double.isNaN(m)) {
                    base = m;
                    break;
                }
                double gc = g(cur);
                byte r = raw(cur);
                if (r == NONE) {
                    setFill(cur, sea);
                    base = sea;
                    break;
                }
                if (r == PIT) {
                    Pit pit = pit(cur);
                    if (pit.closed) {
                        // A closed pit's water stands at its own level: its floor, or the level it holds under its brim.
                        double held = Math.max(gc, pit.spill);
                        setFill(cur, held);
                        base = held;
                        break;
                    }
                    double below = memoFill(pit.below);
                    if (Double.isNaN(below)) {
                        // The node it spills to has to be settled first; it lies lower, so this always ends.
                        if (todo.size() < RING_FROM || !todo.contains(pit.below)) {
                            todo.add(pit.below);
                            break;
                        }
                        // It does not here: the water stands at this hollow's own brim.
                        RINGS.increment();
                        below = pit.spill;
                    }
                    double level = Math.max(pit.spill, below);
                    setFill(cur, level);
                    base = level;
                    break;
                }
                chain.add(cur);
                if (chain.size() > WAY_LONGEST) {
                    RINGS.increment();
                    base = gc;
                    break;
                }
                cur = step(cur, r);
            }
            if (Double.isNaN(base)) continue;
            double f = base;
            for (int c = chain.size() - 1; c >= 0; c--) {
                long u = chain.getLong(c);
                f = Math.max(g(u), f);
                setFill(u, f);
            }
            todo.removeLong(todo.size() - 1);
        }
        return memoFill(k);
    }

    private double memoFill(long k) {
        int i = ki(k), j = kj(k);
        return tileOf(i, j).fill[local(i, j)];
    }

    private void setFill(long k, double v) {
        int i = ki(k), j = kj(k);
        tileOf(i, j).fill[local(i, j)] = (float) v;
    }

    /** True where a node lies under standing water. */
    public boolean flooded(long k) {
        return fill(k) > g(k);
    }

    // === Lakes ==============================================================

    /**
     * The pit whose own search found the level a lake stands at. A pit whose water spills into a lake standing higher
     * than its own spill belongs to that lake.
     */
    long owner(long p) {
        long cur = p;
        for (int guard = 0; guard < 100_000; guard++) {
            Pit pit = pit(cur);
            if (pit.closed) return cur;
            if (fill(cur) <= pit.spill) return cur;
            long next = pit.below;
            for (int steps = 0; steps < WAY_LONGEST; steps++) {
                byte r = raw(next);
                if (r == NONE) return cur;
                if (r == PIT) break;
                next = step(next, r);
            }
            cur = next;
        }
        return cur;
    }

    /** A lake: its level, what lies under it, and the way each of those nodes goes to leave it. */
    public static final class Lake {
        public final long owner;
        public final double level;
        public final long[] members;
        final Long2LongOpenHashMap next;

        Lake(long owner, double level, long[] members, Long2LongOpenHashMap next) {
            this.owner = owner;
            this.level = level;
            this.members = members;
            this.next = next;
        }

        /** Whether no water leaves the lake: one held under its brim (or one whose way out was never found). */
        public boolean closed() {
            return next.isEmpty();
        }
    }

    public Lake lake(long owner) {
        Lake hit = lakes.get(owner);
        if (hit != null) return hit;
        return once(lakesBuilding, owner, lakes, () -> buildLake(owner));
    }

    /**
     * The ways out of a lake. A node on the shore with an edge the water can cross to a node not under the lake is an
     * outlet; every other node under the lake is led to the nearest outlet across the lake, breadth first, so a flat
     * of water drains without a loop.
     */
    private Lake buildLake(long o) {
        lakesBuilt.increment();
        Pit pit = pit(o);
        double level = fill(o);
        long[] members = pit.under.clone();
        Arrays.sort(members);
        LongOpenHashSet in = new LongOpenHashSet(members);
        Long2LongOpenHashMap next = new Long2LongOpenHashMap(members.length);
        next.defaultReturnValue(Long.MIN_VALUE);
        LongArrayList queue = new LongArrayList();
        // A lake held under its brim has no way out: its water goes nowhere, and every node under it is an end.
        for (long m : pit.closed ? new long[0] : members) {
            long out = Long.MIN_VALUE;
            double outFill = Double.MAX_VALUE;
            for (int s = 0; s < 8; s++) {
                if (!has(m, s)) continue;
                long n = step(m, s);
                if (in.contains(n) || weight(m, s) > level) continue;
                double fn = fill(n);
                // Not into another lake standing at the same level: two of them could hand their water back and forth.
                if (fn > level || (fn == level && fn > g(n))) continue;
                if (fn < outFill || (fn == outFill && n < out)) {
                    outFill = fn;
                    out = n;
                }
            }
            if (out != Long.MIN_VALUE) {
                next.put(m, out);
                queue.add(m);
            }
        }
        if (wander > 0) {
            // Out from the outlets lowest ground first, so the water under a lake runs to them along the lake's floor.
            // Led nearest first, a river through a long lake ran straight across the lattice to its outlet, and once its
            // bed was cut under the lake, that was a valley dead straight for tens of kilometres.
            Heap open = new Heap();
            for (int q = 0; q < queue.size(); q++) open.push(g(queue.getLong(q)), queue.getLong(q));
            while (!open.isEmpty()) {
                long m = open.pop();
                for (int s = 0; s < 8; s++) {
                    if (!has(m, s)) continue;
                    long n = step(m, s);
                    if (!in.contains(n) || next.containsKey(n) || weight(m, s) > level) continue;
                    next.put(n, m);
                    open.push(g(n), n);
                }
            }
            return new Lake(o, level, members, next);
        }
        for (int q = 0; q < queue.size(); q++) {
            long m = queue.getLong(q);
            for (int s = 0; s < 8; s++) {
                if (!has(m, s)) continue;
                long n = step(m, s);
                if (!in.contains(n) || next.containsKey(n) || weight(m, s) > level) continue;
                next.put(n, m);
                queue.add(n);
            }
        }
        return new Lake(o, level, members, next);
    }

    /** The lake a flooded node lies under: down its raw way to the pit, and from there to the pit that owns the lake. */
    public Lake lakeOf(long k) {
        long cur = k;
        for (int steps = 0; steps < WAY_LONGEST; steps++) {
            byte r = raw(cur);
            if (r == PIT) return lake(owner(cur));
            if (r == NONE) return null;
            cur = step(cur, r);
        }
        return null;
    }

    // === Flow ===============================================================

    /**
     * Where the water at a node goes, as the node it flows to, or {@link Long#MIN_VALUE} at the sea and in a closed
     * sink. Over the filled surface: the steepest way to a lower level along an edge the water can cross, and across a
     * lake, the lake's own way out.
     */
    public long receiver(long k) {
        if (capture <= 0) return slopeReceiver(k);
        int i = ki(k), j = kj(k);
        Tile t = tileOf(i, j);
        int l = local(i, j);
        byte hit = t.taken[l];
        if (hit >= 0) return step(k, hit);
        if (hit == NONE) return slopeReceiver(k);
        long own = slopeReceiver(k);
        byte best = NONE;
        if (own != Long.MIN_VALUE && t.flow[l] >= 0) {
            // Only a node of the open ground, its water going down an edge: not a lake's, not the sea's.
            // The rivers beside it are only counted up to where one is big enough to take it in, and few places have one
            // that is: counted to the end at every node, a big river's whole catchment was worked out for each hillside
            // over it. Those that are not have no say, as the biggest of them would have to be.
            double f = fill(k);
            int most = 0;
            for (int s = 0; s < 8; s++) {
                if (s == t.flow[l] || !has(k, s) || weight(k, s) > f) continue;
                long n = step(k, s);
                if (fill(n) >= f || counted(n, captureLeast, true) < captureLeast) continue;
                int a = slopeArea(n);
                if (a > most) {
                    most = a;
                    best = (byte) s;
                }
            }
            if (best >= 0 && !(most >= capture * slopeArea(k) && counted(own, most / 2 + 1, true) <= most / 2)) best = NONE;
        }
        t.taken[l] = best;
        return best >= 0 ? step(k, best) : own;
    }

    /** How many nodes drain through this one down the slopes alone, before any is taken in by a river beside it. */
    private int slopeArea(long k) {
        return counted(k, areaCap, true);
    }

    /**
     * How many nodes drain through this one, itself included, or {@code limit} where it is that or more (the cap at the
     * most): down the slopes alone ({@code slopes}), or with the rivers taken in from beside.
     *
     * <p>Counted from the node up, the nearest nodes first, and no further than the answer takes. Counted from the heads
     * down, as it was, the whole country above a great river was worked out, a hundred kilometres of it, for a number that
     * stops at the cap; and whether a brook is a river at all, or which of two rivers is the bigger, is told from a few
     * dozen nodes. Every node whose whole country the count went over is known from then on, so the next node up a big
     * river counts the streams beside it as one each and only the river itself again.</p>
     */
    private int counted(long k, int limit, boolean slopes) {
        int known = memoCount(k, slopes);
        if (known >= 0) return Math.min(limit, known);
        limit = Math.min(limit, areaCap);
        if (-known >= limit) return limit;
        // The nodes met, by whom, and what drains to each: 0 while that is not known.
        LongArrayList near = new LongArrayList();
        IntArrayList from = new IntArrayList(), all = new IntArrayList();
        near.add(k);
        from.add(-1);
        all.add(0);
        int count = 1, q = 0;
        for (; q < near.size() && count < limit; q++) {
            if (all.getInt(q) > 0) continue;
            long u = near.getLong(q);
            for (int s = 0; s < 8; s++) {
                if (!has(u, s)) continue;
                long n = step(u, s);
                if ((slopes ? slopeReceiver(n) : receiver(n)) != u) continue;
                int a = Math.max(0, memoCount(n, slopes));
                near.add(n);
                from.add(q);
                all.add(a);
                count += Math.max(1, a);
            }
        }
        boolean whole = q >= near.size() && count < limit;
        // Back from the last met: a node is known once it and everything met from it was looked at.
        int[] sum = new int[near.size()];
        boolean[] open = new boolean[near.size()];
        for (int i = near.size() - 1; i >= 0; i--) {
            int a = all.getInt(i), f = from.getInt(i);
            if (a == 0) {
                open[i] |= i >= q;
                a = sum[i] + 1;
                if (!open[i]) setCount(near.getLong(i), Math.min(areaCap, a), slopes);
            }
            if (f < 0) break;
            if (open[i]) open[f] = true;
            else sum[f] += a;
        }
        if (whole) return count;
        if (count >= areaCap) setCount(k, areaCap, slopes);
        else if (memoCount(k, slopes) < 0) setCount(k, -limit, slopes);
        return limit;
    }

    private int memoCount(long k, boolean slopes) {
        int i = ki(k), j = kj(k);
        Tile t = tileOf(i, j);
        return (slopes ? t.slopeArea : t.area)[local(i, j)];
    }

    private void setCount(long k, int v, boolean slopes) {
        int i = ki(k), j = kj(k);
        Tile t = tileOf(i, j);
        (slopes ? t.slopeArea : t.area)[local(i, j)] = (short) v;
    }

    /** The way down the filled surface alone: see {@link #receiver}. */
    private long slopeReceiver(long k) {
        int i = ki(k), j = kj(k);
        Tile t = tileOf(i, j);
        int l = local(i, j);
        byte hit = t.flow[l];
        if (hit >= 0) return step(k, hit);
        if (hit == NONE) return Long.MIN_VALUE;
        if (hit == LAKE) return lakeNext(k);
        double f = fill(k);
        double gk = g(k);
        if (raw(k) == NONE) {
            t.flow[l] = NONE;
            return Long.MIN_VALUE;
        }
        if (f > gk) {
            t.flow[l] = LAKE;
            return lakeNext(k);
        }
        byte best = NONE;
        double steep = 0;
        double[] slopes = wander > 0 ? new double[8] : null;
        for (int s = 0; s < 8; s++) {
            if (!has(k, s)) continue;
            long n = step(k, s);
            double gn = g(n);
            // No steeper than down to the bare ground there: not the steepest, whatever the sill or the water over it.
            if (gn > f || slopes == null && (f - gn) / dist(k, n) <= steep || weight(k, s) > f) continue;
            double fn = fill(n);
            if (fn >= f) continue;
            double v = (f - fn) / dist(k, n);
            if (slopes != null) slopes[s] = v;
            if (v > steep) {
                steep = v;
                best = (byte) s;
            }
        }
        if (slopes != null && best >= 0) best = pick(i, j, slopes, best);
        t.flow[l] = best;
        return best >= 0 ? step(k, best) : Long.MIN_VALUE;
    }

    private long lakeNext(long k) {
        Lake lake = lakeOf(k);
        if (lake == null) return Long.MIN_VALUE;
        return lake.next.get(k);
    }

    // === Catchment ==========================================================

    /** How many nodes drain through this one, itself included, up to {@link #areaCap}. */
    public int area(long k) {
        return counted(k, areaCap, false);
    }

    /** {@link #area}, or {@code limit} where it is that or more, and no more of the country above looked at than that. */
    public int areaUpTo(long k, int limit) {
        return counted(k, limit, false);
    }

    /** The nodes whose water comes straight to this one: its neighbours that flow here, and, for a lake, its shore. */
    public long[] donors(long k) {
        LongArrayList out = new LongArrayList(8);
        for (int s = 0; s < 8; s++) {
            if (!has(k, s)) continue;
            long n = step(k, s);
            if (receiver(n) == k) out.add(n);
        }
        return out.toLongArray();
    }

    // === A small binary heap, level first and key second, so ties break the same way every time ============

    static final class Heap {
        private double[] lv = new double[64];
        private long[] ks = new long[64];
        private int n;

        boolean isEmpty() {
            return n == 0;
        }

        double topLevel() {
            return lv[0];
        }

        void push(double l, long k) {
            if (n == lv.length) {
                lv = Arrays.copyOf(lv, n * 2);
                ks = Arrays.copyOf(ks, n * 2);
            }
            int i = n++;
            while (i > 0) {
                int p = (i - 1) >>> 1;
                if (!less(l, k, lv[p], ks[p])) break;
                lv[i] = lv[p];
                ks[i] = ks[p];
                i = p;
            }
            lv[i] = l;
            ks[i] = k;
        }

        long pop() {
            long top = ks[0];
            double l = lv[--n];
            long k = ks[n];
            int i = 0;
            while (true) {
                int c = 2 * i + 1;
                if (c >= n) break;
                if (c + 1 < n && less(lv[c + 1], ks[c + 1], lv[c], ks[c])) c++;
                if (!less(lv[c], ks[c], l, k)) break;
                lv[i] = lv[c];
                ks[i] = ks[c];
                i = c;
            }
            lv[i] = l;
            ks[i] = k;
            return top;
        }

        private static boolean less(double a, long ka, double b, long kb) {
            return a < b || (a == b && ka < kb);
        }
    }
}
