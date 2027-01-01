// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;

/**
 * The later eruptions of an island born at sea, pure (round 423): when each comes, how large it is, where it breaks out,
 * and the heap of cinders it leaves. All of it follows from the island's seed and the eruption's number, so a world opened
 * again goes on with the same list and nothing of it has to be kept but how far it has got.
 *
 * <h2>What the list is like</h2>
 * Young islands go on as they began, only smaller: Anak Krakatau has erupted every year or two since 1927 and is a
 * little higher after each. Most eruptions are small and a few are large; the rests between them differ by three times
 * and grow longer with the island's age. Each has one place it breaks out at, some a second: the vent in the crater, or a
 * crack in the outer slope. A few throw cinders only, the rest end with lava.
 *
 * <h2>How much it grows</h2>
 * An eruption brings so much rock and not so much height: {@link #solve} finds the crest that rock makes on the ground as
 * it lies. So the first cone in the empty crater stands up quickly and one on top of ten others adds a block or two.
 */
public final class AgainRule {

    private AgainRule() {}

    /** The rests get longer by so much of the first with each eruption, up to so many times. */
    static final double SLOWER = 0.12, SLOWEST = 3;
    /** Cinders an eruption brings, blocks for an island of the usual size: the smallest, and how much more the largest. */
    static final double CINDERS = 3000, CINDERS_MORE = 6000;
    /** The share of the birth's lava it brings: the smallest, and how much more the largest. */
    static final double LAVA = 0.28, LAVA_MORE = 0.42;
    /** The land it adds, a share of what stands dry when it wakes: the smallest, and how much more the largest. */
    static final double GAINS = 0.03, GAINS_MORE = 0.04;
    /** The cinders' slope over the sea and under it, and the wall of the pit at their top. */
    static final double SLOPE = 0.62, WET = 0.55, PIT = 0.75;
    /**
     * By how much steeper it lies further from its vent than it would reach on level ground. On a slope nearly as steep as
     * itself it had no foot: all its rock ran down to the sea as one thin sheet and hardly a cone stood at the vent.
     */
    static final double DRAWN_IN = 0.28;
    /** How far from its vent a heap is laid, blocks, and from where on it thins out faster. */
    static final int REACH = 56, THINS = 42;
    /** How much higher than the ring's own crest the crater's cone may end, blocks for the usual size; a side cone over its ground. */
    static final double OVER_RING = 9, OVER_GROUND = 12;
    /** Places on the outer slope tried for a side vent. */
    static final int TRIES = 10;
    /** The coast is not built out further than this many times the island's half width. */
    static final double FURTHEST = 1.55;

    /** One place an eruption breaks out at: in the crater, or on the outer slope; its share of the rock. */
    public record Vent(boolean crater, double share) {}

    /**
     * One eruption: its rest before it by the mean one's 1, its size 0 to 1, whether it brings more cinders and less lava
     * than most, its places one after the other.
     */
    public record Event(int n, double gap, double size, boolean ashy, Vent[] vents) {}

    private static double dice(long seed, int n, int what) {
        return SeedHash.rand01(SeedHash.hash(seed, n, what, 0xA6A1));
    }

    /** The {@code n}th eruption after the birth, from 0. */
    public static Event event(long seed, int n) {
        double u = dice(seed, n, 1), s = dice(seed, n, 2);
        double gap = (0.5 + u) * Math.min(SLOWEST, 1 + SLOWER * n);
        // Small ones are many and large ones few.
        double size = Math.pow(s, 1.7);
        boolean ashy = n > 0 && dice(seed, n, 3) >= 0.8;
        boolean crater = dice(seed, n, 4) < 0.5, both = dice(seed, n, 5) < 0.25 + 0.45 * size;
        if (!both) return new Event(n, gap, size, ashy, new Vent[]{new Vent(crater, 1)});
        double a = 0.5 + 0.2 * dice(seed, n, 7);
        return new Event(n, gap, size, ashy, new Vent[]{new Vent(crater, a), new Vent(!crater, 1 - a)});
    }

    /** One that came due with nobody by waits so long once somebody is, days: not each time the moment a sail comes in sight. */
    public static double landfall(long seed, int n) {
        return 0.1 + 0.6 * dice(seed, n, 9);
    }

    /** The cinders of an eruption, blocks; {@code k}: the island's scale against the usual one. */
    public static double cinders(Event e, double k) {
        return (CINDERS + CINDERS_MORE * e.size) * k * k * k * (e.ashy ? 1.4 : 1);
    }

    /** Its lava, a share of the birth's. */
    public static double lava(Event e) {
        return (LAVA + LAVA_MORE * e.size) * (e.ashy ? 0.7 : 1);
    }

    /** The columns of new land its lava is to make, where {@code dry} columns stand over the sea. */
    public static int gains(Event e, double dry) {
        return (int) Math.round(dry * (GAINS + GAINS_MORE * e.size) * (e.ashy ? 0.8 : 1));
    }

    /**
     * How long one more pulse is to last, game minutes, where the lava has made only {@code got} of {@code wanted} columns in
     * {@code poured} minutes; 0 for none: near enough is good enough.
     */
    public static double more(int got, int wanted, double poured) {
        if (got >= 0.9 * wanted) return 0;
        return Math.max(1, Math.min(4, poured * (wanted - got) / Math.max(got, 0.25 * wanted)));
    }

    /** Its lengths at speed 1, ticks: the warning, one place's cinders. */
    public static double warning(Event e) {
        return 2400 + 1200 * e.size;
    }

    public static double throwing(Event e, Vent v) {
        return (3000 + 4200 * e.size) * (0.4 + 0.6 * v.share);
    }

    /** One pulse of its lava: its rate, m3/s, its length and the pause after it, game minutes. */
    public record Pulse(double rate, double minutes, double pause) {}

    /**
     * The pulses a place's lava comes in. {@code volume}: m3 in the model; {@code perMinute}: what a rate of one m3/s
     * brings in so many minutes there, m3.
     */
    public static Pulse[] pulses(long seed, Event e, int vent, double volume, java.util.function.DoubleUnaryOperator perMinute) {
        if (volume <= 0) return new Pulse[0];
        int n = 2 + (int) (dice(seed, e.n, 20 + vent) * (1.5 + 1.5 * e.size));
        double[] part = new double[n];
        double all = 0;
        for (int i = 0; i < n; i++) all += part[i] = 0.5 + dice(seed, e.n, 30 + 8 * vent + i);
        double minutes = (4.5 + 5 * e.size) * (0.5 + 0.5 * e.vents[vent].share);
        Pulse[] out = new Pulse[n];
        for (int i = 0; i < n; i++) {
            double m = Math.max(1, minutes * part[i] / all);
            out[i] = new Pulse(volume * part[i] / all / perMinute.applyAsDouble(m), m, i == n - 1 ? 0 : 0.4 + 0.8 * dice(seed, e.n, 60 + 8 * vent + i));
        }
        return out;
    }

    // ------------------------------------------------------------------ its steam

    /** How thick the steam stands over the heap's top and over all the mouths of its lava together; 1 is a birth's column. */
    public record Steam(double top, double mouths) {}

    /**
     * Where a later eruption steams (round 427). The gas leaves the melt where the melt comes out: the heap's top while it
     * throws cinders, the mouths at its foot once lava runs from them, and the top then only smokes a little.
     * {@code phase}: the number of {@code IslandAgain.Phase}; {@code known}: whether the mouths have been told of.
     */
    public static Steam steam(int phase, double part, boolean known) {
        return switch (phase) {
            case 1 -> new Steam(0.05 + 0.4 * part * part, 0);
            case 2 -> new Steam(0.22, 0);
            case 3 -> known ? new Steam(0.02, 0.2) : new Steam(0.14, 0);
            case 4 -> known ? new Steam(0.02, 0.04) : new Steam(0.05, 0);
            default -> new Steam(0, 0);
        };
    }

    /** The part of the mouths' steam that rises from the {@code i}th of {@code n}: the first is the one the fountain plays over. */
    public static double mouthShare(int i, int n) {
        return (i == 0 ? 2.0 : 1.0) / (n + 1);
    }

    // ------------------------------------------------------------------ where

    /**
     * The bearing of a side vent's {@code i}th try, radians: turned on by the golden angle, never into the gap of the ring,
     * where the crater's lava goes.
     */
    public static double bearing(IslandShape.Plan p, int n, int i) {
        double th = dice(p.seed(), n, 10) * 2 * Math.PI + i * 2.399963;
        double off = Math.IEEEremainder(th - p.notch(), 2 * Math.PI);
        double clear = Math.toRadians(38);
        return Math.abs(off) < clear ? p.notch() + (off < 0 ? -clear : clear) * (1 + 0.5 * Math.abs(off) / clear) : th;
    }

    /** How far out between the ring's crest and the coast a side vent opens, blocks from the middle; -1 where there is no room. */
    public static double out(IslandShape.Plan p, int n, int i, double coast) {
        double ring = IslandShape.crater(p, p.end()) + 6 * p.k();
        if (coast < ring + 12 || coast > FURTHEST * p.r()) return -1;
        return ring + (coast - ring) * (0.35 + 0.3 * dice(p.seed(), n, 40 + i));
    }

    /**
     * Whether something built at {@code (bx, bz)} keeps a vent at {@code (x, z)} from opening: it stands within
     * {@code near} blocks, or further from the island's middle in the way its lava goes. {@code way}: that way, radians.
     */
    public static boolean inTheWay(double cx, double cz, double x, double z, double way, double near, double bx, double bz) {
        if (Math.hypot(bx - x, bz - z) < near) return true;
        double along = (bx - x) * Math.cos(way) + (bz - z) * Math.sin(way), across = Math.abs(-(bx - x) * Math.sin(way) + (bz - z) * Math.cos(way));
        return along > 0 && across < near * 0.6 + 0.6 * along;
    }

    // ------------------------------------------------------------------ the heap

    /**
     * A heap of cinders: its vent, the ground there before it, and how high its crest ends, both blocks over the sea; and
     * the way its rim is breached, radians, not a number where it is whole (a heap of before round 428).
     */
    public record Cone(int x, int z, double ground, double crest, boolean crater, int salt, double way) {

        /** The same heap while its crest has come so far. */
        Cone at(double crest) {
            return new Cone(x, z, ground, crest, crater, salt, way);
        }

        /** How high the lava in the heap's pit has to stand to run out through its breach, blocks over the sea. */
        double sill() {
            double high = Math.max(0, crest - ground);
            return crest - 0.08 * high - pit(high) * PIT + POOL;
        }
    }

    /**
     * The breach the lava leaves a heap's pit by (round 428): how deep it stands in the pit first, blocks; half the
     * breach's width at the pit, less for a small one, and by how much it widens a block on; how fast its floor falls.
     */
    static final double POOL = 0.6, BREACH = 5, WIDENS = 0.4, FALLS = 0.3;

    /** The half width of the pit at a heap's top. It widens slower than the pit's wall is steep, so no ground sinks as it grows. */
    static double pit(double high) {
        return 1.8 + 0.34 * Math.max(0, Math.min(12, high));
    }

    /**
     * Whether a heap covers a column that stands {@code h} blocks over the sea now: where its slope runs out under the
     * ground that was there, nothing was laid.
     */
    static boolean buries(Cone c, int x, int z, double h) {
        double t = top(c, x, z);
        return t > -1 && t > h - 0.75;
    }

    /**
     * How high a heap stands at a column, blocks over the sea; minus a great deal past its reach. A little out of round,
     * its crest uneven, and its slope drawn in by a rill here and there.
     */
    static double top(Cone c, int x, int z) {
        double dx = x + 0.5 - c.x - 0.5, dz = z + 0.5 - c.z - 0.5, far = Math.sqrt(dx * dx + dz * dz);
        if (far > REACH) return -999;
        double th = Math.atan2(dz, dx), turn = (c.salt & 1023) * Math.PI / 512;
        double d = far / (1 + 0.09 * Math.cos(2 * th + turn) + 0.06 * Math.cos(3 * th - 2 * turn) + 0.03 * Math.cos(5 * th + 3 * turn));
        double high = Math.max(0, c.crest - c.ground), rc = pit(high);
        double lip = c.crest + 0.13 * high * Math.cos(th - turn) + 0.10 * high * Math.cos(2 * th + 1.3 * turn);
        // One breached on a side is as good as even round the rest: it would run over at its lowest place, not by its breach.
        if (!Double.isNaN(c.way)) lip = Math.max(lip, c.crest);
        double t;
        if (d >= rc) {
            t = lip - (d - rc) * SLOPE - DRAWN_IN * Math.max(0, d - rc - high / SLOPE);
            double rill = Math.max(0, Math.sin(11 * th + 2.5 * ValueNoise.noise(x + c.salt, z - c.salt, 9)));
            t -= 0.9 * rill * rill * Math.min(1, (d - rc) / 9);
            t += 0.55 * ValueNoise.noise(x - c.salt, z + c.salt, 5) * (Double.isNaN(c.way) ? 1 : Math.min(1, (d - rc) / 5));
        } else {
            double in = d / rc, mean = c.crest - 0.08 * high;
            t = mean + (lip - mean) * in * in - (rc - d) * PIT;
        }
        if (!Double.isNaN(c.way)) {
            // The side the lava runs out by was carried off with it as the heap grew: a gap in the rim, its walls as steep as loose cinders stand.
            double along = dx * Math.cos(c.way) + dz * Math.sin(c.way), across = Math.abs(dz * Math.cos(c.way) - dx * Math.sin(c.way));
            if (along > 0) t = Math.min(t, c.sill() - FALLS * along + Math.max(0, across - Math.min(BREACH, 0.9 * rc) - WIDENS * along));
        }
        if (t < 0) t *= WET / SLOPE;
        return far > THINS ? t - (far - THINS) * 0.7 : t;
    }

    /** The ground round a vent as it lies: whole blocks over the sea by rows of x on a square {@code 2 * REACH + 1} wide. */
    interface Ground {
        /** {@link DeltaRule#NONE} where it cannot be built on. */
        int at(int x, int z);
    }

    /** The blocks a heap takes over the ground as it lies; summed on every {@code step}th column each way. */
    static double takes(Cone c, Ground g, int step) {
        double all = 0;
        for (int x = c.x - REACH; x <= c.x + REACH; x += step) {
            for (int z = c.z - REACH; z <= c.z + REACH; z += step) {
                double t = top(c, x, z);
                if (t < -60) continue;
                int has = g.at(x, z);
                if (has != DeltaRule.NONE) all += Math.max(0, Math.round(t) - has);
            }
        }
        return all * step * step;
    }

    /**
     * The crest {@code blocks} of cinders make over the ground as it lies, never over {@code most}. Never under the ground
     * at the vent and a block more: then there is no heap worth the name, and none is laid.
     */
    static double solve(Cone c, Ground g, double blocks, double most) {
        Solver s = new Solver(c, g, blocks, most);
        while (!s.step()) ;
        return s.crest();
    }

    /** The same a step at a time, for the server's thread: one whole search in one tick was a hitch the first time. */
    static final class Solver {
        private final Cone c;
        private final Ground g;
        private final double blocks;
        private double lo, hi;
        private int done;

        Solver(Cone c, Ground g, double blocks, double most) {
            this.c = c;
            this.g = g;
            this.blocks = blocks;
            lo = c.ground;
            hi = Math.max(c.ground, most);
        }

        /** One look at how much rock a crest takes; returns whether the crest is found. */
        boolean step() {
            if (done == 0) {
                if (takes(c.at(hi), g, 2) <= blocks) {
                    lo = hi;
                    done = 9;
                }
            } else {
                double mid = (lo + hi) / 2;
                if (takes(c.at(mid), g, 2) < blocks) lo = mid;
                else hi = mid;
            }
            return ++done > 9;
        }

        double crest() {
            return lo;
        }
    }

    /** The highest a heap may end, blocks over the sea. */
    static double most(IslandShape.Plan p, boolean crater, double ground) {
        double ring = p.end() + OVER_RING * p.k();
        return crater ? ring : Math.min(ring, ground + OVER_GROUND * p.k());
    }

    /** How high the crest stands once {@code part} of the cinders are down: a heap's height goes as less than the root of its rock. */
    static double crestAt(Cone c, double part) {
        return c.ground + (c.crest - c.ground) * Math.pow(Math.max(0, Math.min(1, part)), 0.42);
    }
}
