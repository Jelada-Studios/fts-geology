// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.volcano.VolcanoPlan.Ctx;
import com.jeladastudios.ftsgeology.worldgen.relief.Relief;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyBiomeSource;
import com.jeladastudios.ftsgeology.worldgen.terrain.SiteWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The large volcanoes as ground the rivers are traced on (CONE_RIVERS). The network that lays the rivers knew nothing of
 * the volcanoes, which are built on the finished country, so a river ran on under a cone and had to be given a valley
 * through it. With the cone in the ground the drainage is worked out on, the water finds the mountain in its way as it
 * finds any other, and goes round its foot.
 *
 * <p>The order is one way only: a volcano's site is chosen from the seed, the plates and the ground, with no river in any
 * of them ({@link GeologyBiomeSource#withoutRivers}); the rivers then ask for the sites. A site never waits for a river,
 * so a thread tracing one may wait for a site, and both come out the same whichever chunk or thread asks first.</p>
 *
 * <p>Two grounds are given. The drainage's own ({@link #barrier}) is a plain dome, higher than the country round it and
 * falling all the way from its middle to a little past the foot: no hollow in it holds a lake, none of its nodes takes a
 * river in, and the rain on it runs out to the rivers round it. The ground the rivers' courses and the lakes' shores are
 * drawn on ({@link #ground}) is the cone's own flank, so a lake the mountain dams ends where the flank comes out of it.
 * The chunks' fill is left as it is: the cone is built on it afterwards, as before.</p>
 *
 * <p>A volcano keeps so far inside its cell that a column's cone can only be its own cell's, and most columns lie too
 * near their cell's edge to have one at all. A volcano on land turns a river, a stratovolcano or a shield with its cone
 * and a fissure with the line of its vents, a strip as long as the fissure in ground left as it is; an island's rivers
 * are the sea's affair.</p>
 */
public final class ConeGround {

    private ConeGround() {}

    /** How far past the cone's foot the drainage keeps off it, blocks: a river's bends swing up to sixty blocks in from its nodes. */
    public static final double ROOM = 90.0;
    /** How steeply the drainage's dome falls to its edge, blocks a block. */
    private static final double DOME = 0.5;
    /** The dome's edge stands so far over the volcano's summit, blocks: over any country round it. */
    private static final double OVER = 32.0;

    /** Either side of a fissure's strike, how far its winding line of vents and their ramparts lie, blocks. */
    private static final double LINE = 28.0;

    /** A cell's cone, or {@link #NONE}. */
    private record Cone(Ctx c, double far) {}

    private static final Cone NONE = new Cone(null, 0.0);

    private static final ConcurrentHashMap<Long, Cone> CONES = new ConcurrentHashMap<>();
    /** Goes up whenever the cones are forgotten, so a thread's last answer is not one of another world. */
    private static volatile int generation;

    /** What a thread asked for last: the network reads the ground column by column. */
    private static final class Last {
        int cx, cz, generation = -1;
        Cone cone;
    }

    private static final ThreadLocal<Last> LAST = ThreadLocal.withInitial(Last::new);

    /** Where the server's own thread has a site worked out for it: there the ground is read in full. */
    private static final ExecutorService SITES = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "FTs Geology cone sites");
        t.setDaemon(true);
        return t;
    });

    /** Forgets the cones: the server is stopping, and the next world may be another. */
    public static void clear() {
        generation++;
        CONES.clear();
        PLANS.clear();
        StripEnds.clear();
    }

    /** Whether this world's rivers go round its large volcanoes. */
    public static boolean on() {
        return WorldgenRevision.has(WorldgenRevision.CONE_RIVERS) && Relief.active();
    }

    /** The cone whose drainage dome covers a column, or null. */
    private static Cone at(double x, double z) {
        if (!on()) return null;
        int size = VolcanoField.cell();
        int cx = (int) Math.floor(x / size), cz = (int) Math.floor(z / size);
        // Off the part of the cell a volcano's middle may stand in by more than its foot can reach: none.
        double keep = VolcanoField.margin() - REACH * GeologyParams.current().horizontal();
        double ix = x - (double) cx * size, iz = z - (double) cz * size;
        if (ix < keep || iz < keep || ix > size - keep || iz > size - keep) return null;
        Last last = LAST.get();
        int now = generation;
        Cone cone;
        if (last.generation == now && last.cx == cx && last.cz == cz) {
            cone = last.cone;
        } else {
            cone = cone(cx, cz);
            // No world to ask: not remembered, or a world started after it would read this answer.
            if (cone == null) return null;
            last.cx = cx;
            last.cz = cz;
            last.cone = cone;
            last.generation = now;
        }
        if (cone == NONE) return null;
        double dx = x - cone.c.x, dz = z - cone.c.z;
        return dx * dx + dz * dz < cone.far * cone.far ? cone : null;
    }

    /** The furthest a large cone's foot and the room round it reach, blocks at a horizontal scale of 1. */
    private static final double REACH = 480.0;

    /** A cell's cone, {@link #NONE} where it has none; null where there is no world to ask, so none can be told. */
    private static Cone cone(int cx, int cz) {
        long key = ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
        Cone known = CONES.get(key);
        if (known != null) return known;
        int begun = generation;
        Cone made = make(cx, cz);
        if (made == null) return null;
        if (generation == begun) {
            Cone other = CONES.putIfAbsent(key, made);
            if (other != null) return other;
        }
        return made;
    }

    private static Cone make(int cx, int cz) {
        if (!GeyserConfig.LARGE_VOLCANOES.get()) return NONE;
        SiteWorld world = world();
        if (world == null) return null;
        VolcanoField.Site site;
        if (world.level() != null && world.level().getServer().isSameThread()) {
            // The server's thread reads the ground bluntly and takes a cell not worked out for an empty one; the rivers
            // laid by it are every chunk's, so it waits for the site instead.
            site = CompletableFuture.supplyAsync(() -> VolcanoField.coneSite(world, cx, cz), SITES).join();
        } else {
            site = VolcanoField.coneSite(world, cx, cz);
        }
        if (site == null || !site.chosen() || site.setting() != VolcanoSetting.LAND || !turns(site.type())) return NONE;
        Ctx c = GeologyBiomeSource.withoutRivers(() -> VolcanoBuilder.fieldCtx(world, site));
        if (c == null || c.isle != null || c.coneHeight <= 0 && !line(c)) return NONE;
        double far = reach(c) + ROOM;
        double most = REACH * GeologyParams.current().horizontal();
        if (far > most) GeysersMod.LOGGER.warn("The cone at {},{} reaches {} blocks, past the {} looked for", c.x, c.z, far, most);
        return new Cone(c, far);
    }

    /** Whether a volcano of this type on land turns the rivers. */
    static boolean turns(VolcanoType type) {
        return type == VolcanoType.STRATOVOLCANO || type == VolcanoType.SHIELD || type == VolcanoType.FISSURE;
    }

    /** Whether a volcano is a line of vents and not a mountain. */
    private static boolean line(Ctx c) {
        return c.type == VolcanoType.FISSURE;
    }

    /** How far from its middle a volcano's foot, or a fissure's line, reaches, blocks. */
    private static double reach(Ctx c) {
        return line(c) ? c.fissureHalf + LINE : VolcanoEdifice.coneReach(c);
    }

    /** How far a column lies from a fissure's strike, taken as far as its line of vents runs, blocks. */
    private static double offLine(Ctx c, double dx, double dz) {
        double along = Math.max(-c.fissureHalf, Math.min(c.fissureHalf, dx * c.strikeX + dz * c.strikeZ));
        return Math.hypot(dx - along * c.strikeX, dz - along * c.strikeZ);
    }

    /**
     * The overworld; where no server runs, the world the start map draws before it is made, or null with neither. The
     * rivers' router is wired while the level is still being made; anything that traces a river then waits here until it
     * is there, and the server's own thread, which makes it, has nothing to ask before that.
     */
    private static SiteWorld world() {
        for (int i = 0; ; i++) {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server == null) return TerrainContext.preview();
            ServerLevel level = server.overworld();
            if (level != null) return SiteWorld.of(level);
            if (i >= 1200 || server.isSameThread()) {
                throw new IllegalStateException("a river was asked for before the overworld was there");
            }
            try {
                Thread.sleep(50L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    /** Whether a column lies on a large volcano's body or in the room round its foot, where no river of the network runs. */
    public static boolean barred(double x, double z) {
        Cone cone = at(x, z);
        return cone != null && inside(cone, x, z) > 0.0;
    }

    /** How near a foot a river's middle line may be bent, blocks: a wide river's half and a bank beside it. */
    private static final double FOOT_ROOM = 35.0;

    /** Whether a column lies on a large volcano's body or right beside its foot: no bend of a river is laid there. */
    public static boolean atFoot(double x, double z) {
        Cone cone = at(x, z);
        return cone != null && inside(cone, x, z) > ROOM - FOOT_ROOM;
    }

    /** How far past the room round a foot a lake turned by the volcano still has its lip held, blocks. */
    private static final double LIP_ROOM = 120.0;

    /** Whether a column lies on a large volcano's body, in the room round its foot, or a little way past it. */
    public static boolean beside(double x, double z) {
        Cone cone = at(x, z);
        return cone != null && inside(cone, x, z) > -LIP_ROOM;
    }

    /**
     * How far a column lies in from the edge of the room round a large volcano's foot, blocks: 0 outside it, {@link
     * #ROOM} at the foot itself, more on the mountain.
     */
    public static double footRoom(double x, double z) {
        Cone cone = at(x, z);
        return cone == null ? 0.0 : Math.max(0.0, inside(cone, x, z));
    }

    /**
     * For the cone survey: how far out a column lies, as a share of the way from a volcano's middle to its lobed foot, or
     * from a fissure's strike to where its vents and ramparts end.
     */
    public static double footShare(ServerLevel level, VolcanoField.Site site, int x, int z) {
        Ctx c = PLANS.computeIfAbsent(site.seed(), k -> VolcanoBuilder.fieldCtx(level, site));
        if (c == null) return Double.MAX_VALUE;
        double dx = x - c.x, dz = z - c.z;
        if (line(c)) return offLine(c, dx, dz) / LINE;
        return Math.sqrt(dx * dx + dz * dz) / Math.max(1.0, VolcanoEdifice.coneRadius(c, Math.atan2(dz, dx)));
    }

    private static final ConcurrentHashMap<Long, Ctx> PLANS = new ConcurrentHashMap<>();

    /** The grid a site's country is read on to see where its water would stand, blocks at a horizontal scale of 1. */
    private static final double FLOOD_STEP = 26.0;
    /** How far past the foot that country is read, as a share of the way from the middle to the foot. */
    private static final double FLOOD_OUT = 0.6;
    /** A hollow of so many of the grid's squares and more is a lake; one smaller is the ground's roughness. */
    private static final int FLOOD_LEAST = 6;
    /** How far under a lake's level the ground at the foot may lie, blocks. */
    private static final double FLOOD_HUNG = 6.0;
    /** The same at a fissure, whose ground is left flat: no flank comes out of the lake to hold it. */
    private static final double FLOOD_HUNG_LINE = 0.75;

    /** How much of a fissure's line may lie under a lake, percent, and how deep before it counts, blocks. */
    private static final int DROWNED_MOST = 4;
    private static final double DROWNED_DEEP = 1.0;

    /**
     * How much of a fissure's line of vents and the room round it would lie under a lake, percent, or 0 for no more than
     * a little: for a site not settled yet. A rift's floor holds long lakes, and a line of vents opened across one came
     * out as a row of broken islets in the water, one opened beside it cut a straight side out of the lake. Asked of the hollows of the broad shape, before any river ({@link Relief#hollowLake}).
     */
    static int drowned(SiteWorld world, VolcanoField.Site site) {
        if (site.type() != VolcanoType.FISSURE) return 0;
        Ctx c = VolcanoBuilder.fieldCtx(world, site);
        if (c == null) return 0;
        int all = 0, under = 0;
        for (double along = -c.fissureHalf - ROOM; along <= c.fissureHalf + ROOM; along += 16.0) {
            for (double side = -LINE - ROOM; side <= LINE + ROOM; side += (LINE + ROOM) / 4.0) {
                int x = (int) Math.floor(c.x + along * c.strikeX - side * c.strikeZ);
                int z = (int) Math.floor(c.z + along * c.strikeZ + side * c.strikeX);
                double level = Relief.hollowLake(x, z);
                all++;
                if (level > com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.straightAt(x, z) + DROWNED_DEEP) under++;
            }
        }
        int share = 100 * under / Math.max(1, all);
        return share > DROWNED_MOST ? share : 0;
    }

    /**
     * How far a lake would stand over the ground at a volcano's foot, blocks, or 0 where none would by more than a few:
     * for a site not settled yet. The rivers keep off a mountain and the room round it, so where its foot lies across a
     * valley the water rises behind it until it finds another way out. That is a lake against the mountain's flank, as
     * volcanoes make them, if the flank stands over it; but where the flank is still low there the lake would hang over
     * dry ground, held by nothing. Such a mountain is moved, as one whose summit falls in water is.
     *
     * <p>The country is read point by point on a coarse grid, and the water let in from the grid's rim over the lowest
     * way, the mountain itself shut. No river is asked for: see the class's note on the order.</p>
     */
    static int hungLake(SiteWorld world, VolcanoField.Site site) {
        Ctx c = VolcanoBuilder.fieldCtx(world, site);
        if (c == null || c.isle != null || c.coneHeight <= 0 && !line(c)) return 0;
        double reach = reach(c);
        Cone cone = new Cone(c, reach + ROOM);
        int step = (int) Math.round(FLOOD_STEP * GeologyParams.current().horizontal());
        int half = (int) Math.ceil((reach * (1.0 + FLOOD_OUT) + ROOM) / step), n = 2 * half + 1;
        double[] ground = new double[n * n], water = new double[n * n];
        boolean[] shut = new boolean[n * n];
        java.util.Arrays.fill(water, Double.MAX_VALUE);
        java.util.PriorityQueue<double[]> open = new java.util.PriorityQueue<>((p, q) -> Double.compare(p[0], q[0]));
        java.util.function.IntConsumer line = i -> {
            for (int j = 0; j < n; j++) {
                int k = i * n + j, x = c.x + (i - half) * step, z = c.z + (j - half) * step;
                double in = inside(cone, x, z);
                shut[k] = in > 0.0;
                // Far under the mountain nothing is asked of the ground.
                if (in > ROOM + 2.0 * step) continue;
                ground[k] = flank(cone, x, z, com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.straightAt(x, z));
            }
        };
        // Thousands of points of a country nobody has been to, and its first chunks wait for the answer. A search for a
        // volcano keeps to its one thread, as its probes do.
        if (VolcanoField.searching()) for (int i = 0; i < n; i++) line.accept(i);
        else new com.jeladastudios.ftsgeology.util.SharedLines<Void>(com.jeladastudios.ftsgeology.util.IdleHands.GROUND, n, line).all(HANDS);
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                int k = i * n + j;
                if (!shut[k] && (i == 0 || j == 0 || i == n - 1 || j == n - 1)) {
                    water[k] = ground[k];
                    open.add(new double[] {ground[k], k});
                }
            }
        }
        while (!open.isEmpty()) {
            double[] top = open.poll();
            int k = (int) top[1], i = k / n, j = k % n;
            if (top[0] > water[k]) continue;
            for (int s = 0; s < 8; s++) {
                int a = i + NEAR[s][0], b = j + NEAR[s][1];
                if (a < 0 || b < 0 || a >= n || b >= n || shut[a * n + b]) continue;
                double w = Math.max(top[0], ground[a * n + b]);
                if (w >= water[a * n + b]) continue;
                water[a * n + b] = w;
                open.add(new double[] {w, a * n + b});
            }
        }
        // On a rift's flat floor a lake is a shallow sheet.
        double worst = 0.0, deep = line(c) ? 1.0 : 2.0;
        boolean[] seen = new boolean[n * n];
        int[] stack = new int[n * n];
        for (int k0 = 0; k0 < n * n; k0++) {
            if (!flooded(k0, shut, ground, water, deep) || seen[k0]) continue;
            int size = 0, left = 0;
            double hung = 0.0;
            stack[left++] = k0;
            seen[k0] = true;
            while (left > 0) {
                int k = stack[--left], i = k / n, j = k % n;
                size++;
                for (int s = 0; s < 8; s++) {
                    int a = i + NEAR[s][0], b = j + NEAR[s][1], m = a * n + b;
                    if (a < 0 || b < 0 || a >= n || b >= n || seen[m]) continue;
                    if (shut[m]) {
                        hung = Math.max(hung, water[k] - ground[m]);
                    } else if (flooded(m, shut, ground, water, deep)) {
                        seen[m] = true;
                        stack[left++] = m;
                    }
                }
            }
            if (size >= FLOOD_LEAST) worst = Math.max(worst, hung);
        }
        return worst > (line(c) ? FLOOD_HUNG_LINE : FLOOD_HUNG) ? (int) Math.ceil(worst) : 0;
    }

    /** The most idle workers called to a volcano's country. */
    private static final int HANDS = 8;

    private static final int[][] NEAR = {{0, 1}, {1, 0}, {0, -1}, {-1, 0}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    private static boolean flooded(int k, boolean[] shut, double[] ground, double[] water, double deep) {
        return !shut[k] && water[k] != Double.MAX_VALUE && water[k] - ground[k] >= deep;
    }

    /** How far in from the edge of the drainage's dome a column lies, blocks; negative outside it. */
    private static double inside(Cone cone, double x, double z) {
        double dx = x - cone.c.x, dz = z - cone.c.z;
        if (line(cone.c)) return LINE + ROOM - offLine(cone.c, dx, dz);
        return VolcanoEdifice.coneRadius(cone.c, Math.atan2(dz, dx)) + ROOM - Math.sqrt(dx * dx + dz * dz);
    }

    /** The drainage's ground at a column whose own is {@code ground}: a large volcano's dome where it stands. */
    public static double barrier(int x, int z, double ground) {
        Cone cone = at(x, z);
        if (cone == null) return ground;
        double in = inside(cone, x, z);
        return in <= 0.0 ? ground : Math.max(ground, cone.c.summitY + OVER + in * DOME);
    }

    /** The ground at a column whose own is {@code ground}, a large volcano's flank on it: smooth, its crater filled. */
    public static double ground(int x, int z, double ground) {
        Cone cone = at(x, z);
        return cone == null ? ground : flank(cone, x, z, ground);
    }

    private static double flank(Cone cone, int x, int z, double ground) {
        Ctx c = cone.c;
        if (line(c)) return ground;
        double dx = x - c.x, dz = z - c.z, dist = Math.sqrt(dx * dx + dz * dz), ang = Math.atan2(dz, dx);
        if (dist >= VolcanoEdifice.coneRadius(c, ang)) return ground;
        double top = dist <= VolcanoEdifice.craterEdge(c, ang) ? c.summitY
                : VolcanoEdifice.coneSmoothY(c, dist, ang, (int) Math.round(ground));
        return Double.isNaN(top) ? ground : Math.max(ground, top);
    }
}
