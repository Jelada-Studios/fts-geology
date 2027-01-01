// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lone mountains off the belts (WorldgenRevision LONE_MASSIFS): a fault-block massif standing up alone out of a
 * continent's quiet plain, as Uludag stands some 2400 metres over the plain of Bursa, the Harz over the north German
 * plain, or the Bozdaglar between two grabens. A block of the crust is lifted between faults: long, one face steep
 * (the fault's own scarp), the back tilted and gentle (a tilted block, as the Sierra Nevada is), a broad crest along
 * its length and gullies cut down its flanks.
 *
 * <p>The world is cut into square cells {@link #CELL} blocks on a side; each holds at most one massif, its place, size
 * and bearing drawn from the seed and the cell alone, and kept only where the ground suits one: land well in from the
 * coast, a low plain (not a plateau nor a belt), clear of any volcanic arc, rift, trench, mid-ocean ridge or strong
 * plume across its whole footprint, and near something that lifts blocks: the front of a collision belt, a transform
 * fault, or the edge of an old worn belt. The massif's long axis runs along that boundary and its steep face looks
 * away from it, onto the open plain. A massif is kept inside its own cell with a margin to spare, so a column asks one
 * cell only, and outside the footprint it costs one comparison.
 *
 * <p>The rise is laid into the broad shape before the valleys and the basins, so the drainage, the rivers and the
 * filled hollows all see the mountain: rivers run round it and off it. The kind of country over it goes over towards
 * mountains with its height, so the texture on it is a mountain's.
 */
public final class ReliefMassifs {
    private ReliefMassifs() {}

    /** A cell's side in blocks: at ten metres a block, some eighty kilometres. */
    static final int CELL = 8192;
    /** The least distance from a massif's middle to its cell's edge: more than its longest reach. */
    static final int MARGIN = 2800;
    /**
     * The share of cells that try for a massif at all, before the ground is asked: the world's own (ReliefClimate, from
     * the server config's loneMassifs and loneMassifChance when the world was made), this where it has none.
     */
    public static final double CHANCE = 0.7;

    /**
     * One massif: its middle, the unit vector along its long axis, its half length and half width in blocks, its rise
     * over the plain in metres, the side its steep face looks to across the axis (+1 or -1), and its own salt.
     */
    record Site(double cx, double cz, double ax, double az, double halfLen, double halfWid, double rise, int steep,
                long salt) {
        /** The farthest any of its ground reaches from its middle, with the warp of its outline. */
        double reach() {
            return halfLen * 1.1 + WARP;
        }
    }

    private static final double WARP = 160.0;
    private static final Site NONE = new Site(0, 0, 1, 0, 0, 0, 0, 1, 0);
    private static final ConcurrentHashMap<Long, Site> SITES = new ConcurrentHashMap<>();
    /** The cells asked lately, in front of the map: every column of the ground asks for its own, and the map's keys are boxed. */
    private static volatile com.jeladastudios.ftsgeology.util.SetCache<Site> lately = new com.jeladastudios.ftsgeology.util.SetCache<>(8);
    private static volatile long sitesSeed = Long.MIN_VALUE;
    private static volatile double sitesChance = CHANCE;

    /**
     * Forgets every cell, as a world opens and as it closes: a site hangs on the plates' settings as well as the seed, and
     * those are each world's own, so a second world of the same seed took the first one's massifs.
     */
    static void clear() {
        synchronized (SITES) {
            SITES.clear();
            lately = new com.jeladastudios.ftsgeology.util.SetCache<>(8);
            sitesSeed = Long.MIN_VALUE;
            sitesChance = CHANCE;
            generation++;
        }
    }

    /** Counts the clears, so a site begun in a world that has closed since is not kept for the next. */
    private static volatile int generation;

    /** The massif of the cell a column is in, or null. Worked out once a cell and kept. */
    static Site siteAt(long seed, GeologyParams p, int x, int z) {
        return site(seed, p, Math.floorDiv(x, CELL), Math.floorDiv(z, CELL));
    }

    static Site site(long seed, GeologyParams p, int cellX, int cellZ) {
        double chance = ReliefClimate.massifChance();
        if (seed != sitesSeed || chance != sitesChance) {
            synchronized (SITES) {
                if (seed != sitesSeed || chance != sitesChance) {
                    SITES.clear();
                    lately = new com.jeladastudios.ftsgeology.util.SetCache<>(8);
                    sitesSeed = seed;
                    sitesChance = chance;
                }
            }
        }
        long key = ((long) cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
        com.jeladastudios.ftsgeology.util.SetCache<Site> near = lately;
        Site s = near.get(key);
        if (s != null) return s == NONE ? null : s;
        s = SITES.get(key);
        if (s == null) {
            // Worked out outside the map (it reads the ground, which reads other caches), then kept: two threads
            // that both work it out get the same answer.
            int gen = generation;
            Site made = choose(seed, p, cellX, cellZ);
            synchronized (SITES) {
                if (gen == generation) s = SITES.putIfAbsent(key, made);
            }
            if (s == null) s = made;
        }
        near.put(key, s);
        return s == NONE ? null : s;
    }

    /** The massifs whose middles lie within a square round a point: for the terrain command. */
    static List<Site> sitesNear(long seed, GeologyParams p, int x, int z, int half) {
        List<Site> out = new ArrayList<>();
        for (int cx = Math.floorDiv(x - half, CELL); cx <= Math.floorDiv(x + half, CELL); cx++)
            for (int cz = Math.floorDiv(z - half, CELL); cz <= Math.floorDiv(z + half, CELL); cz++) {
                Site s = site(seed, p, cx, cz);
                if (s != null && Math.abs(s.cx() - x) <= half && Math.abs(s.cz() - z) <= half) out.add(s);
            }
        return out;
    }

    /**
     * The massifs round a point, one line each (middle, length and width in blocks, rise in metres, bearing of the
     * steep face), for {@code /geology terrain massifs}; empty where the world has none or is not the relief world.
     */
    public static List<String> describeNear(int x, int z, int half) {
        List<String> out = new ArrayList<>();
        if (!Relief.active() || !com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.LONE_MASSIFS)) return out;
        double[] share = new double[1];
        for (Site s : sitesNear(Relief.seed(), Relief.params(), x, z, half)) {
            double face = ((Math.toDegrees(Math.atan2(-s.az() * s.steep(), -s.ax() * s.steep())) + 360) % 360);
            double top = 0;
            for (double t = -0.5; t <= 0.5; t += 0.05) top = Math.max(top, rise(s, s.cx() + t * s.halfLen() * s.ax(),
                    s.cz() + t * s.halfLen() * s.az(), share));
            out.add(String.format(java.util.Locale.ROOT,
                    "massif at %d %d: %d x %d blocks, rise %d m (crest %d m), axis %.2f %.2f, steep face toward %.0f deg (0 north, 90 east)",
                    Math.round(s.cx()), Math.round(s.cz()), Math.round(2 * s.halfLen()), Math.round(2 * s.halfWid()),
                    Math.round(s.rise()), Math.round(top), s.ax(), s.az(), face));
        }
        out.add("cells looked at, kept " + REJECTS.get(0) + "; turned down: chance " + REJECTS.get(7) + ", plain "
                + REJECTS.get(1) + ", mountains " + REJECTS.get(2) + ", middle " + REJECTS.get(3) + ", edge height "
                + REJECTS.get(4) + ", edge " + REJECTS.get(5) + ", no boundary near " + REJECTS.get(6));
        return out;
    }

    static long mix(long seed, int cellX, int cellZ) {
        long h = seed ^ 0x6D41_5353_1F00L;
        h ^= cellX * 0x9E3779B97F4A7C15L;
        h = Long.rotateLeft(h, 31) ^ cellZ * 0xC2B2AE3D27D4EB4FL;
        h ^= h >>> 29;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 32;
        return h;
    }

    /** A fraction in [0, 1) from bits {@code shift} up of a hash. */
    static double frac(long h, int shift) {
        return ((h >>> shift) & 0xFFFF) / 65536.0;
    }

    private static Site choose(long seed, GeologyParams p, int cellX, int cellZ) {
        long h = mix(seed, cellX, cellZ);
        if (frac(h, 0) >= ReliefClimate.massifChance()) return reject(7);
        double span = CELL - 2.0 * MARGIN;
        double cx = (double) cellX * CELL + MARGIN + frac(h, 16) * span;
        double cz = (double) cellZ * CELL + MARGIN + frac(h, 32) * span;
        double halfLen = 1250 + 1000 * frac(h, 48);
        long h2 = mix(seed ^ 0x51AEL, cellX, cellZ);
        double halfWid = Math.min(0.5 * halfLen, 500 + 500 * frac(h2, 0));
        double rise = 1200 + 1200 * frac(h2, 16);

        double[] f = new double[LargeForm.FIELDS];
        double[] classes = new double[ReliefGround.CLASSES];
        // The middle: a low plain on land with no mountains of its own.
        double plain = ReliefGround.siteMetres(seed, p, (int) cx, (int) cz, f, classes);
        if (plain < 40 || plain > PLAIN_MOST) return reject(1);
        if (classes[ReliefGround.MTN] + classes[ReliefGround.LOWMTN] > 0.25) return reject(2);
        if (!quiet(f)) return reject(3);
        double near = driver(f);
        // Its whole footprint: eight points round its edge, on land and as quiet as the middle.
        double reach = halfLen * 1.1 + WARP;
        for (int k = 0; k < 8; k++) {
            double a = k * Math.PI / 4;
            int px = (int) Math.round(cx + Math.cos(a) * reach), pz = (int) Math.round(cz + Math.sin(a) * reach);
            double m = ReliefGround.siteMetres(seed, p, px, pz, f, classes);
            if (m < 20 || m > PLAIN_MOST + 300) return reject(4);
            if (!quiet(f)) return reject(5);
            near = Math.max(near, driver(f));
        }
        // Something that lifts blocks near by: a belt's front, a transform fault or a worn belt within twice its reach.
        for (int k = 0; k < 8 && near < NEAR; k++) {
            double a = (k + 0.5) * Math.PI / 4;
            LargeForm.sample(seed, p, cx + Math.cos(a) * 2 * reach, cz + Math.sin(a) * 2 * reach, f);
            near = Math.max(near, driver(f));
        }
        if (near < NEAR) return reject(6);
        reject(0);
        // Its bearing: along the boundary that lifts it, its steep face away from it onto the open plain.
        double d = 400;
        LargeForm.sample(seed, p, cx + d, cz, f);
        double gx = driver(f);
        LargeForm.sample(seed, p, cx - d, cz, f);
        gx -= driver(f);
        LargeForm.sample(seed, p, cx, cz + d, f);
        double gz = driver(f);
        LargeForm.sample(seed, p, cx, cz - d, f);
        gz -= driver(f);
        double g = Math.hypot(gx, gz);
        double ax, az;
        int steep;
        if (g > 1e-4) {
            // The axis across the gradient; the steep side is the one the field falls away to.
            ax = -gz / g;
            az = gx / g;
            // Across the axis, +v is (-az, ax) = (-gx, -gz) / g: down the field, away from the belt.
            steep = 1;
        } else {
            double a = frac(h2, 32) * Math.PI;
            ax = Math.cos(a);
            az = Math.sin(a);
            steep = frac(h2, 48) < 0.5 ? 1 : -1;
        }
        return new Site(cx, cz, ax, az, halfLen, halfWid, rise, steep, h ^ h2);
    }

    /** The highest plain a massif's middle may stand on, metres. */
    static final double PLAIN_MOST = 700;
    /** How strong the nearest lifting boundary must be, read at the footprint's edge or twice as far. */
    static final double NEAR = 0.12;
    /** Cells looked at, by what turned them down (0 kept, 1 plain, 2 mountains, 3 middle, 4 edge height, 5 edge, 6 far). */
    private static final java.util.concurrent.atomic.AtomicIntegerArray REJECTS =
            new java.util.concurrent.atomic.AtomicIntegerArray(8);

    private static Site reject(int why) {
        REJECTS.incrementAndGet(why);
        return NONE;
    }

    /** What lifts a block here: a belt's front, a transform fault or a worn belt's edge. */
    private static double driver(double[] f) {
        return f[LargeForm.COLLISION] + f[LargeForm.TRANSFORM] + f[LargeForm.WORN];
    }

    /** Clear of volcanoes, rifts, trenches and ridges, and not inside a belt. */
    private static boolean quiet(double[] f) {
        return f[LargeForm.ARC] < 0.05 && f[LargeForm.GRABEN] < 0.05 && f[LargeForm.SHOULDER] < 0.1
                && f[LargeForm.TRENCH] < 0.01 && f[LargeForm.RIDGE] < 0.01 && f[LargeForm.PLUME] < 0.3
                && f[LargeForm.COLLISION] < 0.35 && f[LargeForm.WORN] < 0.4;
    }

    /**
     * The massif's rise at a column in metres, nought off it. {@code share} gets how far it goes over to mountain
     * country there (0 to 1).
     */
    static double metres(long seed, GeologyParams p, int x, int z, double[] share) {
        share[0] = 0;
        Site s = siteAt(seed, p, x, z);
        if (s == null) return 0;
        double dx = x - s.cx(), dz = z - s.cz();
        double reach = s.reach();
        if (dx * dx + dz * dz >= reach * reach) return 0;
        return rise(s, x, z, share);
    }

    /** The shape itself, for a column within a massif's reach. */
    static double rise(Site s, double x, double z, double[] share) {
        long salt = s.salt();
        // The outline wanders, so the foot is not a drawn ellipse.
        double dx = x - s.cx() + WARP * Simplex.noise(salt ^ 0x11L, x, z, 1700);
        double dz = z - s.cz() + WARP * Simplex.noise(salt ^ 0x22L, x, z, 1700);
        double u = dx * s.ax() + dz * s.az();
        double v = (-dx * s.az() + dz * s.ax()) * s.steep();
        // Along the axis: a broad crest over the middle half, coming down to the plain at each end.
        double fa = 1 - ReliefGround.smooth((Math.abs(u) / s.halfLen() - 0.4) / 0.6);
        if (fa <= 0) return 0;
        // Across it: the fault's scarp on the steep side, a long tilted back on the other.
        double steepW = 0.5 * s.halfWid(), backW = 1.6 * s.halfWid();
        double fv = v >= 0 ? 1 - ReliefGround.smooth(v / steepW) : 1 - ReliefGround.smooth(-v / backW);
        double r = fa * fv;
        if (r <= 0) return 0;
        // Summits and saddles along the crest: along it only, so a saddle falls away to both flanks and no hollow on
        // the broad crest is closed to hold a pond.
        double crest = 0.8 + 0.2 * Simplex.fbm(salt ^ 0x33L, u, 0, 900, 2, 0.5);
        double m = s.rise() * r * crest;
        // Gullies down the flanks: radial grooves, deepest half way down, none on the crest or at the foot.
        double theta = Math.atan2(v / s.halfWid(), u / s.halfLen());
        int k = 7 + (int) ((salt >>> 3) & 3);
        double phase = ((salt >>> 8) & 0xFF) / 256.0 * 2 * Math.PI;
        double g = 0.5 + 0.5 * Math.cos(k * theta + phase + 1.2 * Simplex.noise(salt ^ 0x44L, x, z, 1200));
        double groove = g * g * g * g * g * g;
        m -= 0.16 * s.rise() * groove * 4 * r * (1 - r);
        share[0] = ReliefGround.clamp(m / 900.0, 0, 1);
        return Math.max(0, m);
    }

    /**
     * The least summer warmth at the sea a massif's own climate has, degrees Celsius: a cool temperate coast's (Bergen's,
     * Hokkaido's). A massif of Uludag's kind is a mountain of the temperate belt, green and wooded up its flanks: beech
     * and oak low, fir higher, then the tree line and the alpine meadows, snow on its tops only when it is high and the
     * country cold. Where the climate's patches put a cold one round it (the relief world's climate comes in patches a
     * few kilometres across, snowy plains beside a forest), its belts were laid for that cold all the same: scree from
     * two hundred metres over the plain and snow from eight hundred, a white mountain of bare banded rock with taiga at
     * its foot. Over the massif the climate is never colder than this; a warmer one is its own.
     */
    static final double SUMMER_FLOOR = 15.0;
    /** The share of the country over a massif that goes over to low mountains with its height; the rest is hills. */
    static final double LOW_RANGE = 0.75;
    /**
     * The massif's own rise, in blocks, over which its climate comes in at its foot: none under the first, all of it
     * over the second, so the plain round it keeps its own and nothing shows a line.
     */
    static final double CLIMATE_FROM = 4.0, CLIMATE_FULL = 16.0;
    /** The rise, in blocks, from which the massif's flanks take its own belts ({@link #onFlanks}). */
    static final double BELTS_FROM = 10.0;

    private static final ThreadLocal<double[]> CLIMATE_SHARE = ThreadLocal.withInitial(() -> new double[1]);
    private static volatile double floorTemperature = Double.NaN;

    /** Whether this world lays lone massifs: the relief world, made since LONE_MASSIFS, with them not turned off. */
    static boolean on() {
        return Relief.active() && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.LONE_MASSIFS) && ReliefClimate.massifChance() > 0;
    }

    /** A massif's own rise at a column, in blocks, by its shape alone (no valley, no texture); 0 off every massif. */
    public static double riseBlocks(int x, int z) {
        if (!on()) return 0;
        return metres(Relief.seed(), Relief.params(), x, z, CLIMATE_SHARE.get()) / ReliefGround.METRES_PER_BLOCK;
    }

    /** How far a column is in the massif's own climate, 0 to 1, from its rise in blocks. */
    static double climateWeight(double riseBlocks) {
        return ReliefGround.smooth((riseBlocks - CLIMATE_FROM) / (CLIMATE_FULL - CLIMATE_FROM));
    }

    /** Whether a column, by its rise in blocks, is on a massif's flanks, where the massif's own belts lie. */
    public static boolean onFlanks(double riseBlocks) {
        return riseBlocks >= BELTS_FROM;
    }

    /**
     * A column's climate temperature parameter with the massif's drawn over it, {@code t} the climate's own: never colder
     * than {@link #SUMMER_FLOOR} at the sea over the massif, the foot between in proportion; off every massif as it was.
     * Read wherever Yellowstone's climate is (the biomes' belts, the tree and snow lines, the seasons' line, the soil),
     * so all of them read one country there.
     */
    public static double temperature(int x, int z, double t) {
        double rise = riseBlocks(x, z);
        if (rise <= CLIMATE_FROM) return t;
        double floor = floorTemperature();
        return t >= floor ? t : t + climateWeight(rise) * (floor - t);
    }

    /** The climate temperature parameter whose summer at the sea is {@link #SUMMER_FLOOR}. */
    static double floorTemperature() {
        double f = floorTemperature;
        if (Double.isNaN(f)) {
            f = com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.temperatureForSummer(SUMMER_FLOOR);
            floorTemperature = f;
        }
        return f;
    }
}
