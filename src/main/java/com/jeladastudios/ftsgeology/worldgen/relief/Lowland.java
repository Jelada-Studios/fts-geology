// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.util.ColumnCache;

/**
 * Where the relief world's finished ground is a lowland (LOOSE_BORDERS): level under one's feet, low against what stands
 * round it, and a river's or a filled hollow's. The alluvial plain, the swamps and the windswept hills are laid by it.
 *
 * <p>They used to be laid by the fields the ground is made from, the kind of country and the strength of a mountain belt,
 * none of which knows how the ground came out: the plain at a range's foot ran over its foothills, twenty and thirty
 * blocks over the rivers, with the contour lines of a hillside all over it, and a swamp stood on a slope. And a level of
 * such a field is a smooth line for kilometres, so the biome ended ruler-straight across the country. Read off the
 * ground, an outline is the landform's own, and where level country goes on past it on every side the plain gives way
 * to the climate's country in patches.</p>
 *
 * <p>All of it comes from the ground's own tiles ({@link ReliefGround}) and the valleys they were cut by
 * ({@link ReliefValleys}), never from a chunk, so the answer is the same whoever asks and in whatever order. A judgement
 * is kept for each quart column. The start map from far off asks much the same of the broad shape. A passing question on
 * the server's thread about country not built yet (see {@link ServerThreadGround}) gets the climate's own country, with no
 * plain and no swamp in it: which there are, only the finished ground can say. Neither is kept.</p>
 */
public final class Lowland {

    private Lowland() {}

    /** Whether the ground is level here, whether it is low as well, whether water stands near enough for a swamp; and hilly. */
    private static final byte LEVEL = 1, LOW = 2, WET = 4, HILLS = 8;
    private static final ColumnCache<Byte> LANDS = new ColumnCache<>(15);
    /** The searches' own ({@link ServerThreadGround#searching}), whose heights are a fraction of a block off the chunks'. */
    private static final ColumnCache<Byte> SEARCHED = new ColumnCache<>(12);
    /** {@link #open}'s answers. */
    private static final ColumnCache<Boolean> OPEN = new ColumnCache<>(14);

    /** How far out the ground is read to tell whether it is level, whether it is low, and whether it drains, in blocks. */
    private static final int NEAR = 28, ROUND = 64, WIDE = 112, DRAINED = 190;
    /** The steepest level ground, as a share, and the most it goes up and down within {@link #NEAR}, in blocks. */
    private static final double SLOPE = 0.03, RELIEF = 2.6;
    /**
     * How much stricter and laxer that is from place to place, and over what length in blocks: where a filled hollow's
     * floor tilts, it does so along a straight line, and a biome's edge would follow it.
     */
    private static final double LAX = 0.4, LAX_SCALE = 90.0;
    /** How far the ground goes up and down within {@link #ROUND} blocks of a column among hills, in blocks. */
    private static final double HILLY = 11.0;
    /** How far over the lowest ground within {@link #WIDE} blocks low ground may stand, and a swamp's, in blocks. */
    private static final double OVER = 4.5, SWAMP_OVER = 3.0;
    /** How far from the edge of a grown river's floor the ground is still wet, and how low a coast's is, in blocks. */
    private static final double SWAMP_REACH = 200.0, COAST = 67.0;
    /** How far that reach wanders in and out, over what length, and how much further it goes on a filled hollow's floor. */
    private static final double REACH_WANDER = 90.0, REACH_WANDER_SCALE = 420.0, HOLLOW_REACH = 180.0;

    /**
     * From the edge of a river's floor, how far the plain is the river's alone, for each block of half its floor's width
     * and at the most; how much further on it comes down to the least it gets, in blocks; and that least: the share of the
     * level ground far from the river that is the plain's all the same, more or less of it from one stretch of country to
     * the next, over a length in blocks.
     */
    private static final double RIVER_NEAR = 5.0, RIVER_NEAR_MOST = 110.0, RIVER_FADE = 170.0, FAR_SHARE = 0.6,
            FAR_VARIES = 0.3, FAR_VARIES_SCALE = 1700.0;
    /** A river's floor so wide, half of it in blocks, is a plain of its own wherever it lies; from the first to the second. */
    private static final double FLOOR_FROM = 26.0, FLOOR_FULL = 44.0;
    /** How far past that floor's edge its plain is gone, in blocks. */
    private static final double FLOOR_FADE = 130.0;
    /**
     * A hollow filled so deep, in blocks, begins to count as filled, and does in full at the second: the silt in a shallow
     * one is no plain of its own. And how far out the fill is averaged over.
     */
    private static final double FILLED = 2.5, FILLED_FULL = 9.5;
    private static final int FILL_ROUND = 150;
    /** The strength of a mountain belt from which the ground at its foot is its plain, and where it is so in full. */
    private static final double FOOT_FROM = 0.03, FOOT_FULL = 0.085;
    /** How far the place the fill and the belt are read at is moved, and over what lengths, in blocks. */
    private static final double WARP = 190.0, WARP_SCALE = 760.0, KINK = 50.0, KINK_SCALE = 170.0;
    /** How far out from a slope's foot the edge of level country is drawn ({@link #frayed}), and over what lengths, in blocks. */
    private static final double FRAY = 26.0, FRAY_SCALE = 110.0, FRINGE = 6.0, FRINGE_SCALE = 36.0;
    /** The longest length of the patches the plain and the climate's country lie in, in blocks. */
    private static final double PATCH = 600.0;

    private static final int[][] EIGHT = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}, {1, 1}, {-1, 1}, {-1, -1}, {1, -1}};
    private static final double DIAGONAL = Math.sqrt(0.5);

    private static final ThreadLocal<double[]> RIVER = ThreadLocal.withInitial(() -> new double[2]);

    static void clear() {
        LANDS.clear();
        SEARCHED.clear();
        OPEN.clear();
    }

    /** Whether the finished ground is level here, over some thirty blocks each way. */
    public static boolean level(int x, int z) {
        return (land(x, z) & LEVEL) != 0;
    }

    /** Whether a swamp can lie here: level ground, low against all round it, by a river, on a hollow's floor or at the coast. */
    public static boolean wet(int x, int z) {
        return (land(x, z) & WET) != 0;
    }

    /** Whether the ground is hilly here: it goes up and down by more than a dozen steps within sixty blocks. */
    public static boolean hills(int x, int z) {
        return (land(x, z) & HILLS) != 0;
    }

    private static byte land(int x, int z) {
        int cx = (x & ~3) + 2, cz = (z & ~3) + 2;
        if (ServerThreadGround.farMap()) return sketched(cx, cz);
        long key = ColumnCache.key(x >> 2, z >> 2);
        Byte known = LANDS.get(key);
        if (known != null) return known;
        boolean passing = ServerThreadGround.passing();
        if (passing && ServerThreadGround.atPoint(cx, cz)) {
            ServerThreadGround.guessed();
            return ordinary(cx, cz);
        }
        boolean searching = passing && ServerThreadGround.searching();
        if (searching && (known = SEARCHED.get(key)) != null) return known;
        int mark = ServerThreadGround.mark();
        byte land = judge(cx, cz, passing);
        if (ServerThreadGround.sure(mark)) LANDS.put(key, land);
        else if (searching) SEARCHED.put(key, land);
        return land;
    }

    private static byte judge(int x, int z, boolean passing) {
        double h = height(x, z, passing), min = h, max = h, east = 0, south = 0;
        for (int[] w : EIGHT) {
            double r = w[0] != 0 && w[1] != 0 ? DIAGONAL : 1.0;
            int dx = (int) Math.round(w[0] * r * NEAR), dz = (int) Math.round(w[1] * r * NEAR);
            double v = height(x + dx, z + dz, passing);
            min = Math.min(min, v);
            max = Math.max(max, v);
            east += v * dx;
            south += v * dz;
        }
        // The slope of the plane that lies best through the eight.
        double slope = Math.hypot(east, south) / (4.0 * NEAR * NEAR);
        double lax = 1.0 + LAX * Simplex.noise(Relief.seed() ^ 0x71C3L, x, z, LAX_SCALE);
        if (slope > SLOPE * lax || max - min > RELIEF * lax) {
            for (int[] w : EIGHT) {
                double r = w[0] != 0 && w[1] != 0 ? DIAGONAL : 1.0;
                double v = height(x + (int) Math.round(w[0] * r * ROUND), z + (int) Math.round(w[1] * r * ROUND), passing);
                min = Math.min(min, v);
                max = Math.max(max, v);
            }
            return max - min > HILLY ? HILLS : 0;
        }
        for (int far = ROUND; far <= WIDE; far += WIDE - ROUND) {
            if (h - min > OVER) return LEVEL;
            for (int[] w : EIGHT) {
                double r = w[0] != 0 && w[1] != 0 ? DIAGONAL : 1.0;
                min = Math.min(min, height(x + (int) Math.round(w[0] * r * far), z + (int) Math.round(w[1] * r * far), passing));
            }
        }
        if (h - min > OVER) return LEVEL;
        boolean wet = h - min <= SWAMP_OVER;
        if (wet && h > COAST) {
            double off = river(x, z)[0] - SWAMP_REACH - REACH_WANDER * wander(x, z, REACH_WANDER_SCALE);
            wet = off <= 0 || off <= HOLLOW_REACH && !(passing && unfilled(x, z)) && filled(x, z) > 0.25;
            // Nor on a terrace over the river's valley, which drains it.
            for (int i = 0; wet && i < EIGHT.length; i++) {
                double r = EIGHT[i][0] != 0 && EIGHT[i][1] != 0 ? DIAGONAL : 1.0;
                wet = h - height(x + (int) Math.round(EIGHT[i][0] * r * DRAINED), z + (int) Math.round(EIGHT[i][1] * r * DRAINED), passing) <= OVER;
            }
        }
        return (byte) (LEVEL | LOW | (wet ? WET : 0));
    }

    /** The finished ground before the rivers' own channels, in blocks. */
    private static double height(int x, int z, boolean passing) {
        return passing ? ServerThreadGround.landHeight(x, z) : ReliefGround.tileAt(x, z).heightAt(x, z);
    }

    /** What a passing question gets where the ground is not built: level or hilly by its kind of country, never low or wet. */
    private static byte ordinary(int x, int z) {
        double[][] s = ReliefRoles.scratch();
        ReliefGround.metresStraight(Relief.seed(), Relief.params(), x, z, s[0], s[1]);
        return ReliefGround.raise() < FILLED * ReliefGround.METRES_PER_BLOCK && s[1][ReliefGround.FLAT] < 0.75 ? HILLS : LEVEL;
    }

    /** How much of the level ground is wet enough for a swamp, for a map that does not know the rivers. */
    private static final double SKETCHED_WET = 0.43;
    /** {@link #HILLY} for such a map: most of what makes the ground hilly is its valleys, which it does not have. */
    private static final double SKETCHED_HILLY = 6.0;

    /**
     * {@link #judge} for a map drawn from far off: level by the ground without its valleys, and wet in patches, about as
     * much of it as there is in the end.
     */
    private static byte sketched(int x, int z) {
        double h = ReliefGround.coarseAt(x, z), min = h, max = h;
        for (int far = NEAR; ; far = ROUND) {
            for (int[] w : EIGHT) {
                double r = w[0] != 0 && w[1] != 0 ? DIAGONAL : 1.0;
                double v = ReliefGround.coarseAt(x + (int) Math.round(w[0] * r * far), z + (int) Math.round(w[1] * r * far));
                min = Math.min(min, v);
                max = Math.max(max, v);
            }
            if (far == ROUND) return max - min > SKETCHED_HILLY ? HILLS : 0;
            if (max - min <= RELIEF) break;
        }
        return (byte) (LEVEL | LOW | (h <= COAST || patch(Relief.seed() ^ 0x33D5L, x, z) < SKETCHED_WET ? WET : 0));
    }

    /** How far the edge of the nearest grown river's floor lies, 0 on the floor, and half that floor's width, in blocks. */
    private static double[] river(int x, int z) {
        double[] r = RIVER.get();
        ReliefValleys.tile(x >> ReliefGround.SHIFT, z >> ReliefGround.SHIFT).floorAt(x, z, r);
        return r;
    }

    /** How much of the ground about a place is a filled hollow's, 0 to 1: it comes up over two or three hundred blocks. */
    private static double filled(double x, double z) {
        double sum = 2.0 * deep(ReliefBasins.lift(x, z));
        for (int[] w : EIGHT) sum += deep(ReliefBasins.lift(x + w[0] * FILL_ROUND, z + w[1] * FILL_ROUND));
        return sum / 10.0;
    }

    /** Whether {@link #filled} may not be asked by a passing question: some of the ground it reads is not built. */
    private static boolean unfilled(double x, double z) {
        boolean open = ServerThreadGround.unbuilt(x, z);
        for (int[] w : EIGHT) open |= ServerThreadGround.unbuilt(x + w[0] * FILL_ROUND, z + w[1] * FILL_ROUND);
        if (open) ServerThreadGround.guessed();
        return open;
    }

    private static double deep(double lift) {
        return ReliefGround.clamp((lift - FILLED) / (FILLED_FULL - FILLED), 0.0, 1.0);
    }

    /**
     * Whether an alluvial plain lies here: on the level, low ground of a mountain belt's foot or of a hollow the rivers have
     * filled, and on any great river's own floor. By the river it is all the plain's; away from it the climate's country
     * stands in it in patches, and over the last couple of hundred blocks of such country the patches grow until there is
     * no more plain.
     */
    static boolean plain(long seed, int x, int z, double beltHere) {
        boolean sketch = ServerThreadGround.farMap(), passing = !sketch && ServerThreadGround.passing();
        if (passing && ServerThreadGround.atPoint(x, z)) {
            ServerThreadGround.guessed();
            return false;
        }
        double country = country(seed, x, z, beltHere, passing);
        if (Double.isNaN(country)) return false;
        double share;
        if (sketch) {
            // The river is not known from the broad shape: about as much plain as there is in the end, by the same patches.
            share = country * ReliefGround.lerp(BLUNT_RIVERS, farShare(seed, x, z), 1.0);
        } else {
            double[] river = river(x, z);
            // Off the floor it thins out in patches where the ground goes on as low: the floor's own edge is a line drawn
            // along the valley.
            double floor = river[0] >= FLOOR_FADE ? 0.0 : ReliefGround.smooth((river[1] - FLOOR_FROM) / (FLOOR_FULL - FLOOR_FROM))
                    * (1.0 - ReliefGround.smooth(river[0] / FLOOR_FADE));
            share = Math.max(country * byRiver(river[0], river[1], farShare(seed, x, z)), floor);
        }
        if (share <= 0 || patch(seed, x, z) >= share || (land(x, z) & LOW) == 0) return false;
        return (frayed(seed, x, z) & LOW) != 0;
    }

    /**
     * The land a short way off, one way here and another there, for an edge that follows a slope. A terrace's foot and a
     * valley's side run straight, and the edge of level country along them with it: where the place itself is level and
     * this one is not, the country of the slopes stands out from their foot a little way over the level ground.
     */
    private static byte frayed(long seed, int x, int z) {
        double dx = FRAY * Simplex.noise(seed ^ 0x26F1L, x, z, FRAY_SCALE) + FRINGE * Simplex.noise(seed ^ 0x26F3L, x, z, FRINGE_SCALE);
        double dz = FRAY * Simplex.noise(seed ^ 0x26F5L, x, z, FRAY_SCALE) + FRINGE * Simplex.noise(seed ^ 0x26F7L, x, z, FRINGE_SCALE);
        return land(x + (int) Math.round(dx), z + (int) Math.round(dz));
    }

    /**
     * How far a place is in the country of the plains, 0 to 1, whether the plain itself lies there or the climate's own
     * country does: the foot of a mountain belt or a hollow the rivers have filled, and not a dry basin's. NaN for a
     * passing question on the server's thread where the ground it reads is not built: the hollows' fill is not worked out
     * there either.
     */
    private static double country(long seed, int x, int z, double beltHere, boolean passing) {
        double wx = x + WARP * Simplex.fbm(seed ^ 0x3E19L, x, z, WARP_SCALE, 2, 0.5) + KINK * Simplex.noise(seed ^ 0x51C7L, x, z, KINK_SCALE);
        double wz = z + WARP * Simplex.fbm(seed ^ 0x7A43L, x, z, WARP_SCALE, 2, 0.5) + KINK * Simplex.noise(seed ^ 0x2B95L, x, z, KINK_SCALE);
        if (passing && unfilled(wx, wz)) return Double.NaN;
        double country = filled(wx, wz);
        // A belt fades out over far more than the warp: where there is none here, there is none at the place read.
        if (beltHere > 0 && country < 1) {
            double[] fields = ReliefRoles.scratch()[0];
            LargeForm.sample(seed, Relief.params(), (int) Math.floor(wx), (int) Math.floor(wz), fields);
            country = Math.max(country, ReliefGround.smooth((belt(fields) - FOOT_FROM) / (FOOT_FULL - FOOT_FROM)));
        }
        // Not a dry basin's, which is a playa.
        if (country > 0) country *= 1.0 - ReliefGround.smooth((Relief.aridityNear(wx, wz) - Relief.ARID_FROM + 0.06) / 0.12);
        return country;
    }

    /**
     * Whether ground without a landform of its own is a plain's country all the same, where the climate's biome stands as
     * it is, whatever the height: the altitude belts are a mountainside's, and a high basin's level floor under them came
     * out as scree. Where that country ends the two are dealt out in patches.
     */
    public static boolean open(int x, int z) {
        int cx = (x & ~3) + 2, cz = (z & ~3) + 2;
        if (ServerThreadGround.farMap()) return opened(cx, cz, false);
        long key = ColumnCache.key(x >> 2, z >> 2);
        Boolean known = OPEN.get(key);
        if (known != null) return known;
        int mark = ServerThreadGround.mark();
        boolean open = opened(cx, cz, ServerThreadGround.passing());
        if (ServerThreadGround.sure(mark)) OPEN.put(key, open);
        return open;
    }

    private static boolean opened(int x, int z, boolean passing) {
        // Asked first: most of what is asked here is a mountainside, and the country's belt is a look at the plates.
        if ((land(x, z) & HILLS) != 0) return false;
        long seed = Relief.seed();
        double country = country(seed, x, z, 1.0, passing);
        if (Double.isNaN(country)) {
            // The hollow's fill at the place alone, which the ground's own broad shape has.
            double[][] s = ReliefRoles.scratch();
            ReliefGround.metresStraight(seed, Relief.params(), x, z, s[0], s[1]);
            country = deep(ReliefGround.raise() / ReliefGround.METRES_PER_BLOCK);
        }
        return country > 0 && (country >= 1 || patch(seed ^ 0x5A71L, x, z) < country) && (frayed(seed, x, z) & HILLS) == 0;
    }

    /**
     * One of the climate's values as the biomes read it, taken from a place some tens of blocks off, one way here and
     * another there. The erosion is the ground's own kind of country and changes along the edges of the landforms, a
     * rift's wall or a range's foot, which run straight for a kilometre, and the badlands beside such a wall ended along a
     * ruler. The temperature and the humidity are slow noises, kilometres to a swing, and the line where a forest gave way
     * to the plain was a smooth curve that ran straight for hundreds of blocks. All three are read at the one place, so
     * the country there is a country the climate has, only moved: a border gets bays and headlands, and islands where it
     * turns back on itself.
     */
    public record Edge(net.minecraft.world.level.levelgen.DensityFunction field)
            implements net.minecraft.world.level.levelgen.DensityFunction.SimpleFunction {

        private static final double FAR = 60.0, FAR_SCALE = 260.0, FINE = 18.0, FINE_SCALE = 72.0;

        @Override
        public double compute(FunctionContext at) {
            long place = place(at.blockX(), at.blockZ());
            return field.compute(new SinglePointContext((int) (place >> 32), at.blockY(), (int) place));
        }

        /** The places of the last quart columns a thread asked about: the climate's values are asked for one after another. */
        private static final class Places {
            static final int SIDE = 8;
            final long[] key = new long[SIDE * SIDE], place = new long[SIDE * SIDE], seed = new long[SIDE * SIDE];
            final boolean[] known = new boolean[SIDE * SIDE];
        }

        private static final ThreadLocal<Places> PLACES = ThreadLocal.withInitial(Places::new);

        /**
         * The place a column's climate is read at, x over z: a quart column's own corner, so that one the chunk keeps
         * answers as one it does not, and neighbours reading the same place share it.
         */
        static long place(int x, int z) {
            int qx = x >> 2, qz = z >> 2, slot = (qx & Places.SIDE - 1) * Places.SIDE + (qz & Places.SIDE - 1);
            long seed = Relief.seed(), key = ColumnCache.key(qx, qz);
            Places p = PLACES.get();
            if (p.known[slot] && p.key[slot] == key && p.seed[slot] == seed) return p.place[slot];
            int bx = qx << 2, bz = qz << 2;
            double dx = FAR * Simplex.noise(seed ^ 0x1D07L, bx, bz, FAR_SCALE) + FINE * Simplex.noise(seed ^ 0x1D09L, bx, bz, FINE_SCALE);
            double dz = FAR * Simplex.noise(seed ^ 0x1D11L, bx, bz, FAR_SCALE) + FINE * Simplex.noise(seed ^ 0x1D13L, bx, bz, FINE_SCALE);
            long place = (long) (bx + (int) Math.round(dx) & ~3) << 32 | (bz + (int) Math.round(dz) & ~3) & 0xFFFFFFFFL;
            p.known[slot] = true;
            p.key[slot] = key;
            p.seed[slot] = seed;
            p.place[slot] = place;
            return place;
        }

        @Override
        public double minValue() {
            return field.minValue();
        }

        @Override
        public double maxValue() {
            return field.maxValue();
        }

        /** Never written to a world's settings: it is laid over them where the biomes are asked. */
        @Override
        public net.minecraft.util.KeyDispatchDataCodec<? extends net.minecraft.world.level.levelgen.DensityFunction> codec() {
            throw new UnsupportedOperationException("not a setting");
        }
    }

    /** How strongly a column is a mountain belt's, a young one's or a worn one's, 0 to 1. */
    static double belt(double[] fields) {
        return Math.max(fields[LargeForm.COLLISION], 0.8 * fields[LargeForm.WORN]);
    }

    /** How much of the level ground is near enough a river to be all its own, for a map that does not know the rivers. */
    private static final double BLUNT_RIVERS = 0.65;

    /** The plain's share of the level ground far from any river, in this stretch of country. */
    static double farShare(long seed, int x, int z) {
        return FAR_SHARE + FAR_VARIES * Simplex.noise(seed ^ 0x2F6BL, x, z, FAR_VARIES_SCALE);
    }

    /**
     * The plain's share of its level ground, by how far the river's floor lies and half that floor's width, {@code far}
     * its share where no river is near.
     */
    static double byRiver(double off, double half, double far) {
        double near = Math.min(RIVER_NEAR_MOST, RIVER_NEAR * half);
        return ReliefGround.lerp(ReliefGround.smooth((off - near) / RIVER_FADE), 1.0, far);
    }

    /**
     * The patches the plain and the climate's country are dealt out by, 0 to 1 and as often in any tenth of that as in any
     * other: ground is the plain's where this is under the plain's share there. Hundreds of blocks across, with bays and
     * islands of tens.
     */
    static double patch(long seed, int x, int z) {
        double n = 0.62 * Simplex.noise(seed ^ 0x6F2DL, x, z, PATCH) + 0.27 * Simplex.noise(seed ^ 0x18E3L, x, z, 0.4 * PATCH)
                + 0.11 * Simplex.noise(seed ^ 0x4AD1L, x, z, 0.14 * PATCH);
        return even(n);
    }

    /** A slow wander for a border, -1 to 1, at a length of its own, in blocks, and a finer one on it. */
    public static double wander(int x, int z, double scale) {
        return Simplex.fbm(Relief.seed() ^ 0x5D03L, x, z, scale, 3, 0.55);
    }

    /** The share of a map that {@link #patch}'s noise is under a value on, 0 to 1: a curve laid through its own spread. */
    static double even(double n) {
        double t = ReliefGround.clamp(n, -0.6, 0.6);
        return ReliefGround.clamp(0.5 + 1.25 * t - 0.88 * t * t * t, 0.0, 1.0);
    }
}
