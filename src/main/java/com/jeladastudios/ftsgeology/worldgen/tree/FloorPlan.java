// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.tree;

import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.relief.Scree;

import java.util.ArrayList;
import java.util.List;

/**
 * What lies on a forest's floor and is wider than a block (FOREST_FLOOR): fallen logs, stumps, mossy stones in groups.
 * Where they lie and every block of them, from the seed and what {@link Land} says of a place, never from a block or a
 * chunk: a log over a chunk's edge is worked out once and each chunk lays its own columns of it
 * ({@link ForestFloor}).
 *
 * <p>The ground is dealt out in squares of sixteen blocks. A square has a few tries for each kind, at places of its own;
 * each comes to something by the share its wood has ({@link Wood}) and by a slow field over the land, so there are
 * thickets of fallen wood and stretches with none, and no grid. Nothing reaches farther than {@link #REACH} from the
 * square it belongs to.</p>
 *
 * <p>A fallen log is stiff. It lies level on the ground's high places, may bridge a dip of one block, and may run into a
 * bank at one end; it does not go up a slope in steps. An old one is broken, its far piece set aside or lower down.
 * Where the ground will not take it, the other way round is tried, then a shorter one, then there is none.</p>
 */
public final class FloorPlan {

    private FloorPlan() {}

    /** The farthest a thing's blocks lie from the square it belongs to, in blocks: under a chunk. */
    public static final int REACH = 14;

    /** A kind of wood, by what lies on its floor: things to a square of sixteen, and shares of the ground. */
    public enum Wood {
        /** Old damp spruce and fir. */
        DAMP(1.15, 0.5, 0.36, 0.42, 0.16, 0.16, 5, 10),
        /** Close broadleaf woods: dark oak, beech. */
        CLOSE(1.05, 0.45, 0.26, 0.34, 0.12, 0.11, 4, 8),
        /** Ordinary mixed woods. */
        MIXED(0.75, 0.38, 0.2, 0.24, 0.09, 0.10, 4, 8),
        /** Aspen and maple in their autumn. */
        AUTUMN(0.62, 0.36, 0.12, 0.44, 0.03, 0.04, 4, 7),
        /** Dry pine and larch: needles, a rare log, hardly any moss. */
        DRY(0.34, 0.30, 0.05, 0.42, 0.0, 0.03, 4, 8),
        /** The last trees under the tree line, and the snow forests. */
        OPEN(0.18, 0.14, 0.05, 0.16, 0.0, 0.02, 3, 6);

        /** Fallen logs, stumps and groups of stones to a square, on the mean. */
        public final double logs, stumps, stones;
        /** The shares of the ground under litter, under moss, and with a fern on it. */
        public final double litter, moss, fern;
        final int shortest, longest;

        Wood(double logs, double stumps, double stones, double litter, double moss, double fern, int shortest, int longest) {
            this.logs = logs;
            this.stumps = stumps;
            this.stones = stones;
            this.litter = litter;
            this.moss = moss;
            this.fern = fern;
            this.shortest = shortest;
            this.longest = longest;
        }
    }

    /** The timbers. */
    public enum Timber { SPRUCE, OAK, BIRCH, DARK_OAK }

    /** What the plan asks of the land: functions of the place alone. */
    public interface Land {
        /** The ground's top block at a column. */
        int top(int x, int z);

        /** The wood at a place, null for none. */
        Wood wood(int x, int z);

        /** How damp the wood is at a place, 0 to 1. */
        double damp(int x, int z);

        /** The timber that falls there; {@code roll} from 0 to 1 where several grow. */
        Timber timber(int x, int z, double roll);

        /** Whether the trees there are giants, whose logs are two blocks thick. */
        boolean giants(int x, int z);

        /** Whether the place is anyone's: nothing else has this ground. Asked of a thing's middle. */
        boolean free(int x, int z);

        /** Whether a column is dry land with no tree's foot on it. */
        boolean open(int x, int z);
    }

    /** What a block of a thing is. */
    public static final byte LOG_X = 0, LOG_Y = 1, LOG_Z = 2, MOSSY = 3, COBBLE = 4, STONE = 5, ANDESITE = 6;
    /** What lies on top of a block: nothing, a moss carpet, a brown or a red mushroom. */
    public static final byte BARE = 0, MOSS = 1, BROWN = 2, RED = 3;

    /** One thing on the floor: its blocks, with the ground under each one's column, and what lies on each. */
    public static final class Thing {
        public final Timber timber;
        public final int minX, minZ, maxX, maxZ;
        public final int[] x, y, z, ground;
        public final byte[] part, over;

        private Thing(Timber timber, Bits b) {
            this.timber = timber;
            int n = b.at.size();
            x = new int[n];
            y = new int[n];
            z = new int[n];
            ground = new int[n];
            part = new byte[n];
            over = new byte[n];
            int x0 = Integer.MAX_VALUE, z0 = x0, x1 = Integer.MIN_VALUE, z1 = x1;
            for (int i = 0; i < n; i++) {
                int[] a = b.at.get(i);
                x[i] = a[0];
                y[i] = a[1];
                z[i] = a[2];
                ground[i] = a[3];
                part[i] = (byte) a[4];
                over[i] = (byte) a[5];
                x0 = Math.min(x0, a[0]);
                x1 = Math.max(x1, a[0]);
                z0 = Math.min(z0, a[2]);
                z1 = Math.max(z1, a[2]);
            }
            minX = x0;
            minZ = z0;
            maxX = x1;
            maxZ = z1;
        }

        public boolean stones() {
            return timber == null;
        }

        /**
         * Refuses, with the blocks that could not be laid, the ones they would have held up: what is left of a log
         * over a dip whose end has nothing under it.
         */
        void drop(boolean[] refused) {
            boolean any = false;
            for (boolean b : refused) any |= b;
            if (!any) return;
            int n = x.length;
            boolean[] held = new boolean[n];
            for (int i = 0; i < n; i++) held[i] = !refused[i] && y[i] == ground[i] + 1;
            for (boolean more = true; more; ) {
                more = false;
                for (int i = 0; i < n; i++) {
                    if (refused[i] || held[i]) continue;
                    for (int j = 0; j < n && !held[i]; j++) {
                        held[i] = held[j] && Math.abs(x[i] - x[j]) + Math.abs(y[i] - y[j]) + Math.abs(z[i] - z[j]) == 1;
                    }
                    more |= held[i];
                }
            }
            for (int i = 0; i < n; i++) refused[i] |= !held[i];
        }

        public boolean touches(int x0, int z0, int x1, int z1) {
            return maxX >= x0 && minX <= x1 && maxZ >= z0 && minZ <= z1;
        }
    }

    /** The blocks of a thing as it is put together: x, y, z, ground, part, over. */
    private static final class Bits {
        final List<int[]> at = new ArrayList<>();

        void add(int x, int y, int z, int ground, byte part, byte over) {
            at.add(new int[] {x, y, z, ground, part, over});
        }
    }

    /** Rolls that follow from a number alone. */
    static final class Dice {
        private long s;

        Dice(long s) {
            this.s = s;
        }

        double next() {
            return SeedHash.rand01(SeedHash.mix(s += 0x9E3779B97F4A7C15L));
        }

        /** From {@code a} to {@code b}, both among them. */
        int in(int a, int b) {
            return a + (int) (next() * (b - a + 1));
        }

        int sign() {
            return next() < 0.5 ? -1 : 1;
        }
    }

    private static final long LOGS = 0x4C4F4753L, STUMPS = 0x5354554DL, STONES = 0x53544F4EL, THICK = 0x54484B54L, WIND = 0x57494E44L;
    private static final Thing[] NONE = {};
    /** How many tries a square has for each kind. */
    private static final int TRIES = 5;

    /**
     * How thick the floor lies with fallen things at a place, 1 on the mean: thickets and bare stretches some fifty
     * blocks across.
     */
    static double thick(long seed, int x, int z) {
        double n = 0.65 * LeafHues.noise(x, z, 52, seed ^ THICK) + 0.35 * LeafHues.noise(x, z, 19, seed ^ THICK + 1);
        double t = Math.max(0, Math.min(1, (n - 0.24) / 0.5));
        return 0.1 + 2.0 * t * t;
    }

    /** The things that belong to a square of sixteen blocks, {@code share} of the usual number. */
    public static Thing[] cell(long seed, int cx, int cz, double share, Land land) {
        List<Thing> out = null;
        for (int kind = 0; kind < 3; kind++) {
            long salt = kind == 0 ? LOGS : kind == 1 ? STUMPS : STONES;
            for (int k = 0; k < TRIES; k++) {
                Dice d = new Dice(SeedHash.hash(seed, cx, cz, salt * 31 + k));
                int x = cx * 16 + d.in(0, 15), z = cz * 16 + d.in(0, 15);
                double roll = d.next() * TRIES / share, most = kind == 0 ? Wood.DAMP.logs : kind == 1 ? Wood.DAMP.stumps : Wood.DAMP.stones;
                double thick = thick(seed, x, z);
                if (roll >= most * thick) continue;
                Wood w = land.wood(x, z);
                if (w == null || roll >= (kind == 0 ? w.logs : kind == 1 ? w.stumps : w.stones) * thick || !land.free(x, z)) continue;
                double damp = land.damp(x, z);
                Thing t = switch (kind) {
                    case 0 -> log(seed, d, x, z, w, damp, land);
                    case 1 -> stump(d, x, z, w, damp, land);
                    default -> stones(seed, d, x, z, damp, land);
                };
                if (t == null) continue;
                if (out == null) out = new ArrayList<>(3);
                // Nothing lies through another thing of its own square.
                boolean clash = false;
                for (Thing o : out) clash |= o.touches(t.minX - 1, t.minZ - 1, t.maxX + 1, t.maxZ + 1);
                if (!clash) out.add(t);
            }
        }
        return out == null || out.isEmpty() ? NONE : out.toArray(NONE);
    }

    // ---------------------------------------------------------------- logs

    /** How long a log has lain. */
    private static final int FRESH = 0, OLD = 1, ROTTEN = 2;

    private static Thing log(long seed, Dice d, int x, int z, Wood w, double damp, Land land) {
        Timber timber = land.timber(x, z, d.next());
        int len = d.in(w.shortest, w.longest) - (timber == Timber.BIRCH ? 1 : 0);
        double a = d.next();
        int age = a < 0.25 ? FRESH : a < 0.72 ? OLD : ROTTEN;
        // Half of them came down in the wind and lie the way of their neighbours; the rest anyhow.
        double wind = LeafHues.noise(x, z, 240, seed ^ WIND) * 4 * Math.PI, way = d.next();
        boolean alongX = way < 0.5 ? Math.abs(StrictMath.cos(wind)) > Math.abs(StrictMath.sin(wind)) : way < 0.75;
        int dir = way < 0.5 ? (alongX ? StrictMath.cos(wind) : StrictMath.sin(wind)) < 0 ? -1 : 1 : d.sign();
        // On a slope it often comes to rest across it.
        int half = len / 2 + 1;
        int riseX = Math.abs(land.top(x + half, z) - land.top(x - half, z)), riseZ = Math.abs(land.top(x, z + half) - land.top(x, z - half));
        if (d.next() < 0.5 && (alongX ? riseX : riseZ) > 1 && riseX != riseZ) alongX = riseX < riseZ;
        boolean thick = land.giants(x, z) && d.next() < 0.45;
        // The rolls before the tries, the same however many of them it takes.
        long own = SeedHash.mix((long) (d.next() * (1L << 52)));
        for (int t = 0; t < 4; t++) {
            int n = t < 2 ? len : Math.max(3, len * 3 / 5);
            Thing out = lying(new Dice(own), x, z, (t & 1) == 0 ? alongX : !alongX, dir, n, age, thick, timber, damp, land);
            if (out != null) return out;
        }
        return null;
    }

    /** A log from its foot at {@code x, z}, or null where the ground will not take it. */
    private static Thing lying(Dice d, int x, int z, boolean alongX, int dir, int len, int age, boolean thick, Timber timber,
                               double damp, Land land) {
        // The middle of it on the place it was dealt.
        int from = -len / 2, cut = len, gap = 0, aside = 0;
        if (len >= 5 && d.next() < (age == FRESH ? 0.12 : 0.62)) {
            cut = d.in(2, len - 2);
            gap = d.next() < 0.65 ? 1 : 0;
            aside = gap == 0 || d.next() < 0.45 ? d.sign() : 0;
        }
        Bits bits = new Bits();
        Mossy moss = new Mossy(d, damp, age);
        int first = piece(bits, moss, x, z, alongX, dir, from, from + cut, 0, thick, land);
        if (first == Integer.MIN_VALUE) return null;
        if (cut < len) piece(bits, moss, x, z, alongX, dir, from + cut + gap, from + len, aside, thick, land);
        if (bits.at.size() < 3) return null;
        // A stub of a bough on its side.
        if (!thick && cut >= 4 && d.next() < 0.3) {
            int i = from + d.in(1, cut - 2), side = d.sign();
            int bx = x + (alongX ? i * dir : side), bz = z + (alongX ? side : i * dir), t = land.top(bx, bz), y = Integer.MIN_VALUE;
            // At the height the log has there; none where that end is let into a bank.
            for (int[] b : bits.at) if (b[0] == (alongX ? bx : x) && b[2] == (alongX ? z : bz)) y = b[1];
            if (land.open(bx, bz) && t < y && t >= y - 2) bits.add(bx, y, bz, t, alongX ? LOG_Z : LOG_X, BARE);
        }
        // What it broke off from, a step behind its foot.
        if (!thick && age != ROTTEN && d.next() < 0.4) {
            int i = from - 2, sx = x + (alongX ? i * dir : 0), sz = z + (alongX ? 0 : i * dir), t = land.top(sx, sz);
            if (land.open(sx, sz) && Math.abs(t + 1 - first) <= 1) {
                int h = d.next() < 0.7 ? 1 : 2;
                for (int k = 1; k <= h; k++) bits.add(sx, t + k, sz, t, LOG_Y, k == h ? moss.next() : BARE);
            }
        }
        return new Thing(timber, bits);
    }

    /** What grows along a log: moss in runs, a mushroom here and there. */
    private static final class Mossy {
        private final Dice d;
        private final double share, shroom;
        private boolean on;

        Mossy(Dice d, double damp, int age) {
            this.d = d;
            share = damp * (age == FRESH ? 0.1 : age == OLD ? 0.5 : 0.75);
            shroom = (0.02 + 0.09 * damp) * age;
            on = d.next() < share;
        }

        byte next() {
            if (d.next() < 0.4) on = d.next() < share;
            double r = d.next();
            return on ? MOSS : r < shroom * 0.75 ? BROWN : r < shroom ? RED : BARE;
        }
    }

    /**
     * One stiff piece of a log, the columns {@code from} to {@code to} (past the end) along its line, {@code aside} off it.
     *
     * @return the height it lies at, or MIN_VALUE where it does not and nothing was added
     */
    private static int piece(Bits bits, Mossy moss, int x, int z, boolean alongX, int dir, int from, int to, int aside,
                             boolean thick, Land land) {
        int n = to - from, wide = thick ? 2 : 1;
        if (n < 1) return Integer.MIN_VALUE;
        int[] top = new int[n], low = new int[n];
        for (int i = 0; i < n; i++) {
            top[i] = Integer.MIN_VALUE;
            low[i] = Integer.MAX_VALUE;
            for (int s = 0; s < wide; s++) {
                int cx = x + (alongX ? (from + i) * dir : aside + s), cz = z + (alongX ? aside + s : (from + i) * dir);
                if (!land.open(cx, cz)) return Integer.MIN_VALUE;
                int t = land.top(cx, cz);
                top[i] = Math.max(top[i], t);
                low[i] = Math.min(low[i], t);
            }
        }
        int y = rest(top, low);
        byte part = alongX ? LOG_X : LOG_Z;
        if (y == Integer.MIN_VALUE) {
            // Down a slope an old one has sunk to the ground, a step at a time.
            int[] ys = thick ? null : follow(top);
            if (ys == null) return y;
            for (int i = 0; i < n; i++) {
                int cx = x + (alongX ? (from + i) * dir : aside), cz = z + (alongX ? aside : (from + i) * dir);
                bits.add(cx, ys[i], cz, top[i], part, moss.next());
            }
            return ys[0];
        }
        for (int i = 0; i < n; i++) {
            for (int s = 0; s < wide; s++) {
                int cx = x + (alongX ? (from + i) * dir : aside + s), cz = z + (alongX ? aside + s : (from + i) * dir), t = land.top(cx, cz);
                // The end that runs into a bank is under the ground.
                if (t < y) bits.add(cx, y, cz, t, part, thick ? BARE : moss.next());
                if (thick && t < y + 1) bits.add(cx, y + 1, cz, t, part, moss.next());
            }
        }
        return y;
    }

    /**
     * The heights of a log that has gone soft over ground too steep for {@link #rest}: on the ground all its way, in
     * steps of one block, two blocks and more to a step, over a hole of one. Null where the ground is too rough or
     * falls more than {@link #FALLS} blocks along it.
     */
    static int[] follow(int[] top) {
        int n = top.length, steps = 0;
        if (n < 4) return null;
        int[] y = new int[n];
        for (int i = 0; i < n; i++) y[i] = top[i] + 1;
        for (int i = 1; i < n - 1; i++) if (y[i] == y[i - 1] - 1 && y[i + 1] == y[i - 1]) y[i]++;
        for (int i = 1, run = 1; i < n; i++, run++) {
            int d = y[i] - y[i - 1];
            if (d == 0) continue;
            // An end of one block may be a step of its own, no other.
            if (Math.abs(d) > 1 || run < 2 && i > 1 || ++steps > FALLS) return null;
            run = 0;
        }
        return y;
    }

    private static final int FALLS = 3;

    /**
     * The height a stiff log comes to rest at over columns whose ground's highest tops are {@code top} and lowest
     * {@code low}: on the highest of them, or a block lower with one end in the bank. It must lie on the ground at both
     * its halves or along half its length, and never stand more than a block over it. MIN_VALUE where it does neither.
     */
    static int rest(int[] top, int[] low) {
        int hi = Integer.MIN_VALUE;
        for (int t : top) hi = Math.max(hi, t);
        for (int y = hi + 1; y >= hi; y--) {
            int n = top.length, buried = 0, on = 0, first = -1, last = -1;
            boolean ok = true;
            for (int i = 0; i < n && ok; i++) {
                if (top[i] >= y) {
                    buried++;
                    // Only at an end, and not much of it.
                    ok = i < 2 || i >= n - 2;
                } else {
                    ok = low[i] >= y - 2;
                }
                if (top[i] >= y - 1) {
                    on++;
                    if (first < 0) first = i;
                    last = i;
                }
            }
            if (!ok || buried > 1 && buried * 3 > n || n - buried < Math.min(n, 2)) continue;
            // Held at both ends, or near them: one that hangs far out over a step would tip.
            int tip = Math.max(1, n / 5);
            if (on > 0 && first <= tip && last >= n - 1 - tip) return y;
        }
        return Integer.MIN_VALUE;
    }

    // ---------------------------------------------------------------- stumps

    private static Thing stump(Dice d, int x, int z, Wood w, double damp, Land land) {
        Timber timber = land.timber(x, z, d.next());
        boolean thick = land.giants(x, z) && d.next() < 0.6;
        int side = thick ? 2 : 1, low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        for (int i = 0; i < side * side; i++) {
            if (!land.open(x + i % side, z + i / side)) return null;
            int t = land.top(x + i % side, z + i / side);
            low = Math.min(low, t);
            high = Math.max(high, t);
        }
        if (high - low > 1) return null;
        Mossy moss = new Mossy(d, damp, d.next() < 0.5 ? OLD : ROTTEN);
        Bits bits = new Bits();
        for (int i = 0; i < side * side; i++) {
            int cx = x + i % side, cz = z + i / side, t = land.top(cx, cz);
            int to = high + (d.next() < (thick ? 0.5 : 0.75) ? 1 : 2);
            for (int y = t + 1; y <= to; y++) bits.add(cx, y, cz, t, LOG_Y, y == to ? moss.next() : BARE);
        }
        return new Thing(timber, bits);
    }

    // ---------------------------------------------------------------- stones

    /** A group: one stone at its middle, up to four smaller ones by it, let into the ground as the mountains' boulders are. */
    private static Thing stones(long seed, Dice d, int x, int z, double damp, Land land) {
        Bits bits = new Bits();
        int n = 1 + (int) (d.next() * d.next() * 6);
        for (int k = 0; k < n; k++) {
            double r = k == 0 ? 0.9 + 1.2 * d.next() * d.next() + 0.2 * d.next() : 0.6 + 0.7 * d.next() * d.next();
            double away = k == 0 ? 0 : 2.4 + 3.2 * d.next(), turn = d.next() * Math.PI * 2;
            stone(bits, seed, d, x + (int) Math.round(away * StrictMath.cos(turn)), z + (int) Math.round(away * StrictMath.sin(turn)), r, damp, land);
        }
        return bits.at.isEmpty() ? null : new Thing(null, bits);
    }

    private static void stone(Bits bits, long seed, Dice d, int x, int z, double r, double damp, Land land) {
        int reach = (int) Math.ceil(r), t0 = land.top(x, z);
        for (int ox = -reach; ox <= reach; ox++) {
            for (int oz = -reach; oz <= reach; oz++) {
                if (ox * ox + oz * oz > r * r + 0.5) continue;
                if (Math.abs(land.top(x + ox, z + oz) - t0) > Scree.slope(reach) || !land.open(x + ox, z + oz)) return;
                for (int[] b : bits.at) if (b[0] == x + ox && b[2] == z + oz) return;
            }
        }
        // Low and rounded: no block of it stands up out of the rest like a chimney.
        int side = 2 * reach + 1;
        int[] tops = new int[side * side];
        for (int i = 0; i < tops.length; i++) {
            int ox = i / side - reach, oz = i % side - reach, t = land.top(x + ox, z + oz);
            int h = Scree.stands(seed, x + ox, z + oz, ox, oz, r, t0, t);
            tops[i] = h <= 0 ? Integer.MIN_VALUE : Math.min(t + h, t0 + (r > 1.6 ? 3 : 2));
        }
        double mossy = 0.35 + 0.5 * damp;
        for (int ox = -reach; ox <= reach; ox++) {
            for (int oz = -reach; oz <= reach; oz++) {
                int cx = x + ox, cz = z + oz, t = land.top(cx, cz), i = (ox + reach) * side + oz + reach, by = Integer.MIN_VALUE;
                if (tops[i] == Integer.MIN_VALUE) continue;
                if (ox > -reach) by = Math.max(by, tops[i - side]);
                if (ox < reach) by = Math.max(by, tops[i + side]);
                if (oz > -reach) by = Math.max(by, tops[i - 1]);
                if (oz < reach) by = Math.max(by, tops[i + 1]);
                int h = (by == Integer.MIN_VALUE ? Math.min(tops[i], t + 1) : Math.min(tops[i], Math.max(by, t + 1))) - t;
                for (int k = 1; k <= h; k++) {
                    double roll = d.next();
                    byte part = roll < mossy ? MOSSY : roll < mossy + (1 - mossy) * 0.55 ? COBBLE : roll < mossy + (1 - mossy) * 0.8 ? STONE : ANDESITE;
                    bits.add(cx, t + k, cz, t, part, k == h && d.next() < 0.45 * damp ? MOSS : BARE);
                }
            }
        }
    }
}
