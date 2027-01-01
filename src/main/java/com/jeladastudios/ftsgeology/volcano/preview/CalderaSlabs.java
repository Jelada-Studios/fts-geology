// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.util.SeedHash;

/**
 * The broken floor of a caldera (round 341): the ground inside the ring fracture does not go down as one smooth plate
 * but breaks into slabs, each a cell of a Voronoi pattern some {@link #CELL} blocks across, each going down its own way:
 * its own depth ({@link #LEAST} to {@link #MOST} blocks, about the old floor's thirty on the whole), a gentle tilt of up
 * to some four degrees in a direction of its own, and its own share of each of the three jolts. Where two slabs meet
 * the ground is torn: a crack a few blocks wide ({@link #CRACK_LEAST} to {@link #CRACK_MOST} each side of the line),
 * deeper than the deeper of the two by {@link #EXTRA_LEAST} to {@link #EXTRA_MOST} blocks. Two slabs side by side that
 * went down by different depths leave a fault step between them, a few blocks to twenty.
 *
 * <p>Arithmetic only, from the eruption's seed and a point's place from the caldera's middle: no block is read, the
 * same point gives the same answer whatever chunk asks and in whatever order, so the slabs and their cracks run on
 * across chunk borders as they should. The slab sites lie on a grid of cells, one a cell, jittered within its middle
 * part; a point's nearest site is its slab, its distance to the slab's edge the least distance to the line half way
 * to a neighbouring site. The sites of the five by five cells round the point's own are looked at, which takes in every
 * site that can be its slab or that slab's neighbour.</p>
 *
 * <p>Not the rim: CalderaCollapse lets the floor's depth here down to nothing over the ring's outer sixth, as before.</p>
 */
public final class CalderaSlabs {

    /** How far apart the slabs' sites lie, blocks, for a ring of the preview's own size (scaled with the ring). */
    public static final double CELL = 150;
    /** How much of its cell a site may lie anywhere in: the middle part, so no two sites come close together. */
    static final double JITTER = 0.7;
    /** How far a slab goes down in all, blocks, at its own site, the least and the most. */
    public static final int LEAST = 18, MOST = 42;
    /** The steepest a slab is tilted, as a rise over a run (about four degrees). */
    public static final double TILT_MOST = 0.07;
    /** The most a slab's tilt raises or lowers a point of it from its depth at the site, blocks. */
    public static final int TILT_REACH = 8;
    /** How far each side of the line between two slabs the crack there runs, blocks, the least and the most. */
    public static final double CRACK_LEAST = 1.0, CRACK_MOST = 2.5;
    /** How much deeper than the deeper of its two slabs a crack goes down, blocks, the least and the most. */
    public static final int EXTRA_LEAST = 2, EXTRA_MOST = 6;
    /** The least and the most any point of the floor goes down in all, cracks included, blocks (before the rim). */
    public static final int SHALLOWEST = LEAST - TILT_REACH, DEEPEST = MOST + TILT_REACH + EXTRA_MOST;
    /** How many jolts the floor goes down in (CalderaCollapse.JOLTS). */
    static final int JOLTS = 3;

    private static final long SALT_SITE = 0x5AB5_17E5L, SALT_SLAB = 0x5AB5_DEE9L, SALT_JOLT = 0x5AB5_0A17L,
            SALT_CRACK = 0x5AB5_C4A0L;

    private final long seed;
    private final double cell;

    /** The slabs of an eruption of this seed, for a ring {@code scale} times the preview's own. */
    public CalderaSlabs(long seed, double scale) {
        this.seed = seed;
        this.cell = CELL * Math.max(0.25, scale);
    }

    /** How far apart the sites lie here, blocks. */
    public double cell() {
        return cell;
    }

    /** One point's place on the broken floor ({@link #at}): filled in again for each point, so one serves a chunk. */
    public static final class Spot {
        /** The slab's own grid cell, packed: which slab the point is on. */
        public long slab;
        /** The slab across the nearest edge. */
        public long other;
        /** The distance to the nearest edge, blocks. */
        public double edge;
        /** Whether the point lies in the crack along that edge. */
        public boolean crack;
        /** How far the point goes down once all the jolts are in, blocks (the rim's share not taken). */
        public double sink;
        /** How much of {@link #sink} is down after none, one, two and three jolts: 0 to 1, never less after more. */
        public final double[] share = new double[JOLTS + 1];
        /** The sites round the point, kept here so a chunk's columns make no new arrays. */
        final double[] sx = new double[25], sz = new double[25];

        /** How far the point is down after {@code jolts} jolts, as a share of the whole. */
        public double after(int jolts) {
            return share[Math.max(0, Math.min(JOLTS, jolts))];
        }
    }

    /** Fills {@code out} for the point {@code dx, dz} blocks east and south of the caldera's middle; returns it. */
    public Spot at(double dx, double dz, Spot out) {
        int gx = (int) Math.floor(dx / cell), gz = (int) Math.floor(dz / cell);
        // The nearest site, the point's slab.
        double best = Double.MAX_VALUE, ax = 0, az = 0;
        int ai = 0, aj = 0;
        double[] sx = out.sx, sz = out.sz;
        for (int i = -2; i <= 2; i++) {
            for (int j = -2; j <= 2; j++) {
                int n = (i + 2) * 5 + j + 2;
                sx[n] = siteX(gx + i, gz + j);
                sz[n] = siteZ(gx + i, gz + j);
                double d = sq(dx - sx[n]) + sq(dz - sz[n]);
                if (d < best) {
                    best = d;
                    ax = sx[n];
                    az = sz[n];
                    ai = gx + i;
                    aj = gz + j;
                }
            }
        }
        // The nearest edge, the least distance to the line half way between the slab's site and another; and the
        // crack the point lies in, if any: that along any edge of the slab whose own width takes the point in (not only
        // the nearest's, so a narrow crack's end at a corner does not cut a wider one off).
        double edge = Double.MAX_VALUE, inside = 0;
        int bi = ai, bj = aj, ci = ai, cj = aj;
        long self = key(ai, aj), torn = 0;
        for (int i = -2; i <= 2; i++) {
            for (int j = -2; j <= 2; j++) {
                if (gx + i == ai && gz + j == aj) continue;
                int n = (i + 2) * 5 + j + 2;
                double apart = Math.sqrt(sq(sx[n] - ax) + sq(sz[n] - az));
                double e = (sq(dx - sx[n]) + sq(dz - sz[n]) - best) / (2 * apart);
                if (e < edge) {
                    edge = e;
                    bi = gx + i;
                    bj = gz + j;
                }
                if (e >= CRACK_MOST) continue;
                long pair = pair(self, key(gx + i, gz + j));
                double in = CRACK_LEAST + (CRACK_MOST - CRACK_LEAST) * roll(pair, 0, SALT_CRACK) - e;
                if (in > inside) {
                    inside = in;
                    torn = pair;
                    ci = gx + i;
                    cj = gz + j;
                }
            }
        }
        out.slab = self;
        out.other = key(bi, bj);
        out.edge = edge;
        double own = sinkOf(ai, aj, ax, az, dx, dz);
        // A crack's width and depth are the same all along it (one roll for the pair of slabs).
        out.crack = inside > 0;
        if (out.crack) {
            double deeper = Math.max(own, sinkOf(ci, cj, siteX(ci, cj), siteZ(ci, cj), dx, dz));
            out.sink = deeper + EXTRA_LEAST + (EXTRA_MOST - EXTRA_LEAST) * roll(torn, 1, SALT_CRACK);
        } else {
            out.sink = own;
        }
        // The slab's own share of each jolt (a crack goes down with the slab it lies on).
        double first = 0.2 + 0.25 * roll(ai, aj, SALT_JOLT);
        double second = first + (1 - first) * (0.35 + 0.4 * roll(ai, aj, SALT_JOLT + 1));
        out.share[0] = 0;
        out.share[1] = first;
        out.share[2] = second;
        out.share[3] = 1;
        return out;
    }

    /** How far a slab goes down at a point of it, blocks: its depth at its site, its tilt over the way from there. */
    private double sinkOf(int i, int j, double sx, double sz, double dx, double dz) {
        double depth = LEAST + (MOST - LEAST) * roll(i, j, SALT_SLAB);
        double slope = TILT_MOST * roll(i, j, SALT_SLAB + 1);
        double way = 2 * Math.PI * roll(i, j, SALT_SLAB + 2);
        double lift = slope * ((dx - sx) * Math.cos(way) + (dz - sz) * Math.sin(way));
        return depth + Math.max(-TILT_REACH, Math.min(TILT_REACH, lift));
    }

    private double siteX(int i, int j) {
        return (i + 0.5 * (1 - JITTER) + JITTER * roll(i, j, SALT_SITE)) * cell;
    }

    private double siteZ(int i, int j) {
        return (j + 0.5 * (1 - JITTER) + JITTER * roll(i, j, SALT_SITE + 1)) * cell;
    }

    private double roll(long i, long j, long salt) {
        return SeedHash.rand01(SeedHash.hash(seed, (int) (i ^ (i >>> 32)), (int) (j ^ (j >>> 32)), salt));
    }

    /** Two slabs' pair, the same whichever is named first. */
    private static long pair(long a, long b) {
        return Math.min(a, b) * 31 + Math.max(a, b);
    }

    private static long key(int i, int j) {
        return (long) i << 32 | (j & 0xFFFFFFFFL);
    }

    private static double sq(double v) {
        return v * v;
    }
}
