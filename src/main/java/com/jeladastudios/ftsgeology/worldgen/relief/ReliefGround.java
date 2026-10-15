package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.tectonics.GeologyParams;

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

    /** One tile: heights in blocks every four blocks, and the climate's continentalness and erosion every sixteen. */
    public record Tile(int tx, int tz, float[] height, float[] continents, float[] erosion) {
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
    private static final Map<Long, CompletableFuture<Tile>> PENDING = new ConcurrentHashMap<>();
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

    private static Tile shared(int tx, int tz) {
        long key = ((long) tx << 32) ^ (tz & 0xFFFFFFFFL);
        synchronized (TILES) {
            Tile hit = TILES.get(key);
            if (hit != null) return hit;
        }
        CompletableFuture<Tile> mine = new CompletableFuture<>();
        CompletableFuture<Tile> other = PENDING.putIfAbsent(key, mine);
        if (other != null) return other.join();
        try {
            long t0 = System.nanoTime();
            Tile made = compute(Relief.seed(), Relief.params(), tx, tz);
            NANOS.add(System.nanoTime() - t0);
            COMPUTED.increment();
            synchronized (TILES) {
                TILES.put(key, made);
            }
            mine.complete(made);
            return made;
        } catch (RuntimeException e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            PENDING.remove(key);
        }
    }

    public static void clear() {
        synchronized (TILES) {
            TILES.clear();
            generation++;
        }
    }

    public static String summary() {
        long n = COMPUTED.sum();
        return String.format(java.util.Locale.ROOT, "%d relief tiles worked out, %.2f ms each", n,
                n == 0 ? 0.0 : NANOS.sum() / 1e6 / n);
    }

    /** The ground at a column, in blocks: what a chunk is filled to, before any river is cut. */
    public static double groundAt(int x, int z) {
        return tileAt(x, z).heightAt(x, z);
    }

    private static final ThreadLocal<double[][]> SCRATCH =
            ThreadLocal.withInitial(() -> new double[][] {new double[LargeForm.FIELDS], new double[CLASSES]});

    /**
     * The ground at a single column, worked out on its own rather than read off a tile: for the river network, which
     * reads one column in every thirty-two over whole regions, and would otherwise have every tile there worked out
     * whole for the one sample it wants. Within a fraction of a block of {@link #groundAt}.
     */
    public static double exactAt(int x, int z) {
        double[][] s = SCRATCH.get();
        return blocks(metres(Relief.seed(), Relief.params(), x, z, s[0], s[1]));
    }

    private static Tile compute(long seed, GeologyParams p, int tx, int tz) {
        int x0 = tx << SHIFT, z0 = tz << SHIFT;
        float[] h = new float[N * N];
        double[] fields = new double[LargeForm.FIELDS], classes = new double[CLASSES];
        for (int i = 0; i < N; i++) {
            for (int j = 0; j < N; j++) {
                h[i * N + j] = (float) blocks(metres(seed, p, x0 + i * STEP, z0 + j * STEP, fields, classes));
            }
        }
        float[] cont = new float[CN * CN], eros = new float[CN * CN];
        for (int i = 0; i < CN; i++) {
            for (int j = 0; j < CN; j++) {
                int x = x0 + i * CSTEP, z = z0 + j * CSTEP;
                double m = metres(seed, p, x, z, fields, classes);
                cont[i * CN + j] = (float) continents(fields, m);
                double e = 0;
                for (int c = 0; c < CLASSES; c++) e += classes[c] * EROSION[c];
                eros[i * CN + j] = (float) clamp(e + 0.12 * Simplex.noise(seed ^ 0xE205L, x, z, 2500), -1, 1);
            }
        }
        return new Tile(tx, tz, h, cont, eros);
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
        LargeForm.sample(seed, p, x, z, fields);
        double coastNoise = Simplex.fbm(seed ^ 0xC0A5L, x, z, 7000, 5, 0.55);
        double c = fields[LargeForm.CRUST] + 0.42 * coastNoise;
        double swell = Simplex.fbm(seed ^ 0x5E11L, x, z, 24000, 3, 0.5);
        double landBase = Math.max(25.0, 230.0 + 330.0 * swell);
        double base = crust(c, landBase);

        double collision = fields[LargeForm.COLLISION], strength = fields[LargeForm.STRENGTH];
        double worn = fields[LargeForm.WORN], arc = fields[LargeForm.ARC], trench = fields[LargeForm.TRENCH];
        double graben = fields[LargeForm.GRABEN], shoulder = fields[LargeForm.SHOULDER];
        double ridge = fields[LargeForm.RIDGE], transform = fields[LargeForm.TRANSFORM], plume = fields[LargeForm.PLUME];
        double landness = smooth((c + 0.05) / 0.35);

        // The broad lifts and drops, each from its own field.
        base += (1300.0 + 2700.0 * clamp(strength, 0, 1)) * collision;
        base += 750.0 * worn;
        base += (landness > 0.5 ? 1500.0 : 3600.0) * arc;
        base -= 2600.0 * trench * (1 - landness);
        base += -1000.0 * graben + 800.0 * shoulder;
        base += 2300.0 * ridge * (1 - landness);
        base += (landness > 0.5 ? 600.0 : 900.0) * plume;

        // What kind of country it is: the tectonic grip first, the quiet interior split by a slow noise.
        double tect = Math.max(Math.max(collision * (0.55 + 0.45 * strength), worn * 0.62),
                Math.max(Math.max(arc * 0.85, shoulder * 0.75), Math.max(transform * 0.45, plume * 0.4)));
        double mtn = smooth((tect - 0.55) / 0.3);
        double low = smooth((tect - 0.3) / 0.25) - mtn;
        double hillsBelt = smooth((tect - 0.12) / 0.2) - smooth((tect - 0.3) / 0.25);
        double interior = 1.0 - smooth((tect - 0.12) / 0.2);
        double n = Simplex.fbm(seed ^ 0x1A7DL, x, z, 14000, 3, 0.5);
        double hillsIn = interior * 0.7 * smooth((n - 0.2) / 0.35);
        double flat = interior * (1 - smooth((n + 0.25) / 0.4));
        flat = Math.max(flat, graben * 0.9);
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
        return base + (ReliefTexture.available() ? ReliefTexture.metres(seed, x, z, classes) : Detail.metres(seed, x, z, classes));
    }

    /** The crust's height: the abyss, the slope, the shelf, the coast and the continent's own ground. */
    private static double crust(double c, double land) {
        if (c <= -0.6) return -4200;
        if (c <= -0.25) return lerp(smooth((c + 0.6) / 0.35), -4200, -2700);
        if (c <= -0.08) return lerp(smooth((c + 0.25) / 0.17), -2700, -150);
        if (c <= 0.0) return lerp((c + 0.08) / 0.08, -150, -35);
        if (c <= 0.06) return lerp(smooth(c / 0.06), -35, 8);
        if (c <= 0.45) return lerp(smooth((c - 0.06) / 0.39), 8, 0.55 * land);
        return lerp(smooth(Math.min(1, (c - 0.45) / 0.55)), 0.55 * land, land);
    }

    /** The climate's continentalness: deep sea, sea, coast, near and far inland, as vanilla's biomes read it. */
    private static double continents(double[] fields, double metres) {
        if (metres < 0) {
            if (metres < -2500) return -1.05;
            if (metres < -200) return lerp((metres + 2500) / 2300, -1.05, -0.3);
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
