// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.util.ValueNoise;

import java.util.Arrays;
import java.util.PriorityQueue;

/**
 * The day on which the sea takes each column of an island (round 434), pure. The coast is looked at once as it stands, and
 * from there the waves work their way in, column by column, each taking as long as its rock, its height and the swell on
 * that side make it last. So whatever the shape of the lava and the ash behind it, the sea only ever comes from the sea: it
 * leaves no pool behind a wall, works at a point from both sides, and every column's day depends on nothing but the place.
 * Days nobody saw come out as they would have with somebody by.
 *
 * <p>The work the waves have done grows as the logarithm of the time, {@code W = a ln(1 + t / b)}: about a block in the first
 * ten days, some five in a hundred, half a dozen more in the next thousand. Surtsey went that way, fast on its loose tephra
 * at first and then slower and slower behind its own beaches, and has half its ground left after fifty years.</p>
 */
final class WaveField {

    /** Blocks of loose tephra in each fold of the time, and the days of the first. */
    static final double WORK = 3, SLOW = 18;
    /** How fast loose tephra goes, tephra set to rock, and lava. */
    static final double[] SPEED = {1, 0.72, 0.42};
    static final byte LOOSE = 0, SET = 1, LAVA = 2;
    /** Days in which an islet without lava goes altogether. */
    static final double GONE = 70;
    /** The share of its ground an island with lava keeps, however long the waves work. */
    static final double KEEPS = 0.55;
    /** Land narrower than about twice this does not stand between two seas, blocks. */
    private static final double THIN = 2.3;
    /**
     * Codes to a fold of the time; the code of a column that never goes. Zero is sea. Land has the even codes; an odd one is
     * a shoal's: ground at the sea's face or just under it, from which the coast leaves on that day and which sinks with the
     * shelf from then on. Without them the old shore was left standing as a bare ring round the island.
     */
    private static final double CODES = 3600;
    static final int NEVER = 65534;
    /** How deep a shoal lies at the most, eighths of a block. */
    private static final int SHOAL = -24;

    final int half, n;
    /** The day the coast was looked at, the strength it was reckoned with, the columns that stood then. */
    final double since, strength;
    final int land;
    /** By column, x first: the code of the day it goes. */
    final char[] falls;
    /** The bounds of the land, a column wider on each side. */
    private final int x0, x1, z0, z1;
    private final boolean empty;

    WaveField(int half, double since, double strength, char[] falls) {
        this.half = half;
        this.n = 2 * half + 1;
        this.since = since;
        this.strength = strength;
        this.falls = falls;
        int l = 0, a = n, b = -1, c = n, d = -1;
        for (int i = 0; i < falls.length; i++) {
            if (falls[i] == 0) continue;
            if ((falls[i] & 1) == 0) l++;
            a = Math.min(a, i / n);
            b = Math.max(b, i / n);
            c = Math.min(c, i % n);
            d = Math.max(d, i % n);
        }
        this.land = l;
        empty = b < 0;
        x0 = Math.max(1, a - 1);
        x1 = Math.min(n - 2, b + 1);
        z0 = Math.max(1, c - 1);
        z1 = Math.min(n - 2, d + 1);
    }

    /** What the waves have done to a coast of so many days, blocks of loose tephra on an ordinary side. */
    static double work(double days, double strength) {
        return WORK * strength * Math.log1p(Math.max(0, days) / SLOW);
    }

    /** The days that much work takes. */
    static double days(double work, double strength) {
        return SLOW * Math.expm1(work / (WORK * strength));
    }

    /** The code of a day so many days after the coast was looked at. */
    static int code(double days) {
        if (days < 0) return 0;
        double c = 1 + Math.ceil(CODES * Math.log1p(days / SLOW));
        return c < NEVER ? (int) c : NEVER;
    }

    private static double decode(int code) {
        return SLOW * Math.expm1((code - 1) / CODES);
    }

    /** The code up to which columns have gone by a day of the island. */
    int gone(double day) {
        // A code is rounded up when it is made, so the day itself is rounded down.
        return day < since ? 0 : Math.min(NEVER - 1, 1 + (int) Math.floor(CODES * Math.log1p((day - since) / SLOW)));
    }

    int at(int dx, int dz) {
        return Math.abs(dx) > half || Math.abs(dz) > half ? 0 : falls[(dx + half) * n + dz + half];
    }

    /** Whether land stands at a column still, {@code gone}: the code of the day. */
    boolean stands(int dx, int dz, int gone) {
        int c = at(dx, dz);
        return c > gone && (c & 1) == 0;
    }

    /** The island's day on which a column of this code goes. */
    double day(int code) {
        return code >= NEVER ? Double.POSITIVE_INFINITY : since + decode(code);
    }

    /** The work done since a column went. */
    double workedSince(int code, double day) {
        return Math.max(0, work(day - since, 1) - work(decode(code), 1));
    }

    /** Columns that still stand on a day. */
    int stands(double day) {
        int g = gone(day), out = 0;
        for (char c : falls) if (c > g && (c & 1) == 0) out++;
        return out;
    }

    /**
     * How far each column lies from ground the waves have taken, blocks. Ground only just gone counts as further off, so
     * that the slope over it comes down within some ten days and not on the day.
     */
    float[] near(double day) {
        float[] d = new float[falls.length];
        int g = gone(day);
        for (int i = 0; i < d.length; i++) {
            int c = falls[i];
            d[i] = c == 0 || c > g || (c & 1) == 1 ? 99 : (float) Math.max(0, 7 - 0.6 * (day - day(c)));
        }
        final float s = 1.4142f;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0, i = x * n + z0; z <= z1; z++, i++) {
                d[i] = Math.min(d[i], Math.min(Math.min(d[i - 1], d[i - n]) + 1, Math.min(d[i - n - 1], d[i - n + 1]) + s));
            }
        }
        for (int x = x1; x >= x0; x--) {
            for (int z = z1, i = x * n + z1; z >= z0; z--, i--) {
                d[i] = Math.min(d[i], Math.min(Math.min(d[i + 1], d[i + n]) + 1, Math.min(d[i + n + 1], d[i + n - 1]) + s));
            }
        }
        return d;
    }

    /**
     * How far each column of the open sea lies from the land that still stands, blocks; {@link #DRY} on that land and in
     * water it shuts in, a crater's lake or a pool behind the beach, whose floor is none of the waves'.
     */
    float[] off(int gone) {
        float[] d = new float[falls.length];
        for (int i = 0; i < d.length; i++) d[i] = falls[i] > gone && (falls[i] & 1) == 0 ? 0 : FAR;
        final float s = 1.4142f;
        for (int x = 0, i = 0; x < n; x++) {
            for (int z = 0; z < n; z++, i++) {
                if (z > 0) d[i] = Math.min(d[i], d[i - 1] + 1);
                if (x == 0) continue;
                d[i] = Math.min(d[i], d[i - n] + 1);
                if (z > 0) d[i] = Math.min(d[i], d[i - n - 1] + s);
                if (z < n - 1) d[i] = Math.min(d[i], d[i - n + 1] + s);
            }
        }
        for (int x = n - 1, i = n * n - 1; x >= 0; x--) {
            for (int z = n - 1; z >= 0; z--, i--) {
                if (z < n - 1) d[i] = Math.min(d[i], d[i + 1] + 1);
                if (x == n - 1) continue;
                d[i] = Math.min(d[i], d[i + n] + 1);
                if (z < n - 1) d[i] = Math.min(d[i], d[i + n + 1] + s);
                if (z > 0) d[i] = Math.min(d[i], d[i + n - 1] + s);
            }
        }
        // From the edge in over all that does not stand: what is not come to so is shut in.
        boolean[] sea = new boolean[d.length];
        int[] stack = new int[d.length];
        int k = 0;
        for (int e = 0; e < n; e++) {
            for (int i : new int[]{e, (n - 1) * n + e, e * n, e * n + n - 1}) {
                if (sea[i] || d[i] == 0) continue;
                sea[i] = true;
                stack[k++] = i;
            }
        }
        while (k > 0) {
            int i = stack[--k];
            for (int w = 0; w < 4; w++) {
                int j = next(i, w, n);
                if (j < 0 || sea[j] || d[j] == 0) continue;
                sea[j] = true;
                stack[k++] = j;
            }
        }
        for (int i = 0; i < d.length; i++) if (!sea[i]) d[i] = DRY;
        return d;
    }

    /** No open sea there; no land anywhere. */
    static final float DRY = -1, FAR = 999;

    /** How high a column may stand {@code near} blocks from ground the waves have taken: a low bluff, then a slope. */
    static double bluff(IslandShape.Plan p, int x, int z, double near, boolean lava) {
        double n = 0.5 * ValueNoise.noise(x - p.noise(), z + p.noise(), 4);
        return (lava ? 3 + 1.7 * (near - 1) : 1.6 + 0.85 * (near - 1)) + n;
    }

    /** The least {@link #bluff} says there. */
    static double least(double near) {
        return 1.1 + 0.85 * (near - 1);
    }

    /** No build at a column; how fast the ground may fall away from one, blocks to a block, and from how far off it. */
    static final float NO_HOLD = -999;
    private static final float FALL = 0.8f, YARD = 3;

    /**
     * Spreads the heights of the ground under builds, {@link #NO_HOLD} where there is none, over a square {@code n} wide: how
     * high each column stays for them, level for a few blocks round a build and then down a slope.
     */
    static void slopes(float[] h, int n) {
        for (int i = 0; i < h.length; i++) if (h[i] != NO_HOLD) h[i] += FALL * YARD;
        final float s = 1.4142f * FALL;
        for (int x = 0; x < n; x++) {
            for (int z = 0; z < n; z++) {
                int i = x * n + z;
                if (z > 0) h[i] = Math.max(h[i], h[i - 1] - FALL);
                if (x == 0) continue;
                h[i] = Math.max(h[i], h[i - n] - FALL);
                if (z > 0) h[i] = Math.max(h[i], h[i - n - 1] - s);
                if (z < n - 1) h[i] = Math.max(h[i], h[i - n + 1] - s);
            }
        }
        for (int x = n - 1; x >= 0; x--) {
            for (int z = n - 1; z >= 0; z--) {
                int i = x * n + z;
                if (z < n - 1) h[i] = Math.max(h[i], h[i + 1] - FALL);
                if (x == n - 1) continue;
                h[i] = Math.max(h[i], h[i + n] - FALL);
                if (z < n - 1) h[i] = Math.max(h[i], h[i + n + 1] - s);
                if (z > 0) h[i] = Math.max(h[i], h[i + n - 1] - s);
            }
        }
    }

    /** Every column of a square {@code n} wide within {@code r} blocks of one that is set, each way. */
    static boolean[] about(boolean[] set, int n, int r) {
        boolean[] row = new boolean[set.length], out = new boolean[set.length];
        for (int a = 0; a < n; a++) {
            // How far back the last one lay, along the row and then across the rows.
            for (int b = 0, last = -1 - r; b < n + r; b++) {
                if (b < n && set[a * n + b]) last = b;
                if (b >= r && b - r < n) row[a * n + b - r] = last >= b - 2 * r && last >= 0;
            }
        }
        for (int b = 0; b < n; b++) {
            for (int a = 0, last = -1 - r; a < n + r; a++) {
                if (a < n && row[a * n + b]) last = a;
                if (a >= r && a - r < n) out[(a - r) * n + b] = last >= a - 2 * r && last >= 0;
            }
        }
        return out;
    }

    /** How much of the waves' work a side gets: the swells come in on the side the breach was, the wind's. */
    static double swell(IslandShape.Plan p, double th) {
        return 0.92 + 0.36 * Math.cos(th - p.notch());
    }

    // ------------------------------------------------------------------ worked out once

    /** The coast as it stands: by column its height over the sea in eighths (0 and less: sea), its rock, and how long it has been a coast, days. */
    record Coast(int half, short[] top, byte[] rock, float[] age) {}

    private record Front(double t, double d, float age, int at) {}

    /**
     * Works out the day of every column. {@code day}: the island's day now; {@code whole}: whether it all goes, an islet's
     * fate; {@code full}: the most columns the island ever had, of which {@link #KEEPS} stay.
     */
    static WaveField solve(IslandShape.Plan p, Coast c, double day, double strength, boolean whole, int full) {
        int half = c.half, n = 2 * half + 1, all = n * n;
        double[] t = new double[all], d = new double[all];
        float[] age = new float[all];
        boolean[] sea = open(c, n);
        double[] cost = cost(p, c, n);
        Arrays.fill(t, Double.POSITIVE_INFINITY);
        PriorityQueue<Front> q = new PriorityQueue<>((a, b) -> a.t != b.t ? Double.compare(a.t, b.t) : a.d != b.d ? Double.compare(a.d, b.d) : Integer.compare(a.at, b.at));
        double islet = 1;
        for (int i = 0; i < all; i++) {
            if (!sea[i]) continue;
            t[i] = -1;
            for (int k = 0; k < 8; k++) {
                int j = next(i, k, n);
                if (j < 0 || sea[j] || c.top[j] <= 0) continue;
                // Where in its block the coast stands now: some of it goes the first day, the next the week after.
                int x = p.x() + j / n - half, z = p.z() + j % n - half;
                double part = 0.12 + 0.88 * Math.min(1, Math.max(0, 0.5 + 0.8 * ValueNoise.noise(x + p.noise(), z, 3)));
                reach(q, t, d, age, j, part * cost[j] * (k < 4 ? 1 : 1.4142), c.age[j], strength);
            }
        }
        while (!q.isEmpty()) {
            Front f = q.poll();
            if (f.t > t[f.at] || f.d > d[f.at]) continue;
            for (int k = 0; k < 8; k++) {
                int j = next(f.at, k, n);
                if (j < 0 || sea[j] || c.top[j] <= 0) continue;
                reach(q, t, d, age, j, f.d + cost[j] * (k < 4 ? 1 : 1.4142), f.age, strength);
            }
        }
        for (int i = 0; i < all; i++) if (!sea[i] && c.top[i] > 0 && t[i] < Double.POSITIVE_INFINITY) islet = Math.max(islet, d[i]);
        for (int i = 0; i < all; i++) {
            if (sea[i] || c.top[i] <= 0) {
                t[i] = 0;
                continue;
            }
            int x = p.x() + i / n - half, z = p.z() + i % n - half;
            // Coves and small points, more of them the further in.
            double in = d[i] + Math.min(0.45 * d[i], 1.7) * ValueNoise.noise(x, z - p.noise(), 5.5) + Math.min(0.35 * d[i], 4) * ValueNoise.noise(x - p.noise(), z, 13);
            t[i] = whole ? GONE / strength * Math.pow(Math.max(0, in) / islet, 2.0 / 3)
                    : days(work(age[i], strength) + Math.max(0.02, in), strength) - age[i];
            t[i] = Math.min(1e12, t[i]);
        }
        // No notch a block wide, then no land too narrow to stand; what is left of it goes within some weeks, bit by bit.
        double[] shut = rank(rank(t, n, 1.5, true), n, 1.5, false);
        for (int i = 0; i < all; i++) if (c.top[i] <= 0) shut[i] = 0;
        double[] open = rank(rank(shut, n, THIN, false), n, THIN, true);
        boolean[] thin = new boolean[all];
        int thins = 0, land = 0;
        for (int i = 0; i < all; i++) {
            if (c.top[i] <= 0) continue;
            land++;
            int x = p.x() + i / n - half, z = p.z() + i % n - half;
            double linger = 8 + 50 * (0.5 + 0.5 * ValueNoise.noise(x + p.noise(), z - p.noise(), 6));
            thin[i] = open[i] <= 0;
            if (thin[i]) thins++;
            t[i] = Math.min(shut[i], open[i] + linger);
        }
        teeth(t, c, n);
        teeth(t, c, n);
        if (!whole) keep(t, c, thin, land - thins - (int) Math.ceil(KEEPS * Math.max(full, land)));
        char[] falls = new char[all];
        for (int i = 0; i < all; i++) {
            if (c.top[i] > 0) falls[i] = (char) Math.min(NEVER, code(t[i]) + 1 & ~1);
            else t[i] = Double.POSITIVE_INFINITY;
        }
        // The shoals before it, some blocks out: the day the nearest of the land goes.
        for (int k = 0; k < 5; k++) {
            double[] was = t.clone();
            for (int i = 0; i < all; i++) {
                // A pit at the sea's face behind the beach goes with the beach too: it was left standing in the sea as a post.
                if (c.top[i] > 0 || c.top[i] <= SHOAL) continue;
                for (int m = 0; m < 8; m++) {
                    int j = next(i, m, n);
                    if (j >= 0) t[i] = Math.min(t[i], was[j]);
                }
            }
        }
        for (int i = 0; i < all; i++) {
            int code = c.top[i] > 0 ? NEVER : code(t[i]);
            if (code < NEVER) falls[i] = (char) (code | 1);
        }
        return new WaveField(half, day, strength, falls);
    }

    private static void reach(PriorityQueue<Front> q, double[] t, double[] d, float[] age, int j, double to, float a, double strength) {
        double at = days(work(a, strength) + to, strength) - a;
        if (at > t[j] || at == t[j] && to >= d[j]) return;
        t[j] = at;
        d[j] = to;
        age[j] = a;
        q.add(new Front(at, to, a, j));
    }

    /** The eight round a column, the four straight ones first; below nothing past the edge. */
    private static int next(int i, int k, int n) {
        int x = i / n + (k == 0 || k == 4 || k == 5 ? 1 : k == 1 || k == 6 || k == 7 ? -1 : 0);
        int z = i % n + (k == 2 || k == 4 || k == 6 ? 1 : k == 3 || k == 5 || k == 7 ? -1 : 0);
        return x < 0 || z < 0 || x >= n || z >= n ? -1 : x * n + z;
    }

    /** The sea that is open to the sea: not the lake in a crater nor a pool behind the beach. */
    private static boolean[] open(Coast c, int n) {
        boolean[] sea = new boolean[n * n];
        int[] stack = new int[n * n];
        int s = 0;
        for (int k = 0; k < n; k++) {
            for (int i : new int[]{k, (n - 1) * n + k, k * n, k * n + n - 1}) {
                if (sea[i] || c.top[i] > 0) continue;
                sea[i] = true;
                stack[s++] = i;
            }
        }
        while (s > 0) {
            int i = stack[--s];
            for (int k = 0; k < 4; k++) {
                int j = next(i, k, n);
                if (j < 0 || sea[j] || c.top[j] > 0) continue;
                sea[j] = true;
                stack[s++] = j;
            }
        }
        return sea;
    }

    /** The work each column takes: by its rock, its height, the side it lies on and the place. */
    private static double[] cost(IslandShape.Plan p, Coast c, int n) {
        double[] out = new double[n * n];
        for (int i = 0; i < out.length; i++) {
            if (c.top[i] <= 0) continue;
            double sum = 0;
            int m = 0;
            // One dark block on the beach is no lava coast, and lava does not end along a line.
            for (int a = -2; a <= 2; a++) {
                for (int b = -2; b <= 2; b++) {
                    int x = i / n + a, z = i % n + b;
                    if (x < 0 || z < 0 || x >= n || z >= n || c.top[x * n + z] <= 0) continue;
                    sum += SPEED[c.rock[x * n + z]];
                    m++;
                }
            }
            int dx = i / n - c.half, dz = i % n - c.half, x = p.x() + dx, z = p.z() + dz;
            double high = 1.12 - 0.34 * Math.min(1, c.top[i] / 8.0 / 16);
            double place = 1 + 0.32 * ValueNoise.noise(x - p.noise(), z - p.noise(), 11) + 0.25 * ValueNoise.noise(x + p.noise(), z + p.noise(), 27);
            out[i] = 1 / (sum / m * swell(p, Math.atan2(dz, dx)) * high * place);
        }
        return out;
    }

    /** By column the greatest or the least of those within {@code r}. */
    private static double[] rank(double[] v, int n, double r, boolean most) {
        double[] out = new double[v.length];
        int w = (int) r;
        for (int x = 0; x < n; x++) {
            for (int z = 0; z < n; z++) {
                double best = v[x * n + z];
                for (int a = -w; a <= w; a++) {
                    for (int b = -w; b <= w; b++) {
                        if (a * a + b * b > r * r || x + a < 0 || z + b < 0 || x + a >= n || z + b >= n) continue;
                        double q = v[(x + a) * n + z + b];
                        best = most ? Math.max(best, q) : Math.min(best, q);
                    }
                }
                out[x * n + z] = best;
            }
        }
        return out;
    }

    /** A block with the sea on nearly all sides follows what stood round it within days. */
    private static void teeth(double[] t, Coast c, int n) {
        double[] was = t.clone(), round = new double[8];
        for (int i = 0; i < t.length; i++) {
            if (c.top[i] <= 0) continue;
            for (int k = 0; k < 8; k++) {
                int j = next(i, k, n);
                round[k] = j < 0 ? 0 : was[j];
            }
            Arrays.sort(round);
            t[i] = Math.min(t[i], round[5] + 1 + Math.floorMod(i * 7919L, 5));
        }
    }

    /** Lets no more than so many columns go: the days grow longer and longer towards the last of them. */
    private static void keep(double[] t, Coast c, boolean[] thin, int may) {
        double[] l = new double[t.length];
        int m = 0;
        for (int i = 0; i < t.length; i++) if (c.top[i] > 0 && !thin[i]) l[m++] = t[i];
        if (may >= m) return;
        Arrays.sort(l, 0, m);
        double last = may <= 0 ? 0 : Math.log1p(l[may] / SLOW);
        for (int i = 0; i < t.length; i++) {
            if (c.top[i] <= 0 || thin[i]) continue;
            double w = Math.log1p(t[i] / SLOW), x = last <= 0 ? 1 : w / last;
            t[i] = x >= 1 ? Double.POSITIVE_INFINITY : SLOW * Math.expm1(w - Math.log(1 - x * x * x * x));
        }
    }

    // ------------------------------------------------------------------ kept

    /** The part of it that holds land, two bytes a column behind its four bounds. */
    byte[] pack() {
        if (empty) return new byte[0];
        byte[] b = new byte[8 + 2 * (x1 - x0 + 1) * (z1 - z0 + 1)];
        int[] at = {x0, x1, z0, z1};
        for (int i = 0; i < 4; i++) {
            b[2 * i] = (byte) (at[i] >> 8);
            b[2 * i + 1] = (byte) at[i];
        }
        int k = 8;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                char v = falls[x * n + z];
                b[k++] = (byte) (v >> 8);
                b[k++] = (byte) v;
            }
        }
        return b;
    }

    /** Reads it back; null where it is not whole. */
    static WaveField unpack(int half, double since, double strength, byte[] b) {
        int n = 2 * half + 1;
        char[] falls = new char[n * n];
        if (b.length >= 8) {
            int[] at = new int[4];
            for (int i = 0; i < 4; i++) at[i] = (b[2 * i] & 255) << 8 | b[2 * i + 1] & 255;
            if (at[1] >= n || at[3] >= n || at[1] < at[0] || at[3] < at[2] || b.length != 8 + 2 * (at[1] - at[0] + 1) * (at[3] - at[2] + 1)) return null;
            int k = 8;
            for (int x = at[0]; x <= at[1]; x++) {
                for (int z = at[2]; z <= at[3]; z++, k += 2) falls[x * n + z] = (char) ((b[k] & 255) << 8 | b[k + 1] & 255);
            }
        }
        return new WaveField(half, since, strength, falls);
    }
}
