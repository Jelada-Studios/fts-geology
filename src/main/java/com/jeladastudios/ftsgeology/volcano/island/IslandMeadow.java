// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;

import java.util.Arrays;
import java.util.BitSet;

/**
 * The year each column of an island greens in (round 436), pure. Every column threw its own dice before, and an island of
 * fifty years was grass and bare ash block by block. On Surtsey it goes otherwise: a few single plants near the shore in the
 * first springs, then gulls come to nest in one place, and round them a closed meadow with a clear edge grows outward year
 * by year; the rest stays bare tuff and lava with a small tuft here and there in a hollow.
 *
 * <p>It is worked out once for all columns when the coast is looked at, from the shape of the ground, so the days after cost
 * nothing but reading it, and every day comes out the same whether somebody saw it or not. What a later eruption buried
 * greens again from the edge of the meadow that is left.</p>
 */
final class IslandMeadow {

    /** The most colonies an island has. */
    static final int COLONIES = 3;
    /** A code's bit for a tuft that stands by itself; the code of a column that never greens. */
    private static final int TUFT = 128, NEVER = 127;
    /** The years a code step is worth: fine at first, coarse later; the last one lies past the four hundredth year. */
    private static final double PACE = 2.5, STEPS = 24;
    /** A year later than any. */
    private static final double LATE = 1e6;
    /** A colony's meadow: its half width at first and in the end, blocks, the years it grows in, how much longer than wide it lies. */
    private static final double SEED = 3, REACH = 30, GROWS = 13, LONG = 1.8;
    /** The width of a cell that may hold a tuft, blocks. */
    private static final int CELL = 9;
    /** How fast a meadow closes over ground buried by a later eruption, years to a block. */
    private static final double BACK = 0.35;
    /** How many times as fast an island greened by the old rule makes up what this one gives it. */
    private static final double CATCH = 8;
    /** The least height a plant stands at, eighths of a block over the sea; how far from the sea it keeps, blocks. */
    private static final int LOW = 24;
    static final float BEACH = 3.5f;

    /**
     * The ground as it stands: by column its height in eighths of a block over the sea, its rock ({@link WaveField#LAVA} and
     * the others), and the year a later eruption laid it in, below nothing where it is the birth's.
     */
    record Ground(int half, short[] top, byte[] rock, float[] laid) {}

    /** Where a colony lies, blocks from the vent. */
    record Colony(int dx, int dz) {}

    final int half, n;
    final Colony[] colonies;
    /** The year an island greened by the old rule was taken over in, below nothing for one that never knew it. */
    final double since;
    private final byte[] codes;
    /** The columns that have been green: one that is bare since was dug, by a player or a bomb, and is left so. */
    private final BitSet stood = new BitSet();

    IslandMeadow(int half, Colony[] colonies, double since, byte[] codes) {
        this.half = half;
        this.n = 2 * half + 1;
        this.colonies = colonies;
        this.since = since;
        this.codes = codes;
    }

    byte[] pack() {
        return codes;
    }

    long[] packStood() {
        return stood.toLongArray();
    }

    void loadStood(long[] a) {
        stood.clear();
        stood.or(BitSet.valueOf(a));
    }

    boolean stood(int dx, int dz) {
        return Math.abs(dx) <= half && Math.abs(dz) <= half && stood.get((dx + half) * n + dz + half);
    }

    /** Notes that a column is green, or that the island itself has cut it down and it may green anew. */
    void stood(int dx, int dz, boolean green) {
        if (Math.abs(dx) <= half && Math.abs(dz) <= half) stood.set((dx + half) * n + dz + half, green);
    }

    /** The year a column greens in; endless where it never does. */
    double year(int dx, int dz) {
        if (Math.abs(dx) > half || Math.abs(dz) > half) return Double.POSITIVE_INFINITY;
        int c = codes[(dx + half) * n + dz + half] & NEVER;
        return c == NEVER ? Double.POSITIVE_INFINITY : PACE * Math.expm1(c / STEPS);
    }

    /** Whether what greens there is a tuft by itself and no meadow. */
    boolean tuft(int dx, int dz) {
        return (codes[(dx + half) * n + dz + half] & TUFT) != 0;
    }

    static byte code(double year, boolean tuft) {
        // Rounded up: never before its time. However old the island, a year is no "never".
        double c = Math.min(NEVER - 1, Math.ceil(STEPS * Math.log1p(Math.max(0, year) / PACE)));
        return (byte) ((year < LATE ? (int) c : NEVER) | (tuft ? TUFT : 0));
    }

    /** What stands on a meadow's column: short grass on most, some of it open sward, tall grass in a few places, a flower now and then. */
    enum Plant { NONE, SHORT, TALL, WHITE, YELLOW, BLUE }

    static Plant plant(IslandShape.Plan p, int x, int z) {
        double d = SeedHash.rand01(SeedHash.hash(p.seed(), x, z, 0x61A55));
        double n = ValueNoise.noise(x + p.noise(), z - p.noise(), 5), m = ValueNoise.noise(x - p.noise(), z, 7);
        if (n > 0.3 && d < 0.16) return Plant.TALL;
        if (m > 0.35 && d > 0.90) return d > 0.95 ? Plant.WHITE : ValueNoise.noise(x, z + p.noise(), 19) > 0 ? Plant.YELLOW : Plant.BLUE;
        return d < 0.62 + 0.3 * n ? Plant.SHORT : Plant.NONE;
    }

    // ------------------------------------------------------------------ worked out once

    /** The half width of a colony's meadow so many years after the gulls came; {@code k}: its size. */
    static double reach(double years, double k) {
        return years <= 0 ? 0 : k * (years < 1 ? SEED * years : SEED + (REACH - SEED) * -Math.expm1(-(years - 1) / GROWS));
    }

    /** The years a meadow takes to reach that far. */
    private static double years(double reach, double k) {
        double q = Math.max(0, reach) / k;
        return q <= SEED ? q / SEED : q >= REACH ? LATE : 1 - GROWS * Math.log1p(-(q - SEED) / (REACH - SEED));
    }

    private static double dice(IslandShape.Plan p, int a, int b, long salt) {
        return SeedHash.rand01(SeedHash.hash(p.seed(), a, b, salt));
    }

    /** The year the gulls come to a colony, and its size. */
    private static double comes(IslandShape.Plan p, int i) {
        return i == 0 ? 1.8 + 1.4 * dice(p, 0, 0, 0x6011) : i == 1 ? 5 + 4 * dice(p, 1, 0, 0x6011) : 12 + 8 * dice(p, 2, 0, 0x6011);
    }

    private static double size(IslandShape.Plan p, int i) {
        return p.k() * (i == 0 ? 1 : i == 1 ? 0.8 : 0.62) * (0.92 + 0.16 * dice(p, i, 1, 0x6011));
    }

    /**
     * Works out the year of every column. {@code waves}: what the sea takes and when, null where the waves do nothing;
     * {@code was}: the colonies it has, null or none before the first came; {@code since}: see {@link #since}.
     */
    static IslandMeadow solve(IslandShape.Plan p, Ground g, WaveField waves, Colony[] was, double since) {
        int half = g.half, n = 2 * half + 1, all = n * n;
        float[] sea = new float[all], lava = lava(g, n);
        double pit = IslandShape.crater(p, p.end());
        boolean[] steep = new boolean[all];
        for (int i = 0; i < all; i++) {
            // Ground the sea takes within some fifty years is no place to settle.
            boolean wet = g.top[i] < 8 || waves != null && waves.half == half && waves.falls[i] != 0 && waves.day(waves.falls[i]) < 55 * IslandWaves.YEAR;
            sea[i] = wet ? 0 : 999;
            steep[i] = g.top[i] >= 8 && fall(g, i, n, 2) > 5.5;
        }
        far(sea, n);
        // Too small for any before, it may have grown since.
        Colony[] at = was != null && was.length > 0 ? was : settle(p, g, sea, pit);
        double[] t = new double[all];
        Arrays.fill(t, LATE);
        for (int i = 0; i < all; i++) {
            if (g.top[i] < LOW || steep[i]) continue;
            int dx = i / n - half, dz = i % n - half, x = p.x() + dx, z = p.z() + dz;
            double d = Math.hypot(dx, dz);
            for (int k = 0; k < at.length; k++) {
                double c = Math.hypot(at[k].dx, at[k].dz);
                double turn = Math.IEEEremainder(Math.atan2(dz, dx) - Math.atan2(at[k].dz, at[k].dx), 2 * Math.PI) * 0.5 * (d + c);
                double out = Math.hypot(d - c, turn / LONG);
                if (out > 2 * REACH * p.k()) continue;
                // Bays and tongues, then a ragged hem a few blocks wide.
                out /= 1 + 0.30 * ValueNoise.noise(x + p.noise(), z, 14) + 0.18 * ValueNoise.noise(x, z - p.noise(), 6);
                out = out * (1 + 0.25 * lava[i]) + 2.3 * ValueNoise.noise(x - p.noise(), z + p.noise(), 3)
                        + 7 * Math.max(0, 1 - (d - rim(p, pit, x, z)) / 9);
                t[i] = Math.min(t[i], comes(p, k) + years(out, size(p, k)));
            }
            if (t[i] >= LATE) continue;
            // A bare patch of some blocks here and there, which closes in the end.
            double gap = ValueNoise.noise(x + p.noise(), z + p.noise(), 4.5);
            if (gap > 0.70) t[i] += 200 * (gap - 0.60);
            if (lava[i] > 0.5) t[i] = Math.max(t[i], Math.max(0, g.laid[i]) + 7 + 2 * ValueNoise.noise(x, z, 9));
        }
        for (int k = 0; k < 3; k++) even(t, n);
        back(t, g, lava, n);
        boolean[] tuft = new boolean[all];
        tufts(p, g, sea, lava, steep, t, tuft, n, pit);
        byte[] out = new byte[all];
        for (int i = 0; i < all; i++) {
            int dx = i / n - half, dz = i % n - half;
            // Where the waves work, how near they have come is asked on the day itself.
            if (g.top[i] < LOW || waves == null && sea[i] < BEACH || Math.hypot(dx, dz) < rim(p, pit, p.x() + dx, p.z() + dz)) t[i] = LATE;
            if (since >= 0 && t[i] < LATE) t[i] = Math.max(t[i], since + t[i] / CATCH);
            out[i] = code(t[i], tuft[i]);
        }
        return new IslandMeadow(half, at, since, out);
    }

    /** Where the crater ends on a column's side: no circle, for nobody draws one round a meadow. */
    private static double rim(IslandShape.Plan p, double pit, int x, int z) {
        return pit * (1 + 0.10 * ValueNoise.noise(x, z - p.noise(), 13) + 0.06 * ValueNoise.noise(x + p.noise(), z, 5));
    }

    /** The colonies: on ground that lies easy, back from the beach and the crater, far from one another. */
    private static Colony[] settle(IslandShape.Plan p, Ground g, float[] sea, double pit) {
        int n = 2 * g.half + 1, want = 1 + (int) (COLONIES * dice(p, 7, 7, 0x6011) * 0.999), have = 0;
        Colony[] at = new Colony[want];
        for (int k = 0; k < want; k++) {
            double best = -1;
            for (int hard = 0; hard < (k == 0 ? 2 : 1) && best < 0; hard++) {
                for (int i = 0; i < 400; i++) {
                    double th = 2 * Math.PI * dice(p, i, k, 0x6012), d = pit + (1.3 * p.r() - pit) * dice(p, i, k, 0x6013);
                    int dx = (int) Math.round(Math.cos(th) * d), dz = (int) Math.round(Math.sin(th) * d);
                    if (Math.abs(dx) >= g.half - 4 || Math.abs(dz) >= g.half - 4) continue;
                    int c = (dx + g.half) * n + dz + g.half;
                    double fall = fall(g, c, n, 3);
                    if (g.top[c] < LOW || sea[c] < (hard == 0 ? 7 : 2) || d < pit * 1.09 + (hard == 0 ? 5 : 2) || hard == 0 && fall > 6) continue;
                    boolean near = false;
                    for (int j = 0; j < have; j++) near |= Math.hypot(at[j].dx - dx, at[j].dz - dz) < 0.95 * p.r();
                    if (near) continue;
                    double good = 1 + 0.5 * dice(p, i, k, 0x6014) + 0.5 * Math.min(1, sea[c] / 14) - 0.12 * fall;
                    if (good <= best) continue;
                    best = good;
                    at[k] = new Colony(dx, dz);
                }
            }
            if (best < 0) break;
            have++;
        }
        return Arrays.copyOf(at, have);
    }

    /** Small tufts outside the meadow, where a hollow holds some dust and dew: more as the years go by, on ash more than on lava. */
    private static void tufts(IslandShape.Plan p, Ground g, float[] sea, float[] lava, boolean[] steep, double[] t, boolean[] tuft, int n, double pit) {
        double start = p.notch() + Math.PI + 0.9;
        double[] meadow = t.clone();
        for (int cx = 0; cx * CELL < n; cx++) {
            for (int cz = 0; cz * CELL < n; cz++) {
                int best = -1;
                double low = 1e9;
                for (int i = 0; i < 5; i++) {
                    int a = cx * CELL + 1 + (int) (7 * dice(p, cx, cz, 0x7F0 + i)), b = cz * CELL + 1 + (int) (7 * dice(p, cx, cz, 0x7E0 + i));
                    if (a < 3 || b < 3 || a >= n - 3 || b >= n - 3) continue;
                    int c = a * n + b;
                    if (g.top[c] < LOW || steep[c]) continue;
                    double by = g.top[c] - 0.25 * (g.top[c - 2] + g.top[c + 2] + g.top[c - 2 * n] + g.top[c + 2 * n]);
                    if (by >= low) continue;
                    low = by;
                    best = c;
                }
                if (best < 0) continue;
                int dx = best / n - g.half, dz = best % n - g.half;
                double th = Math.IEEEremainder(Math.atan2(dz, dx) - start, 2 * Math.PI), u = dice(p, cx, cz, 0x7F9), v = dice(p, cx, cz, 0x7FA);
                boolean rock = lava[best] > 0.5;
                // The first ones: seeds the sea brought to one side of the island.
                boolean first = !rock && g.laid[best] <= 0 && Math.abs(th) < 1 && Math.hypot(dx, dz) > 0.6 * p.r() && u < 0.4;
                if (!first && u > (rock ? 0.2 : 0.5)) continue;
                double from = first ? 0.5 + 1.2 * v : (rock ? 7 : 2.5) + 42 * v + Math.max(0, g.laid[best]);
                double most = 3 + 9 * dice(p, cx, cz, 0x7FB), lie = Math.PI * dice(p, cx, cz, 0x7FC), cos = Math.cos(lie), sin = Math.sin(lie);
                for (int a = -3; a <= 3; a++) {
                    for (int b = -3; b <= 3; b++) {
                        int c = best + a * n + b, x = p.x() + dx + a, z = p.z() + dz + b;
                        if (steep[c] || g.top[c] < LOW || Math.abs(g.top[c] - g.top[best]) > 20) continue;
                        // Along a crack, not round.
                        double r = Math.hypot(0.8 * (a * cos + b * sin), 1.35 * (b * cos - a * sin)) * (1 + 0.4 * ValueNoise.noise(x + p.noise(), z, 1.7)), has = Math.PI * r * r;
                        if (has > most) continue;
                        // One plant for the first years, then the ground round it.
                        double year = from + (a == 0 && b == 0 ? 0 : 1.5 + 6 * has / most);
                        if (year >= t[c]) continue;
                        t[c] = year;
                        tuft[c] = meadow[c] > year + 6;
                    }
                }
            }
        }
    }

    /** Ground a later eruption laid: the meadow closes over it again from what is left round it, over lava much later. */
    private static void back(double[] t, Ground g, float[] lava, int n) {
        double[] own = t.clone();
        boolean any = false;
        for (int i = 0; i < t.length; i++) {
            if (g.laid[i] <= 0) continue;
            any = true;
            t[i] = LATE;
        }
        if (!any) return;
        for (int pass = 0; pass < 4; pass++) {
            for (int k = 0; k < t.length; k++) {
                int i = pass % 2 == 0 ? k : t.length - 1 - k, x = i / n, z = i % n;
                if (g.laid[i] <= 0 || own[i] >= LATE || x < 1 || z < 1 || x >= n - 1 || z >= n - 1) continue;
                double best = LATE, slow = BACK * (1 + 0.6 * ValueNoise.noise(x, z, 5));
                for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) if (a != 0 || b != 0) {
                    double by = t[i + a * n + b];
                    if (by < LATE) best = Math.min(best, Math.max(by, g.laid[i] + 0.5) + slow * (a != 0 && b != 0 ? 1.414 : 1));
                }
                if (best < LATE) t[i] = Math.min(t[i], Math.max(Math.max(own[i], best), g.laid[i] + (lava[i] > 0.5 ? 8 : 1)));
            }
        }
        // Nothing left of a meadow: the gulls have to come again.
        for (int i = 0; i < t.length; i++) if (g.laid[i] > 0 && own[i] < LATE && t[i] >= LATE) t[i] = Math.max(own[i], g.laid[i] + 4 + 0.5 * own[i]);
    }

    /** A column that greens long before or long after nearly all round it goes with them: no holes and no plants of a single block. */
    private static void even(double[] t, int n) {
        double[] was = t.clone(), round = new double[8];
        for (int x = 1; x < n - 1; x++) {
            for (int z = 1; z < n - 1; z++) {
                int i = x * n + z, k = 0;
                for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) if (a != 0 || b != 0) round[k++] = was[i + a * n + b];
                Arrays.sort(round);
                t[i] = Math.max(round[2], Math.min(round[5], was[i]));
            }
        }
    }

    /** How far the ground falls away within {@code r} blocks of a column, blocks. */
    private static double fall(Ground g, int i, int n, int r) {
        int x = i / n, z = i % n, lo = g.top[i], hi = lo;
        for (int[] s : new int[][]{{r, 0}, {-r, 0}, {0, r}, {0, -r}}) {
            if (x + s[0] < 0 || z + s[1] < 0 || x + s[0] >= n || z + s[1] >= n) continue;
            int v = g.top[(x + s[0]) * n + z + s[1]];
            lo = Math.min(lo, v);
            hi = Math.max(hi, v);
        }
        return (hi - lo) / 8.0;
    }

    /** The share of lava in the ground round each column: a dark block in the ash is no lava field. */
    private static float[] lava(Ground g, int n) {
        float[] out = new float[n * n];
        for (int x = 2; x < n - 2; x++) {
            for (int z = 2; z < n - 2; z++) {
                int c = 0;
                if (g.top[x * n + z] < 8) continue;
                for (int a = -2; a <= 2; a++) for (int b = -2; b <= 2; b++) if (g.top[(x + a) * n + z + b] >= 8 && g.rock[(x + a) * n + z + b] == WaveField.LAVA) c++;
                out[x * n + z] = c / 25f;
            }
        }
        return out;
    }

    /** Spreads the distance from the columns at nothing, blocks. */
    private static void far(float[] d, int n) {
        final float s = 1.4142f;
        for (int x = 1; x < n - 1; x++) {
            for (int z = 1; z < n - 1; z++) {
                int i = x * n + z;
                d[i] = Math.min(d[i], Math.min(Math.min(d[i - 1], d[i - n]) + 1, Math.min(d[i - n - 1], d[i - n + 1]) + s));
            }
        }
        for (int x = n - 2; x > 0; x--) {
            for (int z = n - 2; z > 0; z--) {
                int i = x * n + z;
                d[i] = Math.min(d[i], Math.min(Math.min(d[i + 1], d[i + n]) + 1, Math.min(d[i + n + 1], d[i + n - 1]) + s));
            }
        }
    }
}
