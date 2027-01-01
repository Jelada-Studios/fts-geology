// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

/**
 * Where a small composite volcano (a small stratovolcano, shield, caldera or fissure) may stand in a world made with
 * {@link com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision#VOLC_FIELDS} (round 382).
 *
 * <p>Before this every hot chunk threw its own die for a small volcano, so a volcanic arc or a rift valley stood thick
 * with them: seven or eight active cones in every square kilometre of a hot basin, each a few hundred blocks from the
 * next. A real arc keeps its few large composite cones kilometres apart, with fields of little cinder cones between
 * them. So now the ground is cut into square slot cells {@link #SLOT_CELL} blocks across, and each cell has one point,
 * worked out from the seed alone, where its composite cone may stand. The point is kept {@link #SLOT_EDGE} blocks in
 * from the cell's edges, so two of them are never nearer than twice that. Whether the slot is used is a second die of
 * the seed, against a chance that grows with how hot the ground under the point is, up to {@link #SLOT_SHARE} on the
 * arc's full heat ({@link #FIT_FULL}).
 *
 * <p>On top of that a basin holds no more than {@link #CAP} of them: each slot has a priority from the seed, and a
 * used slot is let go when {@link #CAP} or more used slots of higher priority lie within {@link #BASIN} blocks of it.
 * Then no four kept slots can stand together inside one basin, since the lowest of them would have three higher ones
 * close by.
 *
 * <p>All of it is the seed's arithmetic and the heat the caller hands in (which is itself the seed's tectonic fields,
 * never a block), so every chunk, in any order and on any thread, works out the same answer with no record kept. One
 * exception: under a plume the heat also asks the biome, and on the server thread a coast's biome can read differently
 * before and after its relief tile is built, so there a neighbour slot can be kept or dropped by what generated first.
 * The caller asks only in the one chunk that holds its cell's slot point, about one chunk in nine thousand.
 */
public final class CompositeSlots {
    /** The side of a slot cell, in blocks: one composite cone at most in each. */
    public static final int SLOT_CELL = 1536;
    /** How far in from its cell's edges a slot point is kept, so two points are never nearer than twice this. */
    public static final int SLOT_EDGE = 256;
    /** The share of slots that are used where the ground is as hot as the arc's spine. */
    public static final double SLOT_SHARE = 0.7;
    /** The heat ({@code fit.volcano}) at which a slot gets its whole share: the arc's full fit. */
    public static final double FIT_FULL = 0.55;
    /** How far apart, in blocks, the cones of one basin may stand: the span the cap is counted over. */
    public static final int BASIN = 2500;
    /** The most composite cones kept within one basin. */
    public static final int CAP = 3;
    /** How many cells out the cap must look: a slot two cells away can still lie within the basin's span. */
    static final int REACH = 2;

    private static final long SALT_X = 0x5A17C0DE1L, SALT_Z = 0x5A17C0DE2L, SALT_DIE = 0x5A17C0DE3L,
            SALT_PRIORITY = 0x5A17C0DE4L, SALT_ROLL = 0x5A17C0DE5L, SALT_ACTIVITY = 0x5A17C0DE6L;

    /**
     * The share of slot stratovolcanoes still erupting (round 383). Of the rest, {@link #DORMANT_SHARE} of all sleep
     * under a crusted crater and the others are extinct: about half of an arc's small composite cones have gone quiet,
     * which is what lets their lower slopes weather to soil ({@link ConeSkin}'s dormant and extinct rows).
     */
    public static final double LIVE_SHARE = 0.5, DORMANT_SHARE = 0.25;

    private CompositeSlots() {}

    /** The heat a small volcano rolls by ({@code GeothermalSuitability.at(...).volcano()}) at a block column. */
    @FunctionalInterface
    public interface Fit {
        double at(int x, int z);
    }

    /** The slot cell a block coordinate lies in. */
    public static int cellOf(int block) {
        return Math.floorDiv(block, SLOT_CELL);
    }

    /** The slot point of a cell, as block x and z. */
    public static int[] slot(long seed, int cx, int cz) {
        int span = SLOT_CELL - 2 * SLOT_EDGE;
        int x = cx * SLOT_CELL + SLOT_EDGE + (int) (hash01(seed, cx, cz, SALT_X) * span);
        int z = cz * SLOT_CELL + SLOT_EDGE + (int) (hash01(seed, cx, cz, SALT_Z) * span);
        return new int[] {x, z};
    }

    /** The chance that a slot is used, from the heat under its point. */
    public static double chance(double fit) {
        if (!(fit > 0)) return 0;
        return SLOT_SHARE * Math.min(1.0, fit / FIT_FULL);
    }

    /** Whether a cell's slot is used: its seed die against the chance of the heat under its point. */
    public static boolean used(long seed, int cx, int cz, Fit fit) {
        double c = chance(heatAt(seed, cx, cz, fit));
        return c > 0 && hash01(seed, cx, cz, SALT_DIE) < c;
    }

    /** A slot's place in its basin's order: of two close slots the higher keeps its cone. */
    public static double priority(long seed, int cx, int cz) {
        return hash01(seed, cx, cz, SALT_PRIORITY);
    }

    /**
     * Whether a cell's slot keeps its composite cone: it is used, and fewer than {@link #CAP} used slots of higher
     * priority lie within {@link #BASIN} blocks of its point. Asks the heat at most at the 25 slot points round it.
     */
    public static boolean kept(long seed, int cx, int cz, Fit fit) {
        if (!used(seed, cx, cz, fit)) return false;
        int[] p = slot(seed, cx, cz);
        double mine = priority(seed, cx, cz);
        long basin2 = (long) BASIN * BASIN;
        int higher = 0;
        for (int dx = -REACH; dx <= REACH; dx++) {
            for (int dz = -REACH; dz <= REACH; dz++) {
                if (dx == 0 && dz == 0) continue;
                int ox = cx + dx, oz = cz + dz;
                int[] q = slot(seed, ox, oz);
                long ddx = q[0] - p[0], ddz = q[1] - p[1];
                if (ddx * ddx + ddz * ddz > basin2) continue;
                if (priority(seed, ox, oz) <= mine) continue;
                if (!used(seed, ox, oz, fit)) continue;
                if (++higher >= CAP) return false;
            }
        }
        return true;
    }

    /** A seed for the slot's own dice (its tries and its size), apart from the chunk's. */
    public static long rollSeed(long seed, int cx, int cz) {
        return mix(seed, cx, cz, SALT_ROLL);
    }

    /**
     * How alive the cell's composite cone is, from the slot's own die alone: {@link #LIVE_SHARE} active,
     * {@link #DORMANT_SHARE} dormant, the rest extinct. Whether it holds depends on the cone's type ({@link #forType}).
     */
    public static VolcanoActivity activity(long seed, int cx, int cz) {
        double r = hash01(seed, cx, cz, SALT_ACTIVITY);
        return r < LIVE_SHARE ? VolcanoActivity.ACTIVE : r < LIVE_SHARE + DORMANT_SHARE ? VolcanoActivity.DORMANT
                : VolcanoActivity.EXTINCT;
    }

    /**
     * The activity a slot's cone keeps once its type is known: only a stratovolcano goes quiet. A small shield, caldera
     * or fissure of a slot stays live, as every small volcano was before.
     */
    public static VolcanoActivity forType(VolcanoActivity rolled, VolcanoType type) {
        return type == VolcanoType.STRATOVOLCANO ? rolled : VolcanoActivity.ACTIVE;
    }

    /** A question about one slot cell, for {@link #nearest}. */
    @FunctionalInterface
    public interface CellTest {
        boolean accept(int cx, int cz);
    }

    /**
     * The slot cell, within {@code rings} cells of the one x, z lies in, whose slot point is nearest x, z among those the
     * test accepts, as {@code {cx, cz}}; null if none does. Ring by ring outward, and done once no farther ring can hold
     * a nearer point: every slot point of ring r lies at least {@code (r - 1)} cells and {@link #SLOT_EDGE} away.
     * Seed arithmetic only (for {@code /geology find volcano}); the test is asked at most once a cell.
     */
    public static int[] nearest(long seed, int x, int z, int rings, CellTest test) {
        int ci = cellOf(x), cj = cellOf(z);
        int[] best = null;
        double bestD = Double.MAX_VALUE;
        for (int r = 0; r <= rings; r++) {
            if (best != null && (r - 1) * (double) SLOT_CELL + SLOT_EDGE > bestD) break;
            for (int i = ci - r; i <= ci + r; i++) {
                for (int j = cj - r; j <= cj + r; j++) {
                    if (Math.max(Math.abs(i - ci), Math.abs(j - cj)) != r) continue;
                    int[] p = slot(seed, i, j);
                    double d = Math.hypot(p[0] - x, p[1] - z);
                    // A farther point than the best so far need not be asked about.
                    if (d >= bestD || !test.accept(i, j)) continue;
                    bestD = d;
                    best = new int[] {i, j};
                }
            }
        }
        return best;
    }

    /** Whether a cone of activity {@code have} answers a search for {@code want}; a null want takes any. */
    public static boolean wanted(VolcanoActivity want, VolcanoActivity have) {
        return want == null || want == have;
    }

    private static double heatAt(long seed, int cx, int cz, Fit fit) {
        int[] p = slot(seed, cx, cz);
        return fit.at(p[0], p[1]);
    }

    static double hash01(long seed, int cx, int cz, long salt) {
        return (mix(seed, cx, cz, salt) >>> 11) * 0x1.0p-53;
    }

    private static long mix(long seed, int cx, int cz, long salt) {
        long h = seed ^ salt * 0x9E3779B97F4A7C15L;
        h ^= (long) cx * 0xC2B2AE3D27D4EB4FL;
        h = Long.rotateLeft(h, 31) ^ (long) cz * 0x165667B19E3779F9L;
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        h *= 0xC4CEB9FE1A85EC53L;
        h ^= h >>> 33;
        return h;
    }
}
