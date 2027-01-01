// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The ground of the relief world as a plain function of two coordinates: the large form of the plates
 * ({@link LargeForm}), the kind of country it makes (plain, rolling, hills, low or high mountains), and the texture of
 * that kind of country laid over it ({@link Detail}). Heights are worked out in metres and turned into blocks at
 * {@value #METRES_PER_BLOCK} metres a block, the same both ways, with the deep sea floor pressed up into the bottom of
 * the world.
 *
 * <p>Everything that builds or reads the ground reads it from the same tiles: 256 blocks square, sampled every four
 * blocks with the edge shared, the climate's two land fields every sixteen. A chunk is filled from them, the biomes are
 * picked from them, the rivers are traced on them and the distant view is drawn from them, so all of these agree to
 * the block. A tile is worked out once, by whichever thread first needs it, and kept while it is used.</p>
 */
public final class ReliefGround {

    private ReliefGround() {}

    public static final double METRES_PER_BLOCK = 10.0;
    public static final int SEA = 63;

    public static final int SHIFT = 8, SIZE = 1 << SHIFT, STEP = 4, N = SIZE / STEP + 1;
    /** The climate fields' spacing and samples along a side. */
    public static final int CSTEP = 16, CN = SIZE / CSTEP + 1;

    // The kinds of country, as the statistics of real ground sort it (round 167's survey).
    public static final int FLAT = 0, ROLLING = 1, HILLS = 2, LOWMTN = 3, MTN = 4, CLASSES = 5;
    /** Where each kind sits on the climate's erosion axis: vanilla's biomes tell flat from mountainous by it. */
    private static final double[] EROSION = {0.55, 0.25, -0.1, -0.45, -0.8};
    /** The spread of each kind of country's massifs, in metres. */
    private static final double[] MASSIF = {12, 40, 90, 220, 380};

    /**
     * One tile: heights in blocks every four blocks, and the climate's continentalness and erosion every sixteen;
     * {@code rift} where any of it lies in a rift's graben, so the fissure is only asked about there.
     */
    public record Tile(int tx, int tz, float[] height, float[] continents, float[] erosion, boolean rift) {
        /** The ground at a column of the tile, between its four samples. */
        public double heightAt(int x, int z) {
            int lx = x - (tx << SHIFT), lz = z - (tz << SHIFT);
            return bilinear(height, N, STEP, lx, lz);
        }

        public double continentsAt(int x, int z) {
            return bilinear(continents, CN, CSTEP, x - (tx << SHIFT), z - (tz << SHIFT));
        }

        public double erosionAt(int x, int z) {
            return bilinear(erosion, CN, CSTEP, x - (tx << SHIFT), z - (tz << SHIFT));
        }
    }

    private static double bilinear(float[] a, int n, int step, int lx, int lz) {
        int i = Math.min(n - 2, lx / step), j = Math.min(n - 2, lz / step);
        double fx = (lx - i * step) / (double) step, fz = (lz - j * step) / (double) step;
        double a00 = a[i * n + j], a10 = a[(i + 1) * n + j], a01 = a[i * n + j + 1], a11 = a[(i + 1) * n + j + 1];
        return (a00 * (1 - fx) + a10 * fx) * (1 - fz) + (a01 * (1 - fx) + a11 * fx) * fz;
    }

    // === The tiles ===========================================================

    private static final int KEPT = 2048;
    private static final Map<Long, Tile> TILES = new LinkedHashMap<>(KEPT, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Tile> e) {
            return size() > KEPT;
        }
    };
    private static final Map<Long, Pending> PENDING = new ConcurrentHashMap<>();

    /** A tile being worked out, with how many of the nodes its valleys come from the threads waiting for it have taken. */
    private static final class Pending extends CompletableFuture<Tile> {
        final java.util.concurrent.atomic.AtomicInteger taken = new java.util.concurrent.atomic.AtomicInteger();
    }
    private static final ThreadLocal<Tile[]> LAST = ThreadLocal.withInitial(() -> new Tile[2]);
    private static volatile int generation;
    private static final ThreadLocal<int[]> LAST_GEN = ThreadLocal.withInitial(() -> new int[] {-1});
    private static final java.util.concurrent.atomic.LongAdder COMPUTED = new java.util.concurrent.atomic.LongAdder(),
            NANOS = new java.util.concurrent.atomic.LongAdder();

    public static Tile tileAt(int x, int z) {
        return tile(x >> SHIFT, z >> SHIFT);
    }

    public static Tile tile(int tx, int tz) {
        Tile[] last = LAST.get();
        int[] gen = LAST_GEN.get();
        if (gen[0] != generation) {
            last[0] = last[1] = null;
            gen[0] = generation;
        }
        for (Tile t : last) if (t != null && t.tx == tx && t.tz == tz) return t;
        Tile t = shared(tx, tz);
        last[1] = last[0];
        last[0] = t;
        return t;
    }

    /** For the stall report: what of the ground is being worked out now, that other threads may be waiting for. */
    public static String pending() {
        return PENDING.size() + " tiles, " + LargeForm.pending() + " broad forms, " + WindRain.pending() + " wind, "
                + ReliefValleys.pending() + " valleys, " + ReliefBasins.pending() + " hollows";
    }

    private static Tile shared(int tx, int tz) {
        long key = ((long) tx << 32) ^ (tz & 0xFFFFFFFFL);
        synchronized (TILES) {
            Tile hit = TILES.get(key);
            if (hit != null) return hit;
        }
        Pending mine = new Pending();
        Pending other = PENDING.putIfAbsent(key, mine);
        if (other != null) {
            // Not standing still for it: the drainage its valleys run down is most of a new country's first tile.
            try {
                if (!other.isDone()) ReliefValleys.help(tx, tz, other.taken, other::isDone);
            } catch (RuntimeException e) {
                // Whatever went wrong goes wrong for the tile's own thread too, and is told there.
            }
            return other.join();
        }
        try {
            long t0 = System.nanoTime();
            // Before the seed: a world opening sets its seed first and empties the tables after, so a new table here
            // means the new seed, and a tile begun in the old world keeps to the old table and is not kept itself.
            int gen = generation;
            java.util.concurrent.atomic.AtomicReferenceArray<Beaches.Nodes> nodes = Beaches.table();
            Tile made = compute(Relief.seed(), Relief.params(), tx, tz, nodes);
            NANOS.add(System.nanoTime() - t0);
            COMPUTED.increment();
            synchronized (TILES) {
                if (generation == gen) TILES.put(key, made);
            }
            mine.complete(made);
            return made;
        } catch (RuntimeException | Error e) {
            // Every thread waiting for this tile is told, whatever went wrong: left waiting, the world stopped generating.
            mine.completeExceptionally(e);
            throw e;
        } finally {
            PENDING.remove(key, mine);
        }
    }

    public static void clear() {
        synchronized (TILES) {
            TILES.clear();
            generation++;
        }
        // Nobody in the new world waits for a tile of the old one.
        PENDING.clear();
        Beaches.clear();
    }

    /** How many tiles have been built since the game began. */
    public static long computed() {
        return COMPUTED.sum();
    }

    public static String summary() {
        long n = COMPUTED.sum();
        return String.format(java.util.Locale.ROOT, "%d relief tiles worked out, %.2f ms each", n,
                n == 0 ? 0.0 : NANOS.sum() / 1e6 / n);
    }

    /**
     * The ground at a column, in blocks: what a chunk is filled to, before any river is cut. A rift's fissure is cut
     * into it here, off the tile ({@link #fissureAt}): too narrow for the tile's four-block samples, and not for the
     * drainage to see ({@link #exactAt}), which would have taken each closed length of it for a pit and filled it as a
     * lake to its brim.
     */
    public static double groundAt(int x, int z) {
        // On the server's thread, a column whose tile is not built is answered at the point (see ServerThreadGround).
        if (ServerThreadGround.atPoint(x, z)) return ServerThreadGround.ground(x, z);
        if (ServerThreadGround.searchPoint(x, z)) return ServerThreadGround.exactGround(x, z);
        Tile t = tileAt(x, z);
        double g = t.heightAt(x, z);
        if (t.rift()) {
            Fissure f = fissureAt(x, z);
            if (f != null) g -= f.drop();
        }
        return g;
    }

    // === The rift's fissure =================================================

    /** Over this of the graben's field a tile is marked as a rift's, and the fissure asked about. */
    private static final double FISSURE_GRABEN = 0.6;
    /** Along a rift, over what length its axis changes between a lake-floored trough and a bare fissure, in blocks. */
    private static final double RIFT_STRETCH = 9000.0;
    /**
     * The fissure's en-echelon segments: the length of one, how much of it the next overlaps, and over what share of
     * its length each end dies away; the sideways step from one segment's line to the next, and the wander of the line
     * within a segment, blocks and the length of that wander.
     */
    private static final double FISSURE_SEG = 520.0, FISSURE_LAP = 0.2, FISSURE_END = 0.18;
    /**
     * The same from RIFT_ECHELON on: the next segment begins three tenths of a length before this one ends and each
     * end dies over six hundredths (thirty blocks), so through the overlap both cracks run at full depth side by
     * side. Before, each end died over ninety blocks and, the loop below asking after the segment before rather than
     * the one after, the next segment was never seen until this one had gone: a crack that faded out and another
     * that began at full depth forty blocks to the side.
     */
    private static final double ECHELON_LAP = 0.3, ECHELON_END = 0.06;
    private static final double FISSURE_STEP = 22.0, FISSURE_WANDER = 9.0, FISSURE_WANDER_SCALE = 260.0;
    /**
     * The geothermal fields along a rift's axis (RIFT_ECHELON): the axis cut into cells this long, this share of them
     * a field, a field's ends soft over this many blocks; beside the crack the heat is full out to {@code HEAT_NEAR}
     * blocks from its edge and gone at {@code HEAT_FAR}; outside a field a crack still has this much heat (a lone
     * spring here and there); in a trough stretch the floor about the lakes has this much, out to {@code TROUGH_NEAR}
     * from the axis and gone at {@code TROUGH_FAR}. Iceland's high-temperature fields (Krafla, Hengill, Reykjanes)
     * sit on the fissure swarms a few tens of kilometres apart, the swarms between them cold at the surface.
     */
    private static final double FIELD_CELL = 300.0, FIELD_SHARE = 0.5, FIELD_EDGE = 40.0;
    private static final double HEAT_NEAR = 16.0, HEAT_FAR = 40.0, HEAT_LONE = 0.3;
    /**
     * The same since RIFT_FIELDS (round 172): the heat beside the crack carried out further, enough between the fields
     * for the basin's floor to lie along every crack, and the fields longer and oftener. The crack's two sides read as a
     * hot spring here and there, and the user asked for the basin's ground along the fissure.
     */
    private static final double FIELD_CELL_2 = 400.0, FIELD_SHARE_2 = 0.7, FIELD_EDGE_2 = 60.0;
    private static final double HEAT_NEAR_2 = 24.0, HEAT_FAR_2 = 64.0, HEAT_LONE_2 = 0.5;

    /**
     * The same since THERMAL_FIELDS: one field to a cell of the axis, somewhere about its middle, two to five hundred
     * blocks of it, and between the fields too little heat to lay a floor: a vent and a patch of bare ground here and
     * there. The springs are still sited by the heat between the fields as it was ({@link #springHeat}).
     */
    private static final double FIELD_CELL_3 = 1600.0, FIELD_JITTER_3 = 0.34, FIELD_LEAST_3 = 220.0, FIELD_MOST_3 = 500.0;
    private static final double HEAT_LONE_3 = 0.15;

    /** Whether the heat is laid as RIFT_FIELDS has it. */
    private static boolean fields() {
        return com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIFT_FIELDS);
    }
    private static final double TROUGH_HEAT = 0.4, TROUGH_NEAR = 60.0, TROUGH_FAR = 150.0;

    /**
     * How much of a fissure there is at a column's place along the rift, 0 to 1 (1 in a fissure stretch, 0 in a trough
     * stretch and past the rift's end); -1 off any continental rift. For the basalt strip, which narrows away with the
     * crack where the one stretch gives way to the other: laid full to the trough, the road ran on where the crack had
     * ended.
     */
    public static double fissureShare(int x, int z) {
        if (!Relief.active()) return -1;
        long seed = Relief.seed();
        PlateSample s = LargeForm.riftAt(seed, Relief.params(), x, z);
        return s == null ? -1 : stretchOf(seed, s);
    }
    /** The fissure's half width and depth, blocks, from one segment to the next; the width of its lip; and its wall's reach. */
    private static final double FISSURE_HALF_MIN = 2.0, FISSURE_HALF_MAX = 5.0;
    private static final double FISSURE_DEPTH_MIN = 10.0, FISSURE_DEPTH_MAX = 30.0;
    private static final double FISSURE_EDGE = 1.5, FISSURE_WALL = 3.0;
    /** How far from a river's channel the fissure keeps, blocks past the channel's half width. */
    private static final double FISSURE_RIVER = 6.0;

    /**
     * How much of a rift's axis is a lake-floored trough at a place along it, 0 to 1 (RIFT_FISSURES): the rest of
     * the way the floor is bare but for a fissure. The Ethiopian rift's floor is lakes for a stretch and a plain of
     * young basalt split by fissures for the next.
     */
    static double riftValley(long seed, double along) {
        return smooth((Simplex.fbm(seed ^ 0x3B19L, along, 0.0, RIFT_STRETCH, 2, 0.5) + 0.05) / 0.3);
    }

    /** The rift's axis at a column for a readout: how far across and along, and the trough's share there; "none" off any rift. */
    public static String axisHere(int x, int z) {
        if (!Relief.active()) return "none";
        PlateSample s = LargeForm.riftAt(Relief.seed(), Relief.params(), x, z);
        if (s == null) return "none";
        return String.format(java.util.Locale.ROOT, "across %.0f along %.0f valley %.2f end %.2f", s.faultDistance(), s.along(),
                riftValley(Relief.seed(), s.along()), LargeForm.riftEnd(s));
    }

    /**
     * A column's share of a rift's fissure: how far its floor is let down, blocks ({@code drop}, 0 beside the crack);
     * the crack's full depth here, for the wall of basalt both sides of it; the water or lava standing in its bottom,
     * blocks deep, 0 for none; whether it is lava; and how much of the crack here is choked with rubble under a channel
     * that comes across it (CRACK_PLUGS), blocks from the floor up, 0 for none.
     */
    public record Fissure(double drop, double depth, int pool, boolean lava, double plug) {}

    /**
     * The fissure down a rift's axis where the floor has no trough: a crack four to ten blocks across and ten to thirty
     * deep in segments some five hundred blocks long, each stepped sideways from the last and overlapping it a little
     * (en echelon, as the Thingvellir and Krafla fissure swarms run), dying away at its ends, water or lava standing
     * in the bottom of some; null where there is none. It keeps off the rivers' channels: a channel cut across it
     * would have run on over it on a bed of nothing. A thin stream it opens under (CRACK_FALLS): see {@link #crackHole}.
     */
    public static Fissure fissureAt(int x, int z) {
        if (!Relief.active() || !com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIFT_FISSURES)) return null;
        long seed = Relief.seed();
        GeologyParams p = Relief.params();
        PlateSample s = LargeForm.riftAt(seed, p, x, z);
        if (s == null) return null;
        double reach = FISSURE_STEP + FISSURE_WANDER + FISSURE_HALF_MAX + FISSURE_WALL + 1.0;
        if (s.faultDistance() > reach) return null;
        double across = acrossOf(s);
        double along = s.along();
        double stretch = stretchOf(seed, s);
        if (stretch < 0.05) return null;
        double drop = 0.0, depth = 0.0;
        int pool = 0;
        boolean echelon = echelon();
        int k1 = (int) Math.floor(along / FISSURE_SEG);
        for (int k = echelon ? k1 : k1 - 1; k <= (echelon ? k1 + 1 : k1); k++) {
            double taper = segmentTaper(along, k);
            if (taper <= 0.0) continue;
            long h = segmentHash(seed, k);
            double lateral = segmentLateral(seed, h, along, k);
            double half = segmentHalf(h);
            double here = segmentDepth(h) * taper * stretch;
            double dist = Math.abs(across - lateral);
            if (dist > half + FISSURE_WALL) continue;
            double d = here * (1.0 - smooth((dist - (half - 0.5)) / FISSURE_EDGE));
            if (d > drop) {
                drop = d;
                int want = segmentWater(h);
                // The water stands to the crack's end (RIFT_ECHELON): a crack three deep still holds a block of it.
                // Dry from six blocks up, the water went thirty blocks before the crack did, and the end read as a gap.
                pool = echelon ? (want > 0 && d >= 3.0 ? Math.max(1, Math.min(want, (int) (d * 0.3))) : 0)
                        : d >= 6.0 ? Math.min(want, (int) (d * 0.3)) : 0;
            }
            depth = Math.max(depth, here);
        }
        if (depth < 1.0) return null;
        double plug = 0.0;
        if (com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()) {
            com.jeladastudios.ftsgeology.hydrology.RiverNetwork.At a = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(x, z);
            if (plugs()) {
                // A channel that comes across the crack chokes it with rubble (CRACK_PLUGS); one that runs along it, a
                // lake or a sunk channel keeps it off as before.
                if (a.distance() != Double.MAX_VALUE) {
                    if (!a.lake() && !a.sunk() && comesAcross(a, s)) {
                        double limit = plugLimit(a, depth);
                        if (limit < drop) {
                            plug = drop - limit;
                            drop = limit;
                        }
                    } else if (a.within(FISSURE_RIVER)) return null;
                }
            } else if (a.within(FISSURE_RIVER) && !(fallsIn(a) && comesAcross(a, s))) return null;
        }
        // Off the lakes as well (FISSURE_LEVELS): a crack run into a lake's shore left the lake's water standing over a
        // wall a block thick, the crack ten blocks down beside it (the long world's seed, 205,-2374).
        if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.FISSURE_LEVELS)
                && com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()
                && com.jeladastudios.ftsgeology.hydrology.RiverNetwork.lakeNear(x, z, (int) FISSURE_RIVER)) return null;
        return new Fissure(drop, depth, pool, false, plug);
    }

    /** Whether a channel coming across a crack chokes it with rubble (CRACK_PLUGS) rather than falling into it. */
    private static boolean plugs() {
        return com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CRACK_PLUGS);
    }

    /** How far past a channel's bed the rubble stands full to the ground, blocks: the channel's banks. */
    static final double PLUG_BANK = 2.0;
    /** The gentlest the rubble slopes down along the crack, blocks down for every block out: a scree's own angle, 45 degrees. */
    static final double PLUG_SLOPE = 1.0;
    /** How far short of where the river query stops seeing the channel the rubble has to have reached the floor, blocks. */
    static final double PLUG_MARGIN = 1.5;

    /**
     * The most a crack may let a column down under a channel that comes across it (CRACK_PLUGS), blocks: none under the
     * channel and its banks, then more by {@link #PLUG_SLOPE} or steeper for every block further from the channel, the
     * rubble's slope down to the crack's floor. The slope is steepened so the floor is reached before the river query
     * stops seeing the channel ({@code RiverNetwork.queryReach}): past that the crack is cut full, and a slope cut short
     * there would have stood as a wall. Measured from the channel's edge, which crosses the crack at thirty degrees or
     * more, so along the crack the slope is that much gentler again.
     */
    static double plugLimit(com.jeladastudios.ftsgeology.hydrology.RiverNetwork.At a, double depth) {
        double out = a.distance() - a.halfWidth() - PLUG_BANK;
        if (out <= 0.0) return 0.0;
        double room = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.queryReach() - a.halfWidth() - PLUG_BANK - PLUG_MARGIN;
        return out * plugSlope(depth, room);
    }

    /** The rubble's slope for a crack {@code depth} deep with {@code room} blocks to reach its floor in. */
    static double plugSlope(double depth, double room) {
        return Math.max(PLUG_SLOPE, depth / Math.max(4.0, room));
    }

    /** The crack's full depth for segment {@code k}'s dice, before its ends and the stretch take it down. */
    private static double segmentDepth(long h) {
        return FISSURE_DEPTH_MIN + (FISSURE_DEPTH_MAX - FISSURE_DEPTH_MIN)
                * com.jeladastudios.ftsgeology.util.SeedHash.rand01(com.jeladastudios.ftsgeology.util.SeedHash.mix(h ^ 0x22L));
    }

    /**
     * How deep the water in segment {@code k}'s crack stands at its deepest, blocks: in three segments in five two to
     * four, the rest dry. No lava: a continental rift opens slowly, and lava stands in an open fissure only while an
     * eruption runs (FissureEruptions); Thingvellir's cracks are dry or hold groundwater.
     */
    private static int segmentWater(long h) {
        double r = com.jeladastudios.ftsgeology.util.SeedHash.rand01(com.jeladastudios.ftsgeology.util.SeedHash.mix(h ^ 0x33L));
        return r < 0.6 ? 2 + (int) (3.0 * com.jeladastudios.ftsgeology.util.SeedHash.rand01(
                com.jeladastudios.ftsgeology.util.SeedHash.mix(h ^ 0x44L))) : 0;
    }

    /** How far under its floor a dry segment's water table lies (FISSURE_LEVELS): out of the crack, and blended across an overlap. */
    private static final double DRY_TABLE = 4.0;
    /** The least the water in a crack stands under the column's own ground, blocks. */
    private static final int WATER_UNDER_LIP = 2;
    /** How much rock between two overlapping cracks lets each keep its own water table, blocks. */
    private static final double CRACKS_APART = 6.0;

    /**
     * The top of the water standing in a rift's crack at a column (FISSURE_LEVELS, round 194), {@code floor} the top of
     * the column's ground; {@link Integer#MIN_VALUE} for none. The water stands at one level across the crack: a water
     * table under the ground of the crack's own line, as deep there as the crack less its water, filling every column
     * whose floor is under it. Where two segments' cracks come together in their overlap, the line and the table's
     * depth are blended by how much of each segment is there, so the two agree where they meet and a dry crack takes
     * the water of a wet one it runs into; apart, each keeps its own, a wall of rock between them. Before, each column
     * stood its water a few blocks over its own floor, and the crack's shallower sides held theirs up to fifteen blocks
     * over the middle's with nothing to hold it.
     */
    public static int fissureWaterTop(int x, int z, int floor) {
        if (!Relief.active()) return Integer.MIN_VALUE;
        long seed = Relief.seed();
        PlateSample s = LargeForm.riftAt(seed, Relief.params(), x, z);
        if (s == null) return Integer.MIN_VALUE;
        double stretch = stretchOf(seed, s);
        if (stretch < 0.05) return Integer.MIN_VALUE;
        double along = s.along(), across = acrossOf(s);
        double weight = 0.0, lateral = 0.0, table = 0.0;
        double[] lat = new double[2], half = new double[2], own = new double[2];
        int n = 0, mine = -1;
        int k1 = (int) Math.floor(along / FISSURE_SEG);
        for (int k = k1; k <= k1 + 1; k++) {
            double taper = segmentTaper(along, k);
            if (taper <= 0.0) continue;
            long h = segmentHash(seed, k);
            double deep = segmentDepth(h) * stretch;
            int want = segmentWater(h);
            lat[n] = segmentLateral(seed, h, along, k);
            half[n] = segmentHalf(h);
            own[n] = want > 0 ? deep - want : deep + DRY_TABLE;
            weight += taper;
            lateral += taper * lat[n];
            table += taper * own[n];
            if (mine < 0 || Math.abs(across - lat[n]) < Math.abs(across - lat[mine])) mine = n;
            n++;
        }
        if (weight <= 0.0) return Integer.MIN_VALUE;
        lateral /= weight;
        table /= weight;
        if (n == 2) {
            // How far apart the two cracks run here: blended where they touch, their own where rock stands between.
            double gap = Math.abs(lat[0] - lat[1]) - (half[0] + half[1] + 2.0 * FISSURE_EDGE);
            double b = 1.0 - smooth(gap / CRACKS_APART);
            lateral = b * lateral + (1.0 - b) * lat[mine];
            table = b * table + (1.0 - b) * own[mine];
        }
        // The point of the line across from this column: across grows away from the neighbouring plate on one side and
        // towards it on the other (acrossOf), the boundary's normal pointing at the neighbour.
        double shift = (lateral - across) * (Long.compareUnsigned(s.plateId(), s.neighbourId()) < 0 ? 1.0 : -1.0);
        double lip = heightAt(x - shift * s.faultNormalX(), z - shift * s.faultNormalZ());
        int top = Math.min((int) Math.floor(lip - table), (int) Math.floor(tileAt(x, z).heightAt(x, z)) - WATER_UNDER_LIP);
        return top > floor ? top : Integer.MIN_VALUE;
    }

    /** The tiles' ground at a point between columns, before any crack is cut: smooth from one column's line point to the next. */
    static double heightAt(double x, double z) {
        int tx = (int) Math.floor(x) >> SHIFT, tz = (int) Math.floor(z) >> SHIFT;
        Tile t = tile(tx, tz);
        double lx = x - (tx << SHIFT), lz = z - (tz << SHIFT);
        int i = Math.max(0, Math.min(N - 2, (int) (lx / STEP))), j = Math.max(0, Math.min(N - 2, (int) (lz / STEP)));
        double fx = (lx - i * STEP) / STEP, fz = (lz - j * STEP) / STEP;
        float[] a = t.height();
        double a00 = a[i * N + j], a10 = a[(i + 1) * N + j], a01 = a[i * N + j + 1], a11 = a[(i + 1) * N + j + 1];
        return (a00 * (1 - fx) + a10 * fx) * (1 - fz) + (a01 * (1 - fx) + a11 * fx) * fz;
    }

    /** The widest stream that falls into a crack it meets, half width in blocks (CRACK_FALLS); a river keeps the crack off. */
    private static final double FALL_HALF = 4.0;
    /** How far past a crack a stream's water starts again, blocks: a lip of its bed between it and the drop. */
    private static final int FALL_RIM = 2;
    /** The least share of a stream's run that goes across a crack for it to go down it (CRACK_FALLS): thirty degrees. */
    private static final double FALL_ACROSS = 0.5;
    /** The drop that counts as a stream's channel open over a crack where the ground is not to be worked out (see {@link #crackHole}). */
    private static final double FALL_BLUNT = 2.0;

    /**
     * Whether a stream falls into a crack it meets (CRACK_FALLS); never once a crack is plugged under it (CRACK_PLUGS).
     * By the width the network laid (trendHalf), as {@link #bankClear} is asked: a river whose width wanders
     * (RIVER_REACHES) keeps the crack off all along.
     */
    private static boolean fallsIn(com.jeladastudios.ftsgeology.hydrology.RiverNetwork.At a) {
        return com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CRACK_FALLS) && !plugs()
                && !a.lake() && !a.sunk() && a.trendHalf() < FALL_HALF;
    }

    /**
     * Whether a stream comes at a crack rather than along it. Running along one, the crack took its bank out for as far
     * as the two ran side by side, and the stream's still water stood open over the drop: such a stream keeps the crack
     * off, as a river does.
     */
    private static boolean comesAcross(com.jeladastudios.ftsgeology.hydrology.RiverNetwork.At a, PlateSample s) {
        double len = Math.hypot(a.fx(), a.fz());
        return len >= 1e-6 && Math.abs(a.fx() * s.faultNormalX() + a.fz() * s.faultNormalZ()) / len >= FALL_ACROSS;
    }

    /**
     * Whether a stream's channel lies open over a crack at this column (CRACK_FALLS): the crack cut on through it, the
     * ground well under the stream's bed. No water is laid here but what falls from the stream beside it. Kept off a thin
     * stream, the crack stopped short of it either side and left a span a dozen blocks long with the stream on top, which
     * read as a bridge; a stream that meets a crack goes down it, as the Oxara does at Almannagja. The crack's own water
     * stands too far under the ground to feed the stream on its far side, which rises again past a lip.
     */
    public static boolean crackHole(int x, int z, com.jeladastudios.ftsgeology.hydrology.RiverNetwork.At a) {
        if (a.distance() == Double.MAX_VALUE || !a.within(FISSURE_RIVER) || !fallsIn(a) || !Relief.active()) return false;
        Fissure f = fissureAt(x, z);
        if (f == null || f.drop() < 1.0) return false;
        // Asked on the server's thread with no tile built there (a mod asking after the river): no tile is built for it,
        // and the light ground knows neither river nor crack. Off the crack alone, the channel taken at its own bed.
        if (ServerThreadGround.bluntAt(x, z)) return f.drop() >= FALL_BLUNT;
        return tileAt(x, z).rift() && ReliefChunkGenerator.top(x, z) < (int) Math.floor(a.bed()) - 1;
    }

    /**
     * Whether a stream's column holds no water because of a crack (CRACK_FALLS): the crack's own columns, and the lip on
     * its far side: the columns within {@link #FALL_RIM} blocks downstream of the drop.
     */
    public static boolean crackGap(int x, int z, com.jeladastudios.ftsgeology.hydrology.RiverNetwork.At a) {
        if (a.distance() == Double.MAX_VALUE || !a.within(FISSURE_RIVER) || !fallsIn(a) || !Relief.active()) return false;
        PlateSample s = LargeForm.riftAt(Relief.seed(), Relief.params(), x, z);
        if (s == null || s.faultDistance() > FISSURE_STEP + FISSURE_WANDER + FISSURE_HALF_MAX + FISSURE_WALL + 1.0 + FALL_RIM) return false;
        if (crackHole(x, z, a)) return true;
        double len = Math.hypot(a.fx(), a.fz());
        if (len < 1e-6) return false;
        for (int k = 1; k <= FALL_RIM; k++) {
            int ux = (int) Math.floor(x + 0.5 - a.fx() / len * k), uz = (int) Math.floor(z + 0.5 - a.fz() / len * k);
            if (crackHole(ux, uz, com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(ux, uz))) return true;
        }
        return false;
    }

    /**
     * How much of a river's dry bank is laid at a column (RIVER_BANKS), for a stream {@code halfWidth} either side of its
     * middle: none near a rift's crack such a stream falls into, where {@link #crackGap} may hold its lip and its crack
     * open, and all of it from {@link #BANK_CRACK_OVER} blocks past the farthest such a column can be. Read off the rift's
     * field alone, never the ground, since the ground's own cut asks it.
     */
    public static double bankClear(int x, int z, double halfWidth) {
        if (!com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CRACK_FALLS) || plugs()
                || halfWidth >= FALL_HALF || !Relief.active()) return 1.0;
        PlateSample s = LargeForm.riftAt(Relief.seed(), Relief.params(), x, z);
        if (s == null) return 1.0;
        double edge = FISSURE_STEP + FISSURE_WANDER + FISSURE_HALF_MAX + FISSURE_WALL + 1.0 + FALL_RIM;
        double t = Math.max(0.0, Math.min(1.0, (s.faultDistance() - edge) / BANK_CRACK_OVER));
        return t * t * (3.0 - 2.0 * t);
    }

    /** Over how many blocks past a crack's reach a stream's bank comes in (RIVER_BANKS). */
    private static final double BANK_CRACK_OVER = 8.0;

    /**
     * Whether a column with no water of its own takes what falls from a stream beside it (CRACK_FALLS): a {@link #crackGap},
     * or the crack's sloping edge beside the channel, let down under the stream's water but not far enough to be a hole.
     */
    public static boolean crackFall(int x, int z, com.jeladastudios.ftsgeology.hydrology.RiverNetwork.At a) {
        if (a.distance() == Double.MAX_VALUE || !a.within(FISSURE_RIVER) || !fallsIn(a) || !Relief.active()) return false;
        if (crackGap(x, z, a)) return true;
        Fissure f = fissureAt(x, z);
        return f != null && f.drop() >= 1.0 && (ServerThreadGround.bluntAt(x, z) || tileAt(x, z).rift());
    }

    /** Whether a column of a made world lies in a rift's crack, for the hot springs: a crack there at least a block deep. */
    public static boolean inCrack(int x, int z) {
        if (!Relief.active() || !tileAt(x, z).rift()) return false;
        Fissure f = fissureAt(x, z);
        return f != null && f.drop() >= 1.0;
    }

    /** One side of the rift's line counted positive, the same side from either plate. */
    private static double acrossOf(PlateSample s) {
        return s.faultDistance() * (Long.compareUnsigned(s.plateId(), s.neighbourId()) < 0 ? 1.0 : -1.0);
    }

    /** How much of a fissure there is at a place along the rift, 0 to 1: none in a trough stretch, none past the rift's end. */
    private static double stretchOf(long seed, PlateSample s) {
        return (1.0 - smooth((riftValley(seed, s.along()) - 0.3) / 0.4)) * LargeForm.riftEnd(s);
    }

    private static long segmentHash(long seed, int k) {
        return com.jeladastudios.ftsgeology.util.SeedHash.mix(seed ^ (k * 0x9E3779B97F4A7C15L));
    }

    /** Whether the world has the overlapping segments and the fields along the axis (RIFT_ECHELON). */
    private static boolean echelon() {
        return com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIFT_ECHELON);
    }

    /**
     * How much of segment {@code k} is there at {@code along}, 0 to 1: full along its middle, dying away at its ends.
     * Segment {@code k} runs from {@code -lap} to 1 of its own length past {@code k} lengths along the rift, so at a
     * place along the rift the segments that can be there are the one whose length it is in and the next.
     */
    private static double segmentTaper(double along, int k) {
        boolean echelon = echelon();
        double lap = echelon ? ECHELON_LAP : FISSURE_LAP, end = echelon ? ECHELON_END : FISSURE_END;
        double u = (along - k * FISSURE_SEG) / FISSURE_SEG;
        if (u < -lap || u > 1.0) return 0.0;
        return smooth((u + lap) / end) * smooth((1.0 - u) / end);
    }

    /**
     * How hot the ground is along a continental rift's axis for the springs, the fumaroles and the sinter floor, 0 to
     * 1 (RIFT_ECHELON); -1 off any continental rift, or in a world without it. In a fissure stretch the heat sits on
     * the crack's own line, full beside it in a geothermal field and gone {@code HEAT_FAR} blocks out, a little
     * beside the crack between the fields; in a trough stretch it lies over the floor about the lakes. Spread over
     * the whole floor by the plate's stress, the springs, the strip and the cracks read as three unrelated things.
     */
    public static double axisHeat(int x, int z) {
        return axisHeat(x, z, false, ThermalFields.on() ? HEAT_LONE_3 : HEAT_LONE_2);
    }

    /**
     * How far onto a field's floor a place beside a crack lies (THERMAL_FIELDS), flat-topped as {@link #springHeat} is
     * but cold between the fields; -1 off any continental rift.
     */
    public static double fieldHeat(int x, int z) {
        return axisHeat(x, z, true, HEAT_LONE_3);
    }

    /**
     * The same for siting the springs: flat-topped out to {@code HEAT_NEAR} blocks from the crack in every world, as
     * the heat itself was before RIFT_FIELDS made it fall off from the crack; read off the falling heat, a third of the
     * springs along a crack were left (round 173).
     */
    public static double springHeat(int x, int z) {
        return axisHeat(x, z, true, HEAT_LONE_2);
    }

    private static double axisHeat(int x, int z, boolean flatTop, double lone2) {
        if (!Relief.active() || !echelon()) return -1;
        long seed = Relief.seed();
        PlateSample s = LargeForm.riftAt(seed, Relief.params(), x, z);
        if (s == null) return -1;
        double across = acrossOf(s), along = s.along();
        double end = LargeForm.riftEnd(s);
        if (end <= 0.0) return 0.0;
        double fissure = 1.0 - smooth((riftValley(seed, along) - 0.3) / 0.4);
        double field = fieldAt(seed, along);
        boolean f2 = fields();
        double lone = f2 ? lone2 : HEAT_LONE, near = f2 ? HEAT_NEAR_2 : HEAT_NEAR, far = f2 ? HEAT_FAR_2 : HEAT_FAR;
        double warmth = field + lone * (1.0 - field);
        double heat = 0.0;
        if (fissure > 0.0) {
            double off = stripDistance(x, z, far);
            if (off >= 0) heat += fissure * warmth * (f2 && !flatTop ? crackHeat(off) : 1.0 - smooth((off - near) / (far - near)));
        }
        if (fissure < 1.0) {
            heat += (1.0 - fissure) * TROUGH_HEAT * warmth
                    * (1.0 - smooth((Math.abs(across) - TROUGH_NEAR) / (TROUGH_FAR - TROUGH_NEAR)));
        }
        return Math.min(1.0, end * heat);
    }

    /**
     * The heat beside a crack (RIFT_FIELDS) by how far a column is from its edge: full at the edge, 0.7 eight blocks
     * out, 0.45 at twenty-four, gone at sixty-four. Round 173: full out to twenty-four blocks, the band's top was flat,
     * and the basin's floor laid one white sheet a hundred and thirty blocks across over the crack, its steps and its
     * slopes; at Krafla and Hengill the ground is altered along the fissures, patchy and pale, and grass between.
     */
    private static double crackHeat(double off) {
        if (off <= 8.0) return 1.0 - 0.3 * Math.max(0.0, off) / 8.0;
        if (off <= 24.0) return 0.7 - 0.25 * (off - 8.0) / 16.0;
        return 0.45 * (1.0 - smooth((off - 24.0) / 40.0));
    }

    /**
     * Where a column lies on a continental rift's crack, for the fumaroles along its lip: {along the axis, blocks from
     * the crack's edge (or the axis's), how much of a geothermal field is there, how much of a fissure}; null off any
     * rift or further than {@code reach} from the crack.
     */
    public static double[] crackAt(int x, int z, double reach) {
        if (!Relief.active() || !echelon()) return null;
        long seed = Relief.seed();
        PlateSample s = LargeForm.riftAt(seed, Relief.params(), x, z);
        if (s == null || LargeForm.riftEnd(s) <= 0.0) return null;
        double off = stripDistance(x, z, reach);
        if (off < 0) return null;
        double along = s.along();
        return new double[] {along, off, fieldAt(seed, along), 1.0 - smooth((riftValley(seed, along) - 0.3) / 0.4)};
    }

    /** How much of a geothermal field there is at a place along the rift, 0 to 1: the fields' cells with soft ends. */
    static double fieldAt(long seed, double along) {
        if (ThermalFields.on()) {
            int k = (int) Math.floor(along / FIELD_CELL_3);
            long g = com.jeladastudios.ftsgeology.util.SeedHash.mix(seed ^ 0x51E1FL ^ (k * 0x9E3779B97F4A7C15L));
            double middle = (k + 0.5 + FIELD_JITTER_3 * (com.jeladastudios.ftsgeology.util.SeedHash.rand01(g) - 0.5)) * FIELD_CELL_3;
            double half = 0.5 * (FIELD_LEAST_3 + (FIELD_MOST_3 - FIELD_LEAST_3) * com.jeladastudios.ftsgeology.util.SeedHash.rand01(
                    com.jeladastudios.ftsgeology.util.SeedHash.mix(g ^ 0x35L)));
            return smooth((half + 0.5 * FIELD_EDGE_2 - Math.abs(along - middle)) / FIELD_EDGE_2);
        }
        boolean f2 = fields();
        double cell = f2 ? FIELD_CELL_2 : FIELD_CELL, share = f2 ? FIELD_SHARE_2 : FIELD_SHARE, edge = f2 ? FIELD_EDGE_2 : FIELD_EDGE;
        int j = (int) Math.floor(along / cell);
        long h = com.jeladastudios.ftsgeology.util.SeedHash.mix(seed ^ 0x51E1DL ^ (j * 0x9E3779B97F4A7C15L));
        if (com.jeladastudios.ftsgeology.util.SeedHash.rand01(h) >= share) return 0.0;
        double u = along - j * cell;
        return smooth(u / edge) * smooth((cell - u) / edge);
    }

    /** Where segment {@code k}'s line lies across the rift at {@code along}: its own sideways step and its wander. */
    private static double segmentLateral(long seed, long h, double along, int k) {
        return FISSURE_STEP * (com.jeladastudios.ftsgeology.util.SeedHash.rand01(h) * 2.0 - 1.0)
                + FISSURE_WANDER * Simplex.fbm(seed ^ 0x7F15L, along, k * 977.0, FISSURE_WANDER_SCALE, 2, 0.5);
    }

    private static double segmentHalf(long h) {
        return FISSURE_HALF_MIN + (FISSURE_HALF_MAX - FISSURE_HALF_MIN)
                * com.jeladastudios.ftsgeology.util.SeedHash.rand01(com.jeladastudios.ftsgeology.util.SeedHash.mix(h ^ 0x11L));
    }

    /**
     * How far a column lies from the rift's strip of young basalt, measured from the crack's edge where the axis is in
     * a fissure stretch (the strip lies along the fissure's line and is cut by it, as Thingvellir's basalt plain is)
     * and from the axis itself where it is not; -1 off any continental rift or further than {@code reach}. Laid on the
     * axis alone, the strip ran beside the fissures, a third line parallel to the cracks and the springs.
     */
    public static double stripDistance(int x, int z, double reach) {
        if (!Relief.active()) return -1;
        long seed = Relief.seed();
        if (!riftNear(seed, x, z, reach + FISSURE_STEP + FISSURE_WANDER + FISSURE_HALF_MAX + RIFT_NEAR_MARGIN)) return -1;
        PlateSample s = LargeForm.riftAt(seed, Relief.params(), x, z);
        if (s == null || s.faultDistance() > reach + FISSURE_STEP + FISSURE_WANDER + FISSURE_HALF_MAX) return -1;
        double across = acrossOf(s), along = s.along();
        double lateral = 0.0, half = 0.0;
        double d = -1.0;
        if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIFT_FISSURES) && stretchOf(seed, s) >= 0.05) {
            boolean echelon = echelon();
            double best = 0.0;
            int k1 = (int) Math.floor(along / FISSURE_SEG);
            for (int k = echelon ? k1 : k1 - 1; k <= (echelon ? k1 + 1 : k1); k++) {
                double taper = segmentTaper(along, k);
                if (taper <= 0.0) continue;
                long h = segmentHash(seed, k);
                if (echelon) {
                    // Every segment that is there (RIFT_ECHELON): through the overlap the strip flanks both cracks, and
                    // narrows away with each at its end. Taking the one most there, the strip's line jumped from one
                    // crack's to the next where they changed places.
                    double dk = Math.max(0.0, Math.abs(across - segmentLateral(seed, h, along, k)) - segmentHalf(h) * taper);
                    d = d < 0 ? dk : Math.min(d, dk);
                } else if (taper > best) {
                    // The line of the segment that is most there at this place along the rift.
                    best = taper;
                    lateral = segmentLateral(seed, h, along, k);
                    half = segmentHalf(h) * taper;
                }
            }
        }
        if (d < 0) d = Math.max(0.0, Math.abs(across - lateral) - half);
        return d <= reach ? d : -1;
    }

    /**
     * Whether a continental rift's line may lie within {@code within} blocks of a column, read off the plates of its
     * four-block cell as the terrain keeps them (round 180). The rift's strip asked every column's own reading of the
     * plates, a twentieth of a new chunk's time, and nearly every column is kilometres from a rift. The cell's middle
     * is under three blocks off, and the bending of the plates moves two points that near apart by under a dozen more,
     * so a line {@link #RIFT_NEAR_MARGIN} blocks further than {@code within} from the middle is further than
     * {@code within} from the column; and the plate model returns every boundary within hundreds of blocks of the
     * nearest, so one that near is among the cell's.
     */
    private static boolean riftNear(long seed, int x, int z, double within) {
        com.jeladastudios.ftsgeology.tectonics.TectonicMap.Edges e =
                com.jeladastudios.ftsgeology.worldgen.terrain.TerrainCache.edges(seed, Relief.params(), x, z);
        if (LargeForm.continentalRift(e.first()) && e.first().faultDistance() <= within) return true;
        for (PlateSample s : e.rest()) if (LargeForm.continentalRift(s) && s.faultDistance() <= within) return true;
        return false;
    }

    /** See {@link #riftNear}: what the cell's middle may be off a column's reading of a line, with room to spare. */
    private static final double RIFT_NEAR_MARGIN = 32.0;

    private static final ThreadLocal<double[][]> SCRATCH =
            ThreadLocal.withInitial(() -> new double[][] {new double[LargeForm.FIELDS], new double[CLASSES], new double[2]});

    /**
     * The ground at a single column, worked out on its own rather than read off a tile: for the river network, which
     * reads one column in every thirty-two over whole regions, and would otherwise have every tile there worked out
     * whole for the one sample it wants. Within a fraction of a block of {@link #groundAt}.
     */
    public static double exactAt(int x, int z) {
        double[][] s = SCRATCH.get();
        boolean server = onServerThread();
        long t0 = server ? System.nanoTime() : 0L;
        double g = carved(Relief.seed(), Relief.params(), x, z, ReliefValleys.tile(x >> SHIFT, z >> SHIFT), s[0], s[1], s[2]);
        if (server) {
            EXACT_SERVER.increment();
            EXACT_SERVER_NANOS.add(System.nanoTime() - t0);
        }
        return g;
    }

    /**
     * The broad shape at a column with every filled plain on its straight edge (FillEdges), for whoever asks what kind of
     * country lies there and not where its ground stands: the biomes, the low country, the named mountains. The moved edge
     * asks the rivers near it, and a question about country that is not built yet would build their tiles for it.
     */
    static double metresStraight(long seed, GeologyParams p, int x, int z, double[] fields, double[] classes) {
        return FillEdges.straight(() -> metres(seed, p, x, z, fields, classes, false));
    }

    /** {@link #exactAt} with every filled plain's edge left straight: what the river network's lattice is worked out on. */
    public static double straightAt(int x, int z) {
        return FillEdges.on() ? FillEdges.straight(() -> exactAt(x, z)) : exactAt(x, z);
    }

    /**
     * The ground at a column without its valleys: the broad shape with the real ground's texture over it and any named
     * mountain, worked out on its own with no tile and no drainage (round 174). For the runtime's regional questions
     * -- the climate's rings kilometres out, the air's water over a 512-block square, a storm's slope -- which read the
     * ground as a blunt field and had, asked through {@link #exactAt}, a valley tile built with its drainage lattice
     * on the server's thread for every column they touched. A valley's cut (a few hundred metres in a belt) is missing
     * from it, so it is no answer for a column someone stands on.
     */
    public static double coarseAt(int x, int z) {
        double[][] s = COARSE_SCRATCH.get();
        long seed = Relief.seed();
        GeologyParams p = Relief.params();
        // A plain's outline asks a valley tile where its river runs (FillEdges): no part of a blunt field.
        double base = FillEdges.straight(() -> metres(seed, p, x, z, s[0], s[1], false));
        double tex = texture(seed, x, z, s[1]);
        double shore = shoreShare(s[0]);
        return shore(x, z, ReliefLandmarks.ground(seed, p, x, z, finish(base, tex, 0.0, 1000.0, 0.0), 0.0), shore);
    }

    /**
     * The start map's sketch of a column, in blocks: the large form with its texture, no hollow filled, no lone massif and
     * no Yellowstone. It asks nothing of the drainage's tables: drawn while the search for Yellowstone's place is still
     * on, it left them hollows with no caldera in them, for the full map to read beside its own.
     */
    static double sketchAt(int x, int z) {
        double[][] s = COARSE_SCRATCH.get();
        long seed = Relief.seed();
        double base = siteMetres(seed, Relief.params(), x, z, s[0], s[1]);
        // No fill here, and none left over from the column this thread read last.
        RAISE.get()[0] = 0;
        return finish(base, texture(seed, x, z, s[1]), 0.0, 1000.0, 0.0);
    }

    /** {@link #openAt(int, int, double[][])} with this thread's own scratch. */
    static double openAt(int x, int z) {
        return openAt(x, z, COARSE_SCRATCH.get());
    }

    /**
     * The ground at a column before its valleys, any named mountain and any beach, in blocks, with the scratch given: what
     * {@link Beaches} reads the sea's edge and a shore's steepness off.
     */
    static double openAt(int x, int z, double[][] s) {
        long seed = Relief.seed();
        double base = FillEdges.straight(() -> metres(seed, Relief.params(), x, z, s[0], s[1], false));
        return finish(base, texture(seed, x, z, s[1]), 0.0, 1000.0, 0.0);
    }

    /**
     * The broad lie of the land at a column, in blocks: the large form with the basins filled and Yellowstone on it, but
     * neither the real ground's texture nor any valley cut into it, worked out on its own with no tile. What the buried
     * ash beds lie under ({@link AshBeds}): a smooth surface the valleys and the hollows of the texture later cut down
     * through.
     */
    public static double broadAt(int x, int z) {
        double[][] s = COARSE_SCRATCH.get();
        return blocks(FillEdges.straight(() -> metres(Relief.seed(), Relief.params(), x, z, s[0], s[1], false)));
    }

    /**
     * {@link #coarseAt}, the climate's continentalness and its erosion at a column, worked out in one go (the broad
     * shape and the texture read once): into {@code out} in that order.
     */
    static void pointAt(int x, int z, double[] out) {
        double[][] s = COARSE_SCRATCH.get();
        long seed = Relief.seed();
        GeologyParams p = Relief.params();
        // A plain's outline asks a valley tile where its river runs (FillEdges): no part of a blunt field.
        double base = FillEdges.straight(() -> metres(seed, p, x, z, s[0], s[1], false));
        double tex = texture(seed, x, z, s[1]);
        double shore = shoreShare(s[0]);
        // The two fields first: the scratch is the coarse ground's too.
        out[1] = continents(s[0], base + tex);
        out[2] = erosionOf(seed, x, z, s[1]);
        out[0] = shore(x, z, ReliefLandmarks.ground(seed, p, x, z, finish(base, tex, 0.0, 1000.0, 0.0), 0.0), shore);
    }

    private static final ThreadLocal<double[][]> COARSE_SCRATCH =
            ThreadLocal.withInitial(() -> new double[][] {new double[LargeForm.FIELDS], new double[CLASSES]});

    /**
     * The tile's ground at a column, without the rift's fissure (as {@link #exactAt} has it), where the tile is already
     * built; NaN where it is not, and nothing is built.
     */
    public static double groundIfTiled(int x, int z) {
        Tile t = builtTile(x, z);
        return t == null ? Double.NaN : t.heightAt(x, z);
    }

    /** The tile a column is in where it is built already; null where it is not, and nothing is built. */
    static Tile builtTile(int x, int z) {
        int tx = x >> SHIFT, tz = z >> SHIFT;
        if (LAST_GEN.get()[0] == generation) {
            for (Tile t : LAST.get()) if (t != null && t.tx == tx && t.tz == tz) return t;
        }
        long key = ((long) tx << 32) ^ (tz & 0xFFFFFFFFL);
        synchronized (TILES) {
            return TILES.get(key);
        }
    }

    /** The climate's erosion at a column, from its kinds of country, as a tile has it. */
    static double erosionOf(long seed, int x, int z, double[] classes) {
        double e = 0;
        for (int c = 0; c < CLASSES; c++) e += classes[c] * EROSION[c];
        return clamp(e + 0.12 * Simplex.noise(seed ^ 0xE205L, x, z, 2500), -1, 1);
    }

    // Counted on the server's own thread, where any of this holds the tick (round 174): the exact columns asked for,
    // and the valley tiles built there.
    private static final java.util.concurrent.atomic.LongAdder EXACT_SERVER = new java.util.concurrent.atomic.LongAdder(),
            EXACT_SERVER_NANOS = new java.util.concurrent.atomic.LongAdder();

    static boolean onServerThread() {
        return "Server thread".equals(Thread.currentThread().getName());
    }

    /** What the ground has cost the server's thread: exact columns and valley tiles worked out there, with their time. */
    public static String runtimeSummary() {
        long n = EXACT_SERVER.sum();
        return String.format(java.util.Locale.ROOT, "on the server thread: %d exact columns (%.1f ms), %s", n,
                EXACT_SERVER_NANOS.sum() / 1e6, ReliefValleys.serverSummary());
    }

    /**
     * The ground with its valleys cut, in blocks. The valleys are cut into the broad shape, and the texture is laid
     * over what is left: a valley's sides keep the gullies and spurs of real ground instead of the cut's own planes,
     * which, laid over every hill, combed the country into ridges. Onto a valley's floor the texture fades, so a river
     * runs on the flat its own deposits make and not over the hills of the patch it crosses.
     */
    static double carved(long seed, GeologyParams p, int x, int z, ReliefValleys.Channels valleys, double[] fields,
                         double[] classes, double[] above) {
        double base = metres(seed, p, x, z, fields, classes, false);
        double tex = texture(seed, x, z, classes);
        double shore = shoreShare(fields);
        double cut = ReliefYellowstone.cutKept(x, z) * valleys.cut(x, z, ReliefValleys.sides(classes) * wander(seed, x, z), blocks(base), above);
        return shore(x, z, ReliefLandmarks.ground(seed, p, x, z, finish(base, tex, cut, above[0], above[1]), cut), shore);
    }

    /**
     * How much of a quiet coast's gentle shore the column just read may take (WIDE_BEACHES, {@link Beaches}), 0 to 1: by
     * its large form and by where the crust puts it, both from the last broad shape read on this thread.
     */
    private static double shoreShare(double[] fields) {
        return Beaches.on() ? Beaches.share(fields, RAISE.get()[1]) : 0.0;
    }

    /** The ground at a column with that share of the gentle shore laid on it, where the country there is steep, and its dunes. */
    private static double shore(int x, int z, double ground, double share) {
        if (share <= 0.0 || !Beaches.near(ground)) return ground;
        return shore(Beaches.window(), x, z, ground, share);
    }

    private static double shore(Beaches.Window w, int x, int z, double ground, double share) {
        if (share <= 0.0 || !Beaches.near(ground)) return ground;
        double g = Beaches.shaped(ground, share, Beaches.steep(w, x, z));
        return g + Beaches.dune(w, x, z, g, share);
    }

    /** The ground at a column as the valleys leave it, with no named mountain on it: what one is laid into. */
    static double plainAt(int x, int z) {
        // Its own scratch: asked from inside the ground of a column, which is still holding the shared one.
        double[][] s = {new double[LargeForm.FIELDS], new double[CLASSES], new double[2]};
        long seed = Relief.seed();
        GeologyParams p = Relief.params();
        double base = metres(seed, p, x, z, s[0], s[1], false);
        double tex = texture(seed, x, z, s[1]);
        ReliefValleys.Channels valleys = ReliefValleys.tile(x >> SHIFT, z >> SHIFT);
        double cut = ReliefYellowstone.cutKept(x, z) * valleys.cut(x, z, ReliefValleys.sides(s[1]) * wander(seed, x, z), blocks(base), s[2]);
        return finish(base, tex, cut, s[2][0], s[2][1]);
    }

    /** The layers of the ground a measuring tool can ask for ({@code /geology terrain dump ... layer}). */
    public static final String[] LAYERS = {"ground", "base", "texture", "cut", "drainage", "landmark", "kind", "trough",
            "floor", "above", "filled", "arid", "closed", "playa", "collision", "furrow"};

    /**
     * One layer of the ground at a column, in metres, unrounded, for tools: the ground itself over the sea, its broad
     * shape, the real ground's texture, the valleys' cut, the ground the drainage is worked out on, what a named
     * mountain adds, and the kind of country (0 flat to 400 high mountains).
     */
    public static double layer(int which, int x, int z) {
        double[][] s = {new double[LargeForm.FIELDS], new double[CLASSES], new double[2]};
        long seed = Relief.seed();
        GeologyParams p = Relief.params();
        double base = metres(seed, p, x, z, s[0], s[1], false);
        return switch (which) {
            case 1 -> base;
            case 2 -> texture(seed, x, z, s[1]);
            case 3 -> METRES_PER_BLOCK * ReliefYellowstone.cutKept(x, z) * ReliefValleys.tile(x >> SHIFT, z >> SHIFT)
                    .cut(x, z, ReliefValleys.sides(s[1]) * wander(seed, x, z), blocks(base), s[2]);
            case 4 -> (ReliefValleys.drainageGround(x, z) - SEA) * METRES_PER_BLOCK;
            case 5 -> (exactAt(x, z) - plainAt(x, z)) * METRES_PER_BLOCK;
            case 6 -> {
                double k = 0;
                for (int c = 0; c < CLASSES; c++) k += 100 * c * s[1][c];
                yield k;
            }
            case 7 -> 100 * ReliefValleys.tile(x >> SHIFT, z >> SHIFT).nearest(x, z, 0);
            case 8 -> METRES_PER_BLOCK * ReliefValleys.tile(x >> SHIFT, z >> SHIFT).nearest(x, z, 1);
            case 9 -> {
                ReliefValleys.tile(x >> SHIFT, z >> SHIFT).cut(x, z, ReliefValleys.sides(s[1]) * wander(seed, x, z), blocks(base), s[2]);
                yield METRES_PER_BLOCK * Math.min(1000, s[2][0]);
            }
            case 10 -> raise();
            case 11 -> 1000.0 * Relief.aridity(x, z);
            case 12 -> ReliefBasins.closedAt(x, z) ? 1000.0 : 0.0;
            case 13 -> { double v = ReliefBasins.playaAt(x, z); yield Double.isNaN(v) ? -1000.0 : (v - SEA) * METRES_PER_BLOCK; }
            case 14 -> 1000.0 * s[0][LargeForm.COLLISION];
            case 15 -> 1000.0 * s[0][LargeForm.FURROW];
            default -> (exactAt(x, z) - SEA) * METRES_PER_BLOCK;
        };
    }

    /** How much steeper or gentler than its rock holds a valley side is here: slow, so a side bends rather than lies flat. */
    static double wander(long seed, int x, int z) {
        return 1.0 + 0.35 * Simplex.fbm(seed ^ 0x51DEL, x, z, 420, 2, 0.5);
    }

    /**
     * The ground from its broad shape, its texture, the valleys' cut, the height over a valley's floor and how much
     * that valley is a glacier's trough.
     */
    private static double finish(double base, double tex, double cut, double above, double ice) {
        // And the deeper the cut, the less of the texture is left on it: the cut is the valley side, and the texture
        // laid whole over a side already as steep as the rock holds made cliffs of it.
        // A trough's floor keeps hardly any: the ice and the gravel after it laid it flat. A river's own floor keeps a
        // quarter; with less, every small valley's floor was a slot with walls where the texture came back.
        double floor = 0.25 - 0.2 * ice;
        double fade = (floor + (1 - floor) * smooth(above / 25.0)) * (1.0 - 0.2 * smooth(cut / 80.0));
        double m = base + tex * fade;
        // Where the broad shape stands clear of the sea, its texture's hollows keep over it too: dug under its level,
        // they stood full of the sea's water far inland, small seas in a plain. A coast's own low ground is left be.
        double clear = smooth((base - 20.0) / 30.0);
        if (clear > 0 && m < INLAND_FLOOR + 40.0) {
            m += clear * (INLAND_FLOOR + 2.0 * Math.log1p(Math.exp((m - INLAND_FLOOR) / 2.0)) - m);
        }
        // Nor does the texture take a valley's floor under the valley the river cut: a patch's broad low dug the floor
        // tens of metres under the bed, a pit the river could not run out of, under the sea's level and full of it.
        double valley = blocks(base) - cut;
        return Math.max(blocks(m) - cut, valley - 1.0 - 24.0 * smooth(above / 25.0));
    }

    /** The lowest the textured ground inland goes, in metres over the sea. */
    private static final double INLAND_FLOOR = 4.0;

    /** How much of a young belt's lift its suture's furrow takes away at its middle (LargeForm.FURROW_HALF). */
    private static final double FURROW_SHARE = 0.7;

    /** Blocks between the samples the valleys' cut is worked out at in a tile, and samples along a side. */
    private static final int VSTEP = 8, VN = SIZE / VSTEP + 1;

    /** The ground before the valleys are cut, in blocks: what the drainage they are cut by is worked out on. */
    static double uncutAt(int x, int z) {
        double[][] s = SCRATCH.get();
        return blocks(metres(Relief.seed(), Relief.params(), x, z, s[0], s[1], false));
    }

    private static Tile compute(long seed, GeologyParams p, int tx, int tz,
                                java.util.concurrent.atomic.AtomicReferenceArray<Beaches.Nodes> table) {
        int x0 = tx << SHIFT, z0 = tz << SHIFT;
        float[] h = new float[N * N];
        ReliefValleys.Channels valleys = ReliefValleys.tile(tx, tz);
        double[] above = new double[2];
        double[] fields = new double[LargeForm.FIELDS], classes = new double[CLASSES];
        // The cut is smooth but for a valley's floor, which the river's own channel is cut into anyway: worked out
        // every eight blocks and read between, a quarter of the work.
        float[] cut = new float[VN * VN], over = new float[VN * VN], ice = new float[VN * VN];
        ReliefValleys.Index index = valleys.own;
        if (index == null) index = valleys.own = valleys.index(x0, z0, x0 + SIZE, z0 + SIZE);
        boolean rift = false, beaches = Beaches.on();
        // For the nodes of the beaches, not to write over the numbers of the sample at hand.
        double[] ownFields = beaches ? new double[LargeForm.FIELDS] : null, ownClasses = beaches ? new double[CLASSES] : null;
        // Each sample's broad shape is worked out once, for the ground, for the valleys' cut on every second line and for
        // the climate's two fields and the beaches' nodes on every fourth; the cut is read between its own samples only
        // once they are all there.
        double[] bases = new double[N * N], texs = new double[N * N], share = beaches ? new double[N * N] : null;
        float[] cont = new float[CN * CN], eros = new float[CN * CN];
        for (int i = 0; i < N; i++) {
            for (int j = 0; j < N; j++) {
                int x = x0 + i * STEP, z = z0 + j * STEP, k = i * N + j;
                double base = metres(seed, p, x, z, fields, classes, false);
                rift |= fields[LargeForm.GRABEN] > FISSURE_GRABEN;
                double tex = texture(seed, x, z, classes);
                bases[k] = base;
                texs[k] = tex;
                if (beaches) {
                    share[k] = shoreShare(fields);
                    if (Beaches.node(x, z)) {
                        // As openAt reads a node that no tile has come by yet: on the plains' straight edges.
                        double open = base;
                        if (FillEdges.on()) {
                            open = metresStraight(seed, p, x, z, ownFields, ownClasses);
                        }
                        Beaches.known(table, x / Beaches.NODE, z / Beaches.NODE, finish(open, tex, 0.0, 1000.0, 0.0));
                    }
                }
                if (i % (VSTEP / STEP) == 0 && j % (VSTEP / STEP) == 0) {
                    int v = i / (VSTEP / STEP) * VN + j / (VSTEP / STEP);
                    cut[v] = (float) (ReliefYellowstone.cutKept(x, z)
                            * valleys.cut(x, z, ReliefValleys.sides(classes) * wander(seed, x, z), blocks(base), above, index));
                    over[v] = (float) Math.min(1000.0, above[0]);
                    ice[v] = (float) above[1];
                }
                if (i % (CSTEP / STEP) == 0 && j % (CSTEP / STEP) == 0) {
                    int c = i / (CSTEP / STEP) * CN + j / (CSTEP / STEP);
                    cont[c] = (float) continents(fields, base + tex);
                    eros[c] = (float) erosionOf(seed, x, z, classes);
                }
            }
        }
        Beaches.Window nodes = beaches ? Beaches.window() : null;
        for (int i = 0; i < N; i++) {
            for (int j = 0; j < N; j++) {
                int x = x0 + i * STEP, z = z0 + j * STEP, k = i * N + j;
                double c = bilinear(cut, VN, VSTEP, i * STEP, j * STEP);
                double g = ReliefLandmarks.ground(seed, p, x, z, finish(bases[k], texs[k], c,
                        bilinear(over, VN, VSTEP, i * STEP, j * STEP), bilinear(ice, VN, VSTEP, i * STEP, j * STEP)), c);
                h[k] = (float) (beaches ? shore(nodes, x, z, g, share[k]) : g);
            }
        }
        return new Tile(tx, tz, h, cont, eros, rift);
    }

    // === The ground itself ==================================================

    /** Metres to the block height of the surface: true scale over the shelf, the deep floor pressed up. */
    public static double blocks(double metres) {
        if (metres >= -300) return SEA + metres / METRES_PER_BLOCK;
        return SEA - 30 + (metres + 300) / 45.0;
    }

    /**
     * The ground's height at a column in metres above the sea, before any river. {@code fields} gets the large form
     * there and {@code classes} the share of each kind of country (both may be reused arrays).
     */
    public static double metres(long seed, GeologyParams p, int x, int z, double[] fields, double[] classes) {
        return metres(seed, p, x, z, fields, classes, true);
    }

    /**
     * The same, with or without real ground's texture: without it, the broad shape the water finds its way over
     * ({@link ReliefValleys}). Read with its texture, nearly every node of the drainage lattice stood in a hollow of
     * its own, each a lake to fill and spill.
     */
    static double metres(long seed, GeologyParams p, int x, int z, double[] fields, double[] classes, boolean texture) {
        return metres(seed, p, x, z, fields, classes, texture, true);
    }

    /**
     * The plain a lone massif would stand on (ReliefMassifs): the broad shape with no massif, no basin filled and no
     * Yellowstone, which the siting of a massif reads without asking the massifs themselves.
     */
    static double siteMetres(long seed, GeologyParams p, int x, int z, double[] fields, double[] classes) {
        return metres(seed, p, x, z, fields, classes, false, false);
    }

    private static final ThreadLocal<double[]> LONE_SHARE = ThreadLocal.withInitial(() -> new double[1]);

    private static double metres(long seed, GeologyParams p, int x, int z, double[] fields, double[] classes,
                                 boolean texture, boolean massifs) {
        LargeForm.sample(seed, p, x, z, fields);
        // The coast wanders through the crust's wide edge: bays and capes from tens of kilometres down to a couple; finer
        // octaves scattered pools of sea over the coastal plains.
        double coastNoise = Simplex.fbm(seed ^ 0xC0A5L, x, z, 22000, 4, 0.55);
        double c = fields[LargeForm.CRUST] + 0.9 * coastNoise;
        // A continent's own ground: broad basins and swells, and here and there a high plateau.
        // (Asked for only where the crust stands on them, as each noise below is only where something is made of it.)
        double landBase = 0.0;
        if (c > COAST_TOP) {
            double swell = Simplex.fbm(seed ^ 0x5E11L, x, z, 30000, 4, 0.5);
            double upland = smooth((Simplex.fbm(seed ^ 0x9A1EL, x, z, 60000, 2, 0.5) - 0.12) / 0.3);
            landBase = Math.max(25.0, 210.0 + 300.0 * swell + 650.0 * upland);
        }
        double base = crust(c, landBase);

        double collision = fields[LargeForm.COLLISION], strength = fields[LargeForm.STRENGTH];
        double worn = fields[LargeForm.WORN], arc = fields[LargeForm.ARC], trench = fields[LargeForm.TRENCH];
        double graben = fields[LargeForm.GRABEN], shoulder = fields[LargeForm.SHOULDER];
        double ridge = fields[LargeForm.RIDGE], transform = fields[LargeForm.TRANSFORM], plume = fields[LargeForm.PLUME];
        double landness = smooth((c + 0.05) / 0.35);
        // A belt is not one height along its length: its massifs and its low passes come and go over tens of kilometres.
        // Its passes come down to seven tenths of it, not half: at half, a belt broke up into separate massifs.
        if (collision != 0.0 || arc != 0.0) {
            double along = 0.7 + 0.3 * smooth((Simplex.fbm(seed ^ 0x5717L, x, z, 26000, 2, 0.5) + 0.3) / 0.6);
            collision *= along;
            arc *= 0.6 + 0.4 * along;
        }

        // The broad lifts and drops, each from its own field.
        // A young belt stands two kilometres high on average and more where it is pressed hardest (the Alps, the
        // Himalaya): lifted 1.3 km, a slow one was a country of hills a few hundred metres deep.
        double lift = (2000.0 + 3000.0 * clamp(strength, 0, 1)) * collision;
        base += lift;
        // The furrow along a young belt's suture: its floor down to three tenths of the belt's lift, a long valley inside
        // the range, not a cut down to the plain.
        double furrow = fields[LargeForm.FURROW];
        base -= FURROW_SHARE * lift * furrow;
        base += 750.0 * worn;
        // Across the coast's band an arc's lift goes over from an island arc's, raised off the deep sea floor, to a
        // continental arc's (COAST_ARCS). Switched half way across, an arc the coast wandered through stood as a wall a
        // kilometre high along that line, straight for kilometres; so did a plume's swell, a few hundred metres.
        boolean coastArcs = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.COAST_ARCS);
        base += (coastArcs ? lerp(landness, 3600.0, 1500.0) : landness > 0.5 ? 1500.0 : 3600.0) * arc;
        base -= 2600.0 * trench * (1 - landness);
        // The rift: its floor let down to a level of its own, its walls coming down in fault blocks, a trough along
        // its axis and the floor between broken by lesser faults (riftDrop); its shoulders lifted either side.
        double[] raise = RAISE.get();
        base += -riftDrop(seed, p, x, z, graben, base, raise) + RIFT_SHOULDER * shoulder;
        base += 2300.0 * ridge * (1 - landness);
        base += (coastArcs ? lerp(landness, 900.0, 600.0) : landness > 0.5 ? 600.0 : 900.0) * plume;

        // What kind of country it is: the tectonic grip first, the quiet interior split by a slow noise.
        // A collision belt is mountains for as high as it is lifted, gentle or not: read by its strength alone, a slow
        // collision's belt -- lifted a kilometre and more -- was country of hills, with the hills' texture and slopes.
        double tect = Math.max(Math.max(collision * (0.72 + 0.28 * strength) * (1 - 0.5 * furrow), worn * 0.62),
                Math.max(Math.max(arc * 0.85, shoulder * 0.75), Math.max(transform * 0.45, plume * 0.4)));
        double mtn = smooth((tect - 0.55) / 0.3);
        double low = smooth((tect - 0.3) / 0.25) - mtn;
        double hillsBelt = smooth((tect - 0.12) / 0.2) - smooth((tect - 0.3) / 0.25);
        double interior = 1.0 - smooth((tect - 0.12) / 0.2);
        double n = interior > 0.0 ? Simplex.fbm(seed ^ 0x1A7DL, x, z, 14000, 3, 0.5) : 0.0;
        double hillsIn = interior * 0.8 * smooth((n - 0.05) / 0.3);
        // About a quarter of the land flat plain, as on Earth; the rest of a quiet interior rolls.
        double flat = interior * (1 - smooth((n + 0.22) / 0.3));
        // The trough along a rift's axis is a lake's floor, flat; the rest of the floor rolls as the country does.
        // Flat across the whole floor, a rift was a featureless plain between two walls kilometres apart.
        flat = Math.max(flat, raise[2] * 0.9);
        double rolling = Math.max(0, interior - hillsIn - flat);
        classes[FLAT] = flat;
        classes[ROLLING] = rolling;
        classes[HILLS] = hillsBelt + hillsIn;
        classes[LOWMTN] = low;
        classes[MTN] = mtn;
        normalise(classes);
        // The sea floor and a coast's last stretch take the flat country's texture whatever lifts them.
        if (landness < 1) {
            double sea = 1 - landness;
            for (int k = 0; k < CLASSES; k++) classes[k] *= landness;
            classes[FLAT] += sea;
        }
        // The massifs and lowlands within a kind of country, kilometres to tens of kilometres across: the scale the
        // patches are too small to carry and the large form too broad to.
        double mid = 0;
        for (int k = 0; k < CLASSES; k++) mid += classes[k] * MASSIF[k];
        if (landness > 0.0) base += landness * mid * 2.5 * Simplex.fbm(seed ^ 0x3A55L, x, z, 10000, 3, 0.5);
        // A lone massif off the belts (LONE_MASSIFS), laid in before the basins and the valleys read the ground, so
        // the rivers run round it; the country over it goes over to low mountains and hills with its height: an old
        // worn block, rounded, its texture a low range's and not a high one's crags (those stood as bare rock horns and
        // held ponds in their hollows).
        if (massifs && ReliefMassifs.on()) {
            double[] share = LONE_SHARE.get();
            double rise = ReliefMassifs.metres(seed, p, x, z, share);
            if (rise > 0) {
                base += rise;
                double w = share[0];
                for (int k = 0; k < CLASSES; k++) classes[k] *= 1 - w;
                classes[LOWMTN] += ReliefMassifs.LOW_RANGE * w;
                classes[HILLS] += (1 - ReliefMassifs.LOW_RANGE) * w;
            }
        }
        // Well inland the ground keeps over the sea: a hollow of the broad shape and the texture under the sea's
        // level would stand as sea water in the middle of a continent.
        double inland = smooth((c - 0.3) / 0.3);
        if (inland > 0 && base < 110) {
            // A soft floor (softplus) at 35 m: a rift's floor or a basin stays a few blocks over the sea and fills
            // with its own lakes, not with sea water at the sea's level in every hollow of its texture.
            double floor = 35.0 + 15.0 * Math.log1p(Math.exp((base - 35.0) / 15.0));
            base = lerp(inland, base, floor);
        }
        if (!massifs) return base;
        // A hollow nothing keeps open is filled to its brim, and its texture buried under the fill.
        double unfilled = base;
        base = ReliefBasins.filled(x, z, base);
        raise[0] = base - unfilled;
        raise[1] = c;
        // Yellowstone's caldera, where this world has it, over the filled ground: the drainage and the rivers read it.
        base = ReliefYellowstone.ground(seed, x, z, base);
        if (!texture) return base;
        return base + ReliefYellowstone.texture(x, z)
                * buried(ReliefTexture.available() ? ReliefTexture.metres(seed, x, z, classes) : Detail.metres(seed, x, z, classes));
    }

    /**
     * How far a rift's floor is let down under the country round it at most, metres; the least it keeps over the sea,
     * and the share of the country's own height it keeps (a low coast's rift is a shallow one); and its shoulders'
     * lift. Let down a fixed 750 m from a country a few hundred metres high, every rift's floor lay at the sea's
     * level, held up by the soft floor below: a plain of sea-level lakes with no floor of its own. Real floors stand
     * where the country puts them: the Rhine's 150 m under hills of 400, the Ethiopian rift's 1600 under a plateau of
     * 2500, the Gregory rift's 1900 under 2700 (DEM3 cross-sections, round 168).
     */
    private static final double RIFT_DROP = 750.0, RIFT_FLOOR_MIN = 120.0, RIFT_FLOOR_SHARE = 0.5, RIFT_SHOULDER = 800.0;
    /** Across a rift, as a share of its half width: where its floor ends and where its walls do. */
    private static final double RIFT_FLOOR = 0.66, RIFT_WALLS = 0.9;
    /**
     * The trough along a rift's axis, where the floor goes on sinking: its half width as a share of the rift's, the
     * width of the scarp at its edge, how far it is let down, and the least of that where its floor rises along the
     * rift (basins and sills, so it holds a chain of lakes and not one long one), as the Gregory rift's floor does from
     * Naivasha to Nakuru. A rift's walls stand kilometres apart; from its floor only the trough is in sight.
     */
    private static final double INNER_HALF = 0.15, INNER_SCARP = 0.025, INNER_DROP = 100.0, INNER_LEAST = 0.3;
    /** The share of a floor fault's spacing that is its scarp: a 30 m throw over some 60 blocks, not 150. */
    private static final double FLOOR_SCARP = 0.06;
    /** Over how much of the way across, as a share of the half width, the floor's faults die out before its edge. */
    private static final double FLOOR_EDGE_FADE = 0.05;
    /**
     * The lesser faults across the floor between the trough and the walls, each a scarp facing the axis and a block
     * tilted gently away from it, in stretches: how many across the floor and the throw of each, metres. The Ethiopian
     * and Gregory rifts' floors are stepped every few kilometres by 40 to 130 m (DEM3, round 168).
     */
    private static final int FLOOR_FAULTS = 4;
    private static final double FLOOR_THROW = 30.0;

    /** How far across a rift a column lies from the graben's field, 0 at the axis to 1 at the field's edge. */
    static double riftAcross(double graben) {
        // The field is (1 - t^2)^2 of the distance across, t a share of the half width: read t back off it.
        return Math.sqrt(Math.max(0.0, 1.0 - Math.sqrt(Math.min(1.0, graben))));
    }

    /**
     * How far down a rift lets the ground at a column, metres: the floor's own level under the country's ({@code base},
     * the country's height before the rift), the walls down to it ({@link #riftWalls}), the trough and the floor's
     * faults within ({@link #riftInner}).
     */
    static double riftDrop(long seed, GeologyParams p, int x, int z, double graben, double base) {
        return riftDrop(seed, p, x, z, graben, base, RAISE.get());
    }

    /** The same, {@code read}'s third value told how much of the column lies in the trough ({@link #RAISE}). */
    private static double riftDrop(long seed, GeologyParams p, int x, int z, double graben, double base, double[] read) {
        read[2] = 0.0;
        if (graben <= 0.0) return 0.0;
        double t = riftAcross(graben);
        if (t >= RIFT_WALLS) return 0.0;
        double floor = Math.max(RIFT_FLOOR_MIN, Math.max(base - RIFT_DROP, base * RIFT_FLOOR_SHARE));
        double down = Math.max(0.0, base - floor) * riftWalls(seed, x, z, t);
        if (t < RIFT_FLOOR) {
            // In stretches the axis has no trough, only the fissure (RIFT_FISSURES): the lakes come and go along it.
            double valley = 1.0;
            if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                    com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIFT_FISSURES)) {
                PlateSample s = LargeForm.riftAt(seed, p, x, z);
                if (s != null) valley = riftValley(seed, s.along());
            }
            down += riftInner(seed, x, z, t, valley, read);
        }
        return down;
    }

    /**
     * The trough along the axis and the faults across the floor, as metres down (the faults' tilted blocks stand up,
     * and come out negative). {@code valley} is how much of a trough there is here, 0 to 1.
     */
    private static double riftInner(long seed, int x, int z, double t, double valley, double[] read) {
        // The trough's edge and the faults wander in and out along the rift.
        double u = t + 0.05 * Simplex.fbm(seed ^ 0x1F7EL, x, z, 1800.0, 2, 0.5);
        double edge = smooth((u - (INNER_HALF - INNER_SCARP)) / INNER_SCARP);
        double along = smooth((Simplex.fbm(seed ^ 0x6E2AL, x, z, 6000.0, 2, 0.5) + 0.35) / 0.7);
        double trough = (1.0 - edge) * INNER_DROP * (INNER_LEAST + (1.0 - INNER_LEAST) * along) * valley;
        read[2] = (1.0 - edge) * valley;
        double steps = 0.0;
        if (u > INNER_HALF) {
            double faulted = smooth((Simplex.fbm(seed ^ 0x2D4CL, x, z, 3500.0, 2, 0.5) - 0.05) / 0.35);
            double v = (u - INNER_HALF) / (RIFT_FLOOR - INNER_HALF) * FLOOR_FAULTS;
            double frac = v - Math.floor(v);
            steps = FLOOR_THROW * faulted * (smooth(frac / FLOOR_SCARP) - frac);
            // The faults die out at the floor's edge (FLOOR_EDGE): cut off there at whatever throw the last one had,
            // the floor stood a straight step of up to thirty metres along the foot of the rift's wall.
            if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                    com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.FLOOR_EDGE)) {
                steps *= 1.0 - smooth((t - (RIFT_FLOOR - FLOOR_EDGE_FADE)) / FLOOR_EDGE_FADE);
            }
        }
        return trough - steps;
    }
    /** The fault blocks a rift's wall comes down in, and the share of each that is its scarp. */
    private static final int RIFT_STEPS = 2;
    private static final double RIFT_SCARP = 0.4;
    /**
     * How far, in fault blocks, the faults wander in and out along a rift, and over how many blocks; and over how many a
     * scarp comes and goes. Kept at one level of the field the scarps ran unbroken for a hundred kilometres, and round
     * a rift's end in rings, as terraces do round a hill.
     */
    private static final double RIFT_WANDER = 0.55, RIFT_WANDER_SCALE = 2600.0, RIFT_SEGMENTS = 4200.0;

    /**
     * How far down a rift's walls let the ground at a column, 0 to 1, by the share {@code t} of the way across: a
     * floor level across most of the rift, and walls that come down to it in a few fault blocks, each a scarp and a
     * tilted bench, as the Gregory Rift's and the Rhine Graben's do. Let down along the field's own smooth bump
     * instead, a rift was a bowl eighteen kilometres across with sides of six degrees, and it did not read as a rift.
     * The faults are in stretches: one steps out from the wall and dies away as the next takes over, and here and there
     * the wall is one worn slope.
     */
    static double riftWalls(long seed, int x, int z, double t) {
        if (t <= RIFT_FLOOR) return 1.0;
        if (t >= RIFT_WALLS) return 0.0;
        double ramp = (t - RIFT_FLOOR) / (RIFT_WALLS - RIFT_FLOOR) * RIFT_STEPS;
        // Each fault in its own place along the rift; the wall's foot and top stay where they are.
        double edge = Math.min(ramp, RIFT_STEPS - ramp);
        ramp += RIFT_WANDER * Math.min(1.0, edge) * Simplex.fbm(seed ^ 0x7A1FL, x, z, RIFT_WANDER_SCALE, 2, 0.5);
        ramp = clamp(ramp, 0.0, RIFT_STEPS);
        int k = Math.min(RIFT_STEPS - 1, (int) Math.floor(ramp));
        double u = ramp - k;
        // Where a stretch of fault has died away the block comes down as a slope, not a scarp.
        double worn = smooth((Simplex.fbm(seed ^ 0x3C5DL, x, z, RIFT_SEGMENTS, 2, 0.5) + 0.2) / 0.5);
        double share = RIFT_SCARP + (1.0 - RIFT_SCARP) * worn;
        double scarp = smooth((u - (1.0 - share)) / share);
        // Each bench leans a little back towards the wall, as a fault block tilts.
        double bench = 0.12 * (1.0 - scarp) * u;
        return 1.0 - (k + scarp + bench) / RIFT_STEPS;
    }

    /**
     * The texture over a filled broad shape: the fill buries it, and what stood higher than the fill is deep stands
     * out of the plain as it was, a hill in the plain; the plain itself keeps a little of it as its own lie. Scaled down
     * by the fill's depth instead, the ground round a plain was neither hills nor plain, every hill at half its height,
     * and a third of the land was flat.
     */
    private static double buried(double tex) {
        double raise = raise();
        // A hollow of the texture fills no faster than a few times the fill's own depth (BASIN_RIMS): kept in proportion
        // alone, a hollow a hundred metres deep came back within the last few metres of fill at a basin's rim, and the
        // ground stood up there in a wall seven blocks high in a block.
        if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.BASIN_RIMS)) {
            return Math.max(tex - raise, Math.min(ReliefBasins.keep(raise) * tex, tex + RIM_FILL * raise));
        }
        return Math.max(tex - raise, ReliefBasins.keep(raise) * tex);
    }

    /** How many metres of a texture's hollow a metre of fill may take up (BASIN_RIMS). */
    private static final double RIM_FILL = 3.0;

    /**
     * What the last broad shape read on this thread was raised by, where the crust put its column (the coast's
     * own field), and how much of the column lies in a rift's trough, 0 to 1 (for the flat class). One array for the
     * three: each is a look through the thread's own table, and a tile makes thousands.
     */
    private static final ThreadLocal<double[]> RAISE = ThreadLocal.withInitial(() -> new double[3]);

    /** How much the last broad shape read on this thread was raised by filling a hollow, in metres. */
    static double raise() {
        return RAISE.get()[0];
    }

    /** The texture at a column, as the fill of the broad shape just read there leaves it (see {@link #buried}). */
    private static double texture(long seed, int x, int z, double[] classes) {
        return ReliefYellowstone.texture(x, z) * buried(ReliefTexture.available() ? ReliefTexture.metres(seed, x, z, classes) : Detail.metres(seed, x, z, classes));
    }

    /** The crust's field up to which its height is the sea's and the shore's own, whatever the land behind it stands at. */
    private static final double COAST_TOP = 0.06;

    /** The crust's height: the abyss, the slope, the shelf, the coast and the continent's own ground. */
    private static double crust(double c, double land) {
        if (c <= -0.6) return -4200;
        if (c <= -0.25) return lerp(smooth((c + 0.6) / 0.35), -4200, -2700);
        if (c <= -0.08) return lerp(smooth((c + 0.25) / 0.17), -2700, -150);
        if (c <= 0.0) return lerp((c + 0.08) / 0.08, -150, -35);
        if (c <= COAST_TOP) return lerp(smooth(c / COAST_TOP), -35, 8);
        if (c <= 0.45) return lerp(smooth((c - 0.06) / 0.39), 8, 0.55 * land);
        return lerp(smooth(Math.min(1, (c - 0.45) / 0.55)), 0.55 * land, land);
    }

    /** The climate's continentalness: deep sea, sea, coast, near and far inland, as vanilla's biomes read it. */
    private static double continents(double[] fields, double metres) {
        return continents(fields, metres, com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SEA_BIOMES));
    }

    /**
     * The continentalness of the deep sea. Vanilla's deep oceans begin at -1.05 and its mushroom fields end there; read
     * exactly on the border, a lukewarm or warm abyss came out mushroom fields (SEA_BIOMES). Under the change the abyss
     * stays a little inside the deep oceans' band, as the tall world's does ({@code TerrainFields}).
     */
    static double abyss(boolean seaBiomes) {
        return seaBiomes ? -1.02 : -1.05;
    }

    /** {@link #continents(double[], double)}, told whether the world has SEA_BIOMES: for the unit tests. */
    static double continents(double[] fields, double metres, boolean seaBiomes) {
        if (metres < 0) {
            double abyss = abyss(seaBiomes);
            if (metres < -2500) return abyss;
            if (metres < -200) return lerp((metres + 2500) / 2300, abyss, -0.3);
            return lerp((metres + 200) / 200, -0.3, -0.2);
        }
        double inland = clamp(fields[LargeForm.CRUST], 0, 1);
        return lerp(smooth(Math.min(1, metres / 40)), -0.17, -0.1) + 0.85 * inland;
    }

    private static void normalise(double[] a) {
        double s = 0;
        for (double v : a) s += Math.max(0, v);
        for (int i = 0; i < a.length; i++) a[i] = s > 0 ? Math.max(0, a[i]) / s : (i == ROLLING ? 1 : 0);
    }

    static double smooth(double t) {
        t = clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : v > hi ? hi : v;
    }

    static double lerp(double t, double a, double b) {
        return a + (b - a) * t;
    }
}
