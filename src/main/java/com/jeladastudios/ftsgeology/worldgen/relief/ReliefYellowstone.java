// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.worldgen.terrain.LandmarkSites;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;

/**
 * The relief world's Yellowstone: one great caldera to a world, laid out as the real one is but at about a third of
 * its size (2400 by 1600 blocks, twenty-four by sixteen kilometres at the relief world's ten metres a block, where the
 * real one is some seventy by forty-five), on a broad swell a few hundred metres high, the hot spot's.
 *
 * <p>Its parts, from the real map: the ring of the caldera, its wall high in the north and east and worn low in the
 * south-west, where later lavas buried it; a flat floor of rhyolite flows, their lobes ending in steep fronts; two
 * resurgent domes, north-east and south-west; the lake in the south-east, drawn from the real one's outline (West
 * Thumb, the South and Southeast Arms, Flat Mountain Arm, three islands), its arms reaching out past the ring, with
 * beaches and a shallow shelf before it deepens; the river out of the lake north across the floor and through the
 * north-east wall where the wall sags, down two falls into a narrow canyon of rotted yellow rock that runs on out of
 * the swell to the country below; the geyser basins along the floor under the west wall, Norris on the ring to the
 * north and the travertine terraces of Mammoth beyond it. This class only shapes the ground (metres, from
 * {@link ReliefGround#metres}); the springs, geysers, rock and the canyon's yellow walls are dressed on it by the
 * features that ask {@link #site} and {@link #local}.</p>
 *
 * <p>Two things the river network reads from it besides the ground. The canyon is narrower than the network's
 * lattice steps, so the lattice reads it wider ({@link #latticeCanyon}) and finds its way through; and the river's
 * water through the falls is laid out by design ({@link #designedWater}), so the network drops it at the lips as falls
 * instead of spreading the drop along the river as a slope.</p>
 *
 * <p>The shape is a pure function of a column and the world's site, so every chunk and every lattice reads the same
 * ground and nothing is read from a neighbour. New worlds only ({@link WorldgenRevision#YELLOWSTONE}).</p>
 */
public final class ReliefYellowstone {

    /** The caldera's half-axes, blocks: along its long side (turned with the site) and across it. */
    public static final double HALF_LONG = 1_200, HALF_ACROSS = 800;
    /** The swell round it: whole out to this far from its middle, blocks, and gone this much further on. */
    public static final double SWELL = 2_600, SWELL_FADE = 1_400;
    /** Where the site is looked for, blocks from the world's middle, and how finely. */
    private static final double FROM = 6_000, TO = 15_000, STEP = 750, FAR_TO = 60_000;
    /** How far it keeps from a named mountain's middle, blocks. */
    private static final double FROM_LANDMARK = 9_000;

    /**
     * Metres: how high the swell stands over the country round it, how far the floor lies under the swell. High enough
     * that the river, down its two falls, still stands over the country it runs out to.
     */
    private static final double SWELL_RISE = 400, FLOOR_DROP = 200;
    /** Metres: the river's fall from the lake's outlet to the canyon's head. */
    private static final double RIVER_FALL = 30;
    /**
     * The two falls, metres, and how far past the wall's foot their lips stand, blocks. The real ones are thirty-three
     * and ninety-four metres; at ten metres a block that is three and nine blocks, which reads as rapids in the game,
     * so they are drawn higher.
     */
    private static final double UPPER_FALL = 50, LOWER_FALL = 120, UPPER_AT = 40, LOWER_AT = 190;
    /**
     * The canyon below the falls: its bottom's half width and its walls' rise, blocks and metres a block. The bottom is
     * as wide as the river network's course can wander from the line between its lattice's nodes: narrower, the river
     * cut its own gorge through the canyon's walls beside the canyon.
     */
    private static final double CANYON_HALF = 22, WALL_RISE = 30;

    /** One world's Yellowstone: its middle, how it is turned, the country's own level there in metres, and its river. */
    public record Site(int x, int z, double turn, double level, double[] line, double low) {}

    /**
     * The river's line, in the caldera's own frame (blocks along its long side, east, and across it, south): out of the
     * lake's outlet, across the floor, through the wall and on out of the swell.
     */
    private static final double[][] RIVER = {{290, 170}, {200, -150}, {330, -560}, {620, -830}, {880, -1250},
            {980, -1900}, {1000, -2700}, {1050, -3600}, {1100, -4600}, {1150, -5600}};
    /** How far round the middle anything of it reaches, blocks: the canyon's end. */
    private static final double REACH = 6_000;
    /** How finely the river's line is laid out along its length, blocks. */
    private static final double LINE_STEP = 32;

    /**
     * The lake's outline, from the real Yellowstone Lake: x east and y south, the lake two units across each way, its
     * outlet at the top middle. Clockwise from the outlet: the north and east shores, the Southeast Arm, the South Arm,
     * Flat Mountain Arm, the south-west shore, West Thumb, the north-west shore.
     */
    private static final double[][] SHORE = {{0, -1}, {0.25, -0.95}, {0.5, -0.85}, {0.7, -0.65}, {0.8, -0.4},
            {0.75, -0.15}, {0.7, 0.1}, {0.75, 0.35}, {0.85, 0.6}, {0.9, 0.95}, {0.75, 1.0}, {0.62, 0.72}, {0.5, 0.45},
            {0.42, 0.6}, {0.35, 0.9}, {0.2, 0.95}, {0.15, 0.62}, {0.05, 0.35}, {-0.08, 0.42}, {-0.18, 0.75},
            {-0.3, 0.72}, {-0.28, 0.32}, {-0.4, 0.15}, {-0.55, 0.22}, {-0.78, 0.15}, {-0.95, -0.1}, {-0.9, -0.35},
            {-0.72, -0.5}, {-0.52, -0.42}, {-0.42, -0.62}, {-0.25, -0.88}};
    /** The lake's middle in the caldera's frame and its half extents, blocks: its outlet is the river's first point. */
    private static final double LAKE_U = 290, LAKE_V = 500, LAKE_A = 450, LAKE_B = 330;
    /** Its islands (Frank, Stevenson, Dot): middle in the outline's units, radius in blocks. */
    private static final double[][] ISLANDS = {{0.15, -0.1, 30}, {-0.15, -0.45, 20}, {0.35, -0.35, 9}};
    /** The two domes: middle, half-axes, height in metres. */
    private static final double[][] DOMES = {{560, -260, 420, 300, 260}, {-600, 140, 380, 280, 220}};
    /** The rhyolite flows: where each tongue starts at the wall, where it ends on the floor, its half width, height. */
    private static final double[][] FLOWS = {{-1150, 300, -650, 420, 260, 90}, {-700, 760, -380, 480, 220, 70},
            {-1000, -420, -720, -120, 200, 80}, {1150, 250, 860, 120, 180, 60}};

    /** How far along the river its line reaches the foot of the wall (ring 0.95), blocks. */
    private static final double TO_WALL = wallAlong();
    /** The river's whole length, blocks. */
    private static final double LENGTH = lengthOf();
    /** Where round the ring the river crosses the wall: the angle the wall sags at. */
    private static final double CROSSING = crossing();

    private static final ThreadLocal<boolean[]> BUSY = ThreadLocal.withInitial(() -> new boolean[1]);
    private static volatile long forSeed = Long.MIN_VALUE;
    private static volatile Site site;
    /** Whether the search has been made for {@link #forSeed}, found or not: a world with no site is not searched again. */
    private static volatile boolean searched;

    private ReliefYellowstone() {}

    /** Whether this world has one: a relief world made since its revision. */
    public static boolean enabled() {
        return Relief.active() && WorldgenRevision.has(WorldgenRevision.YELLOWSTONE);
    }

    /** Asks something of the ground as if this world had no such site, on this thread: before the search for it is over. */
    static double without(java.util.function.DoubleSupplier ask) {
        boolean[] busy = BUSY.get();
        boolean was = busy[0];
        busy[0] = true;
        try {
            return ask.getAsDouble();
        } finally {
            busy[0] = was;
        }
    }

    /**
     * Whether this world's named places have all been found, so that every thread reads the same ground. While they are
     * looked for, the thread that looks reads it without them and holds the search's lock: another thread working some of
     * that ground out for it would read other heights, or stand at the lock until the search was over, which would be
     * waiting for it.
     */
    public static boolean settled() {
        if (BUSY.get()[0]) return false;
        long seed = Relief.seed();
        return enabled() ? searched && forSeed == seed : LandmarkSites.found(seed);
    }

    /** This world's site, worked out once; null if the world has none, or none was found. */
    public static Site site() {
        if (!enabled()) return null;
        long seed = Relief.seed();
        if (searched && forSeed == seed) return site;
        // The named mountains are sited without it (their search reads the ground, which would ask for this site), and
        // first, outside this class's lock, so the two searches never wait on each other.
        if (Thread.holdsLock(LandmarkSites.class)) return null;
        LandmarkSites.Site[] named = LandmarkSites.all(seed, Relief.params());
        synchronized (ReliefYellowstone.class) {
            if (searched && forSeed == seed) return site;
            boolean[] busy = BUSY.get();
            busy[0] = true;
            try {
                site = choose(seed, Relief.params(), named);
                forSeed = seed;
                searched = true;
            } finally {
                busy[0] = false;
            }
            return site;
        }
    }

    /** Forgets the site, as a server opens or closes: the next world, even with the same seed, is searched anew. */
    public static void clear() {
        synchronized (ReliefYellowstone.class) {
            searched = false;
            site = null;
            forSeed = Long.MIN_VALUE;
        }
        climate = null;
        MEADOWS.clear();
        HotCrust.clear();
    }

    /**
     * Where a column stands in the caldera's frame: {along the long side, across, ring} with the ring 1 at the
     * caldera's wall. Null out of its reach or with no site.
     */
    public static double[] local(int x, int z) {
        Site s = BUSY.get()[0] ? null : site();
        if (s == null) return null;
        double dx = x - s.x(), dz = z - s.z();
        if (dx * dx + dz * dz > REACH * REACH) return null;
        double c = Math.cos(s.turn()), n = Math.sin(s.turn());
        double u = dx * c - dz * n, v = dx * n + dz * c;
        return new double[]{u, v, ring(u, v)};
    }

    /** Whether any column within {@code far} blocks may lie in the caldera's reach ({@link #local}). */
    public static boolean near(double x, double z, double far) {
        Site s = BUSY.get()[0] ? null : site();
        if (s == null) return false;
        double dx = x - s.x(), dz = z - s.z(), r = REACH + far + 2.0;
        return dx * dx + dz * dz <= r * r;
    }

    /** The ground of a column with the caldera on it, metres: {@code base} the country's own. */
    static double ground(long seed, int x, int z, double base) {
        double[] l = local(x, z);
        if (l == null) return base;
        Site s = site;
        if (s == null) return base; // cleared as the server closed
        double w = swellWeight(s, x, z);
        double h = w > 0 ? ReliefGround.lerp(w, base, shape(seed, s, l[0], l[1], l[2], x, z)) : base;
        return carve(seed, s, l[0], l[1], l[2], x, z, h, false);
    }

    private static double swellWeight(Site s, int x, int z) {
        return 1 - ReliefGround.smooth((Math.hypot(x - s.x(), z - s.z()) - SWELL) / SWELL_FADE);
    }

    /**
     * The ground the river lattice reads here, in blocks: the canyon as wide as the lattice needs to find it, where it
     * is narrower than that; positive infinity elsewhere (the lattice then reads the ground itself).
     */
    public static double latticeCanyon(int x, int z) {
        double[] l = local(x, z);
        if (l == null) return Double.POSITIVE_INFINITY;
        Site s = site;
        if (s == null) return Double.POSITIVE_INFINITY; // cleared as the server closed
        double[] near = riverAt(Relief.seed(), l[0], l[1], x, z);
        if (near[1] < TO_WALL - 60 || near[0] > 200) return Double.POSITIVE_INFINITY;
        double floor = s.level() + SWELL_RISE - FLOOR_DROP;
        double r = river(s, near, l[2], floor, true);
        return Double.isInfinite(r) ? r : ReliefGround.blocks(r);
    }

    /**
     * The water the river is laid at here by design, in blocks: along the canyon's head, over its two falls and a way
     * below them, on the river's line; NaN everywhere else.
     */
    public static double designedWater(double x, double z) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        double[] l = local(bx, bz);
        if (l == null) return Double.NaN;
        Site s = site;
        if (s == null) return Double.NaN; // cleared as the server closed
        // Far off the river's line, past anything its wander (55 blocks each way at most) could bring in: none, without
        // the noise. The river network asks this of every river column within the site's reach.
        double[] raw = nearRiver(l[0], l[1]);
        if (raw[0] > CANYON_HALF + 8 + 80 || raw[1] < TO_WALL - 60 - 80 || raw[1] > TO_WALL + LOWER_AT + 220 + 80) {
            return Double.NaN;
        }
        double[] near = riverAt(Relief.seed(), l[0], l[1], bx, bz);
        if (near[1] < TO_WALL - 60 || near[1] > TO_WALL + LOWER_AT + 220 || near[0] > CANYON_HALF + 8) return Double.NaN;
        double floor = s.level() + SWELL_RISE - FLOOR_DROP;
        double line = lineAt(s, near[1], floor);
        return Double.isNaN(line) ? Double.NaN : ReliefGround.blocks(line + 10);
    }

    /**
     * Whether a column's rhyolite is rotted yellow near the surface: in the canyon below the falls and along its rims,
     * and under the geyser basins.
     */
    public static boolean altered(int x, int z) {
        double[] l = local(x, z);
        if (l == null) return false;
        if (thermal(x, z) > 0.45) return true;
        long seed = Relief.seed();
        double[] near = riverAt(seed, l[0], l[1], x, z);
        // The rotted band: the canyon's walls up to their rims, widest at the falls and fading on downstream.
        double past = near[1] - TO_WALL;
        if (past < -20 || past > 3_000) return false;
        double band = 55 + 25 * Math.exp(-past / 700) + 15 * Simplex.fbm(seed ^ 0x7E1FL, x, z, 60, 2, 0.5);
        return near[0] < band;
    }

    /** The geyser basins, in the caldera's frame: middle, radius, and how hot (Upper, Midway, Lower, Norris). */
    private static final double[][] BASINS = {{-880, -60, 170, 1.0}, {-760, -360, 150, 0.9}, {-560, -620, 130, 0.8},
            {-320, -900, 110, 0.9}};
    /** Old Faithful, Grand Prismatic and Mammoth's terraces, in the same frame. */
    private static final double[][] SPOTS = {{-905, -40}, {-760, -380}, {-60, -1090}};
    public static final int OLD_FAITHFUL = 0, GRAND_PRISMATIC = 1, MAMMOTH = 2;

    /** How hot the ground is for the geyser basins, 0 off them to about 1 in their middles. */
    public static double thermal(int x, int z) {
        double[] l = local(x, z);
        if (l == null) return 0;
        double best = 0;
        double ragged = 0.25 * Simplex.fbm(Relief.seed() ^ 0x7E20L, x, z, 90, 2, 0.5);
        for (double[] b : BASINS) {
            double d = Math.hypot(l[0] - b[0], l[1] - b[1]) / b[2] + ragged;
            best = Math.max(best, b[3] * (1 - ReliefGround.smooth((d - 0.55) / 0.45)));
        }
        return best;
    }

    /** One of the named spots ({@link #OLD_FAITHFUL} ...), {x, z} in the world; null with no site. */
    public static int[] spot(int which) {
        Site s = site();
        if (s == null) return null;
        return world(s, SPOTS[which][0], SPOTS[which][1]);
    }

    /** The middle of one of the geyser basins (0 Upper, 1 Midway, 2 Lower, 3 Norris), {x, z}; null with no site. */
    public static int[] basinMiddle(int which) {
        Site s = site();
        if (s == null || which < 0 || which >= BASINS.length) return null;
        return world(s, BASINS[which][0], BASINS[which][1]);
    }

    // === Named places, for /geology find yellowstone <place> ======================================================

    /**
     * The places {@code /geology find yellowstone} can name, in this order: the three spots ({@link #OLD_FAITHFUL} ...),
     * the lake's middle, the lips of the Upper and Lower Falls, and the canyon below them. Read at runtime only; the
     * generator never asks for them.
     */
    public static final String[] PLACES = {"old_faithful", "grand_prismatic", "mammoth", "lake", "upper_falls",
            "lower_falls", "canyon"};
    /** The first of {@link #PLACES} on the river: from here on a place is found on the river's own wandering line. */
    static final int FIRST_RIVER_PLACE = 4;
    /** How far below the Lower Falls the canyon's place stands at the most, blocks: halfway to its mouth when that is nearer. */
    static final double CANYON_PLACE = 600;
    /**
     * How far round a river place's point on the drawn line its river is looked for, blocks: the line the river follows
     * wanders fifteen blocks from the drawn one through the wall and the canyon, and the look reaches past that.
     */
    private static final int RIVER_LOOK = 24;

    /**
     * One of the named {@link #PLACES}, {x, z} in the world: the spot itself for the three spots, the lake's middle, the
     * lip of a fall (where its river's level drops), a point on the canyon's river. Null with no site or an unknown name.
     * Pure arithmetic over the site, no block is read.
     */
    public static int[] place(String name) {
        int which = java.util.Arrays.asList(PLACES).indexOf(name);
        if (which < 0) return null;
        Site s = site();
        if (s == null) return null;
        double[] p = placeLocal(which, canyonEnd(s.line()));
        int[] w = world(s, p[0], p[1]);
        return which >= FIRST_RIVER_PLACE ? onRiver(s, w, p[2]) : w;
    }

    /**
     * A named place in the caldera's frame: {along the long side, across, how far along the river from the lake}, the
     * last NaN for the places off the river. {@code canyonEnd} is how far along the river the canyon comes out on the
     * country ({@link #canyonEnd}).
     */
    static double[] placeLocal(int which, double canyonEnd) {
        if (which <= MAMMOTH) return new double[]{SPOTS[which][0], SPOTS[which][1], Double.NaN};
        if (which == FIRST_RIVER_PLACE - 1) return new double[]{LAKE_U, LAKE_V, Double.NaN};
        double along = which == FIRST_RIVER_PLACE ? fallLip(true)
                : which == FIRST_RIVER_PLACE + 1 ? fallLip(false) : canyonAlong(canyonEnd);
        double[] q = pointAlong(along);
        return new double[]{q[0], q[1], along};
    }

    /** How far along the river from the lake a fall's lip stands, blocks: the Upper Falls' or the Lower's. */
    static double fallLip(boolean upper) {
        return TO_WALL + (upper ? UPPER_AT : LOWER_AT);
    }

    /** How far along the river the canyon's place stands: {@link #CANYON_PLACE} below the Lower Falls, or halfway to the mouth. */
    static double canyonAlong(double end) {
        double from = fallLip(false);
        return from + Math.max(0, Math.min(CANYON_PLACE, (end - from) / 2));
    }

    /** How far along the river the canyon comes out on the country, blocks: the last point of the laid line. */
    static double canyonEnd(double[] line) {
        if (line.length == 0) return LENGTH;
        int ends = 0;
        while (ends + 1 < line.length && !Double.isNaN(line[ends + 1])) ends++;
        return ends * LINE_STEP;
    }

    /** The river's level by design {@code along} blocks from the lake, metres over the floor's own level. */
    static double designedOverFloor(double along) {
        return designed(along, 0);
    }

    /**
     * The column near {@code w} where the river itself runs {@code along} blocks from the lake: the river the world is
     * built on follows the drawn line displaced a little ({@link #riverAt}), so the column whose displaced point falls on
     * the line at that distance is the one looked for, out of those within {@link #RIVER_LOOK} blocks.
     */
    private static int[] onRiver(Site s, int[] w, double along) {
        long seed = Relief.seed();
        double c = Math.cos(s.turn()), n = Math.sin(s.turn());
        int[] best = w;
        double bestScore = Double.MAX_VALUE;
        for (int dx = -RIVER_LOOK; dx <= RIVER_LOOK; dx += 2) {
            for (int dz = -RIVER_LOOK; dz <= RIVER_LOOK; dz += 2) {
                int x = w[0] + dx, z = w[1] + dz;
                double ox = x - s.x(), oz = z - s.z();
                double u = ox * c - oz * n, v = ox * n + oz * c;
                double[] near = riverAt(seed, u, v, x, z);
                double score = near[0] + Math.abs(near[1] - along);
                if (score < bestScore) {
                    bestScore = score;
                    best = new int[]{x, z};
                }
            }
        }
        return best;
    }

    /** A point of the caldera's frame in the world, {x, z}. */
    static int[] world(Site s, double u, double v) {
        double c = Math.cos(s.turn()), n = Math.sin(s.turn());
        return new int[]{(int) Math.round(s.x() + u * c + v * n), (int) Math.round(s.z() - u * n + v * c)};
    }

    /** How fully a column is on the swell: 1 out to {@link #SWELL}, falling to 0 over {@link #SWELL_FADE}; 0 with no site. */
    public static double swellAt(int x, int z) {
        Site s = BUSY.get()[0] ? null : site();
        if (s == null) return 0;
        return swellWeight(s, x, z);
    }

    // === One climate over the swell (YELLOWSTONE_CLIMATE) =========================================================

    /**
     * The mean summer temperature on the caldera's floor, degrees Celsius: between the subalpine forest's (14) and the
     * tree line's (10), so the floor and the swell round it are conifer forest, as the lodgepole pine of the real
     * plateau is, its high walls thinning to the tree line and the meadow over it.
     */
    static final double FLOOR_SUMMER = 12.0;
    /** The humidity the swell's climate is drawn to (-1 to 1): a forest's, neither the swamp's nor the steppe's. */
    public static final double SITE_HUMIDITY = 0.1;
    /**
     * How far the climate's edge wanders in and out from the swell's own, blocks, over a long and a short wave (blocks
     * across): drawn by the distance alone, the plateau's forest would end on a circle round its middle.
     */
    private static final double EDGE_WANDER = 320, EDGE_WANDER_FINE = 110, EDGE_WAVE = 1_400, EDGE_WAVE_FINE = 300;
    /** The geyser basins' heat from which the ground is the geothermal basin's own biome, and not the forest's. */
    static final double BASIN_BIOME = 0.45;
    /**
     * The heat over which the basin's surface rule lays no sheet of sinter (see {@link #basinSheetOff}): under the
     * biome's own line, as the biome's edge is drawn a few blocks either way of it.
     */
    private static final double SHEET_OFF = 0.25;

    /** A site's climate, worked out once: the temperature parameter its floor's summer is {@link #FLOOR_SUMMER} at. */
    private record SiteClimate(Site site, double temperature) {}

    private static volatile SiteClimate climate;

    /** Whether the swell has its one climate: a world with a Yellowstone made since {@link WorldgenRevision#YELLOWSTONE_CLIMATE}. */
    public static boolean climateOn() {
        return enabled() && WorldgenRevision.has(WorldgenRevision.YELLOWSTONE_CLIMATE);
    }

    /**
     * Whether this thread's answers about the site stand in for it rather than give it: the thread is searching for the
     * site itself, or for the named mountains it keeps away from. A cache filled then would keep "no site" for good.
     */
    public static boolean unsure() {
        if (BUSY.get()[0]) return true;
        return Thread.holdsLock(LandmarkSites.class) && !(searched && forSeed == Relief.seed());
    }

    /**
     * How fully a column takes the swell's own climate, 0 to 1 (YELLOWSTONE_CLIMATE): the swell's weight, its edge
     * wandering in and out by two waves of noise. 0 with no site or in a world made before.
     *
     * <p>The plateau was picked by the land's shape alone, and the climate's temperature noise changed across its six
     * kilometres: at ten metres a block the floor some eighty blocks over the sea is only five or six degrees cooler than
     * the sea under it, and on the warm side the climate's own biome stood (a mangrove swamp on the caldera's floor)
     * while the cold side was belted into snow. With one climate the whole of it is one country.</p>
     */
    public static double climateWeight(int x, int z) {
        if (!climateOn()) return 0;
        Site s = BUSY.get()[0] ? null : site();
        if (s == null) return 0;
        return climateWeight(s, Relief.seed(), x, z);
    }

    /** Whether any column within {@code far} blocks may take the swell's climate at all ({@link #climateWeight}). */
    public static boolean climateNear(double x, double z, double far) {
        if (!climateOn()) return near(x, z, far);
        Site s = BUSY.get()[0] ? null : site();
        return s != null && Math.hypot(x - s.x(), z - s.z()) < SWELL + SWELL_FADE + EDGE_WANDER + EDGE_WANDER_FINE + far;
    }

    static double climateWeight(Site s, long seed, int x, int z) {
        double d = Math.hypot(x - s.x(), z - s.z());
        double wander = EDGE_WANDER + EDGE_WANDER_FINE;
        if (d >= SWELL + SWELL_FADE + wander) return 0;
        if (d <= SWELL - wander) return 1;
        double jitter = EDGE_WANDER * Simplex.fbm(seed ^ 0x7E30L, x, z, EDGE_WAVE, 2, 0.5)
                + EDGE_WANDER_FINE * Simplex.fbm(seed ^ 0x7E31L, x, z, EDGE_WAVE_FINE, 2, 0.5);
        return 1 - ReliefGround.smooth((d + jitter - SWELL) / SWELL_FADE);
    }

    /**
     * The climate's temperature parameter over the whole swell (YELLOWSTONE_CLIMATE): the one whose summer, cooled to
     * the caldera's floor, is {@link #FLOOR_SUMMER}. NaN with no site.
     */
    public static double siteTemperature() {
        Site s = BUSY.get()[0] ? null : site();
        return s == null ? Double.NaN : siteTemperature(s);
    }

    private static double siteTemperature(Site s) {
        SiteClimate c = climate;
        if (c != null && c.site() == s) return c.temperature();
        double t = siteTemperature(floorY(s), com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate.metres());
        climate = new SiteClimate(s, t);
        return t;
    }

    /** The temperature parameter whose summer is {@link #FLOOR_SUMMER} at height {@code floorY}, {@code metres} a block. */
    static double siteTemperature(double floorY, double metres) {
        return com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.temperatureForSummer(
                com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts.seaFor(FLOOR_SUMMER, floorY, ReliefGround.SEA, metres));
    }

    /**
     * A column's climate temperature parameter with the swell's drawn over it, {@code t} the climate noise's own: as it
     * was off the swell, the site's on it, the edge between in proportion (YELLOWSTONE_CLIMATE). The ground, the rivers
     * and the lakes read the noise's own (Relief.aridity), and are as they were.
     */
    public static double temperature(int x, int z, double t) {
        if (!climateOn()) return t;
        Site s = BUSY.get()[0] ? null : site();
        if (s == null) return t;
        double w = climateWeight(s, Relief.seed(), x, z);
        return w <= 0 ? t : ReliefGround.lerp(w, t, siteTemperature(s));
    }

    /** The geyser basins' own ground, in the geothermal basin's biome rather than the forest's (YELLOWSTONE_CLIMATE). */
    public static boolean thermalBasin(int x, int z) {
        return climateOn() && thermal(x, z) >= BASIN_BIOME;
    }

    /**
     * Whether the basin's surface rule lays no sinter sheet here (YELLOWSTONE_CLIMATE). The geothermal basin's biome
     * crusts all its floor over with sinter in the surface rules, and Yellowstone's basins have their own floor: the
     * feature's patches of sinter, travertine, mud and acid ground (GeothermalBasin.paint, which leaves a column alone
     * that is crust already), the hot crust's pockets and the springs' aprons. Laid first as a sheet, it took all of
     * that's place, a white floor from wall to wall.
     */
    public static boolean basinSheetOff(int x, int z) {
        return climateOn() && thermal(x, z) > SHEET_OFF;
    }

    /** How far from the river's line the wide valley floors reach, blocks, and how far that edge wanders. */
    private static final double MEADOW_REACH = 250, MEADOW_RAGGED = 70, MEADOW_WAVE = 160;
    /** Where the valley floors stop: up the wall's scarp (ring), up a dome's flank (metres), and onto hot ground. */
    private static final double MEADOW_RING = 0.9, MEADOW_DOME = 100, MEADOW_HEAT = 0.3;
    /** Each column's answer from {@link #valleyMeadow}; the biome source asks it at every height of a column. */
    private static final com.jeladastudios.ftsgeology.util.ColumnCache<Boolean> MEADOWS =
            new com.jeladastudios.ftsgeology.util.ColumnCache<>(13);

    /**
     * Whether a column is on the wide valley floor along the river between the lake and the wall, Hayden Valley's: an
     * open meadow of grass and sage on the old lake beds, the forest standing back on the higher ground either side
     * (YELLOWSTONE_CLIMATE). Off the lake, the domes, the scarp of the wall and the thermal ground; its edge wanders. A
     * pure function of the column and the site.
     */
    public static boolean valleyMeadow(int x, int z) {
        if (!climateOn()) return false;
        double[] l = local(x, z);
        if (l == null) return false;
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(x, z);
        Boolean hit = MEADOWS.get(key);
        if (hit != null) return hit;
        boolean m = meadowFloor(Relief.seed(), l[0], l[1], l[2], x, z) && thermal(x, z) < MEADOW_HEAT;
        MEADOWS.put(key, m);
        return m;
    }

    /** {@link #valleyMeadow} in the caldera's frame, but for the heat. */
    static boolean meadowFloor(long seed, double u, double v, double e, int x, int z) {
        if (e >= MEADOW_RING) return false;
        double[] near = nearRiver(u, v);
        // Over the floor only: past here the river leaves it for the canyon (see riverWith).
        if (near[1] > TO_WALL - 60) return false;
        if (outline(u, v) < 0) return false;
        if (domes(u, v) > MEADOW_DOME) return false;
        return near[0] < MEADOW_REACH + MEADOW_RAGGED * Simplex.fbm(seed ^ 0x7E32L, x, z, MEADOW_WAVE, 2, 0.5);
    }

    /**
     * How much of the real ground's texture a column keeps: little on the floor, which lavas and lake beds made flat,
     * some on the swell, all of it outside; little in the canyon and on the lake's shore, whatever the swell.
     */
    static double texture(int x, int z) {
        double[] l = local(x, z);
        if (l == null) return 1;
        Site s = site;
        if (s == null) return 1; // cleared as the server closed
        double out = 1 - swellWeight(s, x, z);
        double floor = 1 - ReliefGround.smooth((l[2] - 0.86) / 0.14);
        double kept = ReliefGround.lerp(out, ReliefGround.lerp(floor, 0.45, 0.12), 1);
        return kept * (1 - 0.85 * carved(Relief.seed(), l[0], l[1], x, z));
    }

    /**
     * How much of the valleys' cut a column keeps: the floor little (its rivers run in their own shallow channels over
     * the lavas, not down valleys cut through them), the swell some, all of it outside; the canyon and the shore
     * little. The caldera's own canyon is in its shape, not in the cut.
     */
    static double cutKept(int x, int z) {
        double[] l = local(x, z);
        if (l == null) return 1;
        Site s = site;
        if (s == null) return 1; // cleared as the server closed
        double out = 1 - swellWeight(s, x, z);
        double floor = 1 - ReliefGround.smooth((l[2] - 0.9) / 0.25);
        double kept = ReliefGround.lerp(out, ReliefGround.lerp(floor, 0.35, 0.08), 1);
        return kept * (1 - 0.8 * carved(Relief.seed(), l[0], l[1], x, z));
    }

    /** How much of a column the canyon and the lake's shore have shaped: 1 in them, 0 well clear of them. */
    private static double carved(long seed, double u, double v, int x, int z) {
        double[] near = riverAt(seed, u, v, x, z);
        double canyon = near[1] < TO_WALL - 60 ? 0 : 1 - ReliefGround.smooth((near[0] - 40) / 120);
        double shore = 1 - ReliefGround.smooth((shoreDistance(seed, u, v, x, z) - 20) / 80);
        return Math.max(canyon, shore);
    }

    /** The caldera floor's nominal height at a site, blocks (before its flows, domes and the cutting). */
    static double floorY(Site s) {
        return ReliefGround.SEA + (s.level() + SWELL_RISE - FLOOR_DROP) / ReliefGround.METRES_PER_BLOCK;
    }

    /**
     * The top of the magma under the caldera at a column, blocks, or {@link Integer#MIN_VALUE} where there is none: a
     * lens on the world's floor under the middle four fifths of the ring, a few blocks thick at its edge and some
     * fourteen in its middle, its top uneven. The real reservoir lies five kilometres and more down, far under any floor
     * this world has; this is its sign where a miner can reach it.
     */
    public static int magmaTop(int x, int z) {
        double[] l = local(x, z);
        if (l == null || l[2] >= MAGMA_EXTENT) return Integer.MIN_VALUE;
        double inner = ReliefGround.smooth((MAGMA_EXTENT - l[2]) / MAGMA_EXTENT);
        double thick = 3 + 11 * inner + 3 * Simplex.fbm(Relief.seed() ^ 0x3A63AL, x, z, 24, 2, 0.5);
        if (thick < 1) return Integer.MIN_VALUE;
        return MAGMA_FLOOR + (int) Math.round(thick);
    }

    /** How far out under the ring the magma lens reaches, as a share of the ring; and the height it lies on. */
    private static final double MAGMA_EXTENT = 0.8;
    private static final int MAGMA_FLOOR = -60;

    /**
     * What the magma lens is at a block under its top: mostly magma blocks, with basalt and blackstone where it has
     * crusted, and pockets of lava, a few blocks across, where it is still molten.
     */
    public static net.minecraft.world.level.block.state.BlockState magmaAt(int x, int y, int z) {
        long h = com.jeladastudios.ftsgeology.util.SeedHash.hash(Relief.seed() ^ 0x3A63BL, x >> 1, z >> 1, y >> 1);
        double r = com.jeladastudios.ftsgeology.util.SeedHash.rand01(h);
        double pocket = Simplex.fbm(Relief.seed() ^ 0x3A63CL, x + y * 3.7, z - y * 2.3, 6, 1, 0.5);
        if (pocket > 0.45) return net.minecraft.world.level.block.Blocks.LAVA.defaultBlockState();
        if (r < 0.62) return net.minecraft.world.level.block.Blocks.MAGMA_BLOCK.defaultBlockState();
        if (r < 0.84) return net.minecraft.world.level.block.Blocks.BASALT.defaultBlockState();
        return net.minecraft.world.level.block.Blocks.BLACKSTONE.defaultBlockState();
    }

    /** The ring: 1 at the caldera's wall, its line wandering a little. */
    static double ring(double u, double v) {
        double e = Math.sqrt(u * u / (HALF_LONG * HALF_LONG) + v * v / (HALF_ACROSS * HALF_ACROSS));
        double a = Math.atan2(v / HALF_ACROSS, u / HALF_LONG);
        return e * (1 + 0.035 * Math.sin(3 * a + 0.7) + 0.025 * Math.sin(7 * a + 2.1));
    }

    /** The wall's height over the swell at an angle round the ring, metres: high in the north-east, low south-west. */
    static double wall(double angle) {
        return 280 + 170 * Math.cos(angle - Math.toRadians(-55)) + 40 * Math.sin(5 * angle + 1.3);
    }

    /**
     * The shaped ground before the river and the lake are cut into it, metres, before it is blended into the country's
     * over the swell's edge.
     */
    private static double shape(long seed, Site s, double u, double v, double e, int x, int z) {
        double top = s.level() + SWELL_RISE;
        double floor = top - FLOOR_DROP;
        double angle = Math.atan2(v / HALF_ACROSS, u / HALF_LONG);
        // The wall's crest rises and falls along the ring: its peaks and saddles; and it sags where the river goes
        // through, so the canyon is cut through a saddle and not through the wall's highest crest.
        double off = Math.IEEEremainder(angle - CROSSING, Math.PI * 2);
        double sag = 1 - 0.6 * Math.exp(-off * off / (0.22 * 0.22));
        double crest = top + sag * wall(angle) * (0.8 + 0.45 * Simplex.fbm(seed ^ 0x7E1AL, x, z, 320, 2, 0.5));
        double h;
        if (e >= 1) {
            // Outside: the wall's back slope down to the swell, long, as a ridge's.
            double back = (e - 1) / 0.28;
            h = top + (crest - top) * Math.exp(-back * back * (1.4 + 0.6 * Simplex.fbm(seed ^ 0x7E1BL, x, z, 260, 2, 0.5)));
        } else {
            // Inside: the scarp down to the floor, in two steps, then the floor.
            double scarp = ReliefGround.smooth((e - 0.88) / 0.12);
            double step = 0.35 * ReliefGround.smooth((e - 0.935) / 0.01) * (1 - ReliefGround.smooth((e - 0.955) / 0.01));
            h = floor + (crest - floor) * Math.min(1, scarp + step * (1 - scarp));
            h += floorRise(seed, u, v, x, z) * (1 - scarp);
            h += flows(seed, u, v, x, z) * (1 - scarp);
            h += domes(u, v) * (1 - scarp);
            h += mounds(u, v) * (1 - scarp);
        }
        return h;
    }

    /**
     * The sinter mounds Old Faithful and Grand Prismatic stand on, metres: low and broad, built of their own deposit;
     * the basins' rivers run round them, not over them.
     */
    private static double mounds(double u, double v) {
        double h = 0;
        for (int which = OLD_FAITHFUL; which <= GRAND_PRISMATIC; which++) {
            double r = which == OLD_FAITHFUL ? 45 : 110, rise = which == OLD_FAITHFUL ? 14 : 22;
            double t = Math.hypot(u - SPOTS[which][0], v - SPOTS[which][1]) / r;
            if (t < 1.4) h = Math.max(h, rise * (1 - ReliefGround.smooth((t - 0.45) / 0.95)));
        }
        return h;
    }

    /**
     * Whether a column is on the ground kept clear round Old Faithful (36 blocks) or Grand Prismatic (60), with a
     * margin: no other spring, geyser or pool is built there.
     */
    public static boolean reserved(int x, int z, double margin) {
        Site s = BUSY.get()[0] ? null : site();
        if (s == null) return false;
        for (int which = OLD_FAITHFUL; which <= GRAND_PRISMATIC; which++) {
            int[] p = world(s, SPOTS[which][0], SPOTS[which][1]);
            double keep = (which == OLD_FAITHFUL ? 36 : 60) + margin;
            double dx = x - p[0], dz = z - p[1];
            if (dx * dx + dz * dz < keep * keep) return true;
        }
        return false;
    }

    /**
     * Whether a chunk may hold one of the basins' cored geysers: the middle chunk of each three by three, so no two
     * stand closer than three chunks (the geyser's own place in its chunk is still drawn, so they do not stand in
     * rows). Old Faithful is built apart from these.
     */
    public static boolean geyserChunk(long seed, int cx, int cz) {
        return Math.floorMod(cx, 3) == 1 && Math.floorMod(cz, 3) == 1;
    }

    /**
     * The river and the lake cut into the ground {@code h} (metres): the lake's bowl and its shore, the river's shallow
     * valley across the floor, the canyon. {@code wide} reads the canyon as the lattice does.
     */
    private static double carve(long seed, Site s, double u, double v, double e, int x, int z, double h, boolean wide) {
        double floor = s.level() + SWELL_RISE - FLOOR_DROP;
        double water = floor - 10;
        // The lake: its bowl under the water, and round it the shore climbing gently from the water, a beach and then a
        // slope, whatever the ground would have stood at; where the lake's arms reach the wall, the wall is cut back
        // into valleys by that slope instead of standing over the water as a cliff.
        double d = shoreDistance(seed, u, v, x, z);
        if (d < 0) {
            h = Math.min(h, lakeBed(seed, u, v, x, z, water, -d));
        } else if (d < 260) {
            h = Math.min(h, water + (d < 30 ? d * 0.8 : 24 + (d - 30) * 3.0));
        }
        double[] near = riverAt(seed, u, v, x, z);
        if (near[0] > 700) return h;
        return Math.min(h, riverWith(s, near, e, floor, wide, x, z, seed));
    }

    /** The river's valley or canyon here, metres, from where the column stands to it ({@link #riverAt}). */
    private static double river(Site s, double[] near, double e, double floor, boolean wide) {
        return riverWith(s, near, e, floor, wide, 0, 0, 0);
    }

    private static double riverWith(Site s, double[] near, double e, double floor, boolean wide, int x, int z, long seed) {
        double line = lineAt(s, near[1], floor);
        // Past where it comes out on the country, there is no canyon: the river runs on over the land.
        if (Double.isNaN(line)) return Double.POSITIVE_INFINITY;
        // From the floor's shallow valley over to the canyon across the wall, smoothly, so no line is drawn where one
        // gives way to the other.
        double canyon = ReliefGround.smooth((near[1] - TO_WALL + 60) / 120);
        double sf = Math.max(0, near[0] - 24);
        // (The floor's valley stays on the floor: past the wall's foot it climbs away fast, so it notches no wall.)
        double floorSide = sf > 0 ? 4 + sf * 0.8 + 4_000 * Math.max(0, e - 0.95) * ReliefGround.smooth(sf / 40) : 0;
        double valley = line + Math.min(Math.max(0, near[0] - 6) * 0.6, 60) + floorSide;
        double gorge;
        if (wide) {
            // As the lattice reads it: forty blocks and more across the bottom, so a lattice stepping thirty-two blocks
            // finds it; narrower, the whole floor read as a closed basin and filled as one lake.
            // Its bottom flat across, so a lattice node anywhere on it reads the river's own level and the water the
            // network lays down the falls is not held up by a node standing a few blocks up the bottom's side.
            double sc = Math.max(0, near[0] - 24);
            gorge = line + (sc < 12 ? sc * 18 : 216 + (sc - 12) * 6);
        } else {
            // As it is built: a bottom a few blocks either side of the river, then sheer walls up to the ground. Under a
            // fall the walls follow the river's line smoothed, so the fall is a ledge across the river, not a step
            // across the whole canyon.
            double smooth = 0;
            int got = 0;
            for (int k = -2; k <= 2; k++) {
                double l = lineAt(s, near[1] + k * 30, floor);
                if (Double.isNaN(l)) continue;
                smooth += l;
                got++;
            }
            double walls = Math.max(line, smooth / got);
            double dd = near[0];
            double ledges = seed == 0 ? 0 : 0.25 * Simplex.fbm(seed ^ 0x7E21L, x, z, 24, 2, 0.5);
            gorge = dd < CANYON_HALF ? line + Math.max(0, dd - 4) * 1.0
                    : walls + (CANYON_HALF - 4) + (dd - CANYON_HALF) * WALL_RISE * (1 + ledges);
        }
        return ReliefGround.lerp(canyon, valley, gorge);
    }

    /** The floor rises a little away from the river and the lake, so it all drains to them and no hollow is left. */
    private static double floorRise(long seed, double u, double v, int x, int z) {
        // (Its own line, not the wandering one: the floor's slope is broad.)
        double d = Math.min(nearRiver(u, v)[0], Math.max(0, shoreDistance(seed, u, v, x, z)));
        return 0.06 * Math.min(d, 1_200);
    }

    /** The rhyolite flows: tongues from the wall onto the floor, flat-topped, ending in steep fronts. Metres. */
    private static double flows(long seed, double u, double v, int x, int z) {
        double h = 0;
        double ragged = 0.35 * Simplex.fbm(seed ^ 0x7E1EL, x, z, 240, 2, 0.45);
        for (double[] f : FLOWS) {
            double[] q = toSegment(u, v, f[0], f[1], f[2], f[3]);
            double across = q[0] / f[4];
            // Past the tongue's end it rounds off: the front.
            double past = Math.max(0, q[1] - 1) * Math.hypot(f[2] - f[0], f[3] - f[1]) / f[4];
            double edge = Math.hypot(across, past) + ragged;
            h = Math.max(h, f[5] * (1 - ReliefGround.smooth((edge - 0.7) / 0.3)));
        }
        // Kept off the river's valley so they dam nothing.
        return h * ReliefGround.smooth((nearRiver(u, v)[0] - 60) / 120);
    }

    /** The two resurgent domes, metres. */
    private static double domes(double u, double v) {
        double h = 0;
        for (double[] d : DOMES) {
            double a = (u - d[0]) / d[2], b = (v - d[1]) / d[3];
            h += d[4] * Math.exp(-1.6 * (a * a + b * b));
        }
        return h;
    }

    /**
     * How far a column stands from the lake's shore, blocks: negative inside the lake. The outline is the real lake's,
     * read a little displaced so its shore has the small bays and points a hand-drawn outline lacks.
     */
    private static double shoreDistance(long seed, double u, double v, int x, int z) {
        double wu = u + 30 * Simplex.fbm(seed ^ 0x7E22L, x, z, 140, 2, 0.5);
        double wv = v + 30 * Simplex.fbm(seed ^ 0x7E23L, x, z, 140, 2, 0.5);
        return outline(wu, wv);
    }

    /** The signed distance to the lake's outline, blocks, in the caldera's frame: negative inside. */
    static double outline(double u, double v) {
        double px = (u - LAKE_U) / LAKE_A, py = (v - LAKE_V) / LAKE_B;
        // Far off it, the distance to the outline's box is near enough and costs nothing.
        double bx = Math.max(Math.abs(px) - 1, 0) * LAKE_A, by = Math.max(Math.abs(py) - 1, 0) * LAKE_B;
        if (bx > 300 || by > 300) return Math.hypot(bx, by);
        double best = Double.MAX_VALUE;
        boolean inside = false;
        for (int i = 0, j = SHORE.length - 1; i < SHORE.length; j = i++) {
            double ax = SHORE[j][0] * LAKE_A, ay = SHORE[j][1] * LAKE_B, cx = SHORE[i][0] * LAKE_A, cy = SHORE[i][1] * LAKE_B;
            double qx = px * LAKE_A, qy = py * LAKE_B;
            best = Math.min(best, toSegment(qx, qy, ax, ay, cx, cy)[0]);
            if ((ay > qy) != (cy > qy) && qx < (cx - ax) * (qy - ay) / (cy - ay) + ax) inside = !inside;
        }
        return inside ? -best : best;
    }

    /**
     * The lake's floor, metres, {@code in} blocks in from its shore: a shelf a block or two deep out from the beach,
     * then down to a bowl some ten blocks deep; its islands standing out of it, low and round.
     */
    private static double lakeBed(long seed, double u, double v, int x, int z, double water, double in) {
        double depth = 12 + 0.3 * Math.min(in, 25) + 95 * ReliefGround.smooth((in - 25) / 180);
        double bed = water - depth * (1 + 0.15 * Simplex.fbm(seed ^ 0x7E24L, x, z, 120, 2, 0.5));
        for (double[] isle : ISLANDS) {
            double iu = LAKE_U + isle[0] * LAKE_A, iv = LAKE_V + isle[1] * LAKE_B;
            double t = Math.hypot(u - iu, v - iv) / isle[2];
            if (t < 1.6) bed = Math.max(bed, water + 8 - 50 * t * t);
        }
        return bed;
    }

    /** The lake as a ring: under 1 inside it, 1 at its shore (its outline, not displaced). */
    public static double lake(double u, double v) {
        return 1 + outline(u, v) / 120;
    }

    /**
     * The river's level at a point along it, metres: from just under the lake's outlet down to the canyon's head at
     * the wall, down its two falls, and on down the canyon to the country outside, never over the line the site laid
     * out for it there ({@link Site#line}).
     */
    private static double lineAt(Site s, double along, double floor) {
        double designed = designed(along, floor);
        if (along <= TO_WALL || s.line().length == 0) return designed;
        // Over the falls and a way below them, the design itself, its steps sharp (the laid line, read every LINE_STEP
        // blocks, would draw each fall out over that length), held over the lowest country as the laid line is.
        if (along <= TO_WALL + LOWER_AT + 60) return Math.max(designed, s.low());
        double[] line = s.line();
        double i = Math.min(line.length - 1, along / LINE_STEP);
        int k = (int) Math.floor(i);
        if (k + 1 >= line.length || Double.isNaN(line[k]) || Double.isNaN(line[k + 1])) return Double.NaN;
        return ReliefGround.lerp(i - k, line[k], line[k + 1]);
    }

    /** The river's level by design alone, metres, {@code along} blocks from the lake. */
    private static double designed(double along, double floor) {
        double head = floor - 10;
        if (along <= TO_WALL) return head - RIVER_FALL * Math.max(0, along) / TO_WALL;
        double past = along - TO_WALL;
        double falls = (past > UPPER_AT ? UPPER_FALL : 0) + (past > LOWER_AT ? LOWER_FALL : 0);
        return head - RIVER_FALL - falls - 0.04 * past;
    }

    /** Walks the river's line from the lake until it reaches the wall's foot. */
    static double wallAlong() {
        double along = 0;
        for (int k = 0; k + 1 < RIVER.length; k++) {
            double du = RIVER[k + 1][0] - RIVER[k][0], dv = RIVER[k + 1][1] - RIVER[k][1], len = Math.hypot(du, dv);
            for (double t = 0; t < len; t += 2) {
                if (ring(RIVER[k][0] + du * t / len, RIVER[k][1] + dv * t / len) >= 0.95) return along + t;
            }
            along += len;
        }
        return along;
    }

    private static double lengthOf() {
        double l = 0;
        for (int k = 0; k + 1 < RIVER.length; k++) l += Math.hypot(RIVER[k + 1][0] - RIVER[k][0], RIVER[k + 1][1] - RIVER[k][1]);
        return l;
    }

    /** The point of the river's line {@code along} blocks from the lake, {u, v}. */
    static double[] pointAlong(double along) {
        double acc = 0;
        for (int k = 0; k + 1 < RIVER.length; k++) {
            double du = RIVER[k + 1][0] - RIVER[k][0], dv = RIVER[k + 1][1] - RIVER[k][1], len = Math.hypot(du, dv);
            if (along <= acc + len || k + 2 == RIVER.length) {
                double t = Math.max(0, Math.min(1, (along - acc) / len));
                return new double[]{RIVER[k][0] + du * t, RIVER[k][1] + dv * t};
            }
            acc += len;
        }
        return RIVER[RIVER.length - 1].clone();
    }

    private static double crossing() {
        double[] p = pointAlong(TO_WALL + 80);
        return Math.atan2(p[1] / HALF_ACROSS, p[0] / HALF_LONG);
    }

    /**
     * Where a column stands to the river, read a little displaced so its line wanders ({@link #nearRiver}): over the
     * floor; through the wall and down the canyon much less, so the river network's course, drawn smooth between its
     * lattice's nodes, keeps to the canyon's bottom.
     */
    private static double[] riverAt(long seed, double u, double v, int x, int z) {
        double along = nearRiver(u, v)[1];
        double wander = 55 - 40 * ReliefGround.smooth((along - TO_WALL + 150) / 150);
        double wu = u + wander * Simplex.fbm(seed ^ 0x7E1CL, x, z, 380, 2, 0.5);
        double wv = v + wander * Simplex.fbm(seed ^ 0x7E1DL, x, z, 380, 2, 0.5);
        return nearRiver(wu, wv);
    }

    /** {distance to the river's line, distance along it from the lake}. */
    private static double[] nearRiver(double u, double v) {
        double best = Double.MAX_VALUE, along = 0, acc = 0;
        for (int k = 0; k + 1 < RIVER.length; k++) {
            double[] q = toSegment(u, v, RIVER[k][0], RIVER[k][1], RIVER[k + 1][0], RIVER[k + 1][1]);
            double len = Math.hypot(RIVER[k + 1][0] - RIVER[k][0], RIVER[k + 1][1] - RIVER[k][1]);
            double t = Math.max(0, Math.min(1, q[1]));
            if (q[0] < best) {
                best = q[0];
                along = acc + t * len;
            }
            acc += len;
        }
        return new double[]{best, along};
    }

    /** {distance from a point to a segment, where along the segment its foot falls (0 to 1 on it)}. */
    private static double[] toSegment(double u, double v, double au, double av, double bu, double bv) {
        double du = bu - au, dv = bv - av;
        double t = ((u - au) * du + (v - av) * dv) / (du * du + dv * dv);
        double c = Math.max(0, Math.min(1, t));
        return new double[]{Math.hypot(u - (au + c * du), v - (av + c * dv)), t};
    }

    /**
     * The site: on a spiral out from six kilometres, the first place on a continent's quiet interior with room for
     * the whole swell, no belt, arc, rift or coast under it, and far enough from the named mountains. Then, of a dozen
     * ways to turn it, the one whose river runs out to the lowest country, so its canyon drains; and the river's line
     * laid out down to that country.
     */
    private static Site choose(long seed, GeologyParams p, LandmarkSites.Site[] named) {
        long h = SeedHash.hash(seed, 0, 0x7E11, 0x5703L);
        double start = SeedHash.rand01(h) * Math.PI * 2;
        double turn0 = SeedHash.rand01(SeedHash.mix(h ^ 0x29L)) * Math.PI * 2;
        double[] f = new double[LargeForm.FIELDS];
        double[][] s = {new double[LargeForm.FIELDS], new double[ReliefGround.CLASSES]};
        for (double r = FROM; r <= FAR_TO; r += STEP) {
            int ring = Math.max(8, (int) (r / STEP) * 2);
            for (int i = 0; i < ring; i++) {
                com.jeladastudios.ftsgeology.worldgen.terrain.SearchThread.check();
                double a = start + Math.PI * 2.0 * ((i * 0.6180339887) % 1.0);
                int cx = (int) Math.round(Math.cos(a) * r), cz = (int) Math.round(Math.sin(a) * r);
                if (tooNear(named, cx, cz)) continue;
                if (!quiet(seed, p, cx, cz, f)) continue;
                double level = FillEdges.straight(() -> ReliefGround.metres(seed, p, cx, cz, s[0], s[1], false));
                if (level < 120 || level > 1_800) continue;
                // The turn whose river finds the lowest country out past the swell.
                double turn = turn0, lowest = Double.MAX_VALUE;
                for (int k = 0; k < 12; k++) {
                    double t = turn0 + k * Math.PI / 6;
                    Site trial = new Site(cx, cz, t, level, new double[0], Double.NEGATIVE_INFINITY);
                    double end = Double.MAX_VALUE;
                    for (double along = TO_WALL + 600; along <= LENGTH; along += 250) {
                        double[] q = pointAlong(along);
                        int[] w = world(trial, q[0], q[1]);
                        if (Math.hypot(w[0] - cx, w[1] - cz) < SWELL) continue;
                        end = Math.min(end, FillEdges.straight(() -> ReliefGround.metres(seed, p, w[0], w[1], s[0], s[1], false)));
                    }
                    if (end < lowest) {
                        lowest = end;
                        turn = t;
                    }
                }
                double[] line = layLine(seed, p, new Site(cx, cz, turn, level, new double[0], Double.NEGATIVE_INFINITY), s);
                double low = Double.POSITIVE_INFINITY;
                for (double l : line) if (!Double.isNaN(l)) low = Math.min(low, l);
                int ends = 0;
                while (ends + 1 < line.length && !Double.isNaN(line[ends + 1])) ends++;
                GeysersMod.LOGGER.info("Yellowstone stands at {}, {}, turned {} degrees; its canyon comes out {} blocks down the river at {} m",
                        cx, cz, Math.round(Math.toDegrees(turn)), Math.round(ends * LINE_STEP), Math.round(line[ends]));
                return new Site(cx, cz, turn, level, line, low);
            }
            if (r >= TO && r < TO + STEP) GeysersMod.LOGGER.info("No ground for Yellowstone within {} blocks, looking further", (int) TO);
        }
        GeysersMod.LOGGER.warn("No ground found for Yellowstone");
        return null;
    }

    /**
     * The river's line, metres, every {@link #LINE_STEP} blocks along it: as designed down the falls, then on down the
     * canyon to the lowest country its line reaches out past the swell, where the canyon comes out on that country and
     * ends (NaN from there on). Never rising, and never under that lowest country: so the canyon cannot end blind, a
     * hollow below the land round its end that would fill as a lake back up over the falls.
     */
    private static double[] layLine(long seed, GeologyParams p, Site s, double[][] scratch) {
        double floor = s.level() + SWELL_RISE - FLOOR_DROP;
        int n = (int) Math.ceil(LENGTH / LINE_STEP) + 1;
        double[] country = new double[n];
        int out = -1;
        double lowest = Double.MAX_VALUE;
        for (int k = 0; k < n; k++) {
            country[k] = Double.NaN;
            double along = k * LINE_STEP;
            if (along <= TO_WALL + LOWER_AT) continue;
            double[] q = pointAlong(along);
            int[] w = world(s, q[0], q[1]);
            if (Math.hypot(w[0] - s.x(), w[1] - s.z()) < SWELL) continue;
            country[k] = FillEdges.straight(() -> ReliefGround.metres(seed, p, w[0], w[1], scratch[0], scratch[1], false));
            if (country[k] < lowest) {
                lowest = country[k];
                out = k;
            }
        }
        double[] line = new double[n];
        for (int k = 0; k < n; k++) {
            double here = designed(k * LINE_STEP, floor);
            if (out >= 0 && k > out) here = Double.NaN;
            else if (out >= 0 && k * LINE_STEP > TO_WALL) here = Math.max(here, lowest);
            line[k] = here;
        }
        return line;
    }

    private static boolean tooNear(LandmarkSites.Site[] named, int x, int z) {
        for (LandmarkSites.Site s : named) if (Math.hypot(s.x() - x, s.z() - z) < FROM_LANDMARK) return true;
        return false;
    }

    /** Whether the whole swell round a point lies on a continent's quiet interior: looked at on a grid. */
    private static boolean quiet(long seed, GeologyParams p, int cx, int cz, double[] f) {
        double reach = SWELL + SWELL_FADE;
        for (double dx = -reach; dx <= reach; dx += 500) {
            for (double dz = -reach; dz <= reach; dz += 500) {
                if (dx * dx + dz * dz > reach * reach) continue;
                LargeForm.sample(seed, p, cx + dx, cz + dz, f);
                if (f[LargeForm.CRUST] < 0.55) return false;
                if (f[LargeForm.COLLISION] > 0.12 || f[LargeForm.ARC] > 0.12 || f[LargeForm.GRABEN] > 0.05
                        || f[LargeForm.SHOULDER] > 0.2 || f[LargeForm.TRANSFORM] > 0.2 || f[LargeForm.WORN] > 0.3) {
                    return false;
                }
            }
        }
        return true;
    }
}
