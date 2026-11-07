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
 * resurgent domes, north-east and south-west; a lake in the south-east whose arms reach out past the ring; the river
 * out of the lake north across the floor and through the north-east wall in a canyon, with two falls at its head;
 * the geyser basins along the floor under the west wall, Norris on the ring to the north and the travertine terraces
 * of Mammoth beyond it. This class only shapes the ground (metres, from {@link ReliefGround#metres}); the springs,
 * geysers, rock and the canyon's yellow walls are dressed on it by the features that ask {@link #site} and
 * {@link #local}.</p>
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

    /** Metres: how high the swell stands over the country round it, how far the floor lies under the swell. */
    private static final double SWELL_RISE = 250, FLOOR_DROP = 200;
    /** Metres: the river's fall from the lake's outlet to the canyon's head, and the lake's depth at its middle. */
    private static final double RIVER_FALL = 30, LAKE_DEPTH = 110;

    /** One world's Yellowstone: its middle, how it is turned, and the country's own level there in metres. */
    public record Site(int x, int z, double turn, double level) {}

    /** The river's line, in the caldera's own frame (blocks along its long side, east, and across it, south). */
    private static final double[][] RIVER = {{290, 170}, {200, -150}, {330, -560}, {620, -830}, {880, -1250},
            {980, -1900}, {1000, -2700}};
    /** The lake's middle and half-axes, and its arm's, in the same frame. */
    private static final double LAKE_U = 420, LAKE_V = 430, LAKE_A = 380, LAKE_B = 250;
    private static final double ARM_U = 750, ARM_V = 640, ARM_A = 220, ARM_B = 110;
    /** The two domes: middle, half-axes, height in metres. */
    private static final double[][] DOMES = {{560, -260, 420, 300, 260}, {-600, 140, 380, 280, 220}};
    /** The rhyolite flows: where each tongue starts at the wall, where it ends on the floor, its half width, height. */
    private static final double[][] FLOWS = {{-1150, 300, -650, 420, 260, 90}, {-700, 760, -380, 480, 220, 70},
            {-1000, -420, -720, -120, 200, 80}, {1150, 250, 860, 120, 180, 60}};

    /** How far along the river its line reaches the foot of the wall (ring 0.95), blocks. */
    private static final double TO_WALL = wallAlong();

    private static final ThreadLocal<boolean[]> BUSY = ThreadLocal.withInitial(() -> new boolean[1]);
    private static long forSeed = Long.MIN_VALUE;
    private static volatile Site site;

    private ReliefYellowstone() {}

    /** Whether this world has one: a relief world made since its revision. */
    public static boolean enabled() {
        return Relief.active() && WorldgenRevision.has(WorldgenRevision.YELLOWSTONE);
    }

    /** This world's site, worked out once; null if the world has none, or none was found. */
    public static Site site() {
        if (!enabled()) return null;
        long seed = Relief.seed();
        Site s = site;
        if (s != null && forSeed == seed) return s;
        // The named mountains are sited without it (their search reads the ground, which would ask for this site), and
        // first, outside this class's lock, so the two searches never wait on each other.
        if (Thread.holdsLock(LandmarkSites.class)) return null;
        LandmarkSites.Site[] named = LandmarkSites.all(seed, Relief.params());
        synchronized (ReliefYellowstone.class) {
            if (site != null && forSeed == seed) return site;
            boolean[] busy = BUSY.get();
            busy[0] = true;
            try {
                site = choose(seed, Relief.params(), named);
                forSeed = seed;
            } finally {
                busy[0] = false;
            }
            return site;
        }
    }

    /**
     * Where a column stands in the caldera's frame: {along the long side, across, ring} with the ring 1 at the
     * caldera's wall. Null outside the swell or with no site.
     */
    public static double[] local(int x, int z) {
        Site s = BUSY.get()[0] ? null : site();
        if (s == null) return null;
        double dx = x - s.x(), dz = z - s.z();
        if (dx * dx + dz * dz > (SWELL + SWELL_FADE) * (SWELL + SWELL_FADE)) return null;
        double c = Math.cos(s.turn()), n = Math.sin(s.turn());
        double u = dx * c - dz * n, v = dx * n + dz * c;
        return new double[]{u, v, ring(u, v)};
    }

    /** The ground of a column with the caldera on it, metres: {@code base} the country's own. */
    static double ground(long seed, int x, int z, double base) {
        double[] l = local(x, z);
        if (l == null) return base;
        Site s = site;
        double r = Math.hypot(x - s.x(), z - s.z());
        double w = 1 - ReliefGround.smooth((r - SWELL) / SWELL_FADE);
        double shaped = shape(seed, s, l[0], l[1], l[2], x, z);
        return ReliefGround.lerp(w, base, shaped);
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
        double wu = l[0] + 55 * Simplex.fbm(seed ^ 0x7E1CL, x, z, 380, 2, 0.5);
        double wv = l[1] + 55 * Simplex.fbm(seed ^ 0x7E1DL, x, z, 380, 2, 0.5);
        double[] near = nearRiver(wu, wv);
        return near[1] > TO_WALL - 20 && near[0] < 70 + 15 * Simplex.fbm(seed ^ 0x7E1FL, x, z, 60, 2, 0.5);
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
        double u = SPOTS[which][0], v = SPOTS[which][1];
        double c = Math.cos(s.turn()), n = Math.sin(s.turn());
        return new int[]{(int) Math.round(s.x() + u * c + v * n), (int) Math.round(s.z() - u * n + v * c)};
    }

    /** How fully a column is on the swell: 1 out to {@link #SWELL}, falling to 0 over {@link #SWELL_FADE}; 0 with no site. */
    public static double swellAt(int x, int z) {
        Site s = BUSY.get()[0] ? null : site();
        if (s == null) return 0;
        double r = Math.hypot(x - s.x(), z - s.z());
        return 1 - ReliefGround.smooth((r - SWELL) / SWELL_FADE);
    }

    /**
     * How much of the real ground's texture a column keeps: little on the floor, which lavas and lake beds made flat,
     * some on the swell, all of it outside.
     */
    static double texture(int x, int z) {
        double[] l = local(x, z);
        if (l == null) return 1;
        Site s = site;
        double r = Math.hypot(x - s.x(), z - s.z());
        double out = ReliefGround.smooth((r - SWELL) / SWELL_FADE);
        double floor = 1 - ReliefGround.smooth((l[2] - 0.86) / 0.14);
        double kept = ReliefGround.lerp(floor, 0.45, 0.12);
        return ReliefGround.lerp(out, kept, 1);
    }

    /**
     * How much of the valleys' cut a column keeps: the floor little (its rivers run in their own shallow channels over
     * the lavas, not down valleys cut through them), the swell some, all of it outside. The caldera's own canyon is in
     * its shape, not in the cut.
     */
    static double cutKept(int x, int z) {
        double[] l = local(x, z);
        if (l == null) return 1;
        Site s = site;
        double r = Math.hypot(x - s.x(), z - s.z());
        double out = ReliefGround.smooth((r - SWELL) / SWELL_FADE);
        double floor = 1 - ReliefGround.smooth((l[2] - 0.9) / 0.25);
        return ReliefGround.lerp(out, ReliefGround.lerp(floor, 0.35, 0.08), 1);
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

    /** The shaped ground, metres, before it is blended into the country's over the swell's edge. */
    private static double shape(long seed, Site s, double u, double v, double e, int x, int z) {
        double top = s.level() + SWELL_RISE;
        double floor = top - FLOOR_DROP;
        double angle = Math.atan2(v / HALF_ACROSS, u / HALF_LONG);
        // The wall's crest rises and falls along the ring: its peaks and saddles.
        double crest = top + wall(angle) * (0.8 + 0.45 * Simplex.fbm(seed ^ 0x7E1AL, x, z, 320, 2, 0.5));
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
            h += floorRise(u, v) * (1 - scarp);
            h += flows(seed, u, v, x, z) * (1 - scarp);
            h += domes(u, v) * (1 - scarp);
        }
        // The river: across the floor in its own shallow valley, then down through the wall in its canyon. Its line
        // wanders: the ground under it is read a little displaced.
        double wu = u + 55 * Simplex.fbm(seed ^ 0x7E1CL, x, z, 380, 2, 0.5);
        double wv = v + 55 * Simplex.fbm(seed ^ 0x7E1DL, x, z, 380, 2, 0.5);
        double[] near = nearRiver(wu, wv);
        double line = riverLevel(floor, near[1], u, v);
        // From the floor's shallow valley over to the canyon across the wall, smoothly, so no line is drawn where one
        // gives way to the other.
        double canyon = ReliefGround.smooth((near[1] - TO_WALL + 60) / 120);
        // Both at least forty blocks across at the bottom: the drainage lattices sample every thirty-two blocks, and a
        // canyon narrower than that went unseen, so the whole floor read as a closed basin and filled as one lake.
        double halfFloor = 24, halfCanyon = 21 + 8 * Math.min(1, Math.max(0, near[1] - TO_WALL) / 600);
        double sf = Math.max(0, near[0] - halfFloor), sc = Math.max(0, near[0] - halfCanyon);
        // (The floor's valley stays on the floor: past the wall's foot it climbs away fast, so it notches no wall.)
        double floorSide = (sf > 0 ? 4 + sf * 0.8 + 4_000 * Math.max(0, e - 0.95) * ReliefGround.smooth(sf / 40) : 0);
        // The canyon's walls: sheer for their first two hundred metres, then less steep up to the ground.
        double canyonSide = sc < 12 ? sc * 18 : 216 + (sc - 12) * 6;
        // The bottom itself falls gently to its middle, where the river runs: flat across, the river's water spread over
        // all of it, forty blocks of water in a canyon whose river is a few.
        double bottom = Math.max(0, near[0] - ReliefGround.lerp(canyon, 6, 4)) * ReliefGround.lerp(canyon, 0.6, 6.0);
        h = Math.min(h, line + Math.min(bottom, 60) + ReliefGround.lerp(canyon, floorSide, canyonSide));
        // The lake: a bowl under the floor.
        double lake = lake(u, v);
        if (lake < 1) h = Math.min(h, floor - 10 - LAKE_DEPTH * (1 - lake * lake));
        return h;
    }

    /** The floor rises a little away from the river and the lake, so it all drains to them and no hollow is left. */
    private static double floorRise(double u, double v) {
        // (Its own line, not the wandering one: the floor's slope is broad.)
        double d = Math.min(nearRiver(u, v)[0], Math.max(0, (lake(u, v) - 1)) * LAKE_A);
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

    /** The lake: under 1 inside it, its shore at 1; the lake and its arm out past the ring to the south-east. */
    public static double lake(double u, double v) {
        double a = (u - LAKE_U) / LAKE_A, b = (v - LAKE_V) / LAKE_B;
        double main = Math.sqrt(a * a + b * b) * (1 + 0.12 * Math.sin(4 * Math.atan2(b, a) + 1.1));
        double c = (u - ARM_U) / ARM_A, d = (v - ARM_V) / ARM_B;
        return Math.min(main, Math.sqrt(c * c + d * d) * 1.05);
    }

    /**
     * The river's level at a point along it, metres: from just under the lake's outlet down to the canyon's head at
     * the wall, then down the canyon with its two falls, and on down to the country outside.
     */
    private static double riverLevel(double floor, double along, double u, double v) {
        double head = floor - 10;
        double toWall = TO_WALL;
        if (along <= toWall) return head - RIVER_FALL * along / toWall;
        double past = along - toWall;
        // The falls: an upper one a little past the wall, a lower one bigger further on (thirty-three and ninety-four
        // metres in the real canyon).
        double falls = (past > 40 ? 33 : 0) + (past > 160 ? 94 : 0);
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

    /** {distance to the river's line, distance along it from the lake, 1 if in the canyon past the wall else 0}. */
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
        return new double[]{best, along, along > TO_WALL ? 1 : 0};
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
     * the whole swell, no belt, arc, rift or coast under it, and far enough from the named mountains.
     */
    private static Site choose(long seed, GeologyParams p, LandmarkSites.Site[] named) {
        long h = SeedHash.hash(seed, 0, 0x7E11, 0x5703L);
        double start = SeedHash.rand01(h) * Math.PI * 2;
        double turn = SeedHash.rand01(SeedHash.mix(h ^ 0x29L)) * Math.PI * 2;
        double[] f = new double[LargeForm.FIELDS];
        for (double r = FROM; r <= FAR_TO; r += STEP) {
            int ring = Math.max(8, (int) (r / STEP) * 2);
            for (int i = 0; i < ring; i++) {
                double a = start + Math.PI * 2.0 * ((i * 0.6180339887) % 1.0);
                int cx = (int) Math.round(Math.cos(a) * r), cz = (int) Math.round(Math.sin(a) * r);
                if (tooNear(named, cx, cz)) continue;
                if (!quiet(seed, p, cx, cz, f)) continue;
                double[][] s = {new double[LargeForm.FIELDS], new double[ReliefGround.CLASSES]};
                double level = ReliefGround.metres(seed, p, cx, cz, s[0], s[1], false);
                if (level < 120 || level > 1_800) continue;
                GeysersMod.LOGGER.info("Yellowstone stands at {}, {}, turned {} degrees", cx, cz, Math.round(Math.toDegrees(turn)));
                return new Site(cx, cz, turn, level);
            }
            if (r >= TO && r < TO + STEP) GeysersMod.LOGGER.info("No ground for Yellowstone within {} blocks, looking further", (int) TO);
        }
        GeysersMod.LOGGER.warn("No ground found for Yellowstone");
        return null;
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
