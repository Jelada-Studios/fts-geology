// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.worldgen.relief.Simplex;

/**
 * A river's line moved into bends (LOOSE_RIVERS, round 412). The network lays a river from crossing to crossing down the
 * lowest ground, and nothing in it ever made the river turn where the ground did not ask it to: over fifty of its own
 * widths a river on a plain was a tenth longer than the straight way, where a real one is half as long again and more
 * (measured on fourteen reaches: the Beaverhead, the Owens, the Bitterroot, the Lochsa and others). Players called them
 * canals.
 *
 * <p>So the line the network laid is now a <em>base line</em>, and the river is that line moved sideways by a noise read at
 * the place itself, twice: the second move is made on the line the first one gave, square to it, so the loops come out
 * uneven and lean downstream and upstream as real ones do, where a single move gives a row of equal waves. How far it may
 * move is what the valley leaves it: the room to either side is read along the line, and a valley's wall, the sea or
 * another river's half of the ground between them ends it. Near a place the river has to pass exactly (a lake, the sea,
 * its own head, the river it joins) the move comes to nothing. A neck the river has come round to is cut through, as a
 * flood does it.</p>
 *
 * <p>Everything is read by place: the noise at a point, the room at a point, and the smoothing over a width or two. Two
 * cells of one river that each work the line out from their own stretch of it get the same line where the stretches
 * overlap, but for the last fraction of a block, which {@link RiverWays} takes out. Pure numbers here, no lattice and no
 * world: {@code RiverWays} gathers the base line and the room.</p>
 *
 * <p>Lengths are in the river's own <em>ruler</em>: its width at the water, never under six blocks and eased off over
 * twenty-six, so a brook still makes bends a player can see and the widest river's loops still fit its valley.</p>
 */
final class RiverSwing {
    private RiverSwing() {}

    /** Blocks between the places a line is laid on, and how many of them lie between two places the room is read at. */
    static final double STEP = 5.0;
    static final int KNOT = 4;
    /** The first move: how far to a side at most, and over how long a wave, in rulers. */
    static final double FIRST = 5.0, FIRST_WAVE = 16.5;
    /** The second move, made on the line the first one gave. */
    static final double SECOND = 3.0, SECOND_WAVE = 17.0;
    /** A steep river's small corners, on top of both. */
    static final double CORNER = 1.2, CORNER_WAVE = 7.0;
    /** How hard the noise is driven into its limits: bends as strong as this fill most of the room they have. */
    static final double DRIVE = 2.6;
    /** How far a point slides along the line for how fast its move changes there, so that a loop leans. */
    static final double LEAN = 0.14, LEAN_MOST = 3.6;
    /** The least share of the move a river keeps on its calm stretches, and how long those stretches are, blocks. */
    static final double CALM = 0.7, CALM_WAVE = 2400.0;
    /** How much of the move a steep river loses, from a fall of STEEP_FROM a block, all of it STEEP_OVER more. */
    static final double STEEP_LOSS = 0.2, STEEP_FROM = 0.012, STEEP_OVER = 0.05, CORNER_OVER = 0.04;
    /** How far from a place the river passes exactly the move is let go, in rulers. */
    static final double FREE = 4.0;
    /** The most of a bend's own radius a move toward its inner side may take: past it the line folds over itself. */
    static final double INNER = 0.35;
    /** Over what share of a ruler the finished line is smoothed: no river turns sharper than that. */
    static final double ROUND = 0.6;
    /** A neck narrower than this many of the river's own widths is cut through; a loop longer than LOOP rulers is not. */
    static final double NECK = 1.5, LOOP = 22.0;
    /** The same for the cut alone, which has to see the whole of a loop the river comes round in: one longer crossed itself. */
    private static final double LOOP_CUT = 32.0;
    /**
     * A curl too small to be a neck: over more than CURL_LEAST and no more than a neck's length of the river, its two ends
     * nearer each other than this share of the way between them.
     */
    private static final double CURL = 0.5, CURL_LEAST = 1.2;
    /**
     * The tightest a river turns, as the share of its width its line's radius has at the least, over what share of a ruler
     * a tighter place is rounded, and how often. Tighter than half a width the columns inside the bend are the nearest to
     * one single place of the line, and the bars and the water there came out as the slices of a cake.
     */
    private static final double TIGHT = 1.25, TIGHT_ROUND = 1.0;
    private static final int TIGHT_GOES = 8;
    /** The narrowest and the widest ruler, and the width from which it is eased off, blocks. */
    static final double RULER_LEAST = 6.0, RULER_MOST = 26.0, RULER_EASE = 18.0;
    /** Over how many rulers either way the river's turning is read for its bed, and more slowly for its bars. */
    static final double BEND_OVER = 1.1, SLOW_OVER = 2.2;
    /** The most a river can move off its base line, in rulers: both moves and a corner, each with how far it slides along. */
    static final double REACH = (FIRST + SECOND + CORNER) * Math.sqrt(1.0 + LEAN * LEAN * LEAN_MOST * LEAN_MOST);

    /** A river's width at the water, blocks, for the half width the network laid it. */
    static double wet(double half) {
        return 2.22 * half + 1.7;
    }

    /** The river's own ruler, blocks, for its half width. */
    static double ruler(double half) {
        double w = wet(half);
        if (w < RULER_LEAST) return RULER_LEAST;
        return w < RULER_EASE ? w
                : RULER_EASE + (RULER_MOST - RULER_EASE) * (1.0 - Math.exp(-(w - RULER_EASE) / (RULER_MOST - RULER_EASE)));
    }

    /**
     * A noise of waves {@code waves} rulers long at a place. A wave length worked out from the width itself would slide
     * the whole noise along the river wherever the width changed, so it is read at fixed lengths half an octave apart and
     * the two nearest the ruler are blended.
     */
    static double band(long seed, double x, double z, double ruler, double waves) {
        double k = 2.0 * Math.log(ruler / RULER_LEAST) / Math.log(2.0);
        int i = (int) Math.floor(k);
        double f = ease(k - i);
        double a = f >= 1.0 ? 0.0 : Simplex.noise(seed ^ (0x9E37L * (i + 3)), x, z, waves * RULER_LEAST * Math.pow(2.0, i * 0.5));
        double b = f <= 0.0 ? 0.0 : Simplex.noise(seed ^ (0x9E37L * (i + 4)), x, z, waves * RULER_LEAST * Math.pow(2.0, (i + 1) * 0.5));
        return (a * (1.0 - f) + b * f) / Math.sqrt(f * f + (1.0 - f) * (1.0 - f));
    }

    /** How fast a bend's hold on its bars may grow from where the river turns over, a ruler: a bar's two ends run out thin. */
    static final double TAPER = 0.35;

    /**
     * The slow turning with each bend begun and ended thin: from where it changes sides it grows by no more than
     * {@link #TAPER} of a turn as tight as the river is wide in every ruler of the river.
     */
    static double[] tapered(double[] slow, double[] x, double[] z, double[] half) {
        int n = slow.length;
        double[] out = slow.clone();
        for (int way = 1; way >= -1; way -= 2) {
            for (int j = way > 0 ? 1 : n - 2; j >= 0 && j < n; j += way) {
                int i = j - way;
                double most = TAPER * Math.hypot(x[j] - x[i], z[j] - z[i]) / (wet(half[j]) * ruler(half[j]));
                double from = out[i] * out[j] > 0 ? Math.abs(out[i]) : 0.0;
                if (Math.abs(out[j]) > from + most) out[j] = Math.signum(out[j]) * (from + most);
            }
        }
        return out;
    }

    /** 0 to 1 with no edge at either end. */
    static double ease(double t) {
        double u = t < 0.0 ? 0.0 : t > 1.0 ? 1.0 : t;
        return u * u * (3.0 - 2.0 * u);
    }

    /** How steep a river of this fall a block is, 0 gentle to 1. */
    static double steep(double slope) {
        return ease((slope - STEEP_FROM) / STEEP_OVER);
    }

    /**
     * A line of a river over several cells. {@code at} gives the place each cell's own stretch begins at, and last the end
     * of the line. {@code from} is how far along the base line a place came from, in places of it; {@code pin} how far it
     * lies from a place the river passes exactly, blocks.
     */
    static final class Line {
        double[] x, z, half, slope, pin, from;
        int[] at;

        int size() {
            return x.length;
        }

        private double[][] rows() {
            return new double[][]{x, z, half, slope, pin, from};
        }

        private static Line of(double[][] r, int[] at) {
            Line l = new Line();
            l.x = r[0];
            l.z = r[1];
            l.half = r[2];
            l.slope = r[3];
            l.pin = r[4];
            l.from = r[5];
            l.at = at;
            return l;
        }
    }

    /**
     * The base line {@code b} moved into bends. {@code left} and {@code right} are the room to either side at each of its
     * places, blocks, and {@code keep} the share of the move each place is let have (1 all of it): what a second go takes
     * off where the first one came too near something.
     */
    static Line bent(long seed, Line b, double[] left, double[] right, double[] keep) {
        int n = b.size();
        double[] ruler = new double[n], share = new double[n];
        for (int j = 0; j < n; j++) {
            ruler[j] = ruler(b.half[j]);
            double mood = ease((Simplex.noise(seed ^ 0x5E17L, b.x[j], b.z[j], CALM_WAVE) + 0.75) / 1.1);
            share[j] = (CALM + (1.0 - CALM) * mood) * ease(b.pin[j] / (FREE * ruler[j]))
                    * (1.0 - STEEP_LOSS * steep(b.slope[j])) * keep[j];
        }
        double[][] t = tangents(b.x, b.z);
        double[] first = new double[n], turn = turning(b.x, b.z, ruler);
        for (int j = 0; j < n; j++) {
            double want = share[j] <= 0.0 ? 0.0 : FIRST * ruler[j] * share[j]
                    * Math.tanh(DRIVE * band(seed ^ 0x51L, b.x[j], b.z[j], ruler[j], FIRST_WAVE));
            first[j] = held(want, left[j], right[j], turn[j]);
        }
        double[][] p = moved(b.x, b.z, t, first);
        double[][] t2 = tangents(p[0], p[1]);
        double[] second = new double[n], turn2 = turning(p[0], p[1], ruler);
        for (int j = 0; j < n; j++) {
            if (share[j] <= 0.0) continue;
            double want = SECOND * ruler[j] * share[j] * Math.tanh(DRIVE * band(seed ^ 0x52L, p[0][j], p[1][j], ruler[j], SECOND_WAVE));
            double corner = ease((b.slope[j] - STEEP_FROM) / CORNER_OVER) * ease(b.pin[j] / (FREE * ruler[j])) * keep[j];
            if (corner > 0.0) {
                want += CORNER * ruler[j] * corner * Math.tanh(DRIVE * band(seed ^ 0x53L, p[0][j], p[1][j], ruler[j], CORNER_WAVE));
            }
            // Which way of the valley this move goes, the line being turned by the first: what is left of the room there.
            double c = t2[j][0] * t[j][0] + t2[j][1] * t[j][1];
            if (want < 0) c = -c;
            double room = (c > 0 ? left[j] - first[j] : right[j] + first[j]) / Math.max(0.35, Math.abs(c));
            // In a gorge a steep river still turns corners, half its own width: it cut the gorge.
            second[j] = held(want, Math.max(room, 0.5 * ruler[j] * corner), Math.max(room, 0.5 * ruler[j] * corner), turn2[j]);
        }
        p = moved(p[0], p[1], t2, second);
        double[] from = new double[n];
        for (int j = 0; j < n; j++) from[j] = j;
        Line out = respaced(Line.of(new double[][]{p[0], p[1], b.half, b.slope, b.pin, from}, b.at));
        smoothed(out);
        // Cutting a neck draws the river straight across it, and the smoothing after that may bring two other places
        // together: gone through again until none is left.
        for (int k = 0; k < 3 && cut(out); k++) {
            smoothed(out);
            out = respaced(out);
            smoothed(out);
        }
        for (int k = 0; k < TIGHT_GOES && rounded(out); k++) {
            cut(out);
            out = respaced(out);
        }
        return respaced(out);
    }

    /** A move kept inside the room to its side, easing off as it comes near the end of it, and off a bend's inner side. */
    static double held(double want, double left, double right, double turn) {
        double most = want > 0 ? left : right;
        if (want * turn > 0) most = Math.min(most, INNER / Math.abs(turn));
        return most <= 0.0 ? 0.0 : most * Math.tanh(want / most);
    }

    /** The line with every place moved {@code by} blocks to its left (the side of (-tz, tx)), sliding along where the move changes fast. */
    private static double[][] moved(double[] x, double[] z, double[][] t, double[] by) {
        int n = x.length;
        double[] ox = new double[n], oz = new double[n];
        for (int j = 0; j < n; j++) {
            int a = Math.max(0, j - 1), b = Math.min(n - 1, j + 1);
            double l = 0;
            for (int i = a; i < b; i++) l += Math.hypot(x[i + 1] - x[i], z[i + 1] - z[i]);
            double d = l < 1e-6 ? 0.0 : (by[b] - by[a]) / l, slide = -LEAN * by[j] * LEAN_MOST * Math.tanh(d / LEAN_MOST);
            ox[j] = x[j] - t[j][1] * by[j] + t[j][0] * slide;
            oz[j] = z[j] + t[j][0] * by[j] + t[j][1] * slide;
        }
        return new double[][]{ox, oz};
    }

    /** The way the line runs at each of its places, a unit vector. */
    static double[][] tangents(double[] x, double[] z) {
        int n = x.length;
        double[][] t = new double[n][2];
        for (int j = 0; j < n; j++) {
            int a = Math.max(0, j - 1), b = Math.min(n - 1, j + 1);
            double dx = x[b] - x[a], dz = z[b] - z[a], l = Math.hypot(dx, dz);
            t[j][0] = l < 1e-9 ? 1.0 : dx / l;
            t[j][1] = l < 1e-9 ? 0.0 : dz / l;
        }
        return t;
    }

    /** How fast the line turns at each place over half a ruler either way, radians a block, over 0 toward its left. */
    private static double[] turning(double[] x, double[] z, double[] ruler) {
        int n = x.length;
        double[] c = new double[n];
        for (int j = 0; j < n; j++) {
            int w = Math.max(1, (int) Math.round(0.5 * ruler[j] / STEP)), a = j - w, b = j + w;
            if (a < 0 || b >= n) continue;
            double ux = x[j] - x[a], uz = z[j] - z[a], vx = x[b] - x[j], vz = z[b] - z[j];
            double l = 0.5 * (Math.hypot(ux, uz) + Math.hypot(vx, vz));
            if (l > 1e-6) c[j] = Math.atan2(ux * vz - uz * vx, ux * vx + uz * vz) / l;
        }
        return c;
    }

    /** Every cell's stretch laid again in even steps of at most {@link #STEP} blocks. */
    static Line respaced(Line l) {
        int cells = l.at.length - 1;
        int[] at = new int[cells + 1], count = new int[cells];
        double[] len = new double[cells];
        int n = 1;
        for (int i = 0; i < cells; i++) {
            for (int j = l.at[i]; j < l.at[i + 1]; j++) len[i] += Math.hypot(l.x[j + 1] - l.x[j], l.z[j + 1] - l.z[j]);
            at[i] = n - 1;
            count[i] = Math.max(1, (int) Math.ceil(len[i] / STEP));
            n += count[i];
        }
        at[cells] = n - 1;
        double[][] src = l.rows(), out = new double[src.length][n];
        for (int i = 0; i < cells; i++) {
            int j = l.at[i];
            double s = 0, d = Math.hypot(l.x[j + 1] - l.x[j], l.z[j + 1] - l.z[j]);
            for (int k = 0; k <= count[i]; k++) {
                double want = len[i] * k / count[i];
                while (j < l.at[i + 1] - 1 && s + d < want) {
                    s += d;
                    j++;
                    d = Math.hypot(l.x[j + 1] - l.x[j], l.z[j + 1] - l.z[j]);
                }
                double f = k == count[i] ? 1.0 : d < 1e-9 ? 0.0 : Math.min(1.0, (want - s) / d);
                if (k == count[i]) j = l.at[i + 1] - 1;
                for (int c = 0; c < src.length; c++) out[c][at[i] + k] = src[c][j] + (src[c][j + 1] - src[c][j]) * f;
            }
        }
        return Line.of(out, at);
    }

    /** The line smoothed over {@link #ROUND} of its ruler; the places the river passes exactly stay where they are. */
    private static void smoothed(Line l) {
        smoothed(l, ROUND, null);
    }

    /**
     * Rounds the places where the line turns tighter than {@link #TIGHT}, and what lies within a ruler of them. Whether
     * there was one.
     */
    private static boolean rounded(Line l) {
        int n = l.size();
        double[] ruler = new double[n], share = new double[n];
        for (int j = 0; j < n; j++) ruler[j] = ruler(l.half[j]);
        double[] turn = turning(l.x, l.z, ruler);
        boolean any = false;
        for (int j = 0; j < n; j++) {
            double over = Math.abs(turn[j]) * TIGHT * wet(l.half[j]) - 1.0;
            if (over <= 0.0 || l.pin[j] <= 0.0) continue;
            any = true;
            double most = ease(4.0 * over);
            int w = (int) Math.ceil(1.5 * ruler[j] / STEP);
            for (int k = Math.max(0, j - w); k <= Math.min(n - 1, j + w); k++) {
                share[k] = Math.max(share[k], most * (1.0 - Math.abs(k - j) / (w + 1.0)));
            }
        }
        if (any) smoothed(l, TIGHT_ROUND, share);
        return any;
    }

    /** As {@link #smoothed(Line)}, over {@code round} of the ruler and by {@code share} of it at each place (all of it for null). */
    private static void smoothed(Line l, double round, double[] share) {
        int n = l.size();
        double[] a = new double[n];
        for (int j = 0; j < n; j++) {
            double s = round * ruler(l.half[j]);
            a[j] = l.pin[j] > 0 && j > 0 && j < n - 1 ? Math.min(0.25, s * s / (48.0 * STEP * STEP)) * (share == null ? 1.0 : share[j]) : 0.0;
        }
        double[] x = l.x, z = l.z, ox = new double[n], oz = new double[n];
        for (int k = 0; k < 24; k++) {
            ox[0] = x[0];
            oz[0] = z[0];
            ox[n - 1] = x[n - 1];
            oz[n - 1] = z[n - 1];
            for (int j = 1; j < n - 1; j++) {
                ox[j] = x[j] + a[j] * (x[j - 1] - 2.0 * x[j] + x[j + 1]);
                oz[j] = z[j] + a[j] * (z[j - 1] - 2.0 * z[j] + z[j + 1]);
            }
            double[] sx = x, sz = z;
            x = ox;
            z = oz;
            ox = sx;
            oz = sz;
        }
        l.x = x;
        l.z = z;
    }

    /** Further than this from a limit, blocks, a plain root settles on which side of it a distance is. */
    private static final double HAIR = 1e-6;

    /**
     * Cuts every neck through: where the river has come round to within {@link #NECK} of its own widths of itself, it is
     * drawn straight across. Whether there was one.
     */
    private static boolean cut(Line l) {
        int n = l.size();
        double[] s = new double[n];
        for (int j = 1; j < n; j++) s[j] = s[j - 1] + Math.hypot(l.x[j] - l.x[j - 1], l.z[j] - l.z[j - 1]);
        boolean any = false;
        for (int i = 0; i < n; ) {
            double near = NECK * wet(l.half[i]), longest = LOOP_CUT * ruler(l.half[i]);
            int far = i;
            for (int j = i + 1; j < n && s[j] - s[i] < longest; j++) {
                double way = s[j] - s[i];
                if (way <= CURL_LEAST * near) continue;
                // The distance by a plain root, and to its last bit only where that could decide anything: a hair to either
                // side of a limit. This is asked of every place against all the river within a loop's length of it.
                double dx = l.x[j] - l.x[i], dz = l.z[j] - l.z[i], limit = way > 2.6 * near ? near : CURL * way;
                double off = Math.sqrt(dx * dx + dz * dz);
                if (Math.abs(off - limit) < HAIR) off = Math.hypot(dx, dz);
                if (off < limit) far = j;
                if (way <= 2.6 * near) continue;
                // However straight back the river ran from here, it is not near again before this much more of it.
                if (j + 1 >= n || !within(s, i, j + 1, way, off - near, near, dx, dz)) continue;
                // The last place short of that, by steps twice as long each time and then by halves.
                int in = j + 1, step = 1, out;
                while (in + step < n && within(s, i, in + step, way, off - near, near, dx, dz)) {
                    in += step;
                    step <<= 1;
                }
                for (out = Math.min(n, in + step); out - in > 1; ) {
                    int mid = in + out >>> 1;
                    if (within(s, i, mid, way, off - near, near, dx, dz)) in = mid;
                    else out = mid;
                }
                j = in;
            }
            if (far == i) {
                i++;
                continue;
            }
            any = true;
            double ax = l.x[i], az = l.z[i], bx = l.x[far], bz = l.z[far];
            for (int k = i; k <= far; k++) {
                double f = (k - i) / (double) (far - i);
                l.x[k] = ax + (bx - ax) * f;
                l.z[k] = az + (bz - az) * f;
            }
            i = far + 1;
        }
        return any;
    }

    /** Whether place {@code q} lies less than {@code need} further down the river than {@code way} from place {@code i}. */
    private static boolean within(double[] s, int i, int q, double way, double need, double near, double dx, double dz) {
        double more = s[q] - s[i] - way;
        return more < (Math.abs(more - need) < HAIR ? Math.hypot(dx, dz) - near : need);
    }

    /**
     * How fast a finished line turns at each place, averaged over {@code over} rulers either way with the near places
     * counting most, radians a block, over 0 toward its left (the side of (-tz, tx)).
     */
    static double[] bends(double[] x, double[] z, double[] half, double over) {
        int n = x.length;
        double[] angle = new double[n], len = new double[n], out = new double[n];
        for (int j = 1; j < n - 1; j++) {
            double ux = x[j] - x[j - 1], uz = z[j] - z[j - 1], vx = x[j + 1] - x[j], vz = z[j + 1] - z[j];
            angle[j] = Math.atan2(ux * vz - uz * vx, ux * vx + uz * vz);
            len[j] = 0.5 * (Math.hypot(ux, uz) + Math.hypot(vx, vz));
        }
        for (int j = 0; j < n; j++) {
            int w = Math.max(2, (int) Math.round(over * ruler(half[j]) / STEP));
            double s = 0, q = 0;
            for (int k = Math.max(0, j - w); k <= Math.min(n - 1, j + w); k++) {
                double f = 1.0 - Math.abs(k - j) / (w + 1.0);
                s += f * angle[k];
                q += f * len[k];
            }
            out[j] = q < 1e-6 ? 0.0 : s / q;
        }
        return out;
    }

    /** The room read at the knots taken no wider than either neighbour's, and evened: a spur between two knots is felt before it. */
    static double[] calmed(double[] v) {
        int m = v.length;
        double[] low = new double[m], out = new double[m];
        for (int i = 0; i < m; i++) {
            low[i] = v[i];
            if (i > 0) low[i] = Math.min(low[i], v[i - 1]);
            if (i < m - 1) low[i] = Math.min(low[i], v[i + 1]);
        }
        for (int i = 0; i < m; i++) {
            double s = low[i];
            int c = 1;
            if (i > 0) {
                s += low[i - 1];
                c++;
            }
            if (i < m - 1) {
                s += low[i + 1];
                c++;
            }
            out[i] = s / c;
        }
        return out;
    }
}
