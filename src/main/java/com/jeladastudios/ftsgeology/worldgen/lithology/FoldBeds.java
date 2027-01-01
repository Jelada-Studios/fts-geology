// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.lithology;

import com.jeladastudios.ftsgeology.util.SeedHash;

/**
 * Stratified, uneven, lensed, fingered and faulted bedding for folded metamorphic and sedimentary
 * rock belts.
 *
 * <p>A uniform bed division such as {@code floor(l / thick)} produces parallel, evenly spaced
 * stripes whose boundaries track one another in lockstep. On an exposed hillside or cliff face
 * those stripes look ruled and artificial. Real country rock in schist, gneiss and quartzite
 * belts still reads clearly as folded strata, yet shows four distinct departures from a regular
 * stack:</p>
 *
 * <ul>
 *   <li><b>Uneven thickness.</b> Competent quartzite and gneiss layers stand tens of blocks thick
 *       while thin schistose partings of only a few blocks sit between them. Dividing the
 *       stratigraphic axis into fixed-span groups of eight beds preserves the requested average
 *       thickness in O(1) time without summing from an origin, while allowing wide variation from
 *       about a quarter to a little over twice the nominal thickness.</li>
 *   <li><b>Pinching lenses.</b> Roughly one bed in three tapers smoothly out along the strike over
 *       60 to 250 blocks so its neighbours meet and take over its volume. Choosing lenses as local
 *       minima of a per-bed hash guarantees that exactly one third of all beds are lenses and that
 *       no two adjacent beds are ever both lenses; this lets each lens contract toward an interior
 *       seam without boundary conflicts or gaps.</li>
 *   <li><b>Independent edge wander and interfingering.</b> Each bed contact wanders on its own
 *       two-octave noise field rather than shifting the whole stack in parallel, and sends narrow
 *       horizontal tongues into its neighbour within about three blocks of the contact. Clamping
 *       wander relative to neighbour base thickness and keeping tongues thicker than one block
 *       prevents bed inversions, holes and isolated single-block specks.</li>
 *   <li><b>Small brittle faults.</b> Two orthogonal families of sparse, straight planar breaks
 *       cut across the belt so any transect meets a clean 3 to 10 block vertical offset every few
 *       hundred blocks. Fault block throws alternate within bounded envelopes so throws are
 *       computed in O(1) and never drift even tens of millions of blocks from the origin.</li>
 * </ul>
 *
 * <p>All horizontal noise lookups split coordinates into integer grid cells and unit fractions
 * before hashing, keeping full precision out to plus or minus thirty million blocks. Per-column
 * state lives solely in the caller-supplied {@link Place} instance, so calls are stateless,
 * thread-safe and free of heap allocation inside the inner block loop.</p>
 */
public final class FoldBeds {

    private static final int GROUP_SIZE = 8;
    private static final int GROUP_SHIFT = 3;
    private static final int GROUP_MASK = GROUP_SIZE - 1;
    private static final int GROUP_CACHE_SIZE = 4;
    private static final int GROUP_CACHE_MASK = GROUP_CACHE_SIZE - 1;
    private static final int EDGE_CACHE_SIZE = 16;
    private static final int EDGE_CACHE_MASK = EDGE_CACHE_SIZE - 1;

    /**
     * Nominal stratigraphic span per group of eight beds, in multiples of {@code thick}. Set below
     * 8.0 to offset the fraction of lens beds pinched out at any column so the observed mean bed
     * thickness matches {@code thick}.
     */
    private static final double GROUP_SPAN_UNITS = 6.72;

    /** Fault plane spacing in blocks for each of the two orthogonal fault sets. */
    private static final double FAULT_SPACING = 380.0;
    private static final double FAULT_JITTER = 0.20;

    /** Minimum vertical thickness in blocks at which a lens tip snaps to zero to avoid specks. */
    private static final double LENS_TIP_CUTOFF = 1.30;

    private static final long HASH_MUL_X = 0x9E3779B97F4A7C15L;
    private static final long HASH_MUL_Z = 0xC2B2AE3D27D4EB4FL;

    private static final long SALT_FAULT_ANGLE = 0x517CC1B727220A95L;
    private static final long SALT_FAULT_SET1  = 0x243F6A8885A308D3L;
    private static final long SALT_FAULT_SET2  = 0x13198A2E03707344L;
    private static final long SALT_FAULT_SHIFT = 0xA4093822299F31D0L;
    private static final long SALT_GROUP       = 0x082EFA98EC4E6C89L;
    private static final long SALT_LENS_PICK   = 0x452821E638D01377L;
    private static final long SALT_LENS_NOISE  = 0xBE5466CF34E90C6CL;
    private static final long SALT_LENS_ACROSS = 0xC0AC29B7C97C50DDL;
    private static final long SALT_LENS_SPLIT  = 0x3F84D5B5B5470917L;
    private static final long SALT_WANDER_1    = 0x9216D5D98979FB1BL;
    private static final long SALT_WANDER_2    = 0xD1310BA698DFB5ACL;
    private static final long SALT_WANDER_META = 0x2FFD72DBD01ADFB7L;
    private static final long SALT_TONGUE      = 0xB8E1AFED6A267E96L;
    private static final long SALT_BED_ID      = 0xBA7C9045F12C7F99L;

    /** Precomputed fault-set orientations between 20 and 67 degrees to avoid trig per column. */
    private static final double[] FAULT_COS = new double[16];
    private static final double[] FAULT_SIN = new double[16];

    static {
        for (int i = 0; i < 16; i++) {
            double rad = (20.0 + i * (47.0 / 16.0)) * (StrictMath.PI / 180.0);
            FAULT_COS[i] = StrictMath.cos(rad);
            FAULT_SIN[i] = StrictMath.sin(rad);
        }
    }

    private FoldBeds() {}

    /**
     * Column-local working data prepared once per {@code (x, z)} by {@link #at} and reused across
     * all vertical {@link #bed} queries in that column.
     *
     * <p>Holding small direct-mapped caches for recent bed groups and bed boundaries inside
     * {@code Place} lets sequential and random-access vertical scans avoid repeated noise
     * evaluation without allocating on the heap or sharing state across threads.</p>
     */
    public static final class Place {
        long seed;
        int x;
        int z;
        double totalOffset;
        double across;

        // Active stack parameters and generation counter to invalidate caches in O(1).
        long cSalt;
        double cThick;
        int gen;

        // Scalar fast path for the bed most recently hit in this column.
        boolean fastValid;
        double fastBot;
        double fastTop;
        long fastId;
        double fastBotTongueLo;
        double fastBotTongueHi;
        long fastBotTongueId;
        double fastTopTongueLo;
        double fastTopTongueHi;
        long fastTopTongueId;

        // Direct-mapped cache of 8-bed stratigraphic groups (base edges and lens flags).
        final int[] grpGen = new int[GROUP_CACHE_SIZE];
        final int[] grpIdx = new int[GROUP_CACHE_SIZE];
        final double[] grpEdges = new double[GROUP_CACHE_SIZE * (GROUP_SIZE + 1)];
        final byte[] grpLens = new byte[GROUP_CACHE_SIZE * GROUP_SIZE];
        // Scratch buffers used only during group construction so no heap allocation ever occurs.
        final double[] tmpWeights = new double[GROUP_SIZE];
        final int[] tmpOrder = new int[GROUP_SIZE];

        // Direct-mapped cache of evaluated boundaries at this column.
        final int[] edgeGen = new int[EDGE_CACHE_SIZE];
        final int[] edgeIdx = new int[EDGE_CACHE_SIZE];
        final double[] edgeY = new double[EDGE_CACHE_SIZE];
        final double[] edgeUpLo = new double[EDGE_CACHE_SIZE];
        final double[] edgeUpHi = new double[EDGE_CACHE_SIZE];
        final int[] edgeUpBed = new int[EDGE_CACHE_SIZE];
        final double[] edgeDnLo = new double[EDGE_CACHE_SIZE];
        final double[] edgeDnHi = new double[EDGE_CACHE_SIZE];
        final int[] edgeDnBed = new int[EDGE_CACHE_SIZE];
        final byte[] edgeHasTongue = new byte[EDGE_CACHE_SIZE];

        /** The fold's height this place was made for: with the seed and the column, what tells it from another. */
        private double raised = Double.NaN;

        /** Creates an empty reusable column workspace. */
        public Place() {}

        /** Whether this place was made for this column, so that it need not be made again for its next block. */
        boolean is(long seed, int x, int z, double foldOffset) {
            return this.x == x && this.z == z && this.seed == seed && raised == foldOffset;
        }

        void invalidateCaches() {
            fastValid = false;
            int next = gen + 1;
            if (next == 0) {
                for (int i = 0; i < GROUP_CACHE_SIZE; i++) {
                    grpGen[i] = 0;
                }
                for (int i = 0; i < EDGE_CACHE_SIZE; i++) {
                    edgeGen[i] = 0;
                }
                next = 1;
            }
            gen = next;
        }
    }

    /**
     * Prepares column data for block column {@code (x, z)} with the caller's fold elevation and
     * across-strike coordinate.
     *
     * <p>Brittle fault displacement is resolved here once per column and folded directly into the
     * column's stratigraphic offset so {@link #bed} pays zero fault overhead per block. Individual
     * bed boundaries are evaluated on demand and cached inside {@code Place} so no work is wasted
     * on strata the column never visits. Passing a previously returned {@code Place} as
     * {@code reuse} avoids all heap allocation.</p>
     *
     * @param seed       world seed
     * @param x          block x coordinate (supported up to plus or minus 30 million)
     * @param z          block z coordinate (supported up to plus or minus 30 million)
     * @param foldOffset smooth vertical displacement of the fold waves at {@code (x, z)}
     * @param across     distance in blocks perpendicular to the strike of the folds
     * @param reuse      optional {@link Place} instance to overwrite, or {@code null} to allocate
     * @return populated {@link Place} ready for {@link #bed} queries in this column
     */
    public static Place at(long seed, int x, int z, double foldOffset, double across, Place reuse) {
        Place p = (reuse != null) ? reuse : new Place();
        p.seed = seed;
        p.x = x;
        p.z = z;
        p.across = across;
        p.raised = foldOffset;
        p.invalidateCaches();

        long ah = SeedHash.mix(seed ^ SALT_FAULT_ANGLE);
        int angIdx = (int) (ah & 15L);
        double c = FAULT_COS[angIdx];
        double s = FAULT_SIN[angIdx];
        double u = x * c + z * s;
        double v = -x * s + z * c;

        double faultShift = evalFaultShift(seed, SALT_FAULT_SET1, u)
                          + evalFaultShift(seed, SALT_FAULT_SET2, v);
        p.totalOffset = foldOffset + faultShift;
        return p;
    }

    /**
     * Returns the identifier of the folded rock bed containing block height {@code y} in column
     * {@code p}.
     *
     * <p>Every block belonging to the same geological bed returns the same {@code long}, while
     * neighbouring beds return well-separated hashes suitable for direct modulo indexing into a
     * rock palette. Calls allocate nothing and typically hit the scalar single-bed cache in a few
     * nanoseconds.</p>
     *
     * @param salt  lithology salt separating independent bed stacks
     * @param p     column state prepared by {@link #at}
     * @param y     block elevation
     * @param thick nominal bed thickness in blocks (typically 24; supported from 6 to 96)
     * @return well-separated deterministic bed identifier
     */
    public static long bed(long salt, Place p, int y, double thick) {
        double s = y + p.totalOffset;

        if (p.fastValid && p.cSalt == salt && p.cThick == thick && s >= p.fastBot && s < p.fastTop) {
            if (s < p.fastBotTongueHi && s >= p.fastBotTongueLo) {
                return p.fastBotTongueId;
            }
            if (s >= p.fastTopTongueLo && s < p.fastTopTongueHi) {
                return p.fastTopTongueId;
            }
            return p.fastId;
        }
        return bedSlow(salt, p, s, thick);
    }

    private static long bedSlow(long salt, Place p, double s, double thick) {
        if (p.cSalt != salt || p.cThick != thick) {
            p.cSalt = salt;
            p.cThick = thick;
            p.invalidateCaches();
        }

        double span = GROUP_SPAN_UNITS * thick;
        int m = (int) Math.floor(s / span);
        int gSlot = getGroup(p, m);
        int gOff = gSlot * (GROUP_SIZE + 1);

        // Locate nominal bed within the 8-bed group before stepping across actual wandered edges.
        int local = 0;
        while (local < GROUP_SIZE - 1 && p.grpEdges[gOff + local + 1] <= s) {
            local++;
        }
        int k = (m << GROUP_SHIFT) + local;

        int botSlot = getEdge(p, k);
        double botY = p.edgeY[botSlot];
        int topSlot;
        double topY;

        if (s < botY) {
            // The top goes down with the bottom: it is always the edge right over bed k, so the range kept is this bed's
            // alone and a block has the same bed from whichever side the column is read.
            do {
                topSlot = botSlot;
                topY = botY;
                k--;
                botSlot = getEdge(p, k);
                botY = p.edgeY[botSlot];
            } while (s < botY);
        } else {
            topSlot = getEdge(p, k + 1);
            topY = p.edgeY[topSlot];
            while (s >= topY) {
                k++;
                botSlot = topSlot;
                botY = topY;
                topSlot = getEdge(p, k + 1);
                topY = p.edgeY[topSlot];
            }
        }

        // Populate interfingering tongues on the two enclosing boundaries of bed k.
        ensureTongue(p, k, botSlot);
        ensureTongue(p, k + 1, topSlot);

        long id = bedId(p.seed, salt, k);
        p.fastBot = botY;
        p.fastTop = topY;
        p.fastId = id;

        if (p.edgeUpLo[botSlot] < p.edgeUpHi[botSlot]) {
            p.fastBotTongueLo = p.edgeUpLo[botSlot];
            p.fastBotTongueHi = p.edgeUpHi[botSlot];
            p.fastBotTongueId = bedId(p.seed, salt, p.edgeUpBed[botSlot]);
        } else {
            p.fastBotTongueLo = 1.0;
            p.fastBotTongueHi = -1.0;
            p.fastBotTongueId = id;
        }

        if (p.edgeDnLo[topSlot] < p.edgeDnHi[topSlot]) {
            p.fastTopTongueLo = p.edgeDnLo[topSlot];
            p.fastTopTongueHi = p.edgeDnHi[topSlot];
            p.fastTopTongueId = bedId(p.seed, salt, p.edgeDnBed[topSlot]);
        } else {
            p.fastTopTongueLo = 1.0;
            p.fastTopTongueHi = -1.0;
            p.fastTopTongueId = id;
        }

        p.fastValid = true;

        if (s < p.fastBotTongueHi && s >= p.fastBotTongueLo) {
            return p.fastBotTongueId;
        }
        if (s >= p.fastTopTongueLo && s < p.fastTopTongueHi) {
            return p.fastTopTongueId;
        }
        return id;
    }

    private static long bedId(long seed, long salt, int k) {
        return SeedHash.mix((seed ^ salt ^ SALT_BED_ID) ^ (k * HASH_MUL_X));
    }

    // -------------------------------------------------------------------------
    // Small brittle faults (Rule 4)
    // -------------------------------------------------------------------------

    private static double evalFaultShift(long seed, long setSalt, double coord) {
        int k = (int) Math.floor(coord / FAULT_SPACING);
        if (coord < faultPos(seed, setSalt, k)) {
            k--;
        } else if (coord >= faultPos(seed, setSalt, k + 1)) {
            k++;
        }
        return faultBlockShift(seed, setSalt, k);
    }

    private static double faultPos(long seed, long setSalt, int k) {
        long h = SeedHash.mix(seed ^ setSalt ^ (k * HASH_MUL_X));
        double jitter = signedRand(h) * FAULT_JITTER;
        return (k + 0.5 + jitter) * FAULT_SPACING;
    }

    /**
     * Bounded O(1) vertical throw for fault block {@code k}. Even blocks sit inside [-3, +3] and
     * odd blocks step 3.4 to 9.6 blocks above or below both adjacent even blocks, so every single
     * fault plane produces a crisp 3 to 10 block vertical offset without random-walk drift.
     */
    private static double faultBlockShift(long seed, long setSalt, int k) {
        long base = seed ^ setSalt ^ SALT_FAULT_SHIFT;
        if ((k & 1) == 0) {
            int m = k >> 1;
            return 3.0 * signedRand(SeedHash.mix(base ^ (m * HASH_MUL_Z)));
        }
        int m = (k - 1) >> 1;
        double sLo = 3.0 * signedRand(SeedHash.mix(base ^ (m * HASH_MUL_Z)));
        double sHi = 3.0 * signedRand(SeedHash.mix(base ^ ((m + 1) * HASH_MUL_Z)));
        double lo = Math.min(sLo, sHi);
        double hi = Math.max(sLo, sHi);

        long h = SeedHash.mix(base ^ (k * HASH_MUL_X));
        double r = SeedHash.rand01(h);
        if ((h & 1L) == 0L) {
            double minV = hi + 3.4;
            double maxV = lo + 9.6;
            return minV + r * (maxV - minV);
        } else {
            double minV = hi - 9.6;
            double maxV = lo - 3.4;
            return minV + r * (maxV - minV);
        }
    }

    // -------------------------------------------------------------------------
    // Stratigraphic bed groups and base thickness distribution (Rules 1 & 2)
    // -------------------------------------------------------------------------

    private static long lensRank(long seed, long salt, int k) {
        return SeedHash.mix(seed ^ salt ^ SALT_LENS_PICK ^ (k * HASH_MUL_X));
    }

    private static int getGroup(Place p, int m) {
        int slot = m & GROUP_CACHE_MASK;
        if (p.grpGen[slot] == p.gen && p.grpIdx[slot] == m) {
            return slot;
        }
        buildGroup(p, m, slot);
        return slot;
    }

    private static void buildGroup(Place p, int m, int slot) {
        long seed = p.seed;
        long salt = p.cSalt;
        double thick = p.cThick;
        int baseK = m << GROUP_SHIFT;

        // Selecting strict local minima of a per-bed hash makes exactly one third of all beds
        // lenses and guarantees that no two adjacent beds are ever both lenses.
        int lensOff = slot << GROUP_SHIFT;
        long rPrev = lensRank(seed, salt, baseK - 1);
        long rCur = lensRank(seed, salt, baseK);
        for (int j = 0; j < GROUP_SIZE; j++) {
            long rNext = lensRank(seed, salt, baseK + j + 1);
            boolean lens = Long.compareUnsigned(rCur, rPrev) < 0
                        && Long.compareUnsigned(rCur, rNext) < 0;
            p.grpLens[lensOff + j] = lens ? (byte) 1 : (byte) 0;
            rPrev = rCur;
            rCur = rNext;
        }

        // Draw a varied mix of thin (3..8 blocks at thick=24), medium and thick beds.
        long h = SeedHash.mix(seed ^ salt ^ SALT_GROUP ^ (m * HASH_MUL_X));
        double[] w = p.tmpWeights;
        int[] order = p.tmpOrder;
        double sum = 0.0;
        for (int j = 0; j < GROUP_SIZE; j++) {
            h = SeedHash.mix(h ^ (j * HASH_MUL_Z));
            double r = SeedHash.rand01(h);
            double v;
            if (j < 2) {
                v = 0.21 + 0.13 * r;
            } else if (j == 2) {
                v = 0.24 + 0.14 * r;
            } else if (j < 5) {
                v = 0.72 + 0.45 * r;
            } else if (j == 5) {
                v = 1.05 + 0.45 * r;
            } else {
                v = 1.38 + 0.44 * r;
            }
            w[j] = v;
            sum += v;
            order[j] = j;
        }

        // Shuffle weights using fast multiply-high range reduction (no 64-bit division).
        long sh = SeedHash.mix(h ^ 0xBF58476D1CE4E5B9L);
        for (int j = GROUP_SIZE - 1; j > 0; j--) {
            sh = SeedHash.mix(sh ^ j);
            int pick = (int) (((sh >>> 32) * (j + 1L)) >>> 32);
            int tmp = order[j];
            order[j] = order[pick];
            order[pick] = tmp;
        }

        double scale = (GROUP_SPAN_UNITS * thick) / sum;
        double[] assigned = p.grpEdges;
        int eOff = slot * (GROUP_SIZE + 1);
        for (int j = 0; j < GROUP_SIZE; j++) {
            assigned[eOff + j] = w[order[j]] * scale;
        }

        // Keep lenses thin-to-moderate so neighbours absorbing a pinched lens stay within ~2.2x thick.
        double maxLensThick = 0.85 * thick;
        for (int j = 0; j < GROUP_SIZE; j++) {
            if (p.grpLens[lensOff + j] != 0 && assigned[eOff + j] > maxLensThick) {
                int swapIdx = -1;
                double best = maxLensThick;
                for (int q = 0; q < GROUP_SIZE; q++) {
                    if (p.grpLens[lensOff + q] == 0 && assigned[eOff + q] < best) {
                        best = assigned[eOff + q];
                        swapIdx = q;
                    }
                }
                if (swapIdx >= 0) {
                    double t = assigned[eOff + j];
                    assigned[eOff + j] = assigned[eOff + swapIdx];
                    assigned[eOff + swapIdx] = t;
                }
            }
        }

        // Convert thicknesses in place into cumulative stratigraphic edge coordinates.
        double pos = m * GROUP_SPAN_UNITS * thick;
        for (int j = 0; j < GROUP_SIZE; j++) {
            double len = assigned[eOff + j];
            assigned[eOff + j] = pos;
            pos += len;
        }
        assigned[eOff + GROUP_SIZE] = (m + 1) * GROUP_SPAN_UNITS * thick;

        p.grpGen[slot] = p.gen;
        p.grpIdx[slot] = m;
    }

    private static double baseEdge(Place p, int k) {
        int slot = getGroup(p, k >> GROUP_SHIFT);
        return p.grpEdges[slot * (GROUP_SIZE + 1) + (k & GROUP_MASK)];
    }

    private static double baseThick(Place p, int k) {
        int slot = getGroup(p, k >> GROUP_SHIFT);
        int off = slot * (GROUP_SIZE + 1) + (k & GROUP_MASK);
        return p.grpEdges[off + 1] - p.grpEdges[off];
    }

    private static boolean isLensCached(Place p, int k) {
        int slot = getGroup(p, k >> GROUP_SHIFT);
        return p.grpLens[(slot << GROUP_SHIFT) + (k & GROUP_MASK)] != 0;
    }

    // -------------------------------------------------------------------------
    // Lens taper and independent edge wander (Rules 2 & 3)
    // -------------------------------------------------------------------------

    /**
     * Smooth tapering factor in [0, 1] for lens bed {@code k} at column {@code (x, z)}.
     *
     * <p>2D noise with wavelength 65 to 140 blocks causes lenses to pinch out smoothly along the
     * strike within roughly 60 to 250 blocks. A gentle across-strike term elongates lenses
     * slightly along strike, and snapping sub-1.3-block feather tips cleanly to zero avoids
     * isolated single-block specks past the wedge tip.</p>
     */
    private static double lensFactor(Place p, int k, double baseThickness) {
        long h = SeedHash.mix(p.seed ^ p.cSalt ^ SALT_LENS_NOISE ^ (k * HASH_MUL_X));
        double wave = 65.0 + 75.0 * SeedHash.rand01(h);
        double invW = 1.0 / wave;

        long s2d = SeedHash.mix(h ^ 0x517CC1B727220A95L);
        long s1d = SeedHash.mix(h ^ SALT_LENS_ACROSS);
        double n2 = noise2(p.x * invW, p.z * invW, s2d);
        double n1 = noise1(p.across * (invW * 1.10), s1d);
        double n = 0.82 * n2 + 0.18 * n1;

        // Linear ramp from 0 at n = -0.06 to 1 at n = +0.44 for a crisp geological wedge taper.
        double f = (n + 0.06) * 2.0;
        if (f <= 0.0) {
            return 0.0;
        }
        if (f >= 1.0) {
            return 1.0;
        }
        double tipCutoff = Math.min(LENS_TIP_CUTOFF, 0.12 * p.cThick);
        if (f * baseThickness < tipCutoff) {
            return 0.0;
        }
        return f;
    }

    private static double lensSplit(long seed, long salt, int k) {
        long h = SeedHash.mix(seed ^ salt ^ SALT_LENS_SPLIT ^ (k * HASH_MUL_Z));
        return 0.35 + 0.30 * SeedHash.rand01(h);
    }

    /**
     * Independent two-octave edge wander for boundary {@code k}: +-2 to 5 blocks over 10 to 40
     * blocks of horizontal distance, scaled down only when the overall bed thickness is small.
     */
    private static double rawEdgeWander(Place p, int k) {
        long hm = SeedHash.mix(p.seed ^ p.cSalt ^ SALT_WANDER_META ^ (k * HASH_MUL_X));
        double r0 = SeedHash.rand01(hm);
        long hm2 = SeedHash.mix(hm ^ 0x94D049BB133111EBL);
        double r1 = SeedHash.rand01(hm2);
        long hm3 = SeedHash.mix(hm2 ^ 0xBF58476D1CE4E5B9L);
        double r2 = SeedHash.rand01(hm3);

        double invW1 = 1.0 / (22.0 + 16.0 * r0); // 22..38 blocks
        double invW2 = 1.0 / (10.0 + 6.0 * r1);  // 10..16 blocks
        double amp = 4.2 + 2.0 * r2;             // typical peak +-3.0..4.8 blocks
        double thickScale = Math.min(1.0, p.cThick / 14.0);

        long s1 = SeedHash.mix(hm ^ SALT_WANDER_1);
        long s2 = SeedHash.mix(hm2 ^ SALT_WANDER_2);
        double n1 = noise2(p.x * invW1, p.z * invW1, s1);
        double n2 = noise2(p.x * invW2, p.z * invW2, s2);
        return (0.68 * n1 + 0.32 * n2) * amp * thickScale;
    }

    /**
     * Returns the cache slot for boundary {@code k}. When {@code k} borders a lens bed, both
     * boundaries of that lens are computed together and cached in one pass so lens and wander
     * noise are never evaluated twice for the same lens.
     */
    private static int getEdge(Place p, int k) {
        int slot = k & EDGE_CACHE_MASK;
        if (p.edgeGen[slot] == p.gen && p.edgeIdx[slot] == k) {
            return slot;
        }
        if (isLensCached(p, k)) {
            populateLensEdges(p, k);
            return slot;
        }
        if (isLensCached(p, k - 1)) {
            populateLensEdges(p, k - 1);
            return slot;
        }

        // Neither adjacent bed is a lens: baseThickness is a guaranteed lower bound on actual
        // post-lens room because non-lens beds only stay constant or expand when neighbours pinch.
        double posCur = baseEdge(p, k);
        double roomBelow = baseThick(p, k - 1);
        double roomAbove = baseThick(p, k);
        double w = rawEdgeWander(p, k);
        double y = posCur + clamp(w, -0.36 * roomBelow, 0.36 * roomAbove);

        p.edgeGen[slot] = p.gen;
        p.edgeIdx[slot] = k;
        p.edgeY[slot] = y;
        p.edgeHasTongue[slot] = 0;
        return slot;
    }

    /**
     * Evaluates and caches both the bottom ({@code lensK}) and top ({@code lensK + 1}) boundaries
     * of lens bed {@code lensK} in one pass.
     *
     * <p>Clamping against the neighbouring non-lens beds' base thicknesses guarantees
     * {@code edgeY(k) <= edgeY(k + 1)} everywhere in O(1) without querying adjacent lenses, and
     * blending both edges toward a shared seam wander as {@code f -> 0} ensures a seamless taper
     * with no crossing edges.</p>
     */
    private static void populateLensEdges(Place p, int lensK) {
        int gSlot = getGroup(p, lensK >> GROUP_SHIFT);
        int off = gSlot * (GROUP_SIZE + 1) + (lensK & GROUP_MASK);
        double baseBot = p.grpEdges[off];
        double baseTop = p.grpEdges[off + 1];
        double bt = baseTop - baseBot;

        double f = lensFactor(p, lensK, bt);
        double split = lensSplit(p.seed, p.cSalt, lensK);
        double posBot = baseBot + (1.0 - f) * split * bt;
        double posTop = baseTop - (1.0 - f) * (1.0 - split) * bt;
        double lensThick = posTop - posBot;

        // Neighbouring beds (lensK - 1 and lensK + 1) are guaranteed non-lenses, so their base
        // thicknesses are conservative lower bounds on their post-lens room.
        double roomBelow = baseThick(p, lensK - 1);
        double roomAbove = baseThick(p, lensK + 1);

        double wBot = rawEdgeWander(p, lensK);
        double wTop = rawEdgeWander(p, lensK + 1);
        double wMid = 0.5 * (wBot + wTop);
        double wMidClamped = clamp(wMid, -0.30 * roomBelow, 0.30 * roomAbove);

        double yBot;
        double yTop;
        if (f <= 0.0) {
            yBot = posBot + wMidClamped;
            yTop = yBot;
        } else {
            double rawHalfDiff = f * 0.5 * (wTop - wBot);
            double maxDiff = Math.min(0.32 * lensThick, 0.08 * Math.min(roomBelow, roomAbove));
            double halfDiff = clamp(rawHalfDiff, -maxDiff, maxDiff);
            yBot = posBot + wMidClamped - halfDiff;
            yTop = posTop + wMidClamped + halfDiff;
        }

        int botSlot = lensK & EDGE_CACHE_MASK;
        p.edgeGen[botSlot] = p.gen;
        p.edgeIdx[botSlot] = lensK;
        p.edgeY[botSlot] = yBot;
        p.edgeHasTongue[botSlot] = 0;

        int topSlot = (lensK + 1) & EDGE_CACHE_MASK;
        p.edgeGen[topSlot] = p.gen;
        p.edgeIdx[topSlot] = lensK + 1;
        p.edgeY[topSlot] = yTop;
        p.edgeHasTongue[topSlot] = 0;
    }

    // -------------------------------------------------------------------------
    // Interfingering tongues near bed boundaries (Rule 3)
    // -------------------------------------------------------------------------

    /**
     * Populates horizontal interfingering tongues for cached boundary {@code k}.
     *
     * <p>A tongue extends 1 to 3 blocks vertically and 5 to 20 blocks horizontally into the
     * neighbouring bed within about 3 blocks of the edge. Both the tongue and the narrow wedge of
     * host rock beneath it stay at least 1.25 blocks thick wherever present, preventing isolated
     * single-block specks while remaining strictly clear of bed interiors (Rule 5).</p>
     */
    private static void ensureTongue(Place p, int k, int slot) {
        if (p.edgeHasTongue[slot] != 0) {
            return;
        }
        p.edgeUpLo[slot] = 1.0;
        p.edgeUpHi[slot] = -1.0;
        p.edgeDnLo[slot] = 1.0;
        p.edgeDnHi[slot] = -1.0;
        p.edgeHasTongue[slot] = 1;

        if (p.cThick < 8.0) {
            return;
        }

        double curY = p.edgeY[slot];
        double prevY = p.edgeY[getEdge(p, k - 1)];
        double nextY = p.edgeY[getEdge(p, k + 1)];

        boolean belowPinched = (curY <= prevY);
        boolean abovePinched = (nextY <= curY);

        int belowBed = belowPinched ? (k - 2) : (k - 1);
        int aboveBed = abovePinched ? (k + 1) : k;

        double thickBelow = belowPinched ? baseThick(p, k - 2) : (curY - prevY);
        double thickAbove = abovePinched ? baseThick(p, k + 1) : (nextY - curY);

        // When a lens is pinched out, boundaries k-1 and k share the same seam: use canonical k.
        int canonK = abovePinched ? (k + 1) : k;
        long th = SeedHash.mix(p.seed ^ p.cSalt ^ SALT_TONGUE ^ (canonK * HASH_MUL_X));
        double invWave = 1.0 / (11.0 + 8.0 * SeedHash.rand01(th)); // lobes ~5..20 blocks long
        long tSeed = SeedHash.mix(th ^ 0xD6E8FEB86659FD93L);
        double g = noise2(p.x * invWave, p.z * invWave, tSeed);

        if (g > 0.22 && !abovePinched && thickAbove >= 8.0 && thickBelow >= 3.8) {
            double t = Math.min(1.0, (g - 0.22) * (1.0 / 0.45));
            double topReach = 2.55 + 0.45 * t; // 2.55..3.00 blocks from edge
            if (g >= 0.50) {
                p.edgeUpLo[slot] = curY;
                p.edgeUpHi[slot] = curY + topReach;
            } else {
                double gap = 1.22 + 0.12 * (1.0 - (g - 0.22) * (1.0 / 0.28));
                p.edgeUpLo[slot] = curY + gap;
                p.edgeUpHi[slot] = curY + topReach;
            }
            p.edgeUpBed[slot] = belowBed;
        } else if (g < -0.22 && !belowPinched && thickBelow >= 8.0 && thickAbove >= 3.8) {
            double t = Math.min(1.0, (-g - 0.22) * (1.0 / 0.45));
            double botReach = 2.55 + 0.45 * t; // 2.55..3.00 blocks from edge
            if (g <= -0.50) {
                p.edgeDnLo[slot] = curY - botReach;
                p.edgeDnHi[slot] = curY;
            } else {
                double gap = 1.22 + 0.12 * (1.0 - (-g - 0.22) * (1.0 / 0.28));
                p.edgeDnLo[slot] = curY - botReach;
                p.edgeDnHi[slot] = curY - gap;
            }
            p.edgeDnBed[slot] = aboveBed;
        }
    }

    // -------------------------------------------------------------------------
    // Precision-safe noise and math helpers
    // -------------------------------------------------------------------------

    /** Smooth 2D cubic-Hermite value noise in [-1, +1) safe at coordinates up to +-30 million. */
    private static double noise2(double wx, double wz, long seed) {
        int ix = (int) Math.floor(wx);
        int iz = (int) Math.floor(wz);
        double fx = wx - ix;
        double fz = wz - iz;
        double ux = fx * fx * (3.0 - 2.0 * fx);
        double uz = fz * fz * (3.0 - 2.0 * fz);

        long hx0 = seed ^ (ix * HASH_MUL_X);
        long hx1 = seed ^ ((ix + 1) * HASH_MUL_X);
        long hz0 = iz * HASH_MUL_Z;
        long hz1 = (iz + 1) * HASH_MUL_Z;

        double v00 = signedRand(SeedHash.mix(hx0 ^ hz0));
        double v10 = signedRand(SeedHash.mix(hx1 ^ hz0));
        double v01 = signedRand(SeedHash.mix(hx0 ^ hz1));
        double v11 = signedRand(SeedHash.mix(hx1 ^ hz1));

        double a = v00 + (v10 - v00) * ux;
        double b = v01 + (v11 - v01) * ux;
        return a + (b - a) * uz;
    }

    /** Smooth 1D cubic-Hermite value noise in [-1, +1) safe at large coordinates. */
    private static double noise1(double w, long seed) {
        int i = (int) Math.floor(w);
        double f = w - i;
        double u = f * f * (3.0 - 2.0 * f);
        double v0 = signedRand(SeedHash.mix(seed ^ (i * HASH_MUL_X)));
        double v1 = signedRand(SeedHash.mix(seed ^ ((i + 1) * HASH_MUL_X)));
        return v0 + (v1 - v0) * u;
    }

    /** Uniform double in [-1, +1) from a well-mixed 64-bit hash. */
    private static double signedRand(long h) {
        return (h >> 11) * 0x1.0p-52;
    }

    private static double clamp(double v, double lo, double hi) {
        return (v < lo) ? lo : ((v > hi) ? hi : v);
    }
}
