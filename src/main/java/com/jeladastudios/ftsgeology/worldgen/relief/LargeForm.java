// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.tectonics.HotspotMap;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.tectonics.TectonicMap;
import com.jeladastudios.ftsgeology.util.IdleHands;
import com.jeladastudios.ftsgeology.util.SharedLines;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The large form of the relief world: what the plates make of the ground over tens of kilometres -- which crust is
 * continent and which is sea floor, where a collision lifts a broad belt, where an arc stands behind a trench, where a
 * rift drops its floor between raised shoulders -- as a handful of smooth fields.
 *
 * <p>The plate model answers by the nearest boundary, and the nearest boundary changes from one column to the next
 * at every junction: read straight, every field steps there, and a step in a field is a wall in the ground (the
 * old terrain's belt-and-rift junctions). Here the plate model is read on a coarse grid, each field's kernel taken
 * at every boundary the model returns, and the grid is then blurred, each field by its own width. What comes out is
 * smooth by construction: no junction, no boundary line and no edge of a kernel can show as a straight line in the
 * ground. A point between the grid's nodes is read by a cubic through the sixteen round it, so even the slope is
 * continuous.</p>
 *
 * <p>The grid is kept in square blocks of {@value #CELLS}x{@value #CELLS} nodes, each worked out once, with a margin
 * wide enough for the widest blur, the first time anything asks for a point in it.</p>
 */
public final class LargeForm {

    private LargeForm() {}

    /** Blocks between the grid's nodes. */
    static final int GRID = 128;
    /** Nodes along the side of one block of the grid. */
    static final int CELLS = 64;
    private static final int SPAN = GRID * CELLS;

    // The fields, in the order they are kept.
    static final int CRUST = 0, COLLISION = 1, WORN = 2, ARC = 3, TRENCH = 4, GRABEN = 5, SHOULDER = 6, RIDGE = 7,
            TRANSFORM = 8, PLUME = 9, STRENGTH = 10, FURROW = 11, FIELDS = 12;
    /**
     * How wide each field is blurred, in blocks (one standard deviation). The crust's is not used: the crust is read off
     * a coarser grid of its own ({@link #crust}), and the fine grid keeps nothing of it.
     */
    private static final double[] BLUR = {1400, 700, 700, 600, 500, 300, 300, 1000, 300, 300, 900, 300};
    /**
     * The half-width of a young belt's longitudinal furrow along its suture, in blocks: the sheared, broken rock of the
     * join between the two plates, worn down faster than the ranges either side of it. Its rivers gather the valleys
     * coming down off both ranges and run along the belt, as the Rhone does through the Valais and the Yarlung Tsangpo
     * behind the Himalaya.
     */
    static final double FURROW_HALF = 900;
    /** Along a belt, over what length the furrow comes and goes, in blocks; and how much of the belt has one. */
    private static final double FURROW_RUN = 40000, FURROW_FROM = -0.25;

    // How far each kernel reaches from its boundary, in blocks.
    /** A collision belt's half-width. */
    static final double COLLISION_HALF = 4500;
    /** An arc's distance behind its trench and the half-width of its band. */
    static final double ARC_AT = 2600, ARC_HALF = 2000;
    static final double TRENCH_HALF = 1200;
    /** A rift's floor half-width; its shoulders' distance and half-width. */
    static final double GRABEN_HALF = 900, SHOULDER_AT = 1400, SHOULDER_HALF = 900;
    static final double RIDGE_HALF = 4000, TRANSFORM_HALF = 900;
    /** How far the boundaries are bent off their straight segments, and over what length. */
    private static final double WARP = 1600, WARP_SCALE = 9000, WARP_LONG = 7000, WARP_LONG_SCALE = 45000;

    /**
     * As far as the widest blur of a kept field reaches. Nothing in a block depends on how much wider it is: the blur
     * reads no node past its reach. Sized for the crust's blur too, a third of every block's nodes was worked out for
     * a field nothing read (round 206).
     */
    private static final int MARGIN = (int) Math.ceil(3.0 * widest() / GRID) + 1;

    /**
     * How many fields' grids the kept blocks may hold together, a block counting one more for itself: as much memory as
     * ninety-six blocks of every field took. A block keeps about three fields, so some four hundred are kept; ninety-six
     * were too few for a volcano search over a hundred and seventy kilometres, which worked out more than half its
     * blocks twice (round 206).
     */
    private static final int KEPT_FIELDS = 96 * FIELDS;
    private static final Map<Long, float[][]> BLOCKS = new LinkedHashMap<>(512, 0.75f, true);
    /** What the kept blocks hold, in fields' grids. Guarded by {@link #BLOCKS}. */
    private static int keptFields;
    private static final Map<Long, SharedLines<float[][]>> PENDING = new ConcurrentHashMap<>();
    private static volatile long forSeed = Long.MIN_VALUE;
    /** Raised whenever the kept blocks are dropped, so a thread drops the ones it holds too. */
    private static volatile int generation;

    /** The last few blocks of the grid a thread read, so a run of nearby points does not go to the shared map. */
    private static final ThreadLocal<Recent> RECENT = ThreadLocal.withInitial(Recent::new);

    private static final class Recent {
        final long[] keys = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE};
        final float[][][] blocks = new float[4][][];
        int generation = -1;
        int next;
        final double[] w = new double[16], wx = new double[4], wz = new double[4], cwx = new double[4], cwz = new double[4];
        /** And of the crust's coarser grid: the sixteen nodes round a point straddle up to four of its blocks too. */
        final long[] ckeys = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE};
        final float[][] cblocks = new float[4][];
        int cnext;
    }

    /** The fields at a column, read off the blurred grid. {@code out} is filled, {@link #FIELDS} long. */
    public static void sample(long seed, GeologyParams p, double x, double z, double[] out) {
        Recent r = RECENT.get();
        checkSeed(seed);
        if (r.generation != generation) {
            java.util.Arrays.fill(r.keys, Long.MIN_VALUE);
            java.util.Arrays.fill(r.ckeys, Long.MIN_VALUE);
            r.generation = generation;
        }
        double gx = x / GRID, gz = z / GRID;
        int ix = (int) Math.floor(gx), iz = (int) Math.floor(gz);
        weights(gx - ix, r.wx);
        weights(gz - iz, r.wz);
        java.util.Arrays.fill(out, 0, FIELDS, 0.0);
        int sx = ix - 1 & CELLS - 1, sz = iz - 1 & CELLS - 1;
        if (sx <= CELLS - 4 && sz <= CELLS - 4) {
            // All sixteen in one block, as they mostly are: field by field, the nodes in the same order.
            float[][] blk = recent(r, seed, p, Math.floorDiv(ix - 1, CELLS), Math.floorDiv(iz - 1, CELLS));
            double[] ws = r.w;
            for (int a = 0, k = 0; a < 4; a++) for (int b = 0; b < 4; b++) ws[k++] = r.wx[a] * r.wz[b];
            for (int f = CRUST + 1; f < FIELDS; f++) {
                float[] v = blk[f];
                if (v == null) continue;
                double sum = 0.0;
                for (int a = 0, k = 0; a < 4; a++) {
                    int row = (sx + a) * CELLS + sz;
                    for (int b = 0; b < 4; b++) sum += ws[k++] * v[row + b];
                }
                out[f] = sum;
            }
            out[CRUST] = crust(r, seed, p, x, z);
            return;
        }
        // The sixteen nodes round the point may straddle up to four blocks of the grid; each read from its own.
        for (int a = 0; a < 4; a++) {
            int nx = ix - 1 + a;
            for (int b = 0; b < 4; b++) {
                int nz = iz - 1 + b;
                double w = r.wx[a] * r.wz[b];
                float[][] blk = recent(r, seed, p, Math.floorDiv(nx, CELLS), Math.floorDiv(nz, CELLS));
                int k = Math.floorMod(nx, CELLS) * CELLS + Math.floorMod(nz, CELLS);
                // A field a block does not keep is nothing over all of it.
                for (int f = CRUST + 1; f < FIELDS; f++) {
                    float[] v = blk[f];
                    if (v != null) out[f] += w * v[k];
                }
            }
        }
        out[CRUST] = crust(r, seed, p, x, z);
    }

    /**
     * The fields at a single node, unblurred but for the crust: for the wind's way over the country round a place
     * ({@link WindRain}), which reads one node in every sixteen, up to fourteen kilometres off, and would have had whole
     * blocks of the grid worked out there for them.
     */
    static void rough(long seed, GeologyParams p, int x, int z, double[] out) {
        checkSeed(seed);
        Recent r = RECENT.get();
        if (r.generation != generation) {
            java.util.Arrays.fill(r.keys, Long.MIN_VALUE);
            java.util.Arrays.fill(r.ckeys, Long.MIN_VALUE);
            r.generation = generation;
        }
        kernels(seed, p, x, z, out);
        out[CRUST] = crust(r, seed, p, x, z);
    }

    // === The crust, on a coarser grid ===========================================

    /**
     * Which crust a column stands on, -1 sea floor to 1 continent, blurred over {@value #CRUST_BLUR} blocks. A coast
     * follows the crust, and blurred over a kilometre or two it followed the plate boundary as a line; this wide, the
     * coast's own noise has twenty kilometres of shelf and lowland to wander through, and makes bays, capes and islands
     * of it. Too wide a blur for the fine grid's margin, so it has a grid of its own, four times coarser.
     */
    private static final int CGRID = 512, CCELLS = 32;
    private static final double CRUST_BLUR = 5000;
    private static final int CMARGIN = (int) Math.ceil(3.0 * CRUST_BLUR / CGRID) + 1;
    private static final Map<Long, float[]> COARSE = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, float[]> e) {
            return size() > 48;
        }
    };
    private static final Map<Long, SharedLines<float[]>> COARSE_PENDING = new ConcurrentHashMap<>();

    private static double crust(Recent r, long seed, GeologyParams p, double x, double z) {
        double gx = x / CGRID, gz = z / CGRID;
        int ix = (int) Math.floor(gx), iz = (int) Math.floor(gz);
        double[] wx = r.cwx, wz = r.cwz;
        weights(gx - ix, wx);
        weights(gz - iz, wz);
        double v = 0;
        int sx = ix - 1 & CCELLS - 1, sz = iz - 1 & CCELLS - 1;
        if (sx <= CCELLS - 4 && sz <= CCELLS - 4) {
            float[] blk = recentCrust(r, seed, p, Math.floorDiv(ix - 1, CCELLS), Math.floorDiv(iz - 1, CCELLS));
            for (int a = 0; a < 4; a++) {
                int row = (sx + a) * CCELLS + sz;
                for (int b = 0; b < 4; b++) v += wx[a] * wz[b] * blk[row + b];
            }
            return v;
        }
        for (int a = 0; a < 4; a++) {
            int nx = ix - 1 + a;
            for (int b = 0; b < 4; b++) {
                int nz = iz - 1 + b;
                int bx = Math.floorDiv(nx, CCELLS), bz = Math.floorDiv(nz, CCELLS);
                float[] blk = recentCrust(r, seed, p, bx, bz);
                v += wx[a] * wz[b] * blk[Math.floorMod(nx, CCELLS) * CCELLS + Math.floorMod(nz, CCELLS)];
            }
        }
        return v;
    }

    /**
     * A block of the crust's grid, kept by the thread, four of them: with one, a point between two blocks went to the
     * shared map, and its lock, for every node, and the generator's workers queued on it.
     */
    private static float[] recentCrust(Recent r, long seed, GeologyParams p, int bx, int bz) {
        long key = ((long) bx << 32) ^ (bz & 0xFFFFFFFFL);
        for (int c = 0; c < 4; c++) if (r.ckeys[c] == key) return r.cblocks[c];
        float[] blk = coarse(seed, p, bx, bz, key);
        r.ckeys[r.cnext] = key;
        r.cblocks[r.cnext] = blk;
        r.cnext = (r.cnext + 1) & 3;
        return blk;
    }

    private static float[] coarse(long seed, GeologyParams p, int bx, int bz, long key) {
        synchronized (BLOCKS) {
            float[] hit = COARSE.get(key);
            if (hit != null) return hit;
        }
        SharedLines<float[]> begun = COARSE_PENDING.get(key);
        if (begun != null) return begun.helped();
        int n = CCELLS + 2 * CMARGIN;
        float[] raw = new float[n * n], tmp = new float[n * n];
        int x0 = (bx * CCELLS - CMARGIN) * CGRID, z0 = (bz * CCELLS - CMARGIN) * CGRID;
        SharedLines<float[]> mine = new SharedLines<>(IdleHands.PLATES, n, i -> {
            for (int j = 0; j < n; j++) {
                int x = x0 + i * CGRID, z = z0 + j * CGRID;
                raw[i * n + j] = TectonicMap.seededKindAt(seed, x, z, p).isOceanic() ? -1f : 1f;
            }
        });
        SharedLines<float[]> other = COARSE_PENDING.putIfAbsent(key, mine);
        if (other != null) return other.helped();
        try {
            return mine.make(() -> {
                mine.all(HANDS);
                float[] out = new float[CCELLS * CCELLS];
                blur(raw, tmp, n, CMARGIN, CRUST_BLUR / CGRID, out);
                synchronized (BLOCKS) {
                    COARSE.put(key, out);
                }
                return out;
            });
        } finally {
            COARSE_PENDING.remove(key);
        }
    }

    private static float[][] recent(Recent r, long seed, GeologyParams p, int bx, int bz) {
        long key = ((long) bx << 32) ^ (bz & 0xFFFFFFFFL);
        for (int i = 0; i < 4; i++) if (r.keys[i] == key) return r.blocks[i];
        float[][] b = block(seed, p, bx, bz);
        r.keys[r.next] = key;
        r.blocks[r.next] = b;
        r.next = (r.next + 1) & 3;
        return b;
    }

    /** Catmull-Rom weights for the four nodes round a point a fraction {@code t} past the second. */
    private static void weights(double t, double[] w) {
        double t2 = t * t, t3 = t2 * t;
        w[0] = 0.5 * (-t3 + 2 * t2 - t);
        w[1] = 0.5 * (3 * t3 - 5 * t2 + 2);
        w[2] = 0.5 * (-3 * t3 + 4 * t2 + t);
        w[3] = 0.5 * (t3 - t2);
    }

    private static void checkSeed(long seed) {
        if (forSeed == seed) return;
        synchronized (BLOCKS) {
            if (forSeed != seed) {
                BLOCKS.clear();
                keptFields = 0;
                forSeed = seed;
                COARSE.clear();
                generation++;
            }
        }
    }

    /** For the stall report: how many are being worked out now. */
    static int pending() {
        return PENDING.size() + COARSE_PENDING.size();
    }

    private static float[][] block(long seed, GeologyParams p, int bx, int bz) {
        checkSeed(seed);
        long key = ((long) bx << 32) ^ (bz & 0xFFFFFFFFL);
        synchronized (BLOCKS) {
            float[][] hit = BLOCKS.get(key);
            if (hit != null) return hit;
        }
        SharedLines<float[][]> begun = PENDING.get(key);
        if (begun != null) return begun.helped();
        Kernels raw = new Kernels(seed, p, bx, bz);
        SharedLines<float[][]> mine = new SharedLines<>(IdleHands.PLATES, Kernels.N, raw::line);
        SharedLines<float[][]> other = PENDING.putIfAbsent(key, mine);
        if (other != null) return other.helped();
        try {
            return mine.make(() -> {
                mine.all(HANDS);
                float[][] made = blurred(raw);
                synchronized (BLOCKS) {
                    float[][] was = BLOCKS.put(key, made);
                    if (was != null) keptFields -= weight(was);
                    keptFields += weight(made);
                    // The least recently read go first.
                    var eldest = BLOCKS.entrySet().iterator();
                    while (keptFields > KEPT_FIELDS && BLOCKS.size() > 1) {
                        keptFields -= weight(eldest.next().getValue());
                        eldest.remove();
                    }
                }
                return made;
            });
        } finally {
            PENDING.remove(key);
        }
    }

    /** What a kept block holds, in fields' grids, counting one for itself. */
    private static int weight(float[][] block) {
        int n = 1;
        for (float[] f : block) if (f != null) n++;
        return n;
    }

    public static void clear() {
        synchronized (BLOCKS) {
            BLOCKS.clear();
            keptFields = 0;
            forSeed = Long.MIN_VALUE;
            COARSE.clear();
            READS.clear();
            generation++;
        }
    }

    /** The most idle workers called to a block of either grid. */
    private static final int HANDS = 8;

    /** The raw kernels over a block of the grid and its margin, a line of nodes at a time, whoever works each out. */
    private static final class Kernels {
        static final int N = CELLS + 2 * MARGIN;
        final float[][] raw = new float[FIELDS][];
        /** The fields that are something on each line. */
        final boolean[][] any = new boolean[N][];
        private final long seed;
        private final GeologyParams p;
        private final int x0, z0;

        Kernels(long seed, GeologyParams p, int bx, int bz) {
            this.seed = seed;
            this.p = p;
            x0 = (bx * CELLS - MARGIN) * GRID;
            z0 = (bz * CELLS - MARGIN) * GRID;
            for (int f = CRUST + 1; f < FIELDS; f++) raw[f] = new float[N * N];
        }

        void line(int i) {
            boolean[] some = new boolean[FIELDS];
            double[] one = new double[FIELDS];
            for (int j = 0; j < N; j++) {
                kernels(seed, p, x0 + i * GRID, z0 + j * GRID, one);
                for (int f = CRUST + 1; f < FIELDS; f++) {
                    float v = (float) one[f];
                    raw[f][i * N + j] = v;
                    if (v != 0) some[f] = true;
                }
            }
            any[i] = some;
        }
    }

    /** One block of the grid: the raw kernels over it and its margin, each blurred, the margin then cut off. */
    private static float[][] blurred(Kernels k) {
        int n = Kernels.N;
        float[][] raw = k.raw;
        boolean[] any = new boolean[FIELDS];
        for (boolean[] some : k.any) for (int f = CRUST + 1; f < FIELDS; f++) any[f] |= some[f];
        // Kept are the fields that are something over the block: a trench's, a ridge's, a rift's are nothing over most
        // of the world, and a field with nothing over the block and its margin blurs to nothing.
        float[][] out = new float[FIELDS][];
        float[] tmp = new float[n * n];
        for (int f = CRUST + 1; f < FIELDS; f++) {
            if (!any[f]) continue;
            float[] o = new float[CELLS * CELLS];
            if (blur(raw[f], tmp, n, MARGIN, BLUR[f] / GRID, o)) out[f] = o;
        }
        return out;
    }

    /**
     * Where the plate model is read for a column: bent off the model's straight lines twice over, a long sweep that
     * turns a belt into an arc over hundreds of kilometres and a shorter wander along it.
     */
    public static double warpX(long seed, double x, double z) {
        return x + WARP_LONG * Simplex.fbm(seed ^ 0x4D21L, x, z, WARP_LONG_SCALE, 2, 0.5)
                + WARP * Simplex.fbm(seed ^ 0x51E1L, x, z, WARP_SCALE, 3, 0.5);
    }

    public static double warpZ(long seed, double x, double z) {
        return z + WARP_LONG * Simplex.fbm(seed ^ 0x6A0FL, x, z, WARP_LONG_SCALE, 2, 0.5)
                + WARP * Simplex.fbm(seed ^ 0x2B07L, x, z, WARP_SCALE, 3, 0.5);
    }

    /**
     * The graben's own kernel at a column, unblurred: from the plate model alone, as cheap as one reading of it. For
     * finding a rift, which would otherwise build the blurred grid over everything it searches.
     */
    public static double grabenAt(long seed, GeologyParams p, int x, int z) {
        return plates(seed, p, x, z).graben;
    }

    private static double grabenOf(PlateSample s) {
        if (!continentalRift(s)) return 0.0;
        return kernel(s.faultDistance() / GRABEN_HALF) * riftEnd(s);
    }

    /** A boundary pulling two continents apart: the one kind of boundary a rift valley stands on. */
    static boolean continentalRift(PlateSample s) {
        return s.boundaryType() == FaultType.DIVERGENT && !s.plateKind().isOceanic() && !s.neighbourKind().isOceanic();
    }

    /**
     * The nearest continental rift's reading at a column, from the plate model alone, or null where none is near. Kept
     * a column at a time: the fissure, the crack's heat and the strip ask it of every column the ground is read at, and
     * the ground is read at a column again for every height a biome or a density is sampled at.
     */
    static PlateSample riftAt(long seed, GeologyParams p, int x, int z) {
        return plates(seed, p, x, z).rift;
    }

    /**
     * A column's reading of the plates as kept, with the world it was read for: the nearest continental rift and the
     * arc's kernel, both off the one reading. A chunk's rock asked the arc of every column three times over (the fill,
     * the surface rule, the ore bodies), a whole reading of the plates each time, and a fifth of a new chunk's time went
     * there (round 180); the rift's own table, one way and half the size, missed on most of a chunk's columns by the
     * time its surface was laid.
     */
    private record Plates(long seed, GeologyParams params, PlateSample rift, double arc, double belt, double worn, double graben) {}

    private static final com.jeladastudios.ftsgeology.util.SetCache<Plates> READS = new com.jeladastudios.ftsgeology.util.SetCache<>(16);

    private static Plates plates(long seed, GeologyParams p, int x, int z) {
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(x, z);
        Plates hit = READS.get(key);
        if (hit != null && hit.seed == seed && hit.params == p) return hit;
        TectonicMap.Edges e = TectonicMap.sampleSeededEdges(seed, x, z, p);
        PlateSample best = continentalRift(e.first()) ? e.first() : null;
        double arc = arcOf(e.first()), graben = grabenOf(e.first());
        double[] belts = new double[2];
        beltsOf(seed, e.first(), belts);
        for (PlateSample s : e.rest()) {
            if (continentalRift(s) && (best == null || s.faultDistance() < best.faultDistance())) best = s;
            arc = Math.max(arc, arcOf(s));
            graben = Math.max(graben, grabenOf(s));
            beltsOf(seed, s, belts);
        }
        Plates made = new Plates(seed, p, best, arc, belts[0], belts[1], graben);
        READS.put(key, made);
        return made;
    }

    /**
     * How far past a rift's junction with the next boundary its graben and shoulders run on, in blocks, before they
     * die out. Laid by the distance to the line alone they ran round the junction in a half ring: a round lake the
     * graben's width across in a ring of shoulder, where the rift should come to an end.
     */
    static final double RIFT_END = 1200;

    static double riftEnd(PlateSample s) {
        return 1.0 - ReliefGround.smooth(s.beyond() / RIFT_END);
    }

    /**
     * The arc's own kernel at a column, unblurred and without the boundary's motion: how far into the band of a
     * subduction zone's volcanoes the column lies, 0 to 1. For siting the volcanoes, which the plate model alone would
     * put at the trench's foot, kilometres in front of where this world raises the arc.
     */
    public static double arcAt(long seed, GeologyParams p, int x, int z) {
        return plates(seed, p, x, z).arc;
    }

    /**
     * A collision belt's own profile at a column, unblurred: how far into the belt this world raises, 0 to 1, the young
     * belts and the worn old ones apart. For the belt's rock, which the plate model alone lays in a fault zone a few
     * kilometres wide in the middle of a belt ninety across.
     */
    public static double beltAt(long seed, GeologyParams p, int x, int z) {
        return plates(seed, p, x, z).belt;
    }

    public static double wornAt(long seed, GeologyParams p, int x, int z) {
        return plates(seed, p, x, z).worn;
    }

    /** The young and the worn belt's profile at one reading, the strongest kept in {@code out[0]} and {@code out[1]}. */
    private static void beltsOf(long seed, PlateSample s, double[] out) {
        if (s.boundaryType() != FaultType.CONVERGENT_COLLISION) return;
        double k = plateau(s.faultDistance() / COLLISION_HALF);
        int which = TerrainFields.worn(s, seed) ? 1 : 0;
        out[which] = Math.max(out[which], k);
    }

    private static double arcOf(PlateSample s) {
        if (s.boundaryType() != FaultType.CONVERGENT_SUBDUCTION || !s.overridingSide()) return 0.0;
        return kernel((s.faultDistance() - ARC_AT) / ARC_HALF);
    }

    /** The raw kernels at one node: every boundary the model returns there contributes, the strongest of each kind kept. */
    private static void kernels(long seed, GeologyParams p, int x, int z, double[] out) {
        java.util.Arrays.fill(out, 0.0);
        // The plate model bends its own reading in this world (see TectonicMap).
        TectonicMap.Edges e = TectonicMap.sampleSeededEdges(seed, x, z, p);
        PlateSample first = e.first();
        out[CRUST] = first.plateKind().isOceanic() ? -1.0 : 1.0;
        add(seed, first, out);
        for (PlateSample s : e.rest()) add(seed, s, out);
        out[PLUME] = HotspotMap.plumeStrength(seed, x, z, p);
    }

    private static void add(long seed, PlateSample s, double[] out) {
        double d = s.faultDistance();
        double motion = Math.min(1.0, Math.max(Math.abs(s.convergence()), s.shear()) / 1.2);
        FaultType type = s.boundaryType();
        boolean oceanic = s.plateKind().isOceanic(), otherOceanic = s.neighbourKind().isOceanic();
        switch (type) {
            case CONVERGENT_COLLISION -> {
                double k = plateau(d / COLLISION_HALF);
                boolean worn = TerrainFields.worn(s, seed);
                if (worn) out[WORN] = Math.max(out[WORN], k);
                else {
                    out[COLLISION] = Math.max(out[COLLISION], k);
                    out[STRENGTH] = Math.max(out[STRENGTH], k * (0.45 + 0.55 * motion));
                    // Not the whole length of a belt: a stretch here, none there, coming in and fading out along it.
                    double run = Simplex.fbm(seed ^ 0x5A7E1L, s.along(), 0.0, FURROW_RUN, 2, 0.5);
                    double seg = ReliefGround.smooth((run - FURROW_FROM) / 0.2);
                    if (seg > 0) out[FURROW] = Math.max(out[FURROW], kernel(d / FURROW_HALF) * seg);
                }
            }
            case CONVERGENT_SUBDUCTION -> {
                if (s.overridingSide()) out[ARC] = Math.max(out[ARC], kernel((d - ARC_AT) / ARC_HALF) * (0.6 + 0.4 * motion));
                else if (oceanic) out[TRENCH] = Math.max(out[TRENCH], kernel(d / TRENCH_HALF));
            }
            case DIVERGENT -> {
                if (!oceanic && !otherOceanic) {
                    double end = riftEnd(s);
                    out[GRABEN] = Math.max(out[GRABEN], kernel(d / GRABEN_HALF) * end);
                    out[SHOULDER] = Math.max(out[SHOULDER], kernel((d - SHOULDER_AT) / SHOULDER_HALF) * end);
                } else if (oceanic && otherOceanic) {
                    out[RIDGE] = Math.max(out[RIDGE], kernel(d / RIDGE_HALF));
                }
            }
            case TRANSFORM -> {
                if (!oceanic) out[TRANSFORM] = Math.max(out[TRANSFORM], kernel(d / TRANSFORM_HALF) * motion);
            }
            default -> {
            }
        }
    }

    /** 1 at the centre, 0 from |t| = 1 out, with a flat slope at both ends. */
    static double kernel(double t) {
        if (t <= -1 || t >= 1) return 0.0;
        double u = 1.0 - t * t;
        return u * u;
    }

    /**
     * A collision belt's profile across it: whole over its middle, then down to nothing with a flat slope at both ends.
     * A belt is a broad high country, its inner valleys high up in it; with the peaked kernel only a narrow core was
     * mountain, and the rest of the belt a fringe of low mountains round it.
     */
    static double plateau(double t) {
        double a = Math.abs(t);
        if (a >= 1) return 0.0;
        return ReliefGround.smooth((1.0 - a) / 0.55);
    }

    /**
     * A Gaussian blur of a square grid, sigma in nodes, worked out over its inner square only, into {@code out}: past a
     * margin {@code m} at least as wide as the blur reaches, no sum runs off the grid. Whether anything in the inner
     * square is not nothing.
     */
    private static boolean blur(float[] g, float[] tmp, int n, int m, double sigma, float[] out) {
        int r = (int) Math.ceil(3 * sigma);
        if (r > m) throw new IllegalStateException("A blur of " + r + " nodes over a margin of " + m);
        double[] k = new double[2 * r + 1];
        double sum = 0;
        for (int i = -r; i <= r; i++) sum += k[i + r] = Math.exp(-0.5 * i * i / (sigma * sigma));
        for (int i = 0; i < k.length; i++) k[i] /= sum;
        int cells = n - 2 * m;
        // Down the inner rows first, as far either side of the inner columns as the blur along them reads.
        for (int i = m; i < m + cells; i++) {
            for (int j = m - r; j < m + cells + r; j++) {
                double v = 0;
                for (int t = -r; t <= r; t++) v += k[t + r] * g[(i + t) * n + j];
                tmp[i * n + j] = (float) v;
            }
        }
        boolean any = false;
        for (int i = m; i < m + cells; i++) {
            for (int j = m; j < m + cells; j++) {
                double v = 0;
                for (int t = -r; t <= r; t++) v += k[t + r] * tmp[i * n + j + t];
                float f = (float) v;
                out[(i - m) * cells + j - m] = f;
                if (f != 0) any = true;
            }
        }
        return any;
    }

    /** The widest blur of the fields the fine grid keeps. */
    private static double widest() {
        double m = 0;
        for (int f = CRUST + 1; f < FIELDS; f++) m = Math.max(m, BLUR[f]);
        return m;
    }

    static int span() {
        return SPAN;
    }
}
