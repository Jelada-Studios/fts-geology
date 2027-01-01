// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;

/**
 * The shape of an island born out of the sea (round 409): how high each column of it stands, as a pure function of the
 * place, the island's seed, how high its crest has grown and how far the breach in its ring stands open. Nothing of the
 * world is read here and nothing is remembered, so an island half built when the server stops is the same island when
 * it goes on, and only two numbers have to be moved to make it grow.
 *
 * <h2>What the shape is</h2>
 * A few vents along a short fissure, each a ring of tephra round its crater: the outer slope at the angle loose tephra
 * lies at (28 degrees dry, 25 under water), a steeper wall inside. The main vent's ring is a horseshoe, its breach on the
 * weather side, as Surtsey's first ring was: the sea runs in through it and keeps the eruption wet. A ring as a formula
 * would be a perfect circle with a level crest; neither is ever seen. So the coast is bent by seven harmonics, the crest
 * rises and falls by a quarter of its height round the ring, the lee side stands higher than the weather side, rain and
 * mud cut gullies into the outer slope, and different sides of the ring grow at different moments
 * ({@link Plan#surge}).
 *
 * <h2>Units</h2>
 * Heights are blocks over the sea: a column at {@code h} has its top solid block at {@code sea - 1 + h}, so 0 is ground
 * level with the water's face and 1 the first dry block. The numbers below are for an island 75 blocks across its half
 * width; another size scales every length and no slope.
 */
public final class IslandShape {

    private IslandShape() {}

    /** Tangents of the slopes: outside dry (28 degrees), outside under water (25), inside the crater (33). */
    public static final double OUT = 0.53, SUB = 0.47, INN = 0.65;
    /** The half width the numbers are for, blocks, and the crest such an island ends at. */
    public static final double RADIUS = 75.0, END = 22.0;
    /** The most vents an island has. */
    public static final int VENTS_MOST = 4;
    /** How far the gap in the ring is filled when the sea is shut out, blocks over the sea: the lava's way out later. */
    public static final double SILL = 4.0;

    /** The coast's harmonics 2 to 8, a share of the distance from the vent (Surtsey's outline), before the seed's say. */
    private static final double[] COAST = {0.09, 0.07, 0.05, 0.05, 0.03, 0.03, 0.03};
    /** The crest's harmonics 1 to 6, a share of the crest's height over its root. */
    private static final double[] CREST = {0.09, 0.10, 0.08, 0.06, 0.05, 0.04};
    /** How much one side of the ring runs ahead of another while it grows, blocks, and over how many blocks of crest. */
    private static final double SURGE = 0.9, SURGE_PACE = 0.6, SURGE_ENDS = 5.0;

    /** How far the breach keeps from the fissure's own line, radians. */
    private static final double CLEAR = Math.toRadians(55);

    /** One vent: how far along the fissure it lies, a share of the half width, and how high it grows by the main one's 1. */
    public record Vent(double off, double weight) {}

    /**
     * Everything decided about an island before its first block: where, how deep the sea, how large, the way of its
     * fissure, the wind it grew in (the direction it blows to, radians), where its ring stays open, its vents, and the
     * dice of its outline.
     */
    public record Plan(long seed, int x, int z, int depth, double r, double end, double fissure, double wind, double notch,
                       Vent[] vents, double[] am, double[] ph, int noise) {

        /** The scale of its lengths against {@link #RADIUS}. */
        public double k() {
            return r / RADIUS;
        }

        /** A vent's place over the ground. */
        public double ventX(int i) {
            return x + Math.cos(fissure) * vents[i].off * r;
        }

        public double ventZ(int i) {
            return z + Math.sin(fissure) * vents[i].off * r;
        }

        /** A vent's crest when the main one's is {@code crest}, blocks over the sea. */
        public double ventCrest(int i, double crest) {
            return i == 0 ? crest : k() * side(vents[i].weight, crest / k());
        }

        /** How far from the vent anything of the island can reach, blocks: its half width and its foot in this depth. */
        public int reach() {
            return (int) Math.ceil(1.5 * r + 2.7 * depth + 30);
        }
    }

    /** A side vent's crest for the main one's, in the unscaled numbers. */
    private static double side(double weight, double crest) {
        return (crest + 8) * weight - 8 - (crest < 0 ? 4 : 0);
    }

    /** The plan of the island this seed makes at a place in {@code depth} blocks of water, {@code r} blocks to its coast. */
    public static Plan plan(long seed, int x, int z, int depth, double r) {
        Dice d = new Dice(seed);
        double fissure = d.next() * Math.PI, wind = d.next() * 2 * Math.PI;
        int n = 2 + (int) (d.next() * 3);
        Vent[] vents = new Vent[Math.min(VENTS_MOST, n)];
        vents[0] = new Vent(0, 1);
        for (int i = 1; i < vents.length; i++) {
            double off = (i % 2 == 1 ? 1 : -1) * (0.35 + 0.35 * d.next()) * (1 + 0.25 * (i / 2));
            vents[i] = new Vent(off, 0.45 + 0.35 * d.next());
        }
        double[] am = new double[COAST.length], ph = new double[COAST.length];
        for (int i = 0; i < am.length; i++) {
            am[i] = COAST[i] * (0.6 + 0.7 * d.next());
            ph[i] = d.next() * 2 * Math.PI;
        }
        // On the weather side, but not along the fissure: a side vent would stand in the way.
        double notch = wind + Math.PI + (d.next() - 0.5) * 1.2;
        double off = Math.IEEEremainder(notch - fissure, Math.PI);
        if (Math.abs(off) < CLEAR) notch += (off < 0 ? -CLEAR : CLEAR) - off;
        return new Plan(seed, x, z, depth, r, END * r / RADIUS, fissure, wind, notch, vents, am, ph,
                (int) (SeedHash.mix(seed ^ 0x15A2D5EAL) & 0xFFFFFF));
    }

    /** A run of dice off one seed. */
    private static final class Dice {
        private long h;

        Dice(long seed) {
            h = SeedHash.mix(seed ^ 0x5EAB1274L);
        }

        double next() {
            h = SeedHash.mix(h + 0x9E3779B97F4A7C15L);
            return SeedHash.rand01(h);
        }
    }

    /**
     * The crater's half width for a crest {@code h} blocks over the sea. A pit a few blocks wide under water, twice as
     * wide where the blasts break the surface. It must never widen faster than its wall is steep ({@link #INN} times its
     * growth under 1), or the ground at its rim would sink as the crest rises.
     */
    static double crater(double h) {
        return 3 + 1.35 * Math.max(0, Math.min(h, -2) + 14) + 0.85 * Math.max(0, h + 2);
    }

    /** The crater's half width of the main vent for a crest in a plan's own size. */
    public static double crater(Plan p, double crest) {
        return p.k() * crater(crest / p.k());
    }

    /**
     * What a column's place alone decides, worked out once: with it the height for a crest costs a few multiplications,
     * and an island of ninety thousand columns can be asked over and over while it grows. {@link #SIZE} numbers a column.
     */
    static final int SIZE = 2 * VENTS_MOST + 5;
    private static final int GAP = 2 * VENTS_MOST, GULLY = GAP + 1, DIST = GAP + 2, FINE = GAP + 3, TURN = GAP + 4;

    /** Fills {@code out} from {@code at} with a column's numbers. */
    static void column(Plan p, int x, int z, float[] out, int at) {
        double k = p.k();
        double n17 = ValueNoise.noise(x + p.noise, z - p.noise, 17 * k);
        double n41 = ValueNoise.noise(x - p.noise, z + p.noise, 41 * k);
        double n6 = ValueNoise.noise(x + p.noise * 2, z + p.noise, 6 * k);
        for (int i = 0; i < p.vents.length; i++) {
            double dx = (x + 0.5 - p.ventX(i)) / k, dz = (z + 0.5 - p.ventZ(i)) / k;
            double th = Math.atan2(dz, dx), d = Math.sqrt(dx * dx + dz * dz), st = 1;
            for (int n = 0; n < p.am.length; n++) st += p.am[n] * Math.cos((n + 2) * th + p.ph[n] + i);
            out[at + 2 * i] = (float) (d / st + 2.0 * n17);
            double lip = 0.12 * Math.cos(th - p.wind) - 0.10 + 0.10 * n41;
            for (int n = 0; n < CREST.length; n++) lip += CREST[n] * Math.cos((n + 1) * (th + i) + 1.7 * p.ph[n]);
            out[at + 2 * i + 1] = (float) lip;
            if (i == 0) {
                // The breach: a channel from the vent out, a little crooked, widening on its way. It cuts through
                // whatever stands there, a side vent's flank too: cut only out of the main ring, it was filled again.
                double along = d * Math.cos(th - p.notch), across = d * Math.sin(th - p.notch) + 3 * n17 + 8 * n41 * Math.min(1, d / 45);
                double a = across / Math.min(17, 7 + 0.22 * d);
                out[at + GAP] = (float) (Math.exp(-a * a * a * a) * Math.max(0, Math.min(1, along / 8 + 0.5)));
                double g = Math.max(0, Math.sin(23 * th + 3 * n17 + 5 * n41));
                out[at + GULLY] = (float) (g * g * g);
                out[at + DIST] = (float) d;
                out[at + TURN] = (float) (2 * th + p.ph[0]);
            }
        }
        out[at + FINE] = (float) n6;
    }

    /**
     * How high the column stands, blocks over the sea, whole and part, for a main crest of {@code crest} and the breach
     * open by {@code open} (1: its floor lies four blocks under the sea, which runs in; 0: {@link #SILL} blocks over it). {@code bed} is the sea's floor there before
     * the island; the answer is never under it.
     */
    static double top(Plan p, float[] c, int at, double bed, double crest, double open) {
        return top(p, c, at, bed, crest, open, 0);
    }

    /** The same with the main vent's pit {@code wide} blocks wider than its crest makes it, blown out by a great burst (round 423). */
    static double blown(Plan p, double bed, int x, int z, double crest, double open, double wide) {
        float[] c = new float[SIZE];
        column(p, x, z, c, 0);
        return top(p, c, 0, bed, crest, open, wide / p.k());
    }

    private static double top(Plan p, float[] c, int at, double bed, double crest, double open, double wide) {
        double k = p.k(), h0 = crest / k, b = bed / k, best = -1e9;
        double fade = Math.max(0, Math.min(1, (p.end - crest) / k / SURGE_ENDS));
        double surge = SURGE * fade * Math.sin(h0 * SURGE_PACE + c[at + TURN]) * Math.max(0, Math.min(1, (h0 + 12) / 8));
        for (int i = 0; i < p.vents.length; i++) {
            double h = i == 0 ? h0 : side(p.vents[i].weight, h0);
            double d = c[at + 2 * i], rc = crater(h);
            double lip = h + Math.max(0, h + 8) * c[at + 2 * i + 1] + surge;
            double t;
            if (d >= rc) {
                t = lip - (d - rc) * OUT;
                if (t < 0) t *= SUB / OUT;
            } else {
                // Towards the middle the ring's ups and downs die out, or they would meet over the vent in a fold.
                double in = Math.max(0, d / rc), mean = h - 0.10 * Math.max(0, h + 8);
                t = mean + (lip - mean) * in * in * (3 - 2 * in) - (rc - d) * INN;
            }
            if (i == 0 && wide > 0 && d < rc + wide) t = Math.min(t, lip - wide * OUT - (rc + wide - Math.max(0, d)) * INN);
            double q = Math.max(0, 4 - Math.abs(best - t));
            best = Math.max(best, t) + q * q / 16;
        }
        best -= c[at + GAP] * Math.max(0, best - (SILL / k - open * (SILL / k + 4)));
        best += 0.8 * c[at + FINE];
        double dry = Math.max(0, Math.min(1, best / 12)) * Math.max(0, Math.min(1, (c[at + DIST] - crater(h0) - 4) / 14));
        best -= 1.6 * dry * c[at + GULLY];
        // The foot runs out over the floor instead of meeting it in an edge.
        if (best <= b - 6) return bed;
        double q = Math.max(0, 6 - Math.abs(best - b));
        return Math.max(bed, k * (Math.max(best, b) + q * q / 24));
    }

    /** The height of one column asked by itself; a sweep keeps the columns' numbers ({@link IslandField}). */
    public static double top(Plan p, double bed, int x, int z, double crest, double open) {
        float[] c = new float[SIZE];
        column(p, x, z, c, 0);
        return top(p, c, 0, bed, crest, open);
    }
}
