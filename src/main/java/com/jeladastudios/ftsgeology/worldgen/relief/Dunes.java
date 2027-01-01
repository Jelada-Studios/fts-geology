// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.util.ColumnCache;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.SpringClaims;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;

import java.util.List;

/**
 * The relief world's sand seas (DESERT_DUNES): how high a dune stands over the ground of a desert column.
 *
 * <p>Only part of a desert is sand sea; the Sahara's is about a ninth, here a half, and dunes stand on a good quarter of it. Where the sand is, its shape goes by
 * the wind and by how much sand there is. Little sand under one steady wind walks as single crescents, their horns
 * pointing downwind (barchans); much sand joins into long crests across the wind (transverse dunes), a long gentle back
 * to the wind and a slip face behind the crest, half a block down a block, so it comes down in the half steps of the
 * slopes (SurfaceSlabs) and not in whole blocks; and where the wind blows from two sides in
 * turn, the sand is strung out in ridges along it (seifs), hundreds of blocks long, that bend a little and now and then
 * join as a tuning fork does. The wind is the world's prevailing one, the one the storms and a volcano's ash go by
 * (RainClimate#prevailing). A block is ten metres: the seifs stand at the true scale of the Kalahari's and the Simpson's,
 * the crescents and the crests some five times theirs, which would else be half a block high. Every foot runs out onto
 * the flat without an edge, a broad apron of sand, and every crest is rounded over: loose sand holds neither.</p>
 *
 * <p>A dune is laid over the finished ground and only over it: the ground itself ({@link ReliefGround}), what the rivers
 * are traced on and what the climate reads its height from, knows nothing of any dune, so no river moves and no biome
 * does. The desert is asked of the biomes themselves, so a world's own temperature and biome size (ReliefClimate) move the
 * sand seas with the deserts. Everything here is a function of the place and the seed, with no block and no chunk read: a
 * column answers the same whoever asks first. What holds a dune off (the desert's edge, water, a steep hill, a salt
 * pan, a volcano, a rift, a hot spring, a village or a temple, which stand in the flats between the dunes) is read at nodes {@value #NODE} blocks apart and between them by a spline, so a sand sea thins out
 * to its edges, its crests lower and then single crescents, and ends nowhere in a step.</p>
 */
public final class Dunes {

    private Dunes() {}

    /** Whether a place's ground is desert sand, by its biome. */
    public interface Desert {
        boolean at(int x, int z, double ground);
    }

    /** The running world's deserts; null before a world is open, and there are no dunes then. */
    private static volatile Desert desert;

    /** Whether a structure of a set stands in the chunk its grid gives a cell. */
    public interface Stands {
        boolean in(int chunkX, int chunkZ);
    }

    /**
     * Something built that wants flat ground: the grid its set is strewn on, which is the seed's alone, and how far from
     * its middle there is no sand yet and all of it, in blocks.
     */
    public record Built(RandomSpreadStructurePlacement grid, Stands stands, double none, double full) {}

    /** What the running world's deserts are built with. */
    private static volatile Built[] built = {};

    /** As a server opens: where its deserts are, and what is built in them. */
    public static void open(Desert where, List<Built> with) {
        clear();
        built = with.toArray(new Built[0]);
        desert = where;
    }

    static void close() {
        desert = null;
        built = new Built[0];
        clear();
    }

    static void clear() {
        SAND.clear();
        ROUND.clear();
        GROUND.clear();
        OFF.clear();
        KIND.clear();
    }

    /** Whether the running world has them: the relief world made since. */
    public static boolean on() {
        return Relief.active() && WorldgenRevision.has(WorldgenRevision.DESERT_DUNES);
    }

    // === Where the sand lies ================================================

    /** Blocks between the nodes the sand's limits are read at. */
    static final int NODE = 16;
    /** How many nodes round one its share of desert is taken over, and how many round it are looked over for water. */
    private static final int ROUND_DESERT = 2, ROUND_WATER = 8;
    /** How far from water, in blocks, a node has no sand yet and has all of it, where the sand comes nearest to it. */
    static final double WATER_NONE = 20.0, WATER_FULL = 64.0;
    /** The same for a column itself: no dune ever stands nearer. */
    static final double SHORE_NONE = 14.0, SHORE_FULL = 46.0;
    /** The ground's own slope from which the sand thins and at which there is none: it is blown off a steeper hill. */
    static final double SLOPE_FROM = 0.10, SLOPE_NONE = 0.22;
    /** How dry the country has to be for its biome to be asked at all (Relief#aridityShown). */
    private static final double DRY = 0.2;

    private static final ColumnCache<Float> SAND = new ColumnCache<>(14), GROUND = new ColumnCache<>(14), OFF = new ColumnCache<>(14);
    private static final ColumnCache<float[]> ROUND = new ColumnCache<>(14);
    private static final ColumnCache<Byte> KIND = new ColumnCache<>(14);
    private static final float[] NONE = new float[0];
    private static final ThreadLocal<double[]> FIELDS = ThreadLocal.withInitial(() -> new double[LargeForm.FIELDS]);

    /** The dune at a column whose finished ground (its river cut in) stands at {@code ground}, in blocks over it; 0 where none. */
    public static double over(int x, int z, double ground) {
        if (desert == null || !on() || unknown(x, z)) return 0.0;
        double limit = limit(x, z);
        if (limit <= 0.0) return 0.0;
        long seed = Relief.seed();
        double sand = supply(seed, x, z) * limit;
        if (sand <= LEAST) return 0.0;
        // Water itself, to the block, over the nodes' blunt reading of it.
        double low = ReliefGround.smooth((ground - ReliefGround.SEA - 0.5) / 3.0);
        if (low <= 0.0) return 0.0;
        if (RiverNetwork.ready()) {
            RiverNetwork.At a = RiverNetwork.at(x, z);
            if (a.distance() != Double.MAX_VALUE) {
                low *= ReliefGround.smooth((a.distance() - a.halfWidth() - SHORE_NONE) / (SHORE_FULL - SHORE_NONE));
                if (low <= 0.0) return 0.0;
            }
        }
        return low * height(seed, x, z, sand);
    }

    /**
     * Whether the dunes cannot be told here yet: on the server's own thread, which never waits for a river to be traced
     * (another mod's or the game's own search for a structure), while a square of the network round the place is not
     * worked out. Such a square reads as dry land; the distances to water kept from it would have raised dunes along a
     * river's bank for every chunk made there later. There is no dune then, and nothing asked is kept.
     */
    public static boolean unknown(int x, int z) {
        // Nor on a thread that reads the ground with no rivers in it (a large volcano's site, ConeGround).
        return on() && (RiverNetwork.hidden() || RiverNetwork.serverThread() && !RiverNetwork.squaresReady(x, z));
    }

    /** Whether any dune stands over a round of ground: what a sinkhole there would be buried under. */
    public static boolean anyNear(double x, double z, double radius) {
        if (desert == null || !on()) return false;
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                int px = (int) Math.floor(x + i * radius), pz = (int) Math.floor(z + j * radius);
                if (over(px, pz, 1000.0) > 0.5) return true;
            }
        }
        return false;
    }

    /** How much of a sand sea's sand a column may take, 0 to 1, by what lies round it: a spline over the nine nodes about it. */
    static double limit(int x, int z) {
        double gx = x / (double) NODE, gz = z / (double) NODE;
        int i = (int) Math.floor(gx + 0.5), j = (int) Math.floor(gz + 0.5);
        long key = ColumnCache.key(i, j);
        float[] n = ROUND.get(key);
        if (n == null) {
            n = new float[9];
            boolean any = false;
            for (int k = 0; k < 9; k++) any |= (n[k] = node(i + k / 3 - 1, j + k % 3 - 1)) > 0.0F;
            if (!any) n = NONE;
            ROUND.put(key, n);
        }
        if (n.length == 0) return 0.0;
        double u = gx - i, v = gz - j, s = 0.0;
        for (int k = 0; k < 9; k++) s += spline(k / 3 - 1, u) * spline(k % 3 - 1, v) * n[k];
        return s;
    }

    /** The weight of the node {@code k} (-1, 0 or 1) from the nearest one, for a place {@code t} (-0.5 to 0.5) past that. */
    private static double spline(int k, double t) {
        return k == 0 ? 0.75 - t * t : 0.5 * (0.5 + k * t) * (0.5 + k * t);
    }

    /** One node's share of sand. */
    private static float node(int i, int j) {
        long key = ColumnCache.key(i, j);
        Float known = SAND.get(key);
        if (known != null) return known;
        float s = (float) share(i, j);
        SAND.put(key, s);
        return s;
    }

    private static double share(int i, int j) {
        if (kind(i, j) != 1) return 0.0;
        // The desert's own edge: no sand unless every node beside this one is desert too, so that the spline carries none
        // out of it, and all of it where there is desert all round.
        int n = 0, of = 0;
        for (int a = -ROUND_DESERT; a <= ROUND_DESERT; a++) {
            for (int b = -ROUND_DESERT; b <= ROUND_DESERT; b++) {
                if (a * a + b * b > ROUND_DESERT * ROUND_DESERT + 1) continue;
                of++;
                int k = kind(i + a, j + b);
                // The same for a salt pan, a volcano or a rift beside it.
                if (k != 1 && a * a + b * b <= 2) return 0.0;
                if (k == 1) n++;
            }
        }
        double s = ReliefGround.smooth((n / (double) of - 0.7) / 0.3);
        if (s <= 0.0) return 0.0;
        double h = ground(i, j);
        double dx = ground(i + 1, j) - ground(i - 1, j), dz = ground(i, j + 1) - ground(i, j - 1);
        double steep = Math.sqrt(dx * dx + dz * dz) / (2 * NODE);
        for (int k = 0; k < 4; k++) {
            steep = Math.max(steep, 0.8 * Math.abs(ground(i + (k == 0 ? 1 : k == 1 ? -1 : 0), j + (k == 2 ? 1 : k == 3 ? -1 : 0)) - h) / NODE);
        }
        s *= 1.0 - ReliefGround.smooth((steep - SLOPE_FROM) / (SLOPE_NONE - SLOPE_FROM));
        if (s <= 0.0) return 0.0;
        s *= clearing(i * NODE, j * NODE);
        if (s <= 0.0) return 0.0;
        // How far off the water its sand begins wanders along a river: kept to one distance, a sand sea's edge followed
        // every bend of the bank as if it had been cut out along it.
        double wider = ReliefGround.smooth(0.5 + 0.8 * Simplex.noise(Relief.seed() ^ 0x3A7EL, i * NODE, j * NODE, 310));
        double none = WATER_NONE + 25.0 * wider, full = WATER_FULL + 60.0 * wider;
        double water = 1e9;
        for (int a = -ROUND_WATER; a <= ROUND_WATER; a++) {
            for (int b = -ROUND_WATER; b <= ROUND_WATER; b++) {
                double away = NODE * Math.sqrt(a * a + b * b);
                if (away < Math.min(water, full)) water = Math.min(water, away + off(i + a, j + b));
            }
        }
        return s * ReliefGround.smooth((water - none) / (full - none));
    }

    /** The least cells between two of a grid's, in chunks, for its buildings to clear the sand: strewn closer, they would clear it all. */
    public static final int SPARSE = 16;

    /** Blocks from a hot spring's middle within which there is no sand yet, its terraces and its twin pool taking that much, and past which there is all of it. */
    private static final double SPRING_NONE = 28.0, SPRING_FULL = 56.0;

    /**
     * How much of the sand is left round what is built and round the hot springs, 0 to 1. Both stand where the seed says:
     * a village or a temple in the chunk its set's grid gives (the relief world's fill does not bank ground up under a
     * house as the game's own does, so on a slip face one hung over its foot), a spring in the chunk whose roll
     * comes under what the plates give it. Neither chunk is read, nor needs to have been made.
     */
    private static double clearing(int x, int z) {
        double s = 1.0;
        long seed = Relief.seed();
        // Never a ring drawn with compasses.
        double wander = 1.0 + 0.14 * Simplex.noise(seed ^ 0x7E1DL, x, z, 90);
        for (Built b : built) {
            int cell = b.grid().spacing();
            for (int i = -1; i <= 1; i++) {
                for (int j = -1; j <= 1; j++) {
                    ChunkPos c = b.grid().getPotentialStructureChunk(seed, (x >> 4) + i * cell, (z >> 4) + j * cell);
                    double away = Math.hypot(x - c.getMiddleBlockX(), z - c.getMiddleBlockZ()) * wander;
                    if (away >= b.full() || !b.stands().in(c.x, c.z)) continue;
                    s *= ReliefGround.smooth((away - b.none()) / (b.full() - b.none()));
                    if (s <= 0.0) return 0.0;
                }
            }
        }
        int round = (int) Math.ceil(SPRING_FULL / 0.86 / 16.0) + 1;
        for (int i = -round; i <= round; i++) {
            for (int j = -round; j <= round; j++) {
                int cx = (x >> 4) + i, cz = (z >> 4) + j;
                double roll = SpringClaims.roll(seed, cx, cz);
                if (roll >= SPRINGS) continue;
                int[] at = SpringClaims.site(seed, cx, cz);
                double away = Math.hypot(x - at[0], z - at[1]) * wander;
                if (away >= SPRING_FULL || roll >= SPRINGS * springFit(cx * 16 + 8, cz * 16 + 8)) continue;
                s *= ReliefGround.smooth((away - SPRING_NONE) / (SPRING_FULL - SPRING_NONE));
                if (s <= 0.0) return 0.0;
            }
        }
        return s;
    }

    /**
     * The chance of a hot spring in a chunk where the plates give it all they can: the setting's own default and the
     * spacing's share (SurfaceFeatures#spacedSpring). A constant, so that a changed setting moves no dune.
     */
    private static final double SPRINGS = 0.04 * 1.5;

    /**
     * How much of that the plates give a place in a desert, as GeothermalSuitability has it: warm springs along a fault and
     * a few in a plate's middle. The hot ground of an arc, a plume and a rift has no sand at all ({@link #held}).
     */
    private static double springFit(int x, int z) {
        PlateSample p = TerrainFields.sampleAt(Relief.seed(), Relief.params(), x, z);
        FaultType f = p.faultType();
        double s = f == FaultType.TRANSFORM ? 0.55 * p.stress() : f == FaultType.CONVERGENT_COLLISION ? 0.65 * p.stress()
                : f == FaultType.CONVERGENT_SUBDUCTION ? 0.30 * p.stress() : 0.0;
        return Math.max(0.05, s);
    }

    /** What a node's ground is: 1 a desert's sand, 2 ground that keeps the sand off (a salt pan, a volcano, a rift, Yellowstone), 0 the rest. */
    private static int kind(int i, int j) {
        long key = ColumnCache.key(i, j);
        Byte known = KIND.get(key);
        if (known != null) return known;
        int x = i * NODE, z = j * NODE;
        Desert where = desert;
        int k = 0;
        if (where != null && Relief.aridityShown(x, z) >= DRY) {
            // The answer is kept for the chunks: never one the server's thread read off the blunt ground (ServerThreadGround).
            ServerThreadGround.enterExact();
            try {
                if (where.at(x, z, ground(i, j))) k = held(x, z) ? 2 : 1;
            } finally {
                ServerThreadGround.exitExact();
            }
        }
        KIND.put(key, (byte) k);
        return k;
    }

    private static boolean held(int x, int z) {
        if (!Double.isNaN(ReliefBasins.playaAt(x, z))) return true;
        double[] y = ReliefYellowstone.enabled() ? ReliefYellowstone.local(x, z) : null;
        if (y != null && y[2] < 1.8) return true;
        double[] f = FIELDS.get();
        LargeForm.sample(Relief.seed(), Relief.params(), x, z, f);
        return Math.max(f[LargeForm.ARC], Math.max(f[LargeForm.PLUME], f[LargeForm.GRABEN])) > 0.12;
    }

    /** The ground at a node, with its valleys, in blocks. */
    private static double ground(int i, int j) {
        long key = ColumnCache.key(i, j);
        Float known = GROUND.get(key);
        if (known != null) return known;
        float h = (float) ReliefGround.exactAt(i * NODE, j * NODE);
        GROUND.put(key, h);
        return h;
    }

    /** How far a node is from the water of a river or a lake that is near it, blocks; 0 in water, the sea's too; far off else. */
    private static double off(int i, int j) {
        long key = ColumnCache.key(i, j);
        Float known = OFF.get(key);
        if (known != null) return known;
        int x = i * NODE, z = j * NODE;
        double d = 1e6;
        if (RiverNetwork.ready()) {
            RiverNetwork.At a = RiverNetwork.at(x, z);
            if (a.distance() != Double.MAX_VALUE) d = Math.max(0.0, a.distance() - a.halfWidth());
        }
        if (d > 0.0 && ReliefGround.coarseAt(x, z) < ReliefGround.SEA) d = 0.0;
        OFF.put(key, (float) d);
        return d;
    }

    // === The dunes themselves ===============================================

    /** Under this much sand there is no dune. */
    static final double LEAST = 0.03;
    /**
     * The slope of a slip face, blocks down a block: a little under dry sand's angle of rest, so that every column of it
     * lies half a block under the last, one of the slopes' half steps.
     */
    static final double SLIP = 0.5;
    /** The highest a dune stands, blocks. */
    static final double HIGHEST = 9.0;
    /** How far a sand sea reaches, blocks, and where in its noise it begins and is whole. */
    private static final double SEA_SCALE = 2600.0, SEA_FROM = -0.62, SEA_WHOLE = -0.38;
    /** Over how many blocks one kind of dune gives way to another. */
    private static final double KIND_SCALE = 4200.0;

    /** How much loose sand lies in the country round a place, 0 to 1: a sand sea's body, before the ground's own limits. */
    static double supply(long seed, int x, int z) {
        return ReliefGround.smooth((Simplex.fbm(seed ^ 0xE46L, x, z, SEA_SCALE, 3, 0.5) - SEA_FROM) / (SEA_WHOLE - SEA_FROM));
    }

    /** The way the wind blows, as RainClimate#prevailing has it. */
    static double wind(long seed) {
        return SeedHash.rand01(SeedHash.hash(seed, 0, 0, 0x5EE1L)) * Math.PI * 2;
    }

    /** The dune at a place with this much sand, in blocks: a plain function of the place, the seed and the sand. */
    static double height(long seed, int x, int z, double sand) {
        if (sand <= LEAST) return 0.0;
        double a = wind(seed), c = Math.cos(a), n = Math.sin(a);
        // The wind bends a little from place to place, and the dunes with it.
        double wx = x + 170 * Simplex.noise(seed ^ 0xA13L, x, z, 1700) + 22 * Simplex.noise(seed ^ 0xA11L, x, z, 330);
        double wz = z + 170 * Simplex.noise(seed ^ 0xA14L, x, z, 1700) + 22 * Simplex.noise(seed ^ 0xA12L, x, z, 330);
        double u = wx * c + wz * n, v = -wx * n + wz * c;
        double two = Simplex.fbm(seed ^ 0x3E61L, x, z, KIND_SCALE, 2, 0.4);
        // Between the kinds both are low: a stretch of nearly flat sand, and never one laid over the other.
        double along = ReliefGround.smooth((two - 0.13) / 0.06), across = 1.0 - ReliefGround.smooth((two - 0.07) / 0.06);
        double h = 0.0;
        if (across > 0.0) {
            // How much sand it takes to join the crescents into crests: in some country it never does.
            double join = 0.32 + 0.9 * ReliefGround.smooth((Simplex.noise(seed ^ 0x3E62L, x, z, 1500) - 0.12) / 0.3);
            double full = ReliefGround.smooth((sand - join) / 0.22);
            double single = full < 1.0 ? (1.0 - ReliefGround.smooth((sand - join - 0.12) / 0.2)) * barchans(seed, u, v, sand) : 0.0;
            double joined = full > 0.0 ? full * transverse(seed, u, v, sand) : 0.0;
            h = across * Math.max(single, joined);
        } else if (along > 0.0) {
            h = along * seifs(seed, u, v, sand);
        }
        if (h <= 0.0) return 0.0;
        // No dune's back is a plane: hollows and swells of a fraction of a block, so its steps are no ruled lines.
        h += 0.3 * ReliefGround.smooth(h / 3.0) * Simplex.fbm(seed ^ 0x51BL, x, z, 34, 2, 0.4);
        return Math.min(HIGHEST, Math.max(0.0, h));
    }

    /** Blocks from crest to crest across the wind, on the whole. */
    private static final double CROSS = 88.0;

    /**
     * Where a place is in the crests' run, in crests, into {@code out}; and how clear the run is there, 0 to 1. The run is
     * even but for a slow noise with a turn in it: round each point where both its halves are nought the count of the
     * crests differs by one from side to side, so one crest ends there or two join, as real ones do. The sand is low
     * at such a point.
     */
    private static void run(long seed, double p, double q, double from, double turn, double[] out) {
        double a = Simplex.noise(seed ^ 0x71L, p, q, turn) + from, b = Simplex.noise(seed ^ 0x72L, p, q, turn);
        out[0] = Math.atan2(b, a) / (2 * Math.PI);
        out[1] = ReliefGround.smooth(Math.sqrt(a * a + b * b) / 0.5);
    }

    private static double crossRun(long seed, double u, double v, double[] out) {
        run(seed ^ 0xC405L, u, v, 0.5, 300, out);
        // The crest winds a few blocks to and fro on its way.
        return u / CROSS + out[0] + 0.09 * Simplex.noise(seed ^ 0x75L, u, v, 95);
    }

    /** The turn between two places a step apart: the nearer way round. */
    private static double step(double to, double from) {
        double d = to - from;
        return d - Math.rint(d);
    }

    /** Over how many blocks the run's own pace is read, for the width of a slip face. */
    private static final double LOOK = 8.0;

    private static final ThreadLocal<double[]> RUN = ThreadLocal.withInitial(() -> new double[2]);

    /** Over how many blocks a crest bends over into its slip face, and the share of its height that lies in the apron at the face's foot. */
    private static final double BRINK = 5.0, APRON = 0.4;

    /** How steep a slip face so high is at its steepest: a low one never gets to the angle of rest. */
    private static double face(double high) {
        return SLIP * Math.min(1.0, high / 3.0);
    }

    /** How far the lee side of a crest so high reaches behind it, blocks, its apron with it. */
    static double leeLength(double high) {
        return BRINK / 2 + (1.0 + 2.0 * APRON) * Math.max(high, 1e-6) / face(Math.max(high, 1e-6));
    }

    /**
     * The lee side of a crest {@code high} blocks high, {@code b} blocks behind it: bent over from the crest into the slip
     * face, down that in a plane, and out from its foot in an apron that flattens to nothing.
     */
    static double lee(double high, double b) {
        if (high <= 0.0) return 0.0;
        if (b <= 0.0) return high;
        double s = face(high);
        if (b < BRINK) return high - s * b * b / (2 * BRINK);
        double h = high - s * (b - BRINK / 2), foot = APRON * high;
        if (h >= foot) return h;
        double x = 1.0 - (foot - h) / (3.0 * foot);
        return x <= 0.0 ? 0.0 : foot * x * x * x;
    }

    /** Crests across the wind: a back of some eight degrees to it and a slip face behind, the crests winding, joining and ending. */
    static double transverse(long seed, double u, double v, double sand) {
        double[] s = RUN.get();
        double pu = crossRun(seed, u + LOOK, v, s), pv = crossRun(seed, u, v + LOOK, s), p = crossRun(seed, u, v, s), clear = s[1];
        double rate = step(pu, p) / LOOK, side = step(pv, p) / LOOK, steep = Math.sqrt(rate * rate + side * side);
        // Where the run nearly turns back on itself there is no crest to speak of.
        clear *= ReliefGround.smooth((rate * CROSS - 0.2) / 0.4);
        if (clear <= 0.0) return 0.0;
        double high = 6.8 * (0.45 + 0.55 * sand) * (0.62 + 0.55 * ReliefGround.smooth(0.5 + 0.8 * Simplex.noise(seed ^ 0x76L, u, v, 120))) * clear;
        // Where the crests stand close, no higher than leaves the back over half the way from one to the next.
        high = Math.min(high, (0.45 / steep - BRINK / 2) * SLIP / (1.0 + 2.0 * APRON));
        if (high <= 0.0) return 0.0;
        double length = leeLength(high), slip = Math.min(0.45, length * steep), up = 1.0 - slip;
        p -= Math.floor(p);
        if (p > up) {
            double f = (p - up) / slip;
            return lee(high, f * length) + slid(seed, u, v, high, f);
        }
        return high * ReliefGround.smooth(p / up);
    }

    /**
     * What the sand sliding down a steep face leaves on it, blocks: tongues and hollows of half a block, none at the crest
     * and none at the foot ({@code f} 0 to 1 down the face), and coming in from neither with an edge. A face kept to one
     * plane came out in steps as straight and as even as a staircase, a hundred blocks long.
     */
    private static double slid(long seed, double u, double v, double high, double f) {
        if (f <= 0.0 || f >= 1.0) return 0.0;
        double in = 4.0 * f * (1.0 - f);
        return 0.6 * in * in * Math.min(1.0, high / 4.0) * Simplex.fbm(seed ^ 0x511DL, u, v, 17, 2, 0.4);
    }

    /** Blocks a side of the squares the single crescents stand in, one at most in each. */
    private static final double CRESCENT = 96.0;

    /** Single crescents, horns down the wind; the more sand, the more of them. */
    static double barchans(long seed, double u, double v, double sand) {
        double best = 0.0;
        int i0 = (int) Math.floor(u / CRESCENT), j0 = (int) Math.floor(v / CRESCENT);
        for (int i = i0 - 1; i <= i0 + 1; i++) {
            for (int j = j0 - 1; j <= j0 + 1; j++) {
                long h = SeedHash.hash(seed, i, j, 0xBA6CL);
                // A square's crescent grows in with the sand; never there or not from one column to the next.
                double there = ReliefGround.smooth((0.8 + 0.7 * sand - part(h, 1)) / 0.15);
                if (there <= 0.0) continue;
                double high = 2.6 + 2.8 * part(h, 2), half = 7.0 * high + 6, back = 9.0 * high;
                double du = u - (i + 0.2 + 0.6 * part(h, 3)) * CRESCENT, dv = v - (j + 0.2 + 0.6 * part(h, 4)) * CRESCENT;
                // One horn a little longer than the other, as a wind not quite steady leaves them.
                double lean = (part(h, 6) - 0.5) * 0.5, n = dv / (half * (1.0 + lean * Math.signum(dv)));
                if (Math.abs(n) >= 1.0) continue;
                // Its height runs out to the horns without an edge at the side.
                double in = 1.0 - n * n, brink = 0.7 * half * n * n, top = there * high * in * in, b = du - brink;
                double q = Math.max(0.0, 1.0 + b / (back * (0.55 + 0.45 * (1.0 - Math.abs(n))) + brink * 0.6));
                double e = b > 0.0 ? lee(top, b) + slid(seed, u, v, top, b / leeLength(top)) : top * ReliefGround.smooth(q);
                best = Math.max(best, e);
            }
        }
        return best * ReliefGround.smooth((sand - LEAST) / 0.12);
    }

    private static double part(long hash, int k) {
        return SeedHash.rand01(SeedHash.mix(hash ^ k));
    }

    /** Blocks from ridge to ridge along the wind, on the whole; and how much longer than wide everything about them is. */
    private static final double RIDGES = 118.0, LONG = 5.0;

    /** How steep a seif's side is at its steepest, on the whole, and how much steeper the one than the other: ten to fifteen degrees. */
    static final double SIDE = 0.222, SIDE_SWAY = 0.046;

    private static double alongRun(long seed, double u, double v, double[] out) {
        run(seed ^ 0x5E1FL, u / LONG, v, 0.5, 420, out);
        return v / RIDGES + out[0] + 0.13 * Simplex.noise(seed ^ 0x55L, u, 0.3 * v, 280);
    }

    /**
     * Ridges along the wind: hundreds of blocks without a break, a little bent, broad and rounded, one side a little
     * steeper than the other and now the one, now the other, flat sand between them, and here and there two joined in a
     * fork.
     */
    static double seifs(long seed, double u, double v, double sand) {
        double[] s = RUN.get();
        double pu = alongRun(seed, u + LOOK, v, s), pv = alongRun(seed, u, v + LOOK, s), p = alongRun(seed, u, v, s), clear = s[1];
        double steep = Math.hypot(step(pu, p), step(pv, p)) / LOOK;
        double k = Math.floor(p), off = (p - k - 0.5) / Math.max(steep, 0.3 / RIDGES);
        // The crest rises and sinks along a ridge, and seldom goes.
        double high = 8.0 * (0.5 + 0.5 * sand) * clear * (0.80 + 0.30 * Simplex.noise(seed ^ 0x53L, u, 0.4 * v, 190));
        // No higher than leaves both its sides room to run out before the next ridge's.
        high = Math.min(high, 0.5 / Math.max(steep, 0.3 / RIDGES) * (SIDE - SIDE_SWAY) / 1.5);
        high *= ReliefGround.smooth((sand - LEAST) / 0.25);
        if (high <= 0.0) return 0.0;
        double sway = Simplex.noise(seed ^ 0x54L, u, 0.25 * v, 150);
        double lean = SIDE + SIDE_SWAY * ReliefGround.clamp(1.6 * sway, -1, 1) * Math.signum(off);
        // A foot that runs out onto the flat and a crest rounded over; the side is half as steep again at its middle as on the whole.
        return high * ReliefGround.smooth(1.0 - Math.abs(off) * lean / (1.5 * high));
    }
}
