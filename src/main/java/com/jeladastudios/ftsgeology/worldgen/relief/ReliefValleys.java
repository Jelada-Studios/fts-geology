// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.hydrology.DrainageLattice;
import com.jeladastudios.ftsgeology.util.SetCache;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The valleys the water has cut (round 167, phase 3): the drainage of the uncut ground worked out on a lattice, and the
 * ground brought down to what a river and its slopes leave of it.
 *
 * <p>A river's bed, in balance between the ground rising and the river cutting it down (the stream power law), falls
 * more gently the more water it carries: its slope goes as the catchment to the power -0.45, steeper on hard rock and
 * where the ground rises fast, gentler on soft ground. Worked from the sea up the drainage tree, node by node, that
 * gives every river its long profile: steep headwaters, a long gentle lower course. No bed is laid higher than the ground
 * it crosses, so a lake keeps its basin and a gorge is cut only where the profile runs under the hills.</p>
 *
 * <p>Away from its bed a valley's sides rise at the steepest slope the rock there holds (threshold hillslopes): steep
 * in a mountain belt, gentle on a plain. The ground is the lower of what the plates and the texture made it and that
 * valley surface: where a mountain stood above the slopes its valleys allow, it is cut back to them, and its crests
 * are left where the slopes of two valleys meet. The valleys join as the rivers do, so they make one network from the
 * smallest gully to the sea, which is what tiled texture alone could not.</p>
 *
 * <p>Every answer is a pure function of the place: the lattice is the world's, worked out the same whichever chunk
 * asks first.</p>
 */
final class ReliefValleys {

    private ReliefValleys() {}

    /** Blocks between the lattice's nodes. */
    static final double CELL = 64.0;
    /** The most nodes a catchment counts. */
    private static final int AREA_CAP = 16000;
    /**
     * Nodes of catchment a valley is cut from: about sixteen square kilometres. The smaller valleys are the texture's;
     * cut from every node, the lattice's own straight edges combed the hills into ridges along its axes.
     */
    private static final int CHANNEL = 40;
    /**
     * And in high mountains about six: a young belt is cut by valleys every two or three kilometres, ridge after
     * ridge, and with only the big ones cut its slopes between were the texture's hummocks.
     */
    private static final int MOUNTAIN_CHANNEL = 15;
    /** How far from its bed a valley's side may reach, in blocks. */
    static final double REACH = 640.0;
    /**
     * Reads of a tile's runs one column at a time after which their index is worth working out: it costs about what
     * a hundred reads over every run do (each run is placed in the squares it can reach).
     */
    private static final int INDEXED_AFTER = 96;
    /** How far and over what length the valleys are bent from the lattice's lines, in blocks. */
    private static final double BEND = 70, BEND_SCALE = 1100;
    /** And bent again over a shorter length, so a crest or a side a kilometre or two long does not run straight. */
    private static final double KINK = 30, KINK_SCALE = 400;
    /** The share of the reach by which every valley has climbed out onto the ground it cuts. */
    private static final double CLOSE = 0.9;
    /** Square kilometres a node drains. */
    private static final double NODE_KM2 = CELL * CELL * ReliefGround.METRES_PER_BLOCK * ReliefGround.METRES_PER_BLOCK / 1e6;

    /**
     * The channel steepness of each kind of country at a square kilometre of catchment. A young belt's streams fall
     * steeply (a steepness index of 300 m^0.9 and more in the Alps and the Himalaya, 0.6 at a square kilometre): at
     * half that, every head stood low and the belt was cut down to rolling hills between its valleys. A plain's big
     * rivers fall a metre or two a kilometre (the Great Plains', the Danube's on its plain): at less, a plain standing a
     * few hundred metres over the sea had them cut into it two hundred metres deep, a plateau of V valleys.
     */
    private static final double[] STEEPNESS = {0.05, 0.075, 0.1, 0.22, 0.6};
    /** How far and over what length the drainage's reading of the ground is bent, in blocks. */
    private static final double DRAIN_WARP = 90, DRAIN_WARP_SCALE = 650;
    /**
     * And swung over kilometres, so a river crossing a broad slope bends with it instead of running down the lattice's
     * axis for ten kilometres and turning a right angle where the slope does.
     */
    private static final double DRAIN_SWING = 280, DRAIN_SWING_SCALE = 2600;
    /**
     * How freely the water picks its way down the lattice ({@link DrainageLattice}): any edge down, weighted by its slope
     * squared. With the steepest edge always, a river on a broad even plain ran down one axis of the lattice for forty
     * kilometres, and the streams beside it ran beside it the whole way, combed.
     */
    private static final double WANDER = 2.0;
    /** How rough each kind of country is as the drainage reads it, in blocks. */
    private static final double[] ROUGH = {0.15, 0.6, 2.0, 5.0, 9.0};
    /**
     * The steepest slope each kind of country's valley sides hold. A young range's are some 35 degrees (the Alps',
     * the Caucasus'); at 27 its valleys were broad and its slopes the texture's.
     */
    private static final double[] SIDES = {0.12, 0.18, 0.26, 0.36, 0.7};

    private static volatile DrainageLattice lattice;
    private static volatile long forSeed = Long.MIN_VALUE;

    /**
     * Long profiles already worked out, by node: blocks, the least recently asked first. Keyed by boxed node keys, whose
     * hash is the two indices' exclusive or, a region's nodes filled a few hash buckets each and the map searched them
     * as trees (round 206); at a million and a half entries it also took some hundred megabytes.
     */
    private static final it.unimi.dsi.fastutil.longs.Long2FloatLinkedOpenHashMap PROFILE =
            new it.unimi.dsi.fastutil.longs.Long2FloatLinkedOpenHashMap(1 << 16);
    private static final int PROFILE_KEPT = 1_500_000;

    static {
        PROFILE.defaultReturnValue(Float.NaN);
    }

    private static final ThreadLocal<double[][]> SCRATCH =
            ThreadLocal.withInitial(() -> new double[][] {new double[LargeForm.FIELDS], new double[ReliefGround.CLASSES]});

    /** The uncut ground, as the lattice reads it. */
    private static final DrainageLattice.Ground UNCUT = new DrainageLattice.Ground() {
        @Override
        public double heightAt(int x, int z) {
            // The broad shape, roughened as much as the country is rough: on a smooth slope every node took the same
            // corner of its cell and the rivers ran down it in dead-straight parallels.
            double[][] s = SCRATCH.get();
            // And bent a little, so the way down a broad slope wanders as a real plain's rivers do instead of
            // following the slope's fall line in parallels.
            long seed = Relief.seed();
            int wx = x + (int) Math.round(DRAIN_WARP * Simplex.fbm(seed ^ 0x1D5AL, x, z, DRAIN_WARP_SCALE, 2, 0.5)
                    + DRAIN_SWING * Simplex.noise(seed ^ 0x4E0BL, x, z, DRAIN_SWING_SCALE));
            int wz = z + (int) Math.round(DRAIN_WARP * Simplex.fbm(seed ^ 0x7C33L, x, z, DRAIN_WARP_SCALE, 2, 0.5)
                    + DRAIN_SWING * Simplex.noise(seed ^ 0x13E5L, x, z, DRAIN_SWING_SCALE));
            double base = FillEdges.straight(() -> ReliefGround.metres(seed, Relief.params(), wx, wz, s[0], s[1], false));
            double amp = 0;
            for (int c = 0; c < ReliefGround.CLASSES; c++) amp += s[1][c] * ROUGH[c];
            return ReliefGround.blocks(base) + amp * 2.5 * Simplex.fbm(Relief.seed() ^ 0x40A6L, x, z, 220, 2, 0.5);
        }

        @Override
        public boolean wet(int x, int z) {
            return heightAt(x, z) < ReliefGround.SEA - 1;
        }

        @Override
        public double heldUnder(int x, int z, double floor, double spill, int nodes) {
            // An arid hollow's lake, so the valleys run down to it and end there, as the rivers drawn do.
            return Relief.playa(x, z, floor, spill);
        }
    };

    /** The ground the drainage is worked out on, in blocks: for tools. */
    static double drainageGround(int x, int z) {
        return UNCUT.heightAt(x, z);
    }

    /**
     * Half the way from one lake to another of a different level by way of a place, in blocks, as the drainage has them;
     * {@link #REACH} where no two such lakes lie within that of it. What a plain between two lakes may be worn back by
     * from either side ({@link FillEdges}) without the two running together over it.
     */
    static double neck(double x, double z) {
        DrainageLattice l = lattice();
        int ci = (int) Math.floor(x / CELL), cj = (int) Math.floor(z / CELL), r = (int) (REACH / CELL);
        double near = REACH, level = Double.NaN;
        // The nearest lake first, then the nearest whose water stands at another height.
        for (int pass = 0; pass < 2; pass++) {
            double best = REACH, at = Double.NaN;
            for (int i = ci - r; i <= ci + r; i++) {
                for (int j = cj - r; j <= cj + r; j++) {
                    long k = DrainageLattice.key(i, j);
                    double dx = l.x(k) - x, dz = l.z(k) - z, d = Math.sqrt(dx * dx + dz * dz);
                    if (d >= best) continue;
                    double water = l.fill(k);
                    if (water - l.g(k) < 0.5 || pass == 1 && Math.abs(water - level) < 0.25) continue;
                    best = d;
                    at = water;
                }
            }
            if (Double.isNaN(at)) return REACH;
            if (pass == 1) return 0.5 * (near + best);
            near = best;
            level = at;
        }
        return REACH;
    }

    static DrainageLattice lattice() {
        long seed = Relief.seed();
        DrainageLattice l = lattice;
        if (l != null && forSeed == seed) return l;
        synchronized (ReliefValleys.class) {
            if (lattice == null || forSeed != seed) {
                lattice = new DrainageLattice(UNCUT, seed ^ 0x7A11E5L, CELL, ReliefGround.SEA - 2, 16384, AREA_CAP, WANDER).under(com.jeladastudios.ftsgeology.util.IdleHands.VALLEYS);
                forSeed = seed;
                synchronized (PROFILE) {
                    PROFILE.clear();
                }
                synchronized (TILES) {
                    TILES.clear();
                    LATELY = new SetCache<>(8);
                }
                synchronized (READINGS) {
                    READINGS.clear();
                }
            }
            return lattice;
        }
    }

    static void clear() {
        synchronized (TILES) {
            TILES.clear();
            LATELY = new SetCache<>(8);
        }
        synchronized (ReliefValleys.class) {
            lattice = null;
            forSeed = Long.MIN_VALUE;
        }
        synchronized (PROFILE) {
            PROFILE.clear();
        }
        synchronized (READINGS) {
            READINGS.clear();
        }
    }

    /** The channel steepness a kind-of-country mix holds. */
    private static double steepness(double[] classes) {
        double k = 0;
        for (int c = 0; c < ReliefGround.CLASSES; c++) k += classes[c] * STEEPNESS[c];
        return k;
    }

    /** The side slope a kind-of-country mix holds. */
    static double sides(double[] classes) {
        double k = 0;
        for (int c = 0; c < ReliefGround.CLASSES; c++) k += classes[c] * SIDES[c];
        return k;
    }

    /** A river's bed at a node, in blocks: from the sea up its drainage, never above the ground. */
    static double profile(DrainageLattice l, long k) {
        Float known = known(k);
        if (known != null) return known;
        // Down to a node already known, the sea, or a node with nowhere to go.
        it.unimi.dsi.fastutil.longs.LongArrayList path = new it.unimi.dsi.fastutil.longs.LongArrayList();
        long cur = k;
        double base;
        while (true) {
            Float f = known(cur);
            if (f != null) { base = f; break; }
            // A river ends at the sea's surface: graded to the sea floor, every valley's lower course was drowned.
            // Carried on as the float it is kept as: carried on unrounded, a bed came out a hair different as its
            // drainage was worked out fresh or read back, and so with the order the threads asked in.
            if (l.isSea(cur)) { base = (float) Math.max(l.g(cur), ReliefGround.SEA - 1); remember(cur, base); break; }
            long r = l.receiver(cur);
            if (r == Long.MIN_VALUE || path.size() > 200_000) { base = (float) l.g(cur); remember(cur, base); break; }
            path.add(cur);
            cur = r;
        }
        // How much drains through each, from the top down: a river once past the lattice's cap is past it all the way to the
        // sea. Asked from the mouth up, as the beds are worked out below, the country beside a great river was gone over
        // from its mouth to here to tell that at every node.
        for (int i = 0; i < path.size(); i++) l.area(path.getLong(i));
        double below = base;
        long down = cur;
        for (int i = path.size() - 1; i >= 0; i--) {
            long n = path.getLong(i);
            double nx = l.x(n), nz = l.z(n);
            double dx = nx - l.x(down), dz = nz - l.z(down);
            double d = Math.sqrt(dx * dx + dz * dz);
            double a = Math.max(1, l.area(n)) * NODE_KM2;
            double slope = reading(l, n, STEEP) * Math.pow(a, -0.45);
            // A lake's bed is its water: the rivers coming in are graded to it, and its floor is left as it lies.
            double top = Math.max(l.g(n), l.fill(n));
            double z = (float) Math.min(top, below + slope * d);
            remember(n, z);
            below = z;
            down = n;
        }
        // The last node worked out is this one, unless it was where the walk stopped.
        return path.isEmpty() ? base : below;
    }

    /** A node's profile if it is known, or null. A profile is never NaN: one that was would only be worked out again. */
    private static Float known(long k) {
        float z;
        synchronized (PROFILE) {
            z = PROFILE.getAndMoveToLast(k);
        }
        return Float.isNaN(z) ? null : z;
    }

    private static void remember(long k, double z) {
        synchronized (PROFILE) {
            PROFILE.putAndMoveToLast(k, (float) z);
            if (PROFILE.size() > PROFILE_KEPT) PROFILE.removeFirstFloat();
        }
    }

    /**
     * How soft the joins between valleys are, in blocks: rounded over gentle country, a knife edge in a high range,
     * where the crests between the valleys are aretes. Rounded as much there, a young range's crests were the soft
     * swells of old hills between steep sides.
     */
    private static final double SOFT = 18.0, SOFT_HIGH = 7.0;
    /**
     * How far over the floor a valley at the edge of its reach, or with its bed at the ground, counts as standing, blocks
     * (FLOOR_REACH): past the 25 the texture's fade reads, so it changes nothing there; over how many blocks of depth a
     * bed comes into the count; and how far over the lowest floor another valley's still shares its flatness.
     */
    private static final double FLOOR_FAR = 40.0, FLOOR_DEPTH = 4.0, ICE_BLEND = 8.0;
    /** The floors met at a place, which run each is, and how far off each bunch of runs lies: this thread's own arrays. */
    private static final ThreadLocal<double[][]> FLOORS = ThreadLocal.withInitial(() -> new double[3][64]);
    /** Between these side slopes the joins go from the one to the other. */
    private static final double SOFT_FROM = 0.36, SOFT_TO = 0.7;

    /**
     * The valleys round a rectangle, as short straight runs of bed. A river is drawn through the lattice's nodes not as
     * the straight edges between them -- which made a network of right angles and long dead-straight runs -- but as
     * curves through the middles of its edges, each bent at the node between: from half way along the edge into a node to
     * half way along the edge out of it. Two rivers meeting end their curves at the same middle, so they join smoothly.
     */
    static final class Channels {
        final float[] ax, az, bx, bz, za, zb, half, trough;
        /** How deep under a lake's water the drainage has the ground a run starts from, in blocks; 0 on dry ground. */
        final float[] lake;
        final int n;

        /** The lowest any run's bed lies. */
        final double low;
        /**
         * The runs in bunches of {@link #BUNCH} as they lie in the list, which is node by node and so country by country:
         * each bunch's bounds {x from, x to, z from, z to}, its lowest bed and its widest floor. A place too far off a
         * bunch for any of its runs to have a say passes over it whole ({@link #cutNear}), and takes the nearest first.
         */
        private final float[] bunches;
        private static final int BUNCH = 16;
        /**
         * What tells a run too far off to have a say, four numbers a run side by side: the middle of it {x, z}, how far its
         * floor's edge can lie from there, and its lowest bed. Most runs are passed over on these alone, and out of seven
         * arrays they were waited for.
         */
        private final float[] looks;
        /**
         * The two runs that cut deepest where a place was last read, or -1: looked at first, as the next place asked for is
         * mostly beside it, so that the rest are passed over from the start. Any thread's: a stale one costs a look.
         */
        private int deepest = -1, deeper = -1;

        Channels(float[] ax, float[] az, float[] bx, float[] bz, float[] za, float[] zb, float[] half, float[] trough,
                 float[] lake, int n) {
            this.ax = ax; this.az = az; this.bx = bx; this.bz = bz; this.za = za; this.zb = zb; this.half = half;
            this.trough = trough;
            this.lake = lake;
            this.n = n;
            double least = Double.POSITIVE_INFINITY;
            for (int i = 0; i < n; i++) least = Math.min(least, Math.min(za[i], zb[i]));
            low = least;
            looks = new float[n * 4];
            for (int i = 0, k = 0; i < n; i++, k += 4) {
                double ex = (double) bx[i] - ax[i], ez = (double) bz[i] - az[i];
                looks[k] = (float) (ax[i] + 0.5 * ex);
                looks[k + 1] = (float) (az[i] + 0.5 * ez);
                // The middle's own rounding on top of it, which counts millions of blocks out.
                looks[k + 2] = Math.nextUp((float) (half[i] + 0.5 * (Math.abs(ex) + Math.abs(ez))
                        + Math.ulp(looks[k]) + Math.ulp(looks[k + 1])));
                looks[k + 3] = Math.min(za[i], zb[i]);
            }
            bunches = new float[(n + BUNCH - 1) / BUNCH * 6];
            for (int b = 0; b < bunches.length; b += 6) {
                float x0 = Float.POSITIVE_INFINITY, x1 = Float.NEGATIVE_INFINITY, z0 = x0, z1 = x1, bed = x0, wide = 0;
                for (int i = b / 6 * BUNCH, e = Math.min(n, i + BUNCH); i < e; i++) {
                    x0 = Math.min(x0, Math.min(ax[i], bx[i]));
                    x1 = Math.max(x1, Math.max(ax[i], bx[i]));
                    z0 = Math.min(z0, Math.min(az[i], bz[i]));
                    z1 = Math.max(z1, Math.max(az[i], bz[i]));
                    bed = Math.min(bed, Math.min(za[i], zb[i]));
                    wide = Math.max(wide, half[i]);
                }
                bunches[b] = x0; bunches[b + 1] = x1; bunches[b + 2] = z0; bunches[b + 3] = z1;
                bunches[b + 4] = bed; bunches[b + 5] = wide;
            }
        }

        /** For tools: the trough share (which 0) or the floor's half width (which 1) of the run nearest here. */
        double nearest(double x, double z, int which) {
            long seed = Relief.seed();
            double wx = x + BEND * Simplex.fbm(seed ^ 0x3B1DL, x, z, BEND_SCALE, 2, 0.5)
                    + KINK * Simplex.noise(seed ^ 0x2C4FL, x, z, KINK_SCALE);
            z = z + BEND * Simplex.fbm(seed ^ 0x5E77L, x, z, BEND_SCALE, 2, 0.5)
                    + KINK * Simplex.noise(seed ^ 0x6A91L, x, z, KINK_SCALE);
            x = wx;
            double best = Double.MAX_VALUE, v = 0;
            for (int i = 0; i < n; i++) {
                double ex = bx[i] - ax[i], ez = bz[i] - az[i];
                double len2 = ex * ex + ez * ez;
                double t = len2 > 0 ? ((x - ax[i]) * ex + (z - az[i]) * ez) / len2 : 0;
                t = t < 0 ? 0 : t > 1 ? 1 : t;
                double px = ax[i] + t * ex - x, pz = az[i] + t * ez - z, d2 = px * px + pz * pz;
                if (d2 < best) {
                    best = d2;
                    v = which == 0 ? trough[i] : half[i];
                }
            }
            return v;
        }

        /**
         * How far a place lies from the edge of the nearest valley's floor, in blocks, 0 on the floor itself, and half that
         * floor's width: into {@code out}. {@link #REACH} and none where no valley's reach comes this far.
         */
        void floorAt(double x, double z, double[] out) {
            long seed = Relief.seed();
            double wx = x + BEND * Simplex.fbm(seed ^ 0x3B1DL, x, z, BEND_SCALE, 2, 0.5)
                    + KINK * Simplex.noise(seed ^ 0x2C4FL, x, z, KINK_SCALE);
            z = z + BEND * Simplex.fbm(seed ^ 0x5E77L, x, z, BEND_SCALE, 2, 0.5)
                    + KINK * Simplex.noise(seed ^ 0x6A91L, x, z, KINK_SCALE);
            x = wx;
            Index index = own;
            if (index == null && bounded) index = own = index(x0, z0, x1, z1);
            int at = index == null ? -1 : index.square(x, z), from = at < 0 ? 0 : index.starts[at];
            int to = at < 0 ? n : index.starts[at + 1];
            double best = REACH, wide = 0;
            for (int r = from; r < to; r++) {
                int i = at < 0 ? r : index.runs[r];
                double ex = bx[i] - ax[i], ez = bz[i] - az[i];
                double len2 = ex * ex + ez * ez;
                double t = len2 > 0 ? ((x - ax[i]) * ex + (z - az[i]) * ez) / len2 : 0;
                t = t < 0 ? 0 : t > 1 ? 1 : t;
                double px = ax[i] + t * ex - x, pz = az[i] + t * ez - z, off = Math.sqrt(px * px + pz * pz) - half[i];
                // On the floors of two rivers at once, the wider one's.
                if (off < best && (off > 0 || best > 0 || half[i] > wide)) {
                    best = Math.max(0.0, off);
                    wide = half[i];
                } else if (off <= 0 && half[i] > wide) wide = half[i];
            }
            out[0] = best;
            out[1] = wide;
        }

        /**
         * How far a place lies from the floor of the nearest river that does not run in a lake, in blocks; {@link #REACH}
         * where there is none. The deeper a run lies in a lake, the further off it counts: a filled plain worn back
         * beside it only lets the lake in ({@link FillEdges}).
         */
        double floorOffLakes(double x, double z) {
            long seed = Relief.seed();
            double wx = x + BEND * Simplex.fbm(seed ^ 0x3B1DL, x, z, BEND_SCALE, 2, 0.5)
                    + KINK * Simplex.noise(seed ^ 0x2C4FL, x, z, KINK_SCALE);
            z = z + BEND * Simplex.fbm(seed ^ 0x5E77L, x, z, BEND_SCALE, 2, 0.5)
                    + KINK * Simplex.noise(seed ^ 0x6A91L, x, z, KINK_SCALE);
            x = wx;
            Index index = own;
            if (index == null && bounded) index = own = index(x0, z0, x1, z1);
            int at = index == null ? -1 : index.square(x, z), first = at < 0 ? 0 : index.starts[at];
            int last = at < 0 ? n : index.starts[at + 1];
            double best = REACH;
            for (int r = first; r < last; r++) {
                int i = at < 0 ? r : index.runs[r];
                double ex = bx[i] - ax[i], ez = bz[i] - az[i];
                double len2 = ex * ex + ez * ez;
                double t = len2 > 0 ? ((x - ax[i]) * ex + (z - az[i]) * ez) / len2 : 0;
                t = t < 0 ? 0 : t > 1 ? 1 : t;
                double px = ax[i] + t * ex - x, pz = az[i] + t * ez - z, off = Math.sqrt(px * px + pz * pz) - half[i];
                if (off >= best) continue;
                best = Math.min(best, Math.max(0.0, off) + REACH * ReliefGround.smooth((lake[i] - 0.25) / 1.25));
            }
            return best;
        }

        /**
         * How deep the valleys cut into ground standing at {@code ground} here, in blocks: the most any run's bed and
         * sides leave of it, faded out towards the reach of a valley's sides so no valley ends in an edge.
         * {@code above} gets how far over its valley's floor the column stands along the side that cuts it deepest, and,
         * when it has room for a second value, how much that valley is a glacier's trough.
         */
        double cut(double x, double z, double sides, double ground, double[] above) {
            Index index = own;
            if (index == null && bounded && reads.incrementAndGet() == INDEXED_AFTER) index = own = index(x0, z0, x1, z1);
            return cut(x, z, sides, ground, above, index);
        }

        /**
         * The runs in reach of each square of the ground tile they were gathered for (round 180): a column's exact
         * ground, read one column at a time, looked over every run of its tile, and after a restart a fifth of the
         * workers' time went there. Worked out once a tile has been read often enough to pay for it, or by the ground's
         * tile, which builds one anyway: built with every tile, it cost more than it saved where a tile is gathered for
         * a few reads (the drainage far off, where a new region's first chunk asks a column in a few dozen).
         */
        volatile Index own;
        /** The ground tile the runs were gathered for, when they were. */
        private double x0, z0, x1, z1;
        private boolean bounded;
        private final java.util.concurrent.atomic.AtomicInteger reads = new java.util.concurrent.atomic.AtomicInteger();

        void bounds(double x0, double z0, double x1, double z1) {
            this.x0 = x0;
            this.z0 = z0;
            this.x1 = x1;
            this.z1 = z1;
            bounded = true;
        }

        /** The cut, looking over only the runs {@code index} (which may be null) lists as in reach of the place. */
        double cut(double x, double z, double sides, double ground, double[] above, Index index) {
            // The valleys are bent where they are read: a run of the lattice along its axis left a valley, and the sides
            // either side of it, dead straight for kilometres, and its right-angle turns square corners in the hills.
            long seed = Relief.seed();
            double wx = x + BEND * Simplex.fbm(seed ^ 0x3B1DL, x, z, BEND_SCALE, 2, 0.5)
                    + KINK * Simplex.noise(seed ^ 0x2C4FL, x, z, KINK_SCALE);
            z = z + BEND * Simplex.fbm(seed ^ 0x5E77L, x, z, BEND_SCALE, 2, 0.5)
                    + KINK * Simplex.noise(seed ^ 0x6A91L, x, z, KINK_SCALE);
            x = wx;
            double soft = SOFT - (SOFT - SOFT_HIGH) * ReliefGround.smooth((sides - SOFT_FROM) / (SOFT_TO - SOFT_FROM));
            boolean smoothFloors = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                    com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.FLOOR_REACH);
            if (smoothFloors) return cutNear(x, z, sides, ground, above, index, soft);
            double best = Double.NEGATIVE_INFINITY, second = Double.NEGATIVE_INFINITY, floor = Double.POSITIVE_INFINITY, ice = 0;
            int at = index == null ? -1 : index.square(x, z), from = at < 0 ? 0 : index.starts[at];
            char[] runs = at < 0 ? null : index.runs;
            int count = runs == null ? n : index.starts[at + 1] - from;
            for (int r = 0; r < count; r++) {
                int i = runs == null ? r : runs[from + r];
                double ex = bx[i] - ax[i], ez = bz[i] - az[i];
                double len2 = ex * ex + ez * ez;
                double t = len2 > 0 ? ((x - ax[i]) * ex + (z - az[i]) * ez) / len2 : 0;
                t = t < 0 ? 0 : t > 1 ? 1 : t;
                double px = ax[i] + t * ex - x, pz = az[i] + t * ez - z;
                double d2 = px * px + pz * pz;
                if (d2 >= REACH * REACH) continue;
                double d = Math.sqrt(d2);
                // The valley's floor stands a block and a half over the river's water: its floodplain, not its channel.
                double bed = za[i] + t * (zb[i] - za[i]) + FLOODPLAIN;
                double depth = ground - bed;
                // A trough a glacier wore: its walls rise steep from the floor to a shoulder, its sides above at the
                // rock's own slope.
                double wall = trough[i] * Math.min(TROUGH_SHARE * Math.max(0, depth), TROUGH_WALL);
                double side = sideAt(sides, trough[i], wall, Math.max(0, d - half[i]));
                // A valley deeper than its sides can climb out of within the reach lets the rest of its depth go across
                // the reach, so it meets the ground before the reach does. Cut only by its sides, a deep valley on a
                // high plain stopped at the reach in a scarp: a ring round every river's head, a straight edge beside
                // every straight run. A valley its sides close in time is left as they make it.
                double span = CLOSE * REACH - half[i];
                double excess = Math.max(0, depth - sideAt(sides, trough[i], wall, span)) * ReliefGround.smooth((d - half[i]) / span);
                double fade = d < CLOSE * REACH ? 1 : ReliefGround.smooth((REACH - d) / ((1 - CLOSE) * REACH));
                // Faded towards the reach not to nothing but far under it, so the soft maximum below loses the valley smoothly.
                double c = (depth - side - excess) * fade - (1 - fade) * 12 * soft;
                if (c > best) {
                    second = best;
                    best = c;
                } else if (c > second) second = c;
                if (depth > 0 && side + excess < floor) {
                    floor = side + excess;
                    // How flat the floor lies: a glacier's trough, or a big river's broad floodplain.
                    ice = Math.max(trough[i], ReliefGround.smooth((half[i] - WIDE_FROM) / WIDE_OVER));
                }
            }
            if (above != null) {
                above[0] = floor;
                if (above.length > 1) above[1] = ice;
            }
            return softMost(best, second, soft);
        }

        /** The cut the two deepest valleys make together. */
        private static double softMost(double best, double second, double soft) {
            // A soft maximum, over the valleys and over none: where two valleys' sides meet the crest between them is
            // rounded, and so is a valley's rim, instead of the creases of planes meeting -- which, on ground with little
            // texture over it, faceted the country like a cut stone.
            // Only the two deepest and none: many valleys in reach each a little short of a place would add up to a cut
            // where none reaches.
            // The second valley rounds the crest only as far as it cuts here itself: counted whole, two valleys that both
            // stopped short of a place, each a little under nothing, added up to a cut of seventy metres there -- a pit
            // in the middle of a plain no valley reached, under the sea's level and full of it.
            double top = Math.max(0, best);
            double sum = Math.exp(-top / soft);
            if (best > top - 12 * soft) sum += Math.exp((best - top) / soft);
            if (second > 0) sum += ReliefGround.smooth(second / (2 * soft)) * Math.exp((second - top) / soft);
            return Math.max(0, top + soft * Math.log(sum) - soft * Math.log(2));
        }

        /**
         * The cut in a world whose floors blend (FLOOR_REACH), at a place already bent: what looking over every run in
         * reach finds, from the few that can have a say. A column has some hundreds of runs within {@link #REACH} and all
         * but the nearest are far too far off to cut it or to be the floor it stands over, and working each of them out
         * was the dearest thing in a new region.
         *
         * <p>What is kept of the runs is the two deepest cuts and the floors within {@link #ICE_BLEND} of the lowest, and
         * none of it goes by the order the runs are met in. A run's side climbs at least as fast as {@code sides}, so from
         * a certain distance on, its cut is under the two already found and its floor over the ones that count; that
         * distance shrinks as nearer runs are met, and a run past it is passed over before anything is worked out for it.
         * A cut that never comes over nothing by itself counts only from twelve times {@code soft} under it, and a second
         * one only over nothing, as below.</p>
         */
        private double cutNear(double x, double z, double sides, double ground, double[] above, Index index, double soft) {
            double best = Double.NEGATIVE_INFINITY, second = Double.NEGATIVE_INFINITY, floor = Double.POSITIVE_INFINITY, ice = 0;
            double[][] scratch = FLOORS.get();
            int sets = bunches.length / 6;
            if (scratch[0].length < n) {
                scratch[0] = new double[n];
                scratch[1] = new double[n];
            }
            if (scratch[2].length < sets) scratch[2] = new double[sets];
            double[] overs = scratch[0], whose = scratch[1], offs = scratch[2];
            int kept = 0;
            double climb = 1.0 / sides, none = -12.0 * soft;
            // A cut under this one, and a floor over that one, has no say; and how far out a floor still has one.
            double over0 = none, reach0 = Double.POSITIVE_INFINITY;
            int at = index == null ? -1 : index.square(x, z);
            char[] runs = at < 0 ? null : index.runs;
            int first = runs == null ? 0 : index.nearby[at], nearest = 0;
            if (runs == null) {
                // How far past its widest floor each bunch lies: a run's say ends so far past its floor, however wide that is.
                for (int s = 0, b = 0; s < sets; s++, b += 6) {
                    double ox = Math.max(0.0, Math.max(bunches[b] - x, x - bunches[b + 1]));
                    double oz = Math.max(0.0, Math.max(bunches[b + 2] - z, z - bunches[b + 3]));
                    double off = ox * ox + oz * oz;
                    offs[s] = off >= REACH * REACH ? Double.POSITIVE_INFINITY : Math.sqrt(off) - bunches[b + 5];
                    if (offs[s] < offs[nearest]) nearest = s;
                }
            }
            // The runs listed for the square, or bunch by bunch: the two that cut deepest at the last place and the nearest
            // bunch first, so that the two deepest cuts and the lowest floor are met early and most of the runs passed over,
            // then the rest as they lie.
            int one = deepest, two = deeper == one ? -1 : deeper, top = -1, next = -1;
            // How far past its floor's edge a run can still have a say: as the lowest floor or one near it, any run (floors);
            // as one of the two deepest cuts, this much less its bed's height times the climb (cuts).
            double floors = Double.POSITIVE_INFINITY, cuts = (ground - FLOODPLAIN - over0) * climb + SPARE;
            for (int s = -2; s < (runs == null ? sets : 0); s++) {
                int from, to;
                if (s == -2) {
                    from = one < 0 ? 1 : 0;
                    to = two < 0 ? 1 : 2;
                } else if (runs != null) {
                    from = index.starts[at];
                    to = index.starts[at + 1];
                } else {
                    int set = s < 0 ? nearest : s;
                    if (s == nearest || set >= sets || offs[set] >= Math.max(0.0,
                            Math.max(reach0, (ground - bunches[set * 6 + 4] - FLOODPLAIN - over0) * climb)) + SPARE) continue;
                    from = set * BUNCH;
                    to = Math.min(n, from + BUNCH);
                }
                for (int r = from; r < to; r++) {
                    // The runs listed for a square come in two parts, those past Index.LISTED after the others: where they
                    // are all too far, they are not looked at.
                    if (runs != null && r == first && s == -1
                            && Math.max(reach0, (ground - low - FLOODPLAIN - over0) * climb) + SPARE <= Index.LISTED) break;
                    int i = s == -2 ? r == 0 ? one : two : runs != null ? runs[r] : r, k = i * 4;
                    double mx = looks[k] - x, mz = looks[k + 1] - z, far = cuts - looks[k + 3] * climb;
                    far = (far > floors ? far : floors) + looks[k + 2];
                    if (mx * mx + mz * mz >= far * far || s != -2 && (i == one || i == two)) continue;
                    double ax = this.ax[i], az = this.az[i], ex = bx[i] - this.ax[i], ez = bz[i] - this.az[i];
                    double len2 = ex * ex + ez * ez;
                    double t = len2 > 0 ? ((x - ax) * ex + (z - az) * ez) / len2 : 0;
                    t = t < 0 ? 0 : t > 1 ? 1 : t;
                    double px = ax + t * ex - x, pz = az + t * ez - z;
                    double d2 = px * px + pz * pz;
                    if (d2 >= REACH * REACH) continue;
                    double d = Math.sqrt(d2);
                    // As in cut(): the bed, the side up from it with a trough's wall, what is left of the depth at the reach,
                    // and the fading out there.
                    double bed = za[i] + t * (zb[i] - za[i]) + FLOODPLAIN;
                    double depth = ground - bed;
                    // Told by its own nearest point and the bed there, it is past its say after all.
                    if (d >= Math.max(0.0, Math.max(reach0, (depth - over0) * climb)) + half[i] + SPARE) continue;
                    double wall = trough[i] * Math.min(TROUGH_SHARE * Math.max(0, depth), TROUGH_WALL);
                    double side = sideAt(sides, trough[i], wall, Math.max(0, d - half[i]));
                    double span = CLOSE * REACH - half[i];
                    double excess = depth - sides * span <= 0 ? 0 // a trough's wall only takes more off it
                            : Math.max(0, depth - sideAt(sides, trough[i], wall, span)) * ReliefGround.smooth((d - half[i]) / span);
                    double fade = d < CLOSE * REACH ? 1 : ReliefGround.smooth((REACH - d) / ((1 - CLOSE) * REACH));
                    double c = (depth - side - excess) * fade - (1 - fade) * 12 * soft;
                    if (c > best) {
                        second = best;
                        best = c;
                        next = top;
                        top = i;
                    } else if (c > second) {
                        second = c;
                        next = i;
                    }
                    over0 = Math.max(none, Math.min(best, Math.max(0.0, second)));
                    cuts = (ground - FLOODPLAIN - over0) * climb + SPARE;
                    // A valley counts towards the height over the floor only as far as it cuts here: less towards the
                    // reach and as its bed comes up to the ground (FLOOR_REACH). Counted whole up to the reach, and from
                    // the first block of depth, a valley coming into the count moved the floor under a column by tens of
                    // metres at once, and the texture, faded on a floor, stood up in a cliff along that line.
                    double over = side + excess + FLOOR_FAR * ((1 - fade) + (1 - ReliefGround.smooth(depth / FLOOR_DEPTH)));
                    if (over < floor) {
                        floor = over;
                        reach0 = (floor + ICE_BLEND) * climb;
                        floors = Math.max(0.0, reach0) + SPARE;
                    }
                    if (over - floor < ICE_BLEND) {
                        overs[kept] = over;
                        whose[kept++] = i;
                    }
                }
            }
            // Written only where they change: other threads read the same tile.
            if (deepest != top) deepest = top;
            if (deeper != next) deeper = next;
            // The floor's flatness from the valleys standing nearly as low as the lowest, not from the lowest alone:
            // where two valleys' floors traded places the flatness jumped from one's to the other's.
            for (int k = 0; above != null && k < kept; k++) {
                if (overs[k] - floor >= ICE_BLEND) continue;
                int i = (int) whose[k];
                double flat = Math.max(trough[i], ReliefGround.smooth((half[i] - WIDE_FROM) / WIDE_OVER));
                ice = Math.max(ice, flat * (1 - ReliefGround.smooth((overs[k] - floor) / ICE_BLEND)));
            }
            if (above != null) {
                above[0] = floor;
                if (above.length > 1) above[1] = ice;
            }
            return softMost(best, second, soft);
        }

        /** How much further than it need be a run is still looked at, in blocks: far over any rounding of the sums. */
        private static final double SPARE = 0.25;

        /**
         * The runs in reach of each square of a grid over a rectangle, for the many reads a tile makes there; null for more
         * runs than it can number, which are looked over as they lie.
         */
        Index index(double x0, double z0, double x1, double z1) {
            return n > Character.MAX_VALUE ? null : new Index(this, x0, z0, x1, z1);
        }
    }

    /**
     * The runs of a set of {@link Channels} that can reach into each square of a grid over a rectangle. A tile reads the
     * cut a thousand times, and each read looked over every run gathered for the tile, most of them out of its reach.
     * A run is listed for a square where its bounds come within a valley side's reach of the square, so a read there
     * still meets every run that can cut it, and in the same order: the same cut, from a run in two or three.
     */
    static final class Index {
        /** Blocks a side of a square, and how far past the rectangle the grid goes for the bending of the reads. */
        private static final double SIDE = 64, MARGIN = 128;
        private final double gx, gz;
        private final int cells;
        /**
         * Square by square, the runs in reach of each one after another, and where each square's begin (one more than there
         * are squares); two bytes a run, and one array for them all: a list to each square, four bytes a run, was most of
         * what the tiles kept took in memory.
         */
        private final char[] runs;
        private final int[] starts;
        /** How near a square its runs are the ones usually asked for, in blocks past their floors; and where those end. */
        private static final double LISTED = 192;
        private final int[] nearby;

        Index(Channels c, double x0, double z0, double x1, double z1) {
            gx = x0 - MARGIN;
            gz = z0 - MARGIN;
            cells = (int) Math.ceil((Math.max(x1 - x0, z1 - z0) + 2 * MARGIN) / SIDE);
            int squares = cells * cells;
            // The runs further off than LISTED in a part of their own behind the nearer ones, where the order does not
            // count (Channels.cutNear); all in their own order in the worlds where it does.
            boolean parted = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                    com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.FLOOR_REACH);
            starts = new int[squares + 1];
            nearby = new int[squares];
            // Counted first, then written: next is where each square's next near run goes, and behind it its next far one.
            int[] next = new int[squares], behind = new int[squares];
            double[] along = new double[cells];
            // A block more than the reach: a run a hair outside it is passed over by the read anyway.
            double reach = REACH + 1.0;
            char[] written = null;
            while (true) {
                for (int i = 0; i < c.n; i++) {
                    double minX = Math.min(c.ax[i], c.bx[i]), maxX = Math.max(c.ax[i], c.bx[i]);
                    double minZ = Math.min(c.az[i], c.bz[i]), maxZ = Math.max(c.az[i], c.bz[i]);
                    int i0 = Math.max(0, (int) Math.floor((minX - reach - gx) / SIDE));
                    int i1 = Math.min(cells - 1, (int) Math.floor((maxX + reach - gx) / SIDE));
                    int j0 = Math.max(0, (int) Math.floor((minZ - reach - gz) / SIDE));
                    int j1 = Math.min(cells - 1, (int) Math.floor((maxZ + reach - gz) / SIDE));
                    double near = LISTED + c.half[i], near2 = parted ? near * near : Double.POSITIVE_INFINITY;
                    for (int cj = j0; cj <= j1; cj++) {
                        double rz0 = gz + cj * SIDE;
                        along[cj] = Math.max(0, Math.max(rz0 - maxZ, minZ - (rz0 + SIDE)));
                    }
                    for (int ci = i0; ci <= i1; ci++) {
                        double rx0 = gx + ci * SIDE, dx = Math.max(0, Math.max(rx0 - maxX, minX - (rx0 + SIDE)));
                        for (int cj = j0, k = ci * cells + j0; cj <= j1; cj++, k++) {
                            double d2 = dx * dx + along[cj] * along[cj];
                            if (d2 >= reach * reach) continue;
                            int to = d2 >= near2 ? behind[k]++ : next[k]++;
                            if (written != null) written[to] = (char) i;
                        }
                    }
                }
                if (written != null) break;
                for (int k = 0; k < squares; k++) {
                    nearby[k] = starts[k] + next[k];
                    starts[k + 1] = nearby[k] + behind[k];
                    next[k] = starts[k];
                    behind[k] = nearby[k];
                }
                written = new char[starts[squares]];
            }
            runs = written;
        }

        /** The square a place lies in, or -1 outside the grid. */
        int square(double x, double z) {
            double u = (x - gx) / SIDE, v = (z - gz) / SIDE;
            if (!(u >= 0 && v >= 0 && u < cells && v < cells)) return -1;
            return (int) u * cells + (int) v;
        }
    }

    /** How steep a trough's walls rise from its floor. */
    private static final double TROUGH_STEEP = 0.85;
    /** How high a trough's walls reach: a share of the valley's depth, at most so many blocks. */
    private static final double TROUGH_SHARE = 0.6, TROUGH_WALL = 60.0;
    /** How much wider than a river's own floor a trough's floor is, at the most. */
    private static final double TROUGH_WIDE = 2.5;

    /**
     * A valley side's height this far out from its floor: up its trough's wall first, if it has one, as much steeper
     * than the side as the valley is a trough. A wall as steep as a whole trough's on a valley the ice hardly touched
     * left a lip along every floor, a slot in the shaded relief.
     */
    private static double sideAt(double sides, double g, double wall, double u) {
        if (wall <= 0) return sides * u;
        double steep = sides + (TROUGH_STEEP - sides) * g;
        if (steep <= sides) return sides * u;
        // The side at its own slope, and the wall's extra steepness up to the shoulder, which it rounds over: a hard
        // shoulder drew every trough's rim as a line in the shaded relief.
        double up = wall / steep, t = u / up;
        double f = t < 0.7 ? t : t < 1.3 ? 0.7 + (t - 0.7) - (t - 0.7) * (t - 0.7) / 1.2 : 1.0;
        return sides * u + (steep - sides) * up * f;
    }

    /**
     * How much a valley is a glacier's trough, 0 to 1: a big valley's in a mountain belt. Ice filled the big valleys of
     * the high belts and wore them to wide flat floors between steep walls (the Alps' and the Rockies' valleys); a
     * river's own valley is a narrow V, and with only those a belt was soft rolled country with nowhere flat in it.
     */
    private static double trough(DrainageLattice l, long k, double km2) {
        // How high the ground round the valley stands, not the kind of country: the ice filled the valleys of every
        // high country, and the kind of country a belt's slopes read as was hills as often as mountains.
        return ReliefGround.smooth((km2 - 15) / 150) * reading(l, k, HIGH);
    }

    /** Between these heights of the ground round it, in metres, a big valley goes from a river's to a glacier's. */
    private static final double TROUGH_LOW = 600, TROUGH_HIGH = 1500;

    /**
     * What a node's country asks of its valley, read once: the catchment a valley is cut from there, and how far the
     * ground round it stands between a river's height and a glacier's. A tile gathers the runs of every node out to the
     * reach of their sides, and so each node is gathered by some fifty tiles; read anew each time, it was most of what
     * working out a tile's valleys cost.
     */
    private static final Map<Long, double[]> READINGS = new LinkedHashMap<>(1 << 10, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, double[]> e) {
            return size() > 4096;
        }
    };
    /** Nodes along a side of a block of readings, and the readings a node has. */
    private static final int READ_SHIFT = 4, READ_SIDE = 1 << READ_SHIFT, READ_MASK = READ_SIDE - 1, THRESHOLD = 0, HIGH = 1,
            STEEP = 2;

    /**
     * A node's threshold ({@link #THRESHOLD}), its ground's share of a trough's height ({@link #HIGH}) or its channel's
     * steepness ({@link #STEEP}).
     */
    private static double reading(DrainageLattice l, long k, int which) {
        int i = DrainageLattice.ki(k), j = DrainageLattice.kj(k);
        long key = ((long) (i >> READ_SHIFT) << 32) ^ ((j >> READ_SHIFT) & 0xFFFFFFFFL);
        double[] r;
        synchronized (READINGS) {
            r = READINGS.get(key);
            if (r == null) {
                r = new double[3 * READ_SIDE * READ_SIDE];
                java.util.Arrays.fill(r, Double.NaN);
                READINGS.put(key, r);
            }
        }
        int o = 3 * ((i & READ_MASK) + READ_SIDE * (j & READ_MASK));
        // Two threads may both read a node: each works out the same three numbers.
        if (Double.isNaN(r[o]) || Double.isNaN(r[o + 1]) || Double.isNaN(r[o + 2])) {
            double[][] s = SCRATCH.get();
            // On the straight edge whoever asks first: kept for the drainages and for the ground both.
            double m = FillEdges.straight(() -> ReliefGround.metres(Relief.seed(), Relief.params(), (int) l.x(k), (int) l.z(k), s[0], s[1], false));
            r[o] = threshold(s[1]);
            r[o + 1] = ReliefGround.smooth((m - TROUGH_LOW) / (TROUGH_HIGH - TROUGH_LOW));
            r[o + 2] = steepness(s[1]);
        }
        return r[o + which];
    }

    private static final Map<Long, Channels> TILES = new LinkedHashMap<>(1024, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Channels> e) {
            return size() > 4096;
        }
    };

    /** The channels round one of the ground's tiles, gathered once. */
    static Channels tile(int tx, int tz) {
        long key = ((long) tx << 32) ^ (tz & 0xFFFFFFFFL);
        SetCache<Channels> lately = LATELY;
        Channels last = lately.get(key);
        if (last != null) return last;
        Channels c = tileOf(tx, tz, key);
        lately.put(key, c);
        return c;
    }

    /**
     * The tiles asked for lately, read without a lock: a dozen workers reading single columns of one lake's country
     * ({@link ReliefGround#exactAt}) stood in line for {@link #TILES} between any two of them. A new table with every
     * world, so that a tile still being gathered for the last one lands in the old.
     */
    private static volatile SetCache<Channels> LATELY = new SetCache<>(8);

    private static Channels tileOf(int tx, int tz, long key) {
        synchronized (TILES) {
            Channels hit = TILES.get(key);
            if (hit != null) return hit;
        }
        return lattice().sharedOver(MAKING, key, () -> {
            synchronized (TILES) {
                return TILES.get(key);
            }
        }, made -> {
            synchronized (TILES) {
                TILES.put(key, made);
            }
        }, () -> gather(tx, tz));
    }

    /** The tiles being gathered just now: a thread that asks for one of them waits for it instead of gathering it too. */
    private static final java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.CompletableFuture<Channels>> MAKING =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** For the stall report: how many are being worked out now. */
    static int pending() {
        return MAKING.size();
    }

    private static Channels gather(int tx, int tz) {
        int s = ReliefGround.SIZE;
        boolean server = ReliefGround.onServerThread();
        long t0 = System.nanoTime();
        java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean();
        Channels made;
        try {
            callHelp(tx, tz, done);
            made = around(tx * (double) s, tz * (double) s, (tx + 1) * (double) s, (tz + 1) * (double) s);
        } finally {
            done.set(true);
        }
        made.bounds(tx * (double) s, tz * (double) s, (tx + 1) * (double) s, (tz + 1) * (double) s);
        long took = System.nanoTime() - t0;
        BUILT.increment();
        BUILT_NANOS.add(took);
        if (server) {
            BUILT_SERVER.increment();
            BUILT_SERVER_NANOS.add(took);
        }
        return made;
    }

    /** The most idle workers called to a tile, and how many of its nodes have to be new for any to be called. */
    private static final int HANDS = 8, NEW_NODES = 24;

    /**
     * Calls idle workers to a tile in country nobody has been to ({@link #help}): each of its nodes is asked how much
     * drains through it, and one thread alone took seconds over the first tile of a new region.
     */
    private static void callHelp(int tx, int tz, java.util.concurrent.atomic.AtomicBoolean done) {
        double s = ReliefGround.SIZE, m = REACH + 2.5 * CELL;
        SetCache<float[]> known = drawn(lattice()).runs;
        int i0 = (int) Math.floor((tx * s - m) / CELL), i1 = (int) Math.floor(((tx + 1) * s + m) / CELL);
        int j0 = (int) Math.floor((tz * s - m) / CELL), j1 = (int) Math.floor(((tz + 1) * s + m) / CELL);
        int fresh = 0;
        for (int i = i0; i <= i1 && fresh < NEW_NODES; i++) {
            for (int j = j0; j <= j1; j++) if (known.get(DrainageLattice.key(i, j)) == null) fresh++;
        }
        if (fresh < NEW_NODES) return;
        java.util.concurrent.atomic.AtomicInteger taken = new java.util.concurrent.atomic.AtomicInteger();
        com.jeladastudios.ftsgeology.util.IdleHands.call(HANDS, () -> help(tx, tz, taken, done::get));
    }

    private static final java.util.concurrent.atomic.LongAdder BUILT = new java.util.concurrent.atomic.LongAdder(),
            BUILT_NANOS = new java.util.concurrent.atomic.LongAdder(), BUILT_SERVER = new java.util.concurrent.atomic.LongAdder(),
            BUILT_SERVER_NANOS = new java.util.concurrent.atomic.LongAdder();

    /** The valley tiles built, and how many of them on the server's thread. */
    static String serverSummary() {
        long n = BUILT.sum(), ns = BUILT_SERVER.sum();
        return String.format(java.util.Locale.ROOT, "%d valley tiles built (%.1f ms each), %d of them on the server thread (%.1f ms)",
                n, n == 0 ? 0.0 : BUILT_NANOS.sum() / 1e6 / n, ns, BUILT_SERVER_NANOS.sum() / 1e6);
    }

    /** How far over a river's water its valley floor stands, in blocks. */
    private static final double FLOODPLAIN = 1.5;
    /**
     * Between these half widths of floor, in blocks, a river's floor goes from keeping a quarter of the ground's texture
     * to lying as flat as a glacier's trough: a big river's floodplain is level for kilometres (the Rhone's in the
     * Valais, the Po's), and with a quarter of the texture left every plain along a river rolled.
     */
    private static final double WIDE_FROM = 20.0, WIDE_OVER = 50.0;

    /** Runs a curve is cut into. */
    private static final int SUBDIVIDE = 4;

    /** Every run of valley floor whose sides can reach into the rectangle. */
    static Channels around(double x0, double z0, double x1, double z1) {
        DrainageLattice l = lattice();
        double m = REACH + 2.5 * CELL;
        int i0 = (int) Math.floor((x0 - m) / CELL), i1 = (int) Math.floor((x1 + m) / CELL);
        int j0 = (int) Math.floor((z0 - m) / CELL), j1 = (int) Math.floor((z1 + m) / CELL);
        SetCache<float[]> known = drawn(l).runs;
        FloatList out = new FloatList();
        for (int i = i0; i <= i1; i++) {
            for (int j = j0; j <= j1; j++) out.add(runs(l, known, DrainageLattice.key(i, j)));
        }
        return out.channels();
    }

    /** What a node of the drainage draws of its valley, kept for one lattice: some fifty tiles gather each node. */
    private static final class Drawn {
        final DrainageLattice lattice;
        /** By node, nine numbers a run as {@link FloatList} keeps them; sixteen thousand nodes, most of them without any. */
        final SetCache<float[]> runs = new SetCache<>(12);

        Drawn(DrainageLattice lattice) {
            this.lattice = lattice;
        }
    }

    private static volatile Drawn drawn;

    private static Drawn drawn(DrainageLattice l) {
        Drawn d = drawn;
        if (d == null || d.lattice != l) drawn = d = new Drawn(l);
        return d;
    }

    private static final float[] NO_RUNS = new float[0];

    /**
     * The runs of valley floor that start at a node: a function of the node alone, so a race only works them out twice.
     */
    private static float[] runs(DrainageLattice l, SetCache<float[]> known, long k) {
        float[] r = known.get(k);
        if (r == null) known.put(k, r = drawRuns(l, k));
        return r;
    }

    /**
     * Works out some of the runs a tile's valleys are gathered from, while another thread works the tile out: the nodes
     * from the far end of the tile's square, one each at a time off {@code taken}, until {@code enough} says it is there.
     */
    static void help(int tx, int tz, java.util.concurrent.atomic.AtomicInteger taken, java.util.function.BooleanSupplier enough) {
        double s = ReliefGround.SIZE, m = REACH + 2.5 * CELL;
        DrainageLattice l = lattice();
        SetCache<float[]> known = drawn(l).runs;
        int i0 = (int) Math.floor((tx * s - m) / CELL), i1 = (int) Math.floor(((tx + 1) * s + m) / CELL);
        int j0 = (int) Math.floor((tz * s - m) / CELL), j1 = (int) Math.floor(((tz + 1) * s + m) / CELL);
        int across = j1 - j0 + 1, all = across * (i1 - i0 + 1);
        for (int n; !enough.getAsBoolean() && (n = taken.getAndIncrement()) < all; ) {
            runs(l, known, DrainageLattice.key(i1 - n / across, j1 - n % across));
        }
    }

    private static float[] drawRuns(DrainageLattice l, long k) {
        FloatList out = new FloatList(5);
        if (l.isSea(k)) return NO_RUNS;
        int area = l.area(k);
        if (area < MOUNTAIN_CHANNEL) return NO_RUNS;
        if (area < reading(l, k, THRESHOLD)) return NO_RUNS;
        double kx = l.x(k), kz = l.z(k);
        long r = l.receiver(k);
        double zk = profile(l, k);
        double g = trough(l, k, area * NODE_KM2);
        double w = (1.0 + 1.25 * Math.sqrt(area * NODE_KM2)) * (1.0 + TROUGH_WIDE * g);
        out.trough = g;
        out.lake = Math.max(0.0, l.fill(k) - l.g(k));
        if (r == Long.MIN_VALUE) {
            out.add(kx, kz, kx, kz, zk, zk, w);
            return out.runs();
        }
        double rx = l.x(r), rz = l.z(r), zr = profile(l, r);
        // From the middle of the edge in to the middle of the edge out, bent at the node between.
        double m1x = (kx + rx) / 2, m1z = (kz + rz) / 2, e1 = (zk + zr) / 2;
        long rr = l.isSea(r) ? Long.MIN_VALUE : l.receiver(r);
        double m2x, m2z, e2;
        if (rr == Long.MIN_VALUE) {
            m2x = rx; m2z = rz; e2 = zr;
        } else {
            double rrx = l.x(rr), rrz = l.z(rr);
            m2x = (rx + rrx) / 2; m2z = (rz + rrz) / 2; e2 = (zr + profile(l, rr)) / 2;
        }
        double px = m1x, pz = m1z, pzv = e1;
        for (int s = 1; s <= SUBDIVIDE; s++) {
            double t = s / (double) SUBDIVIDE, u = 1 - t;
            double qx = u * u * m1x + 2 * u * t * rx + t * t * m2x;
            double qz = u * u * m1z + 2 * u * t * rz + t * t * m2z;
            double qv = u * e1 + t * e2;
            out.add(px, pz, qx, qz, pzv, qv, w);
            px = qx; pz = qz; pzv = qv;
        }
        // A river's head: its own first half edge, which no curve from above covers.
        if (!fed(l, k)) out.add(kx, kz, m1x, m1z, zk, e1, w);
        return out.runs();
    }

    /**
     * How much catchment a valley is cut from where a node stands: three times more on a plain, whose small streams
     * run in the faintest of hollows (five times, before the drainage wandered: cut from the lattice then they lined a
     * plain with straight parallel grooves), less in high mountains.
     */
    private static double threshold(double[] classes) {
        double flat = classes[ReliefGround.FLAT] + 0.6 * classes[ReliefGround.ROLLING];
        double mtn = classes[ReliefGround.MTN];
        return (CHANNEL + (MOUNTAIN_CHANNEL - CHANNEL) * mtn) * (1 + 2 * flat);
    }

    /** Whether a channel comes into this node from above. */
    private static boolean fed(DrainageLattice l, long k) {
        for (long d : l.donors(k)) if (l.area(d) >= MOUNTAIN_CHANNEL && l.area(d) >= reading(l, d, THRESHOLD)) return true;
        return false;
    }

    private static final class FloatList {
        /** How many numbers a run is. */
        static final int RUN = 9;
        float[] a;
        int n;

        FloatList() {
            this(256);
        }

        FloatList(int runs) {
            a = new float[RUN * runs];
        }

        void add(float[] more) {
            if (more.length == 0) return;
            if (n * RUN + more.length > a.length) a = java.util.Arrays.copyOf(a, Math.max(a.length * 2, n * RUN + more.length));
            System.arraycopy(more, 0, a, n * RUN, more.length);
            n += more.length / RUN;
        }

        float[] runs() {
            return n == 0 ? NO_RUNS : java.util.Arrays.copyOf(a, n * RUN);
        }

        /** The trough share of the runs added next. */
        double trough;
        /** How deep under a lake the runs added next lie. */
        double lake;

        void add(double ax, double az, double bx, double bz, double za, double zb, double half) {
            if (n * RUN + RUN > a.length) a = java.util.Arrays.copyOf(a, a.length * 2);
            int o = n * RUN;
            a[o] = (float) ax; a[o + 1] = (float) az; a[o + 2] = (float) bx; a[o + 3] = (float) bz;
            a[o + 4] = (float) za; a[o + 5] = (float) zb; a[o + 6] = (float) half; a[o + 7] = (float) trough;
            a[o + 8] = (float) lake;
            n++;
        }

        Channels channels() {
            float[] ax = new float[n], az = new float[n], bx = new float[n], bz = new float[n], za = new float[n],
                    zb = new float[n], half = new float[n], trough = new float[n], lake = new float[n];
            for (int i = 0; i < n; i++) {
                int o = i * RUN;
                ax[i] = a[o]; az[i] = a[o + 1]; bx[i] = a[o + 2]; bz[i] = a[o + 3];
                za[i] = a[o + 4]; zb[i] = a[o + 5]; half[i] = a[o + 6]; trough[i] = a[o + 7];
                lake[i] = a[o + 8];
            }
            return new Channels(ax, az, bx, bz, za, zb, half, trough, lake, n);
        }
    }
}
