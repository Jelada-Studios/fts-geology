// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.util.SeedHash;

import java.util.ArrayList;
import java.util.List;

/**
 * An oxbow lake (OXBOWS, round 440): a loop a winding river has left. On flat ground a river's bends grow until the neck
 * of one is so thin that a flood breaks through it; the river takes the short way, silt plugs the loop's two ends, and
 * the loop stays behind as a crescent of still water as wide as the river was, its level the water table's, which is the
 * river's. In time it fills: first its ends and its edges, then all of it, until a shallow dry hollow in the meadow shows
 * where the river ran.
 *
 * <p>The river itself is not touched. A loop is laid <em>beside</em> it, where the river is gentle and winds, on ground
 * that is flat all round the loop, and only where the whole of it stands clear of every river's water: the ground of its
 * rim is never under its water, and its water is never over the river's, so neither can run into the other. Everything is
 * worked out from the seed, the lengths of river of one index square and the raw ground, as the square itself is, so
 * every thread and every order of chunks finds the same lakes. A loop lies wholly inside its square.</p>
 *
 * <p>The loop's line is the one rivers take in a full bend: the way it runs turns as a cosine along it (Langbein and
 * Leopold's sine-generated curve), here past a right angle at both ends, so that they come round toward each other as at
 * a neck about to be cut. {@code RiverNetwork} gives its wet columns out as a small lake's; {@link #dry} lays its banks
 * and the hollows of its silted ends.</p>
 */
final class Oxbow {

    /** How far apart the line's places are, blocks. */
    private static final double STEP = 2.0;
    /** The narrowest and the widest river that leaves one, half its flat bed. */
    static final double HALF_LEAST = 1.6, HALF_MOST = 11.0;
    /** Suitable river to a lake, blocks: how rare they are. */
    static final double ONE_IN = 1200.0;
    /** The most the river may fall over {@link #REACH} of its widths either way, blocks, and how much it has to wind there. */
    private static final double FALL_MOST = 2.05, WINDS = 1.12;
    private static final double REACH = 8.0;
    /** The loop's length along its line, in its own widths. */
    private static final double LONG_LEAST = 9.0, LONG_MOST = 17.0;
    /** How far the way it runs has turned at its two ends, degrees off the river's. */
    private static final double TURN_LEAST = 96.0, TURN_MOST = 118.0;
    /** Dry ground between the loop's own water and any river's, blocks, along its sides; and how far off its ends may lie, in widths. */
    static final double CLEAR = 4.0, END_FAR = 2.6;
    /** The most the ground round the loop may stand over its water, blocks, and the most of it on the average. */
    private static final double RIM_MOST = 4.6, RIM_MEAN = 3.4;
    /** How far past its water the ground is looked at, and how far its banks lie back at the most. */
    private static final double RIM = 5.0;
    static final double BANK = 9.0;
    /** The bank's rise a block out from the water. */
    private static final double RISE = 0.42;
    /** How many places a square tries before it goes without. */
    private static final int TRIES = 40;

    /** How far a loop has filled: YOUNG open from end to end, SILTED open in its middle, SCAR a hollow with a pool or none. */
    enum Age {YOUNG, SILTED, SCAR}

    /** The line, place by place; how wide the old channel is each way there, how wide its water, and how deep. */
    private final double[] x, z, bed, wet, deep;
    /** The block the water's top is, and how deep the dry hollow lies under the meadow in its middle. */
    final int water;
    final double hollow;
    final Age age;
    /** The side the bend's outer bank lies, where the water is deepest: 1 or -1 across the line. */
    private final int outer;
    /** The box round everything it changes. */
    final int x0, z0, x1, z1;

    private Oxbow(double[] x, double[] z, double[] bed, double[] wet, double[] deep, int water, double hollow, Age age, int outer) {
        this.x = x;
        this.z = z;
        this.bed = bed;
        this.wet = wet;
        this.deep = deep;
        this.water = water;
        this.hollow = hollow;
        this.age = age;
        this.outer = outer;
        double a = Double.MAX_VALUE, b = Double.MAX_VALUE, c = -Double.MAX_VALUE, d = -Double.MAX_VALUE;
        for (int i = 0; i < x.length; i++) {
            double r = bed[i] + BANK + 1.0;
            a = Math.min(a, x[i] - r);
            b = Math.min(b, z[i] - r);
            c = Math.max(c, x[i] + r);
            d = Math.max(d, z[i] + r);
        }
        x0 = (int) Math.floor(a);
        z0 = (int) Math.floor(b);
        x1 = (int) Math.ceil(c);
        z1 = (int) Math.ceil(d);
    }

    // === A column ===========================================================

    /** A column by the line: how far off it is, on which side, and the old channel's half width, water and depth there. */
    private record Near(double off, double side, double bed, double wet, double deep) {}

    boolean holds(int px, int pz) {
        return px >= x0 && px <= x1 && pz >= z0 && pz <= z1;
    }

    /** Whether a column is the loop's own: its water, the bank lying back from it, or the old channel's silt. */
    boolean owns(int px, int pz) {
        if (!holds(px, pz)) return false;
        Near n = near(px + 0.5, pz + 0.5);
        return n.off < n.bed + 1.5 || shore(px + 0.5, pz + 0.5) < BANK - 2.0;
    }

    private Near near(double px, double pz) {
        double best = Double.MAX_VALUE, side = 0, bt = 0;
        int bi = 0;
        for (int i = 0; i + 1 < x.length; i++) {
            double ax = x[i + 1] - x[i], az = z[i + 1] - z[i], l2 = ax * ax + az * az;
            double t = l2 < 1e-9 ? 0 : Math.max(0, Math.min(1, ((px - x[i]) * ax + (pz - z[i]) * az) / l2));
            double dx = px - x[i] - ax * t, dz = pz - z[i] - az * t, d2 = dx * dx + dz * dz;
            if (d2 < best) {
                best = d2;
                bi = i;
                bt = t;
                side = Math.signum(ax * dz - az * dx);
            }
        }
        return new Near(Math.sqrt(best), side, mix(bed, bi, bt), mix(wet, bi, bt), mix(deep, bi, bt));
    }

    private static double mix(double[] v, int i, double t) {
        return v[i] + (v[i + 1] - v[i]) * t;
    }

    /**
     * The ground's height under the water at a column, NaN where it holds none: a block under the water at its edge, its
     * whole depth past the middle, toward the outer bank of the old bend.
     */
    double floor(int px, int pz) {
        if (!holds(px, pz)) return Double.NaN;
        Near n = near(px + 0.5, pz + 0.5);
        return wetAt(n) ? bedOf(n) : Double.NaN;
    }

    private static boolean wetAt(Near n) {
        return n.wet > 0.7 && n.off < n.wet;
    }

    private double bedOf(Near n) {
        double across = n.off * n.side * outer / n.wet - 0.22;
        across /= across > 0 ? 0.78 : 1.22;
        double depth = 1.0 + (n.deep - 1.0) * Math.pow(Math.max(0.0, 1.0 - across * across), 0.7);
        return water + 0.49 - depth;
    }

    /**
     * The dry ground at a column by the loop: its bank, lying back from the water, and the hollow of its silted ends.
     * Never raised, and never under the water's top block. {@code ground} itself away from it.
     */
    double dry(int px, int pz, double ground) {
        if (!holds(px, pz) || ground <= water + 0.5) return ground;
        Near n = near(px + 0.5, pz + 0.5);
        if (wetAt(n)) return ground;
        double g = ground;
        if (n.bed > 0.5) {
            double a = n.off / (n.bed + 1.5);
            if (a < 1.0) g = Math.min(g, ground - hollow * (1.0 - a * a) * Math.min(1.0, n.bed / 2.5));
        }
        // The bank is the nearest water's, along the line or across the loop: off the line's place alone the bank ended
        // in a step where the water ends.
        double out = shore(px + 0.5, pz + 0.5);
        if (out < BANK) g = Math.min(g, water + 0.6 + RISE * out + 0.045 * out * out);
        return Math.max(g, water + 0.5);
    }

    /** How far a column is from the loop's water, blocks; {@link #BANK} or more where it is too far to matter. */
    private double shore(double px, double pz) {
        double best = BANK;
        for (int i = 0; i < x.length; i++) {
            if (wet[i] <= 0.7) continue;
            best = Math.min(best, Math.hypot(px - x[i], pz - z[i]) - wet[i]);
        }
        return Math.max(0.0, best);
    }

    // === Where one lies =====================================================

    /** A place of the river a loop may lie beside: the length, the way the river runs there on the whole. */
    private record Spot(RiverNetwork.Point p, double ux, double uz) {}

    /** A run of lengths, one going on from another. */
    static List<List<RiverNetwork.Point>> courses(RiverNetwork.Point[] points) {
        java.util.HashMap<Long, Integer> from = new java.util.HashMap<>();
        java.util.HashSet<Long> to = new java.util.HashSet<>();
        for (int i = 0; i < points.length; i++) {
            if (!runs(points[i])) continue;
            from.putIfAbsent(place(points[i].x(), points[i].z()), i);
            to.add(place(points[i].ex(), points[i].ez()));
        }
        List<List<RiverNetwork.Point>> out = new ArrayList<>();
        boolean[] seen = new boolean[points.length];
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < points.length; i++) {
                if (seen[i] || !runs(points[i]) || pass == 0 && to.contains(place(points[i].x(), points[i].z()))) continue;
                List<RiverNetwork.Point> run = new ArrayList<>();
                for (Integer k = i; k != null && !seen[k]; k = from.get(place(points[k].ex(), points[k].ez()))) {
                    seen[k] = true;
                    run.add(points[k]);
                }
                out.add(run);
            }
        }
        return out;
    }

    private static boolean runs(RiverNetwork.Point p) {
        return p.channel() && !p.sunk() && (p.x() != p.ex() || p.z() != p.ez());
    }

    private static long place(float x, float z) {
        return ((long) Math.round(x * 8.0) << 32) ^ (Math.round(z * 8.0) & 0xFFFFFFFFL);
    }

    /** A gentle, winding stretch of river inside the box, place by place; {@code length} takes how long all of it is. */
    private static List<Spot> spots(RiverNetwork.Point[] points, double x0, double z0, double size, int sea, double[] length) {
        List<Spot> out = new ArrayList<>();
        for (List<RiverNetwork.Point> run : courses(points)) {
            int n = run.size();
            double[] s = new double[n + 1];
            for (int i = 0; i < n; i++) s[i + 1] = s[i] + Math.hypot(run.get(i).ex() - run.get(i).x(), run.get(i).ez() - run.get(i).z());
            int a = 0, b = 0;
            for (int i = 0; i < n; i++) {
                RiverNetwork.Point p = run.get(i);
                double w = width(p), reach = REACH * w;
                while (s[a + 1] < s[i] - reach) a++;
                while (b < n - 1 && s[b + 1] < s[i] + reach) b++;
                if (p.halfWidth() < HALF_LEAST || p.halfWidth() > HALF_MOST) continue;
                if (p.x() < x0 || p.z() < z0 || p.x() >= x0 + size || p.z() >= z0 + size) continue;
                if (Math.floor(p.waterEnd()) <= sea || p.cut() > 0) continue;
                RiverNetwork.Point f = run.get(a), l = run.get(b);
                double way = s[b + 1] - s[a];
                // Too short a stretch of it in sight to say how it runs.
                if (way < reach) continue;
                double dx = l.ex() - f.x(), dz = l.ez() - f.z(), chord = Math.hypot(dx, dz);
                if (f.water() - l.waterEnd() > FALL_MOST || way < WINDS * chord || chord < 2 * w) continue;
                length[0] += s[i + 1] - s[i];
                out.add(new Spot(p, dx / chord, dz / chord));
            }
        }
        return out;
    }

    /** A river's width at the water. */
    private static double width(RiverNetwork.Point p) {
        return RiverSwing.wet(p.halfWidth());
    }

    /** What lies in a loop's way that the lengths do not tell: a lake's water within some blocks of a place. */
    interface Lakes {
        boolean near(double x, double z);
    }

    /** For the audit: how much river of a square is gentle and winding enough, and why the places tried were refused. */
    static final class Tally {
        double river, fit;
        int asked, made, square, river_, far, lake, low, high;
    }

    /**
     * The oxbow lake of one index square, or null: nearly always. {@code points} are the lengths of river within reach of
     * the square, {@code ground} the raw ground, {@code sea} the sea's level.
     */
    static Oxbow of(long seed, int bx, int bz, int size, RiverNetwork.Point[] points, Lakes lakes, DrainageLattice.Ground ground,
                    int sea, Tally tally) {
        double x0 = bx * (double) size, z0 = bz * (double) size;
        double[] fit = new double[1];
        List<Spot> spots = spots(points, x0, z0, size, sea, fit);
        if (tally != null) tally.fit += fit[0];
        if (spots.isEmpty()) return null;
        long h = SeedHash.hash(seed, bx, bz, 0x0BB0L);
        if (SeedHash.rand01(h) >= 1.0 - Math.exp(-fit[0] / ONE_IN)) return null;
        if (tally != null) tally.asked++;
        for (int go = 0; go < TRIES; go++) {
            h = SeedHash.mix(h + 0x51L);
            Spot at = spots.get((int) (SeedHash.rand01(h) * spots.size()));
            Oxbow made = lay(SeedHash.mix(h ^ 0x77L), at, x0, z0, size, points, lakes, ground, tally);
            if (made != null) {
                if (tally != null) tally.made++;
                return made;
            }
        }
        return null;
    }

    private static Oxbow lay(long h, Spot at, double x0, double z0, int size, RiverNetwork.Point[] points, Lakes lakes,
                             DrainageLattice.Ground ground, Tally tally) {
        double[] r = new double[12];
        for (int i = 0; i < r.length; i++) {
            h = SeedHash.mix(h + 0x2DL);
            r[i] = SeedHash.rand01(h);
        }
        int side = r[0] < 0.5 ? 1 : -1;
        Age age = r[1] < 0.42 ? Age.YOUNG : r[1] < 0.8 ? Age.SILTED : Age.SCAR;
        double wide = width(at.p) * (0.86 + 0.2 * r[2]);
        double length = wide * (LONG_LEAST + (LONG_MOST - LONG_LEAST) * r[3]);
        double turn = Math.toRadians(TURN_LEAST + (TURN_MOST - TURN_LEAST) * r[4]), skew = 0.13 * (r[5] - 0.5) * 2.0, lean = 0.35 * (r[6] - 0.5) * 2.0;
        int n = Math.max(8, (int) Math.ceil(length / STEP));
        double[] x = new double[n + 1], z = new double[n + 1];
        double nx = -at.uz * side, nz = at.ux * side, step = length / n;
        for (int i = 0; i < n; i++) {
            double t = (i + 0.5) / n, way = turn * Math.cos(Math.PI * (t + skew * Math.sin(Math.PI * t))) + lean * Math.sin(Math.PI * t) * Math.sin(Math.PI * t);
            double c = Math.cos(way), s = Math.sin(way);
            x[i + 1] = x[i] + step * (at.ux * c + nx * s);
            z[i + 1] = z[i] + step * (at.uz * c + nz * s);
        }
        // Its two ends to either side of the place, so far off the river that its silt has room.
        double[] bed = new double[n + 1], wet = new double[n + 1], deep = new double[n + 1];
        double open = age == Age.YOUNG ? 0.94 : age == Age.SILTED ? 0.5 + 0.3 * r[7] : r[7] < 0.45 ? 0.0 : 0.16 + 0.2 * r[7];
        double mid = 0.5 + (age == Age.YOUNG ? 0.02 : 0.12) * (r[8] - 0.5) * 2.0;
        double most = age == Age.YOUNG ? 2.2 + 0.8 * r[9] : age == Age.SILTED ? 1.6 + 0.8 * r[9] : 1.2;
        double full = age == Age.YOUNG ? 0.97 : age == Age.SILTED ? 0.8 : 0.55;
        for (int i = 0; i <= n; i++) {
            double t = i / (double) n;
            double wave = 1.0 + 0.09 * Math.sin(2 * Math.PI * (t * 2.3 + r[10])) + 0.07 * Math.sin(2 * Math.PI * (t * 5.1 + r[11]));
            bed[i] = 0.5 * wide * wave * (0.86 + 0.14 * Math.sin(Math.PI * t)) * end(t * length, 0.9 * wide) * end((1 - t) * length, 0.9 * wide);
            double u = open <= 0 ? 1.0 : Math.abs(t - mid) / (0.5 * open);
            double in = u >= 1.0 ? 0.0 : end((1.0 - u) * 0.5 * open * length, 1.6 * wide);
            wet[i] = bed[i] * full * in;
            deep[i] = 1.0 + (most - 1.0) * in;
        }
        double mx = 0.5 * (x[0] + x[n]), mz = 0.5 * (z[0] + z[n]);
        double off = 0.5 * width(at.p) + 0.5 * wide + 1.0 + 3.0 * r[7];
        double cx = 0.5 * (at.p.x() + at.p.ex()), cz = 0.5 * (at.p.z() + at.p.ez());
        // Away from the river a little at a time until it clears it, or lies too far off to have been its bend.
        for (int go = 0; ; go++) {
            double ox = cx + nx * off - mx, oz = cz + nz * off - mz;
            int why = clear(x, z, wet, bed, ox, oz, x0, z0, size, points, wide);
            if (why == 0) {
                mx = ox;
                mz = oz;
                break;
            }
            if (why == 2 || go == 7) {
                if (tally != null) {
                    if (why == 2) tally.square++;
                    else if (why == 1) tally.river_++;
                    else tally.far++;
                }
                return null;
            }
            off += 0.22 * wide;
        }
        for (int i = 0; i <= n; i++) {
            x[i] += mx;
            z[i] += mz;
            if (lakes != null && lakes.near(x[i], z[i])) {
                if (tally != null) tally.lake++;
                return null;
            }
        }
        // Its water at the level of the lowest of the river beside it: the water table's.
        double low = Double.MAX_VALUE;
        for (RiverNetwork.Point p : points) {
            if (p.lake() || p.sunk()) continue;
            for (int i = 0; i <= n; i += 2) {
                if (Math.hypot(p.x() - x[i], p.z() - z[i]) < 2.5 * wide + 12.0) {
                    low = Math.min(low, Math.min(p.water(), p.waterEnd()));
                    break;
                }
            }
        }
        if (low == Double.MAX_VALUE) return null;
        int water = (int) Math.floor(low);
        Oxbow o = new Oxbow(x, z, bed, wet, deep, water, age == Age.SCAR ? 1.3 : 1.1, age, side);
        return o.lies(ground, tally) ? o : null;
    }

    /** 0 at a loop's end to 1, {@code over} blocks in, round as the end of a pool. */
    private static double end(double in, double over) {
        double u = Math.max(0.0, Math.min(1.0, in / over));
        return Math.sqrt(1.0 - (1.0 - u) * (1.0 - u));
    }

    /** 0 where the loop stands clear of every river and inside its square; 1 too near a river, 2 out of the square, 3 too far off. */
    private static int clear(double[] x, double[] z, double[] wet, double[] bed, double ox, double oz, double x0, double z0, int size,
                             RiverNetwork.Point[] points, double wide) {
        int n = x.length - 1;
        double edge = BANK + 2.0;
        for (int i = 0; i <= n; i++) {
            double px = x[i] + ox, pz = z[i] + oz, m = bed[i] + edge;
            if (px - m < x0 || pz - m < z0 || px + m > x0 + size || pz + m > z0 + size) return 2;
        }
        double ends = Double.MAX_VALUE;
        for (RiverNetwork.Point p : points) {
            if (p.lake() || p.sunk()) continue;
            double half = 0.5 * width(p), ax = p.ex() - p.x(), az = p.ez() - p.z(), l2 = ax * ax + az * az;
            for (int i = 0; i <= n; i++) {
                double qx = x[i] + ox - p.x(), qz = z[i] + oz - p.z();
                double t = l2 < 1e-9 ? 0 : Math.max(0, Math.min(1, (qx * ax + qz * az) / l2));
                double d = Math.hypot(qx - ax * t, qz - az * t) - half;
                if (d < CLEAR + Math.max(wet[i], bed[i] * 0.6)) return 1;
                if (i == 0 || i == n) ends = Math.min(ends, d);
            }
        }
        return ends > END_FAR * wide ? 3 : 0;
    }

    /** Whether the ground takes it: flat all round it, nowhere under its water beside it, nowhere high over it. */
    private boolean lies(DrainageLattice.Ground ground, Tally tally) {
        // Along the line and to either side first, a handful of places; then every column its water touches.
        double sum = 0;
        int n = 0;
        for (int i = 0; i < x.length; i += 3) {
            for (int s = -1; s <= 1; s++) {
                int j = Math.min(x.length - 1, i + 1), k = Math.max(0, j - 1);
                double ax = x[j] - x[k], az = z[j] - z[k], l = Math.max(1e-6, Math.hypot(ax, az)), r = s * (bed[i] + RIM);
                double g = ground.heightAt((int) Math.floor(x[i] - az / l * r), (int) Math.floor(z[i] + ax / l * r));
                if (g < water + 0.05) return low(tally);
                if (g > water + RIM_MOST) return high(tally);
                sum += g - water;
                n++;
            }
        }
        if (sum > n * RIM_MEAN) return high(tally);
        for (int px = x0; px <= x1; px++) {
            for (int pz = z0; pz <= z1; pz++) {
                Near at = near(px + 0.5, pz + 0.5);
                if (at.off > at.bed + 2.5) continue;
                double g = ground.heightAt(px, pz);
                if (g < water + 0.05) return low(tally);
                if (g > water + RIM_MOST) return high(tally);
            }
        }
        return true;
    }

    private static boolean low(Tally t) {
        if (t != null) t.low++;
        return false;
    }

    private static boolean high(Tally t) {
        if (t != null) t.high++;
        return false;
    }

    @Override
    public String toString() {
        double l = 0, w = 0, d = 0;
        int m = x.length / 2;
        for (int i = 0; i + 1 < x.length; i++) l += Math.hypot(x[i + 1] - x[i], z[i + 1] - z[i]);
        for (int i = 0; i < x.length; i++) {
            w = Math.max(w, wet[i]);
            d = Math.max(d, wet[i] > 0 ? deep[i] : 0);
        }
        return String.format(java.util.Locale.ROOT, "%s at %.0f,%.0f water %d, %.0f long, old channel %.0f wide, water %.0f wide, %.1f deep",
                age, x[m], z[m], water, l, 2 * bed[m], 2 * w, d);
    }
}
