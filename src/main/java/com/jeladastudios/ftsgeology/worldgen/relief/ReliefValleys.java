package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.hydrology.DrainageLattice;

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
    /** How far from its bed a valley's side may reach, in blocks. */
    static final double REACH = 640.0;
    /** How far and over what length the valleys are bent from the lattice's lines, in blocks. */
    private static final double BEND = 70, BEND_SCALE = 1100;
    /** And bent again over a shorter length, so a crest or a side a kilometre or two long does not run straight. */
    private static final double KINK = 30, KINK_SCALE = 400;
    /** The share of the reach by which every valley has climbed out onto the ground it cuts. */
    private static final double CLOSE = 0.9;
    /** Square kilometres a node drains. */
    private static final double NODE_KM2 = CELL * CELL * ReliefGround.METRES_PER_BLOCK * ReliefGround.METRES_PER_BLOCK / 1e6;

    /** The channel steepness of each kind of country at a square kilometre of catchment. */
    private static final double[] STEEPNESS = {0.02, 0.035, 0.06, 0.15, 0.3};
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
    /** The steepest slope each kind of country's valley sides hold. */
    private static final double[] SIDES = {0.12, 0.18, 0.26, 0.36, 0.5};

    private static volatile DrainageLattice lattice;
    private static volatile long forSeed = Long.MIN_VALUE;

    /** Long profiles already worked out, by node: blocks. */
    private static final Map<Long, Float> PROFILE = new LinkedHashMap<>(1 << 16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Float> e) {
            return size() > 1_500_000;
        }
    };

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
            double base = ReliefGround.metres(seed, Relief.params(), wx, wz, s[0], s[1], false);
            double amp = 0;
            for (int c = 0; c < ReliefGround.CLASSES; c++) amp += s[1][c] * ROUGH[c];
            return ReliefGround.blocks(base) + amp * 2.5 * Simplex.fbm(Relief.seed() ^ 0x40A6L, x, z, 220, 2, 0.5);
        }

        @Override
        public boolean wet(int x, int z) {
            return heightAt(x, z) < ReliefGround.SEA - 1;
        }
    };

    /** The ground the drainage is worked out on, in blocks: for tools. */
    static double drainageGround(int x, int z) {
        return UNCUT.heightAt(x, z);
    }

    static DrainageLattice lattice() {
        long seed = Relief.seed();
        DrainageLattice l = lattice;
        if (l != null && forSeed == seed) return l;
        synchronized (ReliefValleys.class) {
            if (lattice == null || forSeed != seed) {
                lattice = new DrainageLattice(UNCUT, seed ^ 0x7A11E5L, CELL, ReliefGround.SEA - 2, 16384, AREA_CAP, WANDER);
                forSeed = seed;
                synchronized (PROFILE) {
                    PROFILE.clear();
                }
                synchronized (TILES) {
                    TILES.clear();
                }
            }
            return lattice;
        }
    }

    static void clear() {
        synchronized (TILES) {
            TILES.clear();
        }
        synchronized (ReliefValleys.class) {
            lattice = null;
            forSeed = Long.MIN_VALUE;
        }
        synchronized (PROFILE) {
            PROFILE.clear();
        }
    }

    /** The channel steepness and the side slope where a node stands, from its kind of country. */
    private static double steepness(double x, double z) {
        double[][] s = SCRATCH.get();
        ReliefGround.metres(Relief.seed(), Relief.params(), (int) x, (int) z, s[0], s[1], false);
        double k = 0;
        for (int c = 0; c < ReliefGround.CLASSES; c++) k += s[1][c] * STEEPNESS[c];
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
            if (l.isSea(cur)) { base = Math.max(l.g(cur), ReliefGround.SEA - 1); remember(cur, base); break; }
            long r = l.receiver(cur);
            if (r == Long.MIN_VALUE || path.size() > 200_000) { base = l.g(cur); remember(cur, base); break; }
            path.add(cur);
            cur = r;
        }
        double below = base;
        long down = cur;
        for (int i = path.size() - 1; i >= 0; i--) {
            long n = path.getLong(i);
            double nx = l.x(n), nz = l.z(n);
            double dx = nx - l.x(down), dz = nz - l.z(down);
            double d = Math.sqrt(dx * dx + dz * dz);
            double a = Math.max(1, l.area(n)) * NODE_KM2;
            double slope = steepness(nx, nz) * Math.pow(a, -0.45);
            // A lake's bed is its water: the rivers coming in are graded to it, and its floor is left as it lies.
            double top = Math.max(l.g(n), l.fill(n));
            double z = Math.min(top, below + slope * d);
            remember(n, z);
            below = z;
            down = n;
        }
        return known(k);
    }

    private static Float known(long k) {
        synchronized (PROFILE) {
            return PROFILE.get(k);
        }
    }

    private static void remember(long k, double z) {
        synchronized (PROFILE) {
            PROFILE.put(k, (float) z);
        }
    }

    /** How soft the joins between valleys are, in blocks. */
    private static final double SOFT = 18.0;
    /** A lone term'"'"'s share of the soft maximum, taken off so a single valley keeps its depth. */
    private static final double LN2_EDGE = 0.0;
    private static final ThreadLocal<double[]> BUFFER = ThreadLocal.withInitial(() -> new double[2048]);

    /** The channels round a rectangle: each a straight bed from a node to the one it drains to. */
    /**
     * The valleys round a rectangle, as short straight runs of bed. A river is drawn through the lattice's nodes not as
     * the straight edges between them -- which made a network of right angles and long dead-straight runs -- but as
     * curves through the middles of its edges, each bent at the node between: from half way along the edge into a node to
     * half way along the edge out of it. Two rivers meeting end their curves at the same middle, so they join smoothly.
     */
    static final class Channels {
        final float[] ax, az, bx, bz, za, zb, half;
        final int n;

        Channels(float[] ax, float[] az, float[] bx, float[] bz, float[] za, float[] zb, float[] half, int n) {
            this.ax = ax; this.az = az; this.bx = bx; this.bz = bz; this.za = za; this.zb = zb; this.half = half;
            this.n = n;
        }

        /**
         * How deep the valleys cut into ground standing at {@code ground} here, in blocks: the most any run's bed and
         * sides leave of it, faded out towards the reach of a valley's sides so no valley ends in an edge.
         * {@code above} gets how far over its valley's floor the column stands along the side that cuts it deepest.
         */
        double cut(double x, double z, double sides, double ground, double[] above) {
            // The valleys are bent where they are read: a run of the lattice along its axis left a valley, and the sides
            // either side of it, dead straight for kilometres, and its right-angle turns square corners in the hills.
            long seed = Relief.seed();
            double wx = x + BEND * Simplex.fbm(seed ^ 0x3B1DL, x, z, BEND_SCALE, 2, 0.5)
                    + KINK * Simplex.noise(seed ^ 0x2C4FL, x, z, KINK_SCALE);
            z = z + BEND * Simplex.fbm(seed ^ 0x5E77L, x, z, BEND_SCALE, 2, 0.5)
                    + KINK * Simplex.noise(seed ^ 0x6A91L, x, z, KINK_SCALE);
            x = wx;
            double best = Double.NEGATIVE_INFINITY, second = Double.NEGATIVE_INFINITY, floor = Double.POSITIVE_INFINITY;
            for (int i = 0; i < n; i++) {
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
                double side = sides * Math.max(0, d - half[i]);
                // A valley deeper than its sides can climb out of within the reach lets the rest of its depth go across
                // the reach, so it meets the ground before the reach does. Cut only by its sides, a deep valley on a
                // high plain stopped at the reach in a scarp: a ring round every river's head, a straight edge beside
                // every straight run. A valley its sides close in time is left as they make it.
                double depth = ground - bed;
                double span = CLOSE * REACH - half[i];
                double excess = Math.max(0, depth - sides * span) * ReliefGround.smooth((d - half[i]) / span);
                double fade = d < CLOSE * REACH ? 1 : ReliefGround.smooth((REACH - d) / ((1 - CLOSE) * REACH));
                // Faded towards the reach not to nothing but far under it, so the soft maximum below loses the valley smoothly.
                double c = (depth - side - excess) * fade - (1 - fade) * 12 * SOFT;
                if (c > best) {
                    second = best;
                    best = c;
                } else if (c > second) second = c;
                if (depth > 0) floor = Math.min(floor, side + excess);
            }
            if (above != null) above[0] = floor;
            // A soft maximum, over the valleys and over none: where two valleys' sides meet the crest between them is
            // rounded, and so is a valley's rim, instead of the creases of planes meeting -- which, on ground with little
            // texture over it, faceted the country like a cut stone.
            // Only the two deepest and none: many valleys in reach each a little short of a place would add up to a cut
            // where none reaches.
            double top = Math.max(0, best);
            double sum = Math.exp(-top / SOFT);
            if (best > top - 12 * SOFT) sum += Math.exp((best - top) / SOFT);
            if (second > top - 12 * SOFT) sum += Math.exp((second - top) / SOFT);
            return Math.max(0, top + SOFT * Math.log(sum) - SOFT * Math.log(2));
        }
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
        synchronized (TILES) {
            Channels hit = TILES.get(key);
            if (hit != null) return hit;
        }
        int s = ReliefGround.SIZE;
        Channels made = around(tx * (double) s, tz * (double) s, (tx + 1) * (double) s, (tz + 1) * (double) s);
        synchronized (TILES) {
            TILES.put(key, made);
        }
        return made;
    }

    /** How far over a river's water its valley floor stands, in blocks. */
    private static final double FLOODPLAIN = 1.5;

    /** Runs a curve is cut into. */
    private static final int SUBDIVIDE = 4;

    /** Every run of valley floor whose sides can reach into the rectangle. */
    static Channels around(double x0, double z0, double x1, double z1) {
        DrainageLattice l = lattice();
        double m = REACH + 2.5 * CELL;
        int i0 = (int) Math.floor((x0 - m) / CELL), i1 = (int) Math.floor((x1 + m) / CELL);
        int j0 = (int) Math.floor((z0 - m) / CELL), j1 = (int) Math.floor((z1 + m) / CELL);
        FloatList out = new FloatList();
        for (int i = i0; i <= i1; i++) {
            for (int j = j0; j <= j1; j++) {
                long k = DrainageLattice.key(i, j);
                if (l.isSea(k)) continue;
                int area = l.area(k);
                if (area < CHANNEL) continue;
                double kx = l.x(k), kz = l.z(k);
                if (area < threshold(kx, kz)) continue;
                long r = l.receiver(k);
                double zk = profile(l, k);
                double w = 1.0 + 1.25 * Math.sqrt(area * NODE_KM2);
                if (r == Long.MIN_VALUE) {
                    out.add(kx, kz, kx, kz, zk, zk, w);
                    continue;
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
            }
        }
        return out.channels();
    }

    /**
     * How much catchment a valley is cut from where a node stands: a few times more on a plain, whose small streams
     * run in the faintest of hollows, and cut from the lattice there they lined it with straight parallel grooves.
     */
    private static double threshold(double x, double z) {
        double[][] s = SCRATCH.get();
        ReliefGround.metres(Relief.seed(), Relief.params(), (int) x, (int) z, s[0], s[1], false);
        double flat = s[1][ReliefGround.FLAT] + 0.6 * s[1][ReliefGround.ROLLING];
        return CHANNEL * (1 + 4 * flat);
    }

    /** Whether a channel comes into this node from above. */
    private static boolean fed(DrainageLattice l, long k) {
        for (long d : l.donors(k)) if (l.area(d) >= CHANNEL) return true;
        return false;
    }

    private static final class FloatList {
        float[] a = new float[7 * 256];
        int n;

        void add(double ax, double az, double bx, double bz, double za, double zb, double half) {
            if (n * 7 + 7 > a.length) a = java.util.Arrays.copyOf(a, a.length * 2);
            int o = n * 7;
            a[o] = (float) ax; a[o + 1] = (float) az; a[o + 2] = (float) bx; a[o + 3] = (float) bz;
            a[o + 4] = (float) za; a[o + 5] = (float) zb; a[o + 6] = (float) half;
            n++;
        }

        Channels channels() {
            float[] ax = new float[n], az = new float[n], bx = new float[n], bz = new float[n], za = new float[n],
                    zb = new float[n], half = new float[n];
            for (int i = 0; i < n; i++) {
                int o = i * 7;
                ax[i] = a[o]; az[i] = a[o + 1]; bx[i] = a[o + 2]; bz[i] = a[o + 3];
                za[i] = a[o + 4]; zb[i] = a[o + 5]; half[i] = a[o + 6];
            }
            return new Channels(ax, az, bx, bz, za, zb, half, n);
        }
    }
}
