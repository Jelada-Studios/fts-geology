// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.LongAdder;

/**
 * The relief world's ground asked for on the server's own thread, away from any built tile (round 174).
 *
 * <p>A tile of the ground is worked out once and kept; worked out on the server's thread, its building -- the valley
 * tile with its drainage under it, some sixty milliseconds in all -- held the tick, for seconds where a stretch of
 * country nobody had generated was asked about. And it is asked about from there all the time: another mod's structure
 * locator looking for its structure every tick (the generator's base height), Alex's Mobs looking for a pupfish pond
 * over and over (a noise column), the climate's biome at the middle of a square kilometres out. None of them is a chunk
 * being made; each wants the ground as a blunt field.</p>
 *
 * <p>So on the server's thread, where a column's tile is not built, the ground is read off a light tile of its own:
 * seventeen samples a side, sixteen blocks apart, each the ground's broad shape, texture and any named mountain without
 * the valleys' cut (which only a full tile has), and the climate's continentalness and erosion. Those two are sampled
 * on the same lattice as a full tile's and read between in the same way, so the climate's biome is the one a chunk
 * there will have; only its depth under the ground, from the blunt height, may differ in a valley. A light tile takes
 * a couple of milliseconds and is kept; worked out at each point alone, Alex's Mobs' searches asked for ten million
 * points in ten minutes. Where the full tile is built it is read, as everywhere. While a command runs the ground is
 * worked out in full as before: a player's {@code /locate} or a tool of the mod's wants the true ground.</p>
 *
 * <p>The chunks themselves never come from here: they are made on the world's worker threads, from the full tiles.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class ServerThreadGround {

    private ServerThreadGround() {}

    /** The light tile's samples: a full tile's climate lattice. */
    private static final int STEP = ReliefGround.CSTEP, N = ReliefGround.CN;
    private static final int KEPT = 4096;

    /**
     * How many commands are running on the server's thread now, one inside another (an {@code /execute ... run}): kept
     * by a mixin round {@code Commands.performCommand} (CommandExactGroundMixin), and set back at each tick's start for
     * a command cut short by an error. Only while one runs is the ground worked out in full; it used to be till the end
     * of the tick any command ran in, and a repeating command block then kept the light tiles off for good.
     */
    private static int commandDepth;

    private static final LongAdder BUILT = new LongAdder(), NANOS = new LongAdder();

    /** A light tile: blunt ground, continentalness and erosion every sixteen blocks. */
    private record Light(int tx, int tz, float[] ground, float[] continents, float[] erosion) {}

    /** Only the server's thread reads these. */
    private static final Map<Long, Light> LIGHT = new LinkedHashMap<>(KEPT, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Light> e) {
            return size() > KEPT;
        }
    };
    private static Light last;

    /**
     * Searches that want the true ground under way on the server's thread: a structure looked for (a locator, a map, an
     * eye of ender: its start is tried on the ground's height and biome) or a biome (a compass). Off the light tiles a
     * valley's floor stood under the blunt ground, a cave's biome, and the search found nothing there or the wrong
     * thing.
     */
    private static int exactDepth;

    public static void enterExact() {
        if (isServerThread()) exactDepth++;
    }

    /** A command starts on the server's thread: see {@link #commandDepth}. */
    public static void enterCommand() {
        if (isServerThread()) commandDepth++;
    }

    /** It is done. */
    public static void exitCommand() {
        if (isServerThread() && commandDepth > 0) commandDepth--;
    }

    public static void exitExact() {
        if (isServerThread() && exactDepth > 0) exactDepth--;
    }

    /** The thread that stands in for the server's in the unit tests, which have none. */
    private static volatile Thread standIn;

    public static void standInForTests(Thread thread) {
        standIn = thread;
    }

    private static boolean isServerThread() {
        if (standIn != null) return Thread.currentThread() == standIn;
        MinecraftServer s = ServerLifecycleHooks.getCurrentServer();
        return s != null && s.isSameThread();
    }

    /** {@link #blunt()}, for the systems outside the relief world's own code that must not keep a blunt answer. */
    public static boolean bluntHere() {
        return blunt();
    }

    /**
     * Whether ground read now, anywhere, may come off a light tile: in the relief world, on the server's thread outside
     * a command. An answer built from many columns read so (an ore body, an island's coast) is not kept.
     */
    public static boolean bluntInRelief() {
        if (forced && isServerThread()) return true;
        return Relief.active() && blunt();
    }

    /**
     * Whether this thread draws a map from so far off that a column's landform ({@link Lowland}) is told from the broad
     * shape: every map but one drawn so close that it reads the finished ground anyway ({@link #onMap(boolean,
     * java.util.function.Supplier)}).
     */
    static boolean farMap() {
        if (!mapping) return false;
        double[] p = MAP_POINT.get();
        return p != null && p.length < 6;
    }

    /**
     * Whether this is the server's thread outside a command, in the relief world: where no tile is built for a landform,
     * whether it is a passing question or a search for the true ground.
     */
    static boolean passing() {
        return (forced || forcedSearch || commandDepth == 0) && Relief.active() && isServerThread();
    }

    /** Whether it is a search's question there ({@link #enterExact}), whose answers have a table of their own. */
    public static boolean searching() {
        return (exactDepth > 0 && !forced || forcedSearch) && passing();
    }

    /**
     * How many landforms and heights under them have been told on the server's thread from less than the finished ground's
     * tiles. Only that thread counts it and only that thread asks.
     */
    private static int guesses;

    static void guessed() {
        guesses++;
    }

    /** Where the count of guesses stands, for {@link #sure}: the same all along on any other thread. */
    public static int mark() {
        return passing() ? guesses : 0;
    }

    /**
     * Whether what this thread has worked out since {@link #mark} is what a chunk there will read, so that a table the
     * chunks share may keep it: nothing in it was guessed, and it was not a search's, whose heights are the ground's
     * function and not the tiles', a fraction of a block apart.
     */
    public static boolean sure(int mark) {
        if (farMap()) return false;
        return !passing() || exactDepth == 0 && !forced && !forcedSearch && guesses == mark;
    }

    /**
     * The ground under a landform on the server's thread outside a command, building no tile: off the tile where it is
     * built; else the exact ground for a search, and for a passing question the light tile's.
     */
    static double landHeight(int x, int z) {
        ReliefGround.Tile t = forced || forcedSearch ? null : ReliefGround.builtTile(x, z);
        if (t != null) return t.heightAt(x, z);
        guesses++;
        return forcedSearch || exactDepth > 0 && !forced ? exactGround(x, z) : ground(x, z);
    }

    /** Whether a passing question may not read the ground about a place, no tile being built there. */
    static boolean unbuilt(double x, double z) {
        return !forcedSearch && (forced || exactDepth == 0 && ReliefGround.builtTile((int) Math.floor(x), (int) Math.floor(z)) == null);
    }

    /**
     * Whether a column is read off its light tile now: in the relief world, on the server's thread outside a command,
     * its full tile not built. An answer worked out from such a column is not the one a chunk made there will read, and
     * a table the chunks share must not keep it.
     */
    public static boolean bluntAt(int x, int z) {
        return Relief.active() && atPoint(x, z);
    }

    /**
     * The map of a world not made yet (ReliefPreview) reads the climate's biomes the same way, on threads of its own:
     * its points lie a chunk or more apart, and each would otherwise have a full tile built for it. {@code mapping} is
     * false whenever a world runs, so nobody else pays for the question.
     */
    private static volatile boolean mapping;
    /** The asking thread's last point while it draws a map: x, z, ground, continentalness, erosion; null outside it. */
    private static final ThreadLocal<double[]> MAP_POINT = new ThreadLocal<>();

    static void mapping(boolean on) {
        mapping = on;
    }

    /** Runs {@code ask} with the ground and the climate's fields read at the point, blunt, on this thread. */
    static <T> T onMap(java.util.function.Supplier<T> ask) {
        return onMap(false, ask);
    }

    /** The same; with {@code close} the landforms ({@link Lowland}) are the finished ground's, whose tiles are then built. */
    static <T> T onMap(boolean close, java.util.function.Supplier<T> ask) {
        MAP_POINT.set(new double[close ? 6 : 5]);
        MAP_POINT.get()[0] = MAP_POINT.get()[1] = Double.NaN;
        try {
            return ask.get();
        } finally {
            MAP_POINT.remove();
        }
    }

    /** The map's reading at a point, or null where this thread draws none. */
    private static double[] mapped(int x, int z) {
        double[] p = MAP_POINT.get();
        if (p == null || p[0] == x && p[1] == z) return p;
        double[] v = new double[3];
        ReliefGround.pointAt(x, z, v);
        p[0] = x;
        p[1] = z;
        System.arraycopy(v, 0, p, 2, 3);
        return p;
    }

    /** Whether this is the server's own thread, outside a command and a search for the true ground. */
    static boolean blunt() {
        if (mapping && MAP_POINT.get() != null) return true;
        return commandDepth == 0 && exactDepth == 0 && isServerThread();
    }

    /**
     * Whether a column is to be read off a light tile: on the server's thread, outside a command, its full tile not built.
     */
    static boolean atPoint(int x, int z) {
        // The comparison's switch is the server thread's own: a worker filling a chunk meanwhile read the light tiles too.
        if (forced && isServerThread()) return true;
        if (!blunt()) return false;
        if (mapping) return true;
        // Asked again where the last light tile was read: the full tiles' table is not looked at for every read of a
        // noise column (a full tile built there since is taken up when another tile has been read in between).
        Light t = last;
        if (t != null && t.tx == x >> ReliefGround.SHIFT && t.tz == z >> ReliefGround.SHIFT) return true;
        return ReliefGround.builtTile(x, z) == null;
    }

    /**
     * Whether a column asked for by a search (a structure or a biome looked for, see {@link #enterExact}) on the server's
     * thread is to be worked out at the point: its full tile is not built. Its ground is then the exact function itself
     * (a valley tile under it, some fifteen milliseconds, but not the full tile's four thousand samples on top) and the
     * climate's two fields its light tile's, which are the full tile's to the last digit. Built in full, the tiles a
     * structure locator another mod runs asked for round a player just arrived held one tick five seconds.
     */
    static boolean searchPoint(int x, int z) {
        if (forcedSearch && isServerThread()) return true;
        if (forced || commandDepth > 0 || exactDepth == 0 || !isServerThread()) return false;
        return ReliefGround.builtTile(x, z) == null;
    }

    private static final int EXACT_KEPT = 256;
    private static final long[] EXACT_KEYS = new long[EXACT_KEPT];
    private static final double[] EXACT_GROUND = new double[EXACT_KEPT];
    static {
        java.util.Arrays.fill(EXACT_KEYS, Long.MIN_VALUE);
    }

    /** The exact ground at a column for a search, the last ones kept (a noise column reads its corners all the way up). */
    static double exactGround(int x, int z) {
        long key = ((long) x << 32) ^ (z & 0xFFFFFFFFL);
        int slot = (int) ((key * 0x9E3779B97F4A7C15L) >>> 56);
        if (EXACT_KEYS[slot] == key) return EXACT_GROUND[slot];
        double g = ReliefGround.exactAt(x, z);
        EXACT_KEYS[slot] = key;
        EXACT_GROUND[slot] = g;
        return g;
    }

    /** {@link #atPoint}, for the biome source: its depth is then the router's own (ReliefDensity, off the light tile). */
    public static boolean atPointFor(int x, int z) {
        return atPoint(x, z);
    }

    /** The blunt ground at a column, in blocks, off its light tile. Server thread only. */
    static double ground(int x, int z) {
        if (mapping) return mapped(x, z)[2];
        Light t = light(x, z);
        return bilinear(t.ground, x - (t.tx << ReliefGround.SHIFT), z - (t.tz << ReliefGround.SHIFT));
    }

    static double continents(int x, int z) {
        if (mapping) return mapped(x, z)[3];
        Light t = light(x, z);
        return bilinear(t.continents, x - (t.tx << ReliefGround.SHIFT), z - (t.tz << ReliefGround.SHIFT));
    }

    static double erosion(int x, int z) {
        if (mapping) return mapped(x, z)[4];
        Light t = light(x, z);
        return bilinear(t.erosion, x - (t.tx << ReliefGround.SHIFT), z - (t.tz << ReliefGround.SHIFT));
    }

    private static Light light(int x, int z) {
        int tx = x >> ReliefGround.SHIFT, tz = z >> ReliefGround.SHIFT;
        Light t = last;
        if (t != null && t.tx == tx && t.tz == tz) return t;
        long key = ((long) tx << 32) ^ (tz & 0xFFFFFFFFL);
        t = LIGHT.get(key);
        if (t == null) {
            t = build(tx, tz);
            LIGHT.put(key, t);
        }
        last = t;
        return t;
    }

    private static Light build(int tx, int tz) {
        long t0 = System.nanoTime();
        int x0 = tx << ReliefGround.SHIFT, z0 = tz << ReliefGround.SHIFT;
        float[] g = new float[N * N], c = new float[N * N], e = new float[N * N];
        double[] v = new double[3];
        for (int i = 0; i < N; i++) {
            for (int j = 0; j < N; j++) {
                ReliefGround.pointAt(x0 + i * STEP, z0 + j * STEP, v);
                g[i * N + j] = (float) v[0];
                c[i * N + j] = (float) v[1];
                e[i * N + j] = (float) v[2];
            }
        }
        BUILT.increment();
        NANOS.add(System.nanoTime() - t0);
        return new Light(tx, tz, g, c, e);
    }

    /** As a full tile reads between its samples. */
    private static double bilinear(float[] a, int lx, int lz) {
        int i = Math.min(N - 2, lx / STEP), j = Math.min(N - 2, lz / STEP);
        double fx = (lx - i * STEP) / (double) STEP, fz = (lz - j * STEP) / (double) STEP;
        double a00 = a[i * N + j], a10 = a[(i + 1) * N + j], a01 = a[i * N + j + 1], a11 = a[(i + 1) * N + j + 1];
        return (a00 * (1 - fx) + a10 * fx) * (1 - fz) + (a01 * (1 - fx) + a11 * fx) * fz;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        // A search or a command cut short by an exception never left its scope.
        if (event.phase == TickEvent.Phase.START) {
            exactDepth = 0;
            commandDepth = 0;
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        LIGHT.clear();
        last = null;
        java.util.Arrays.fill(EXACT_KEYS, Long.MIN_VALUE);
    }

    /** Set by {@link #compare} on the server's thread: every column read off its light tile. */
    private static boolean forced, forcedSearch;

    /**
     * For trying it out: columns of a box read off the light tiles and off the full ones, compared -- the ground, the
     * climate's two fields, and the biome at the ground (the full tile's) as each has it.
     */
    public static String compare(net.minecraft.server.level.ServerLevel level, int cx, int cz, int half, int step) {
        var source = level.getChunkSource().getGenerator().getBiomeSource();
        var sampler = level.getChunkSource().randomState().sampler();
        int n = 0, sameBiome = 0, sameSurface = 0, sameSearch = 0;
        java.util.List<Double> searchTop = new java.util.ArrayList<>();
        java.util.List<Double> dg = new java.util.ArrayList<>(), dc = new java.util.ArrayList<>(), de = new java.util.ArrayList<>();
        Map<String, Integer> moves = new java.util.TreeMap<>();
        for (int x = cx - half; x <= cx + half; x += step) {
            for (int z = cz - half; z <= cz + half; z += step) {
                double full = ReliefGround.groundAt(x, z);
                ReliefGround.Tile t = ReliefGround.tileAt(x, z);
                double fc = t.continentsAt(x, z), fe = t.erosionAt(x, z);
                int qy = net.minecraft.core.QuartPos.fromBlock((int) Math.floor(Math.max(full, ReliefGround.SEA)) + 1);
                int qx = net.minecraft.core.QuartPos.fromBlock(x), qz = net.minecraft.core.QuartPos.fromBlock(z);
                var bFull = source.getNoiseBiome(qx, qy, qz, sampler);
                int fullTop = ReliefChunkGenerator.top(x, z);
                forced = true;
                double light, lc, le;
                net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> bLight, bLightOwn;
                try {
                    light = ground(x, z);
                    lc = continents(x, z);
                    le = erosion(x, z);
                    bLight = source.getNoiseBiome(qx, qy, qz, sampler);
                    int qyOwn = net.minecraft.core.QuartPos.fromBlock((int) Math.floor(Math.max(light, ReliefGround.SEA)) + 1);
                    bLightOwn = source.getNoiseBiome(qx, qyOwn, qz, sampler);
                } finally {
                    forced = false;
                }
                n++;
                dg.add(Math.abs(light - full));
                dc.add(Math.abs(lc - fc));
                de.add(Math.abs(le - fe));
                if (bLight.equals(bFull)) sameBiome++;
                else moves.merge(name(bFull) + ">" + name(bLight), 1, Integer::sum);
                if (bLightOwn.equals(bFull)) sameSurface++;
                forcedSearch = true;
                try {
                    if (source.getNoiseBiome(qx, qy, qz, sampler).equals(bFull)) sameSearch++;
                    searchTop.add((double) Math.abs(ReliefChunkGenerator.top(x, z) - fullTop));
                } finally {
                    forcedSearch = false;
                }
            }
        }
        return String.format(java.util.Locale.ROOT,
                "light vs full tiles: %d columns; ground diff median %.1f p90 %.1f max %.1f blocks; continents diff p90 %.4f max %.4f; erosion diff p90 %.4f max %.4f; "
                        + "biome at the true ground same %.1f%%, at the light ground's own surface %.1f%%; a search's biome same %.1f%%, its top diff p90 %.1f max %.1f; moves %s",
                n, pct(dg, 0.5), pct(dg, 0.9), pct(dg, 1.0), pct(dc, 0.9), pct(dc, 1.0), pct(de, 0.9), pct(de, 1.0),
                100.0 * sameBiome / Math.max(1, n), 100.0 * sameSurface / Math.max(1, n), 100.0 * sameSearch / Math.max(1, n),
                pct(searchTop, 0.9), pct(searchTop, 1.0), top(moves, 8));
    }

    private static String name(net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> b) {
        return b.unwrapKey().map(k -> k.location().getPath()).orElse("?");
    }

    private static double pct(java.util.List<Double> v, double q) {
        if (v.isEmpty()) return 0;
        java.util.List<Double> s = new java.util.ArrayList<>(v);
        java.util.Collections.sort(s);
        return s.get(Math.min(s.size() - 1, (int) (q * s.size())));
    }

    private static String top(Map<String, Integer> m, int k) {
        StringBuilder sb = new StringBuilder();
        m.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(k)
                .forEach(e -> sb.append(e.getKey()).append(' ').append(e.getValue()).append(", "));
        return sb.toString();
    }

    public static String summary() {
        long n = BUILT.sum();
        return String.format(java.util.Locale.ROOT, "server-thread light tiles: %d built (%.2f ms each), %d kept", n,
                n == 0 ? 0.0 : NANOS.sum() / 1e6 / n, LIGHT.size());
    }
}
