// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.util.SeedHash;

/**
 * Which chunks get the hot spring their dice gave them, in worlds made since SPRING_SPACING: pure arithmetic of the
 * world's seed and the chunks' places, so the answer is the same whatever order the chunks are built in.
 *
 * <p>Before, every chunk rolled its own spring and never looked at its neighbours'. In a crowded basin two sites could
 * fall three blocks apart while a stage three pool reaches some sixteen blocks with its apron, and the later of the two
 * was laid on the earlier one's crust; a block higher, it took the other's water for its own and turned the rest to
 * crust. Which came first hung on the order the chunks were loaded in.</p>
 *
 * <p>Now a chunk's site, its roll and its stage come from the seed, so any chunk can say where a neighbour's spring would
 * stand and how far it would reach without that neighbour having been built. Two springs are said to touch when their
 * sites are closer than the two reaches added together and {@link #MARGIN} more; of two that touch, only the one whose
 * roll fell lower is built. The roll ranks them rather than a separate number because then the rule cannot let both
 * through: a chunk only ever gives way to a neighbour whose roll is under its own, and so under its own chance too,
 * whatever chance that neighbour has where it stands. A neighbour whose spring is turned down later for its ground
 * still keeps its claim; that, and every spring that loses to a neighbour, is the price, some half of a basin's sites
 * (see {@code SpringClaimsTest}).</p>
 */
public final class SpringClaims {

    private SpringClaims() {}

    /** Names the spring claim's dice among everything else rolled from the world's seed: roll, site, rank, stages, water. */
    private static final long SALT = 0x5BAC1A17L;

    /**
     * How many chunks each way a chunk, or a terrace or twin of its system, looks for a neighbour that would touch it.
     * Sites keep to the middle twelve blocks of their chunk, so two sites six chunks apart are at least 85 blocks apart,
     * and a site six chunks from any block of a pool's chunk at least 83: past the widest system's reach with a stage
     * four pool's and the margin ({@link #MAX_SYSTEM} + 24 + 4 = 74). Three, while a claim was its pool's reach alone
     * (the widest pair 52); the claims come out the same for those, a neighbour four or more chunks off never touching.
     */
    static final int SCAN = 5;

    /**
     * The most a spring system's reach ({@link Chunks#systemReach}) may be, blocks: a terrace chain's farthest pool
     * within the ground held round its chunk and that pool's reach (some 30 and 16), a twin's (23 and 16) under it.
     */
    static final int MAX_SYSTEM = 46;

    /**
     * Blocks kept between two springs' reaches, edge and apron each: one, so that a crowded basin's pools stand nearly
     * rim to rim as in the real basins, without one cutting into another (four kept half of them out, round 260).
     */
    static final int MARGIN = 1;

    /** The first and last block of a chunk a site may take, each way: its middle twelve, as before. */
    static final int SITE_FROM = 2, SITE_SPAN = 12;

    /** A chunk's roll for its spring, 0 to 1: the spring comes up where it falls under the chunk's chance. */
    public static double roll(long seed, int cx, int cz) {
        return SeedHash.rand01(SeedHash.hash(seed, cx, cz, SALT));
    }

    /** Where a chunk's spring stands: x, z in its middle twelve. */
    public static int[] site(long seed, int cx, int cz) {
        return candidate(seed, cx, cz, 0);
    }

    /**
     * One of a chunk's places for its spring, {@code i} from 0: the first is its site, the others are what a rift's axis
     * picks the nearest of to its crack.
     */
    public static int[] candidate(long seed, int cx, int cz, int i) {
        long h = SeedHash.hash(seed, cx, cz, SALT + 1 + 16L * i);
        return new int[]{cx * 16 + SITE_FROM + (int) ((h >>> 8) % SITE_SPAN),
                cz * 16 + SITE_FROM + (int) ((h >>> 24) % SITE_SPAN)};
    }

    /** A chunk's rank among equal rolls; only ever asked when two rolls are the same to the last bit. */
    public static long prio(long seed, int cx, int cz) {
        return SeedHash.hash(seed, cx, cz, SALT + 2);
    }

    /** The stage a spring in ordinary country comes out at: 2, 3 or 4, three, four and three in ten, as rolled before. */
    public static int stage(long seed, int cx, int cz) {
        int r = (int) (SeedHash.rand01(SeedHash.hash(seed, cx, cz, SALT + 3)) * 10);
        return r < 3 ? 2 : r < 7 ? 3 : 4;
    }

    /** The stage a spring in one of Yellowstone's basins comes out at: two, now and then (one in five) three. */
    public static int basinStage(long seed, int cx, int cz) {
        return SeedHash.rand01(SeedHash.hash(seed, cx, cz, SALT + 4)) < 0.2 ? 3 : 2;
    }

    /** The die a chunk's spring throws against dry ground over the water table, 0 to 1. */
    public static double waterDie(long seed, int cx, int cz) {
        return SeedHash.rand01(SeedHash.hash(seed, cx, cz, SALT + 5));
    }

    /** How far from its site a spring of this stage reaches: its widest wobbled edge, a block of rim, and its apron. */
    public static int reach(int stage) {
        return HotSpringSites.crackClearance(stage) + SpringForm.apronReach(stage);
    }

    /** How far apart two springs' sites must be so that neither one's reach comes within {@link #MARGIN} of the other's. */
    public static int gap(int stageA, int stageB) {
        return reach(stageA) + reach(stageB) + MARGIN;
    }

    /** The gap between two springs of the same stage: 20 for two, 36 for three, 52 for four. */
    public static int minGap(int stage) {
        return gap(stage, stage);
    }

    /** What the claim asks of a chunk: its roll, rank, site and stage. Every answer must be pure of the seed and place. */
    public interface Chunks {
        double roll(int cx, int cz);

        long prio(int cx, int cz);

        int[] site(int cx, int cz);

        int stage(int cx, int cz);

        /**
         * How far from its site everything the chunk's spring system may build reaches: its pool's reach, or, where the
         * system may lay a chain of terraces down a slope or a twin beside its pool, the farthest of those and its reach,
         * never past {@link #MAX_SYSTEM}. A later neighbour keeps that far off, so whatever the system builds is clear of
         * it without the neighbour reading a block. By itself, the pool's reach.
         */
        default int systemReach(int cx, int cz) {
            return reach(stage(cx, cz));
        }
    }

    /** The plain dice of a world: sites in the middle twelve, the ordinary country's stages. */
    public static Chunks seeded(long seed) {
        return new Chunks() {
            @Override public double roll(int cx, int cz) { return SpringClaims.roll(seed, cx, cz); }
            @Override public long prio(int cx, int cz) { return SpringClaims.prio(seed, cx, cz); }
            @Override public int[] site(int cx, int cz) { return SpringClaims.site(seed, cx, cz); }
            @Override public int stage(int cx, int cz) { return SpringClaims.stage(seed, cx, cz); }
        };
    }

    /**
     * Whether chunk a's spring goes before chunk b's: the lower roll, then the higher rank, then the place, so of any two
     * chunks exactly one goes first.
     */
    public static boolean before(Chunks c, int ax, int az, int bx, int bz) {
        double ra = c.roll(ax, az), rb = c.roll(bx, bz);
        if (ra != rb) return ra < rb;
        long pa = c.prio(ax, az), pb = c.prio(bx, bz);
        if (pa != pb) return pa > pb;
        return ax != bx ? ax < bx : az < bz;
    }

    /** Whether the springs of two chunks would touch: their sites closer than {@link #gap} of their stages. */
    public static boolean touch(Chunks c, int ax, int az, int bx, int bz) {
        int[] a = c.site(ax, az), b = c.site(bx, bz);
        int g = gap(c.stage(ax, az), c.stage(bx, bz));
        long dx = a[0] - b[0], dz = a[1] - b[1];
        return dx * dx + dz * dz < (long) g * g;
    }

    /**
     * Whether a pool here, reaching {@code reach}, comes within {@link #MARGIN} of anything chunk a's spring system may
     * build: its site closer than a's {@link Chunks#systemReach}, this reach and the margin. With a's system its pool
     * alone, {@link #touch}.
     */
    public static boolean keepsOff(Chunks c, int ax, int az, int x, int z, int reach) {
        int[] a = c.site(ax, az);
        long g = (long) c.systemReach(ax, az) + reach + MARGIN;
        long dx = a[0] - x, dz = a[1] - z;
        return dx * dx + dz * dz < g * g;
    }

    /**
     * Whether a chunk builds its spring: its roll fell under its chance, and no chunk within {@link #SCAN} whose roll fell
     * lower would touch it (its pool within the earlier one's system reach, {@link #keepsOff}). A neighbour's roll under
     * this chunk's is under this chunk's chance too, which stands in for the neighbour's own: one more reading of its
     * ground than the dice would cost a stack of generator columns.
     *
     * @param chance the chunk's chance of a spring
     */
    public static boolean claims(int cx, int cz, double chance, Chunks c) {
        if (!(c.roll(cx, cz) < chance)) return false;
        int[] s = null;
        int reach = 0;
        for (int dx = -SCAN; dx <= SCAN; dx++) {
            for (int dz = -SCAN; dz <= SCAN; dz++) {
                if (dx == 0 && dz == 0) continue;
                int nx = cx + dx, nz = cz + dz;
                // The dice first: the site and stage are asked only of the few neighbours that went before.
                if (!before(c, nx, nz, cx, cz)) continue;
                if (s == null) {
                    s = c.site(cx, cz);
                    reach = reach(c.stage(cx, cz));
                }
                if (keepsOff(c, nx, nz, s[0], s[1], reach)) return false;
            }
        }
        return true;
    }

    /**
     * Whether a later pool of chunk own's system (a terrace down the slope, a twin beside the first) may stand here,
     * reaching {@code reach}: inside its own system's reach, which its later neighbours keep off, and off every system
     * of a neighbour whose roll fell lower, as the first pool is by {@link #claims}. Pure of the seed and the places, so
     * which of a terrace and a neighbour's pool is built no longer hangs on which chunk came first; of two built systems,
     * whichever went first, no pool of one comes within {@link #MARGIN} of a pool of the other.
     */
    public static boolean allows(Chunks c, int ownX, int ownZ, int x, int z, int reach) {
        int[] s = c.site(ownX, ownZ);
        long room = (long) c.systemReach(ownX, ownZ) - reach;
        long ox = s[0] - x, oz = s[1] - z;
        if (room < 0 || ox * ox + oz * oz > room * room) return false;
        int px = x >> 4, pz = z >> 4;
        for (int dx = -SCAN; dx <= SCAN; dx++) {
            for (int dz = -SCAN; dz <= SCAN; dz++) {
                int nx = px + dx, nz = pz + dz;
                if (nx == ownX && nz == ownZ) continue;
                if (!before(c, nx, nz, ownX, ownZ)) continue;
                if (keepsOff(c, nx, nz, x, z, reach)) return false;
            }
        }
        return true;
    }

    /**
     * The farthest a block of a square, {@code from} to {@code to} each way, is from a site, rounded up: how far a chain's
     * terraces may wander from their first pool while they keep to the ground held round its chunk.
     */
    public static int boxReach(int sx, int sz, int fromX, int toX, int fromZ, int toZ) {
        long dx = Math.max(Math.abs(fromX - sx), Math.abs(toX - sx));
        long dz = Math.max(Math.abs(fromZ - sz), Math.abs(toZ - sz));
        return (int) Math.ceil(Math.sqrt((double) (dx * dx + dz * dz)));
    }
}
