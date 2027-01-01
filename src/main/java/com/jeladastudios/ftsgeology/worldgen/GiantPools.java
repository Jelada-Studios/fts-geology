// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.util.ColumnCache;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.LongAdder;

/**
 * The giant hot pools of the geothermal basins (worlds since {@code WorldgenRevision.GIANT_POOLS}): at most one to a
 * basin, a Grand Prismatic, built as every spring is ({@link SpringForm}) at a stage of its own,
 * {@link HotSpringShape#GIANT_STAGE}: some thirty blocks across, a funnel eight deep, an apron twelve out, its colours
 * half as wide again as a stage four pool's.
 *
 * <p>Where: one place to a {@link #CELL}-block cell, the first of a cell's hashed places that stands in a basin's
 * ground (beside a rift's crack in one of its fields, its pool clear of the crack, or deep in a plume's or an arc's
 * basin), or since {@code FITTED_SPRINGS} the most level place on that ground or in the country round it that lies on a
 * floor where water gathers ({@link #levelSite}, {@link #gathers}); a field with none has steam and mud instead of a giant;
 * and none within {@link #SPACING} blocks ({@link #APART} since then) of a neighbouring cell's place that wins by its hash. That is read off
 * the map alone, so every chunk agrees on it in any order, and the springs, geysers and terraces round it keep off its
 * ground whether it is built or not. It is built with the surface features of its middle's chunk, from that chunk's
 * neighbours' finished ground like any spring, and turned down there as a spring is (open water, a river, broken ground,
 * an explosion crater).</p>
 *
 * <p>The pool is a spring like the others, its line's stage cap set to the giant stage: a quake re-sites it, a fouled pool
 * is flushed and a blocked one dug out at that stage, by the same water rule. It is built full at generation and never
 * grows further; a spring a quake starts is never giant.</p>
 */
public final class GiantPools {

    private GiantPools() {}

    /** One giant to a square this many blocks across, at most. */
    static final int CELL = 1024;

    /** How many places of a cell are tried, in hash order. */
    static final int TRIES = 256;

    /** The share of the cells whose place is in a wide basin (a plume's, an arc's) that keep it: such a basin runs on for kilometres. */
    static final double WIDE_SHARE = 0.3;

    /** The same for a geothermal field (THERMAL_FIELDS): the fields are rare themselves. */
    static final double THERMAL_SHARE = 0.8;

    /** How near two giants may stand, blocks: further than a field beside a crack is long. */
    static final int SPACING = 700;

    /** The same since FITTED_SPRINGS, whose giants find a place in most fields: one to a field and its country, not one to each side of it. */
    static final int APART = 1200;

    /** How far a giant's pool, apron and colours reach from its middle, blocks. */
    public static final int REACH = 56;

    /** Its middle's least distance from a rift crack's edge, and the most: its pool clear of the crack, its band hot. */
    static final double CRACK_NEAR = 26.0, CRACK_FAR = 36.0;
    /**
     * How much further out the band's near and far edges lie from Yellowstone's revision, where a giant's pool is wider
     * ({@link HotSpringShape#radiusFor}): the near edge clear of the wider pool, the far one still in the crack's heat.
     */
    static final double WIDER_NEAR = 6.0, WIDER_FAR = 3.0;

    /** {@link #CRACK_NEAR} for this world's pools. */
    static double crackNear() {
        return CRACK_NEAR + (WorldgenRevision.has(WorldgenRevision.YELLOWSTONE) ? WIDER_NEAR : 0);
    }

    /** {@link #CRACK_FAR} for this world's pools. */
    static double crackFar() {
        return CRACK_FAR + (WorldgenRevision.has(WorldgenRevision.YELLOWSTONE) ? WIDER_FAR : 0);
    }

    private static final long SALT = 0x7A11C0FFEE5EED42L;

    static boolean on() {
        return WorldgenRevision.has(WorldgenRevision.GIANT_POOLS) && GeyserConfig.HOTSPOTS_ENABLED.get()
                && !com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.active() && HotSpringShape.springForm();
    }

    /**
     * {@link #on()} in this level: the overworld only. The cache is the seed's, and every dimension has the seed; a cell
     * asked from the Nether's surface pass was answered from the Nether's plates and kept for the overworld.
     */
    static boolean on(ServerLevel level) {
        return on() && net.minecraft.world.level.Level.OVERWORLD.equals(level.dimension());
    }

    private record Held(long seed, int[] site) {}

    private static final ColumnCache<Held> CACHE = new ColumnCache<>(10);

    public static void clear() {
        CACHE.clear();
        WARM.clear();
    }

    private static final LongAdder TRIED = new LongAdder(), BUILT = new LongAdder(), REFUSED = new LongAdder(),
            DRY_LAID = new LongAdder();

    public static String summary() {
        return "giant pools: " + TRIED.sum() + " tried, " + BUILT.sum() + " built, " + REFUSED.sum() + " refused, "
                + DRY_LAID.sum() + " dry places left to steam, "
                + SEARCHED.sum() + " cells searched in " + SEARCH_NANOS.sum() / 1_000_000 + " ms ("
                + HEAT_ASKED.sum() + " places asked for heat, " + SKETCHED.sum() + " for a height, " + LOOKED.sum() + " looked at whole), " + WAITED.sum() + " waited for";
    }

    static void counted(boolean built) {
        TRIED.increment();
        (built ? BUILT : REFUSED).increment();
    }

    /** A cell's place before its neighbours are asked: {x, z} or null where no place of it is a basin's. */
    static int[] candidate(ServerLevel level, int cx, int cz) {
        long key = ColumnCache.key(cx, cz);
        long seed = level.getSeed();
        Held h = CACHE.get(key);
        if (h != null && h.seed == seed) return h.site;
        boolean server = level.getServer() != null && level.getServer().isSameThread();
        if (HotSpringSites.fitted()) {
            // A search over the cell's ground: never on the server's thread, where the rivers may read as not there too.
            if (server) {
                WAITED.increment();
                return CompletableFuture.supplyAsync(() -> candidate(level, cx, cz), SITES).join();
            }
            long t = System.nanoTime();
            int[] found = levelSite(level, cx, cz);
            CACHE.put(key, new Held(seed, found));
            SEARCHED.increment();
            SEARCH_NANOS.add(System.nanoTime() - t);
            return found;
        }
        if (server) com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.enterExact();
        int[] site = null;
        try {
            for (int i = 0; i < TRIES && site == null; i++) {
                long r = SeedHash.mix(SeedHash.hash(seed, cx, cz, SALT) + i * 0x9E3779B97F4A7C15L);
                int x = cx * CELL + 64 + (int) Long.remainderUnsigned(r, CELL - 128);
                int z = cz * CELL + 64 + (int) Long.remainderUnsigned(r >>> 24, CELL - 128);
                if (fits(level, x, z)) site = new int[] {x, z};
            }
            // In a wide basin a second die, as for the craters: a giant to a few square kilometres, not one to every cell.
            if (site != null && !GeothermalBasin.crackField(site[0], site[1])
                    && SeedHash.rand01(SeedHash.hash(seed, cx, cz, SALT ^ 2))
                    >= (com.jeladastudios.ftsgeology.worldgen.relief.ThermalFields.on(site[0], site[1]) ? THERMAL_SHARE : WIDE_SHARE)) {
                site = null;
            }
        } finally {
            if (server) com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.exitExact();
        }
        // Kept whether or not there are rivers: the network opens as the world's generator is wired, before any chunk is
        // made, and where it never opens (rivers off, another generator) asking again cost every chunk 256 tries a cell.
        CACHE.put(key, new Held(seed, site));
        return site;
    }

    /** Whether a place is a basin's ground a giant may stand on, from the map alone. */
    static boolean fits(ServerLevel level, int x, int z) {
        return ground(level, x, z) && !riverNear(x, z);
    }

    /** Whether a place is a basin's ground, hot enough for a giant. */
    static boolean ground(ServerLevel level, int x, int z) {
        boolean basin;
        if (GeothermalBasin.crackField(x, z)) {
            double off = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.stripDistance(x, z, 64.0);
            basin = off >= crackNear() && off <= crackFar();
        } else if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                && com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.stripDistance(x, z, crackNear()) >= 0) {
            basin = false;
        } else {
            basin = GeothermalBasin.craterGround(level, x, z, true);
        }
        return basin;
    }

    // === Level ground for a giant (FITTED_SPRINGS) ===========================

    /**
     * A giant's radius where only a lesser one finds level ground, blocks: thirty across, half again a large ordinary
     * pool. The size giants had before Yellowstone's revision.
     */
    static final int LESSER_RADIUS = 15;

    /** How far past the hot ground of its field a giant may stand, blocks: the hot country round it, still in walking distance. */
    static final int COUNTRY = 300;

    /** How far apart the hot ground is looked for and the places tried, blocks. */
    private static final int HOT_STEP = 128, PLACE_STEP = 24, PLACE_STEP_DEAR = 64;

    /** How many blocks further from the hot ground a place may lie for the land being a block more level. */
    static final double FAR_FOR_LEVEL = 200.0;

    /**
     * A cell's giant since FITTED_SPRINGS: {x, z, radius}, the most level place of the cell on its field's hot ground or
     * in the country round it that lies on a floor ({@link #gathers}), for a full giant first and a lesser one where that
     * finds none. Where the only level ground is high and dry, that place with the radius {@link #DRY}; else null.
     *
     * <p>The first places the cell's dice named were taken before, level or not, and once a giant wanted level ground
     * most fields, which lie at the foot of a mountain, had none: so the whole cell is looked over instead. Everything is
     * read off the map: the generator's heights, the volcanoes, craters, rivers and planned villages. The map has the
     * land before the large volcanoes were raised on it, so a giant keeps off their mountains, foot and all.</p>
     */
    private static int[] levelSite(ServerLevel level, int cx, int cz) {
        int x0 = cx * CELL, z0 = cz * CELL;
        it.unimi.dsi.fastutil.ints.IntArrayList hot = new it.unimi.dsi.fastutil.ints.IntArrayList();
        for (int x = x0 - COUNTRY + HOT_STEP / 2; x < x0 + CELL + COUNTRY; x += HOT_STEP) {
            for (int z = z0 - COUNTRY + HOT_STEP / 2; z < z0 + CELL + COUNTRY; z += HOT_STEP) {
                HEAT_ASKED.increment();
                if (!GeothermalBasin.craterGround(level, x, z, true)) continue;
                hot.add(x);
                hot.add(z);
            }
        }
        if (hot.isEmpty()) return null;
        if (SeedHash.rand01(SeedHash.hash(level.getSeed(), cx, cz, SALT ^ 2)) >= share(hot)) return null;
        // Off the relief world a height is a whole column of the generator's noise: fewer places are looked at.
        int step = com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() ? PLACE_STEP : PLACE_STEP_DEAR;
        Sketch land = new Sketch(x0 + 64, z0 + 64);
        java.util.List<Place> floors = new java.util.ArrayList<>(), high = new java.util.ArrayList<>(),
                steeper = new java.util.ArrayList<>();
        for (int x = x0 + 64; x <= x0 + CELL - 64; x += step) {
            for (int z = z0 + 64; z <= z0 + CELL - 64; z += step) {
                double far = Double.MAX_VALUE;
                for (int i = 0; i < hot.size(); i += 2) far = Math.min(far, Math.hypot(hot.getInt(i) - x, hot.getInt(i + 1) - z));
                if (far > COUNTRY) continue;
                double rise = land.rise(x, z);
                if (rise > HotSpringSites.LEVEL_GIANT + PATCH_OFF) continue;
                Place p = new Place(x, z, rise + Math.max(0.0, far - HOT_STEP) / FAR_FOR_LEVEL);
                if (rise > HotSpringSites.LEVEL_GIANT + SKETCH_OFF) steeper.add(p);
                else (gathers(land, x, z) ? floors : high).add(p);
            }
        }
        int[] found = firstLevel(level, floors, HotSpringShape.radiusFor(HotSpringShape.GIANT_STAGE));
        if (found == null) found = firstLevel(level, floors, LESSER_RADIUS);
        if (found == null) {
            for (Place p : steeper) if (!gathers(land, p.x, p.z)) high.add(p);
        }
        SKETCHED.add(land.asked());
        if (found != null) return found;
        found = firstLevel(level, high, LESSER_RADIUS);
        return found == null ? null : new int[] {found[0], found[1], DRY};
    }

    /**
     * The second die of the wide basins: how likely a cell with these hot places is to have a giant at all. The best of
     * them speaks for the cell, a crack field before a thermal field before the open basin, so that the answer does not
     * hang on which of them the scan met first.
     */
    private static double share(it.unimi.dsi.fastutil.ints.IntArrayList hot) {
        double best = WIDE_SHARE;
        for (int i = 0; i < hot.size(); i += 2) {
            int x = hot.getInt(i), z = hot.getInt(i + 1);
            if (GeothermalBasin.crackField(x, z)) return 1.0;
            if (com.jeladastudios.ftsgeology.worldgen.relief.ThermalFields.on(x, z)) best = THERMAL_SHARE;
        }
        return best;
    }

    /** A place that may do for a giant by the land's sketch, and how far from the best it is: its slope and its way from the heat. */
    private record Place(int x, int z, double cost) {}

    /** How far the sketch's slope at a place may be off the finished ground's, blocks. */
    private static final double SKETCH_OFF = 1.0;

    /**
     * The same for a high place's patch of acid ground, which is far smaller than the ground the sketch measures: a narrow
     * saddle is level enough for it between slopes that would not take a giant. The finished ground has the last word.
     */
    private static final double PATCH_OFF = 6.0;

    /** How many of a cell's places are looked at on the finished ground, the best by the sketch first. */
    private static final int LOOKED_AT = 96;

    /**
     * The first of these places, the best by the sketch first, whose finished ground is level enough under a giant of a
     * radius and has nothing in its way: {x, z, radius}, or null.
     */
    private static int[] firstLevel(ServerLevel level, java.util.List<Place> places, int radius) {
        places.sort(java.util.Comparator.comparingDouble(Place::cost).thenComparingInt(Place::x).thenComparingInt(Place::z));
        int reach = HotSpringSites.poolReach(radius), looked = 0;
        for (Place p : places) {
            // What needs no ground comes first: the volcanoes and the rivers.
            if (com.jeladastudios.ftsgeology.volcano.VolcanoField.largeMargin(level, p.x, p.z) <= reach || riverNear(p.x, p.z)) continue;
            if (++looked > LOOKED_AT) return null;
            LOOKED.increment();
            if (HotSpringSites.rise((x, z) -> ExplosionCraters.mapTop(level, x, z), p.x, p.z, reach, HotSpringSites.LEVEL_GIANT)
                    <= HotSpringSites.LEVEL_GIANT && clear(level, p.x, p.z, reach)) return new int[] {p.x, p.z, radius};
        }
        return null;
    }

    /**
     * The land of a cell and round it on a grid of {@link #PLACE_STEP} blocks, each height asked for once and at its point
     * alone. The finished ground is worked out in tiles of thousands of columns; over the kilometres a search looks at, for
     * a height here and there, that was a quarter of what a new country cost.
     */
    private static final class Sketch implements HotSpringSites.Ground {
        private final int x0, z0;
        private final it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap heights = new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap();

        Sketch(int x0, int z0) {
            this.x0 = x0;
            this.z0 = z0;
        }

        /** The height at the grid's point nearest to a column. */
        private double height(int x, int z) {
            int i = Math.floorDiv(x - x0 + PLACE_STEP / 2, PLACE_STEP), j = Math.floorDiv(z - z0 + PLACE_STEP / 2, PLACE_STEP);
            long key = ColumnCache.key(i, j);
            if (heights.containsKey(key)) return heights.get(key);
            double h = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.heightAt(x0 + i * PLACE_STEP, z0 + j * PLACE_STEP);
            heights.put(key, h);
            return h;
        }

        @Override
        public int at(int x, int z) {
            return (int) Math.floor(height(x, z));
        }

        /** How far the land rises and falls between a place and the grid's points round it. */
        double rise(int x, int z) {
            double low = height(x, z), high = low;
            for (int i = -1; i <= 1; i++) {
                for (int j = -1; j <= 1; j++) {
                    double h = height(x + i * PLACE_STEP, z + j * PLACE_STEP);
                    low = Math.min(low, h);
                    high = Math.max(high, h);
                    if (high - low > HotSpringSites.LEVEL_GIANT + PATCH_OFF) return high - low;
                }
            }
            return high - low;
        }

        int asked() {
            return heights.size();
        }
    }

    /** The land read round a giant's place: along this many bearings, at this many distances, this far apart. */
    private static final int BEARINGS = 16, RINGS = 5, RING_STEP = 60;

    /** How many of the bearings may lead down, and how much of the land round may lie lower, for a floor that gathers water. */
    static final int DOWN_MOST = 3;
    static final double LOWER_MOST = 0.25;

    /** From how many blocks on the land counts as going down along a bearing, on the average, and as lying lower. */
    private static final int DOWN_LEAST = 4, LOWER_LEAST = 3;

    /**
     * Whether a place lies where the land gathers water: on a valley's floor, in a basin or on a plain, and not on a
     * saddle, a ridge, a summit or a bench on a hillside. A giant pool needs a great deal of hot water near the surface,
     * and the water table stands there where the ground round it drains to it; under high ground it lies deep, and what
     * comes up is mostly steam. How high above the sea the place is, or how cold, does not matter.
     *
     * <p>Read along {@link #BEARINGS} bearings out to three hundred blocks: a valley may lead down along its own way out,
     * so a few of them may fall, and a part of the land may lie lower.</p>
     */
    static boolean gathers(HotSpringSites.Ground top, int x, int z) {
        int here = top.at(x, z), down = 0, lower = 0;
        for (int k = 0; k < BEARINGS; k++) {
            // Every fifth bearing in turn, so a ridge is known by the first few.
            double a = (k * 5 % BEARINGS) * 2 * Math.PI / BEARINGS;
            int sum = 0;
            for (int i = 1; i <= RINGS; i++) {
                int d = top.at(x + (int) Math.round(Math.cos(a) * i * RING_STEP), z + (int) Math.round(Math.sin(a) * i * RING_STEP)) - here;
                sum += d;
                if (d < -LOWER_LEAST) lower++;
            }
            if (sum < -DOWN_LEAST * RINGS) down++;
            if (down > DOWN_MOST || lower > LOWER_MOST * BEARINGS * RINGS) return false;
        }
        return true;
    }

    /** Whether nothing but the slope of the land is in a giant's way at a place: water, a crack, a crater, a village. */
    private static boolean clear(ServerLevel level, int x, int z, int reach) {
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                && com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.stripDistance(x, z, crackNear()) >= 0) return false;
        for (int k = 0; k < 9; k++) {
            int px = k == 8 ? x : x + (int) Math.round(reach * Math.cos(k * Math.PI / 4));
            int pz = k == 8 ? z : z + (int) Math.round(reach * Math.sin(k * Math.PI / 4));
            int top = ExplosionCraters.mapTop(level, px, pz);
            if (top <= level.getSeaLevel() + 3 || ExplosionCraters.wet(level, px, pz, top)) return false;
        }
        return !riverNear(x, z) && !ExplosionCraters.near(level, x, z, reach + 8)
                && !ExplosionCraters.structureNear(level, x >> 4, z >> 4);
    }

    /** The radius of the giant whose vent is here: its site's, or a full giant's where it is no site's (a named one). */
    static int radiusAt(ServerLevel level, int x, int z) {
        int full = HotSpringShape.radiusFor(HotSpringShape.GIANT_STAGE);
        // Yellowstone's own giants are full ones, whatever place the dice named beside them.
        if (!HotSpringSites.fitted() || !on(level)
                || com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.climateWeight(x, z) > 0.0) return full;
        for (int cx = Math.floorDiv(x - MOVED, CELL); cx <= Math.floorDiv(x + MOVED, CELL); cx++) {
            for (int cz = Math.floorDiv(z - MOVED, CELL); cz <= Math.floorDiv(z + MOVED, CELL); cz++) {
                int[] s = candidate(level, cx, cz);
                if (s != null && !isDry(s) && Math.hypot(s[0] - x, s[1] - z) <= MOVED) return s[2];
            }
        }
        return full;
    }

    /** How far from its site a giant's vent may lie, blocks: moved as it was built, or by a quake. */
    private static final int MOVED = 48;

    private static final LongAdder SEARCHED = new LongAdder(), SEARCH_NANOS = new LongAdder(), WAITED = new LongAdder(),
            HEAT_ASKED = new LongAdder(), SKETCHED = new LongAdder(), LOOKED = new LongAdder();

    /**
     * Has the giants' places round a chunk worked out in the background (FITTED_SPRINGS), so that the surface pass, on the
     * server's thread, finds them ready. Asked as a chunk loads, and again as its turn comes: it waits till they are.
     *
     * @return whether they are ready
     */
    static boolean warm(ServerLevel level, ChunkPos cp) {
        if (!HotSpringSites.fitted() || !on(level)) return true;
        int cx = Math.floorDiv(cp.getMiddleBlockX(), CELL), cz = Math.floorDiv(cp.getMiddleBlockZ(), CELL);
        long key = ColumnCache.key(cx, cz), seed = level.getSeed();
        Warm w = WARM.get(key);
        if (w != null && w.seed == seed) return w.work.isDone();
        WARM.put(key, new Warm(seed, CompletableFuture.runAsync(() -> {
            // A chunk by its cell's edge asks the next one, and that one the cells it might stand too near to.
            int r = 2 + APART / CELL;
            for (int i = -r; i <= r; i++) for (int j = -r; j <= r; j++) candidate(level, cx + i, cz + j);
        }, net.minecraft.Util.backgroundExecutor())));
        return false;
    }

    private record Warm(long seed, CompletableFuture<Void> work) {}

    private static final ColumnCache<Warm> WARM = new ColumnCache<>(8);

    /**
     * Where a place the server's own thread still finds missing is worked out for it: a thread of its own, for the
     * workers may all be busy with chunks that wait for the server's thread.
     */
    private static final java.util.concurrent.ExecutorService SITES = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FTs Geology giant pools");
        t.setDaemon(true);
        return t;
    });

    /** How far from its middle a giant keeps a river's channel or a lake, blocks: its pool and a few blocks more. */
    static final int RIVER_CLEAR = 30;

    /**
     * Whether a river or a lake of the network comes within {@link #RIVER_CLEAR} of a place: the build turns a giant down
     * over water, and a place turned down still keeps the springs off its ground, so the place is not chosen there.
     */
    private static boolean riverNear(int x, int z) {
        if (!com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()) return false;
        for (int dx = -RIVER_CLEAR; dx <= RIVER_CLEAR; dx += 5) {
            for (int dz = -RIVER_CLEAR; dz <= RIVER_CLEAR; dz += 5) {
                if (dx * dx + dz * dz > RIVER_CLEAR * RIVER_CLEAR) continue;
                if (com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(x + dx, z + dz).within(3.0)) return true;
            }
        }
        return false;
    }

    /** A cell's giant: its place, unless a neighbouring cell's stands within {@link #SPACING} and wins by its hash. */
    static int[] site(ServerLevel level, int cx, int cz) {
        if (!on(level)) return null;
        int[] c = candidate(level, cx, cz);
        return c == null || isDry(c) || !kept(level, cx, cz, c, false) ? null : c;
    }

    /** The radius of a place that is no giant's: level, but high and dry. */
    static final int DRY = 0;

    private static boolean isDry(int[] place) {
        return place != null && place.length > 2 && place[2] == DRY;
    }

    /**
     * A cell's high and dry place, where its field has level ground and no floor among it: {x, z, 0}, or null. It gets a
     * patch of acid ground ({@link GeothermalBasin#acidPatch}), unless a giant or another such place stands too near.
     */
    static int[] dry(ServerLevel level, int cx, int cz) {
        if (!on(level) || !HotSpringSites.fitted()) return null;
        int[] c = candidate(level, cx, cz);
        return !isDry(c) || !kept(level, cx, cz, c, true) ? null : c;
    }

    /**
     * Whether a cell's place stands clear of the neighbouring cells' that win by their hash; a dry one gives way to every giant's within
     * {@link #SPACING}.
     */
    private static boolean kept(ServerLevel level, int cx, int cz, int[] c, boolean dry) {
        long own = SeedHash.hash(level.getSeed(), cx, cz, SALT ^ 1);
        int apart = HotSpringSites.fitted() ? APART : SPACING, cells = apart / CELL + 1;
        for (int i = -cells; i <= cells; i++) {
            for (int j = -cells; j <= cells; j++) {
                if (i == 0 && j == 0) continue;
                int[] o = candidate(level, cx + i, cz + j);
                boolean oDry = isDry(o);
                if (o == null || oDry && !dry || Math.hypot(o[0] - c[0], o[1] - c[1]) >= (dry && !oDry ? SPACING : apart)) continue;
                if (dry && !oDry || Long.compareUnsigned(SeedHash.hash(level.getSeed(), cx + i, cz + j, SALT ^ 1), own) < 0) return false;
            }
        }
        return true;
    }

    /** Whether a giant's place, built or not, lies within {@code margin} blocks past its reach. */
    public static boolean near(ServerLevel level, int x, int z, int margin) {
        if (!on(level)) return false;
        int r = REACH + margin;
        for (int cx = Math.floorDiv(x - r, CELL); cx <= Math.floorDiv(x + r, CELL); cx++) {
            for (int cz = Math.floorDiv(z - r, CELL); cz <= Math.floorDiv(z + r, CELL); cz++) {
                int[] s = site(level, cx, cz);
                if (s != null && Math.hypot(s[0] - x, s[1] - z) <= r) return true;
            }
        }
        return false;
    }

    /** Builds the giant whose middle is in this chunk, if one is: from the surface pass, its neighbours loaded. */
    static void tryChunk(ServerLevel level, ChunkPos cp) {
        if (!on(level)) return;
        int cx = Math.floorDiv(cp.getMiddleBlockX(), CELL), cz = Math.floorDiv(cp.getMiddleBlockZ(), CELL);
        int[] d = dry(level, cx, cz);
        if (d != null && d[0] >> 4 == cp.x && d[1] >> 4 == cp.z) {
            int laid = GeothermalBasin.acidPatch(level, d[0], d[1]);
            if (laid > 0) DRY_LAID.increment();
            com.jeladastudios.ftsgeology.util.Diagnostics.info("Acid ground on high dry land at {},{}: {} columns", d[0], d[1], laid);
        }
        int[] s = site(level, cx, cz);
        if (s == null || s[0] >> 4 != cp.x || s[1] >> 4 != cp.z) return;
        counted(HotSpringSites.placeGiantAt(level, s[0], s[1], false));
    }

    /** {@code /geology debug giants <half>}: the giants' places round here. */
    public static String census(ServerLevel level, int x0, int z0, int half) {
        // Not asked in another dimension: its answers would sit in the overworld's cache.
        if (!on(level)) return "giant pools: none in this world or dimension";
        StringBuilder sb = new StringBuilder(), high = new StringBuilder();
        int n = 0, cand = 0;
        for (int cx = Math.floorDiv(x0 - half, CELL); cx <= Math.floorDiv(x0 + half, CELL); cx++) {
            for (int cz = Math.floorDiv(z0 - half, CELL); cz <= Math.floorDiv(z0 + half, CELL); cz++) {
                int[] c = candidate(level, cx, cz);
                if (c != null && !isDry(c)) cand++;
                int[] d = dry(level, cx, cz);
                if (d != null && high.length() < 800) high.append(" [").append(d[0]).append(',').append(d[1]).append(']');
                int[] s = site(level, cx, cz);
                if (s == null) continue;
                n++;
                if (sb.length() < 1200) sb.append(" [").append(s[0]).append(',').append(s[1]).append(s.length > 2 ? "," + 2 * s[2] : "").append(']');
            }
        }
        return String.format(java.util.Locale.ROOT, "giant pools round %d,%d (half %d): %d cells with a basin's place, %d sites;%s; high and dry:%s",
                x0, z0, half, cand, n, sb, high.length() == 0 ? " none" : high);
    }
}
