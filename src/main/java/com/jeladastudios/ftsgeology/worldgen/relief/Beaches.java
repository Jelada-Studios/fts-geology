// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;

/**
 * The wide beaches of the relief world's quiet coasts (WIDE_BEACHES): how quiet a coast is, how its ground comes down
 * to the sea, and how wide its sand lies.
 *
 * <p>How wide a beach is goes by the margin it lies on. Inside a plate, far from any boundary that squeezes or lifts,
 * the land comes down to the sea over a low coastal plain and a gentle shelf, and the waves spread the rivers' sand
 * along it in a broad strip: the Gulf coast, the south-east of Brazil. Where a plate goes down under the coast or two
 * collide, the mountains stand at the water, the shelf is a few kilometres wide, and what beach there is is a narrow
 * one of shingle at a cliff's foot: Peru, the Ligurian coast; and a ridge's or a plume's lavas standing out of the sea
 * drop straight into it. So everything here fades to nothing with the plates' grip on the ground ({@link #quiet}), and
 * an active margin's coast is as it was.</p>
 *
 * <p>Measured (round 405, two seeds), a quiet coast's ground is low and flat already along most of its length: half of
 * it climbs two blocks in a hundred and forty or more. What it had not was the sand, the climate's coast band lying on
 * one such shore in nine. So the ground is shaped only where a quiet shore is steep ({@link #steep}): a smooth rising
 * curve laid over the height near the sea's level ({@link #shaped}), flat either side of the water and a little steeper
 * further off. The water's edge stays where it was. The sand lies low, dunes apart, and on a spit or a small island it
 * takes no more than a quarter of the land's breadth from either side ({@link #breadth}). A column needs no chunk and no tile beside it to know its height,
 * so there is no seam to show, and the river network traces its rivers on this same ground.</p>
 */
public final class Beaches {

    private Beaches() {}

    /** The top of the sea's water is this block: ground under it stands under water, ground from it up is dry. */
    static final double WATER = ReliefGround.SEA - 1;

    /** The plates' grip up to which a coast is wholly quiet, and from which it is not at all. */
    private static final double GRIP_NONE = 0.04, GRIP_FULL = 0.20;
    /** Over what of the crust's own field, from the sea inland, the shaping of the ground fades out. */
    private static final double INLAND_FROM = 0.22, INLAND_TO = 0.42;

    /**
     * The ground's height by the height it had, both over the water, blocks: the points of the curve and its slope at
     * each. On the land the first block stands as it did, the next six are pressed into two (a strip two and a half times
     * as wide), and by the last point the ground is its own again; under the sea the same, a little less. On a shore
     * steeper still the points past the first block lie further apart, up to {@link #STRETCH} times ({@link #curve}).
     */
    private static final double[] FROM = {-16.0, -6.0, -1.0, 0.0, 1.0, 7.0, 22.0};
    private static final double[] TO = {-16.0, -3.4, -0.9, 0.0, 0.8, 3.1, 22.0};
    private static final double[] SLOPE = {1.0, 0.7, 0.65, 0.9, 0.5, 0.55, 1.0};
    /** How far apart the curve's points are drawn at most, and the slopes from which and up to which they are. */
    static final double STRETCH = 1.8;
    private static final double STRETCH_FROM = 0.10, STRETCH_TO = 0.35;
    /** Ground further than this under or over the water is not shaped. */
    static final double REACH_DOWN = STRETCH * -FROM[0], REACH_UP = STRETCH * FROM[FROM.length - 1];

    /** How wide the sand lies on a wholly quiet coast, blocks: at the least and the most, by a noise along the shore. */
    static final double WIDTH_MIN = 20.0, WIDTH_MAX = 60.0;
    /** Over how many blocks along a shore its beach grows wider and narrower, and over how many its back edge wanders. */
    private static final double WIDTH_SCALE = 420.0, EDGE_SCALE = 45.0;
    /** How far its back edge wanders in and out, blocks. */
    private static final double EDGE_WANDER = 5.0;
    /**
     * How much of the land's own breadth the beach on one side of it takes at most ({@link #breadth}), and past how many
     * blocks of breadth no beach is narrowed by it any more. A spit or a small island so keeps its wood down the middle.
     */
    static final double OF_BREADTH = 0.25;
    private static final double BREADTH_MOST = (WIDTH_MAX + EDGE_WANDER) / OF_BREADTH;
    /**
     * How high over the water, in blocks, the sand climbs before the land's own green takes over, give or take
     * {@link #SAND_WANDER}; how high it stands at most, on a dune; and how deep under the water the beach's bed is sand.
     */
    static final double SAND_TOP = 2.7, SAND_WANDER = 0.4, SAND_RISE = 4.4, SAND_DEEP = 2.5;
    /** Under this share of quiet there is no wide beach: the coast's own, as it was. */
    private static final double LEAST = 0.2;
    /** How far out from the water's edge the shallows are the beach's, blocks. */
    private static final double SHALLOWS = 12.0;
    /**
     * The open sea, told from a pool in the plain or a creek: water with this share of the nodes within
     * {@link #SEA_LOOK} nodes under water too, or such water within {@link #SEA_NEAR} nodes.
     */
    private static final double SEA_SHARE = 0.45;
    private static final int SEA_LOOK = 3, SEA_NEAR = 2;

    /** Whether the running world has them: the relief world made since. */
    public static boolean on() {
        return Relief.active() && WorldgenRevision.has(WorldgenRevision.WIDE_BEACHES);
    }

    /** How quiet the ground at a column is, 1 inside a plate to 0 where a boundary or a plume holds it, by its large form. */
    static double quiet(double[] fields) {
        double grip = Math.max(Math.max(Math.max(fields[LargeForm.COLLISION], fields[LargeForm.ARC]),
                Math.max(fields[LargeForm.TRENCH], fields[LargeForm.SHOULDER])),
                Math.max(Math.max(fields[LargeForm.GRABEN], 0.6 * fields[LargeForm.WORN]),
                        Math.max(Math.max(fields[LargeForm.RIDGE], 0.7 * fields[LargeForm.PLUME]), 0.5 * fields[LargeForm.TRANSFORM])));
        return 1.0 - ReliefGround.smooth((grip - GRIP_NONE) / (GRIP_FULL - GRIP_NONE));
    }

    /** How much of the shaping a column takes: how quiet it is, and how near the coast its crust puts it ({@code c}). */
    static double share(double[] fields, double c) {
        double coast = 1.0 - ReliefGround.smooth((c - INLAND_FROM) / (INLAND_TO - INLAND_FROM));
        return coast <= 0.0 ? 0.0 : coast * quiet(fields);
    }

    /**
     * How steep the country round a column must be, blocks up a block, for its shore to be shaped a little and wholly:
     * two blocks up in fifty and in twenty.
     */
    private static final double STEEP_FROM = 0.04, STEEP_TO = 0.10;
    /** Blocks between the nodes the steepness and the sea's edge are read at, and over how many either way it is averaged. */
    static final int NODE = 16;
    private static final int SPREAD = 3;
    /** Ground further than this from the water's level, blocks, does not count for a shore's steepness. */
    private static final double COUNTED = 14.0;

    /** Nodes along the side of one block of them, as a shift; and how many blocks are kept, with their shores' marks and without. */
    private static final int BLOCK = 4, SIDE = 1 << BLOCK, KEPT = 2048, KEPT_SHORES = 512;

    /**
     * A block of nodes, each worked out when it is first asked for: the ground's height there and the slope round it, NaN
     * until then. Any thread fills any node, and two at once write the same number, so there is no lock to wait on; the
     * arrays are the object's own from the start, so no thread sees one that is not yet empty.
     *
     * <p>A river network far off reads the ground at one column in a hundred, and each asks a hundred nodes: one entry of
     * a table for each node, sixteen thousand of them, forgot half the nodes before they were asked for again, and
     * looking them up took longer than the sums.</p>
     */
    static final class Nodes {
        final int ti, tj;
        final float[] height = new float[SIDE * SIDE], slope = new float[SIDE * SIDE];

        Nodes(int ti, int tj) {
            this.ti = ti;
            this.tj = tj;
            java.util.Arrays.fill(height, Float.NaN);
            java.util.Arrays.fill(slope, Float.NaN);
        }
    }

    /** What is known of the open sea at a block of nodes: 0 not yet, else {@link #NO} or {@link #YES}; and {@link #inland}, NaN until then. */
    private static final class Shores {
        final int ti, tj;
        final byte[] broad = new byte[SIDE * SIDE], sea = new byte[SIDE * SIDE], dry = new byte[SIDE * SIDE];
        final float[] inland = new float[SIDE * SIDE], clear = new float[SIDE * SIDE];
        final Edge[] edges = new Edge[SIDE * SIDE];

        Shores(int ti, int tj) {
            this.ti = ti;
            this.tj = tj;
            java.util.Arrays.fill(inland, Float.NaN);
        }
    }

    private static final byte NO = 1, YES = 2;

    /** Overwritten rather than grown, as a ColumnCache is: a far-off block falls out, a near one stays. */
    private static volatile java.util.concurrent.atomic.AtomicReferenceArray<Nodes> nodes = new java.util.concurrent.atomic.AtomicReferenceArray<>(KEPT);
    private static volatile java.util.concurrent.atomic.AtomicReferenceArray<Shores> shores = new java.util.concurrent.atomic.AtomicReferenceArray<>(KEPT_SHORES);

    /** The blocks a thread read last, four either way, so most reads touch no shared table. */
    static final class Window {
        java.util.concurrent.atomic.AtomicReferenceArray<Nodes> of;
        java.util.concurrent.atomic.AtomicReferenceArray<Shores> shoresOf;
        final Nodes[] nodes = new Nodes[16];
        final Shores[] shores = new Shores[16];
        final double[][] scratch = {new double[LargeForm.FIELDS], new double[ReliefGround.CLASSES]};
        final double[] fields = new double[LargeForm.FIELDS];
        /** The node that last showed land broad enough ({@link Beaches#breadth}): it mostly does for the next column too. */
        int broadI, broadJ;
        /** The point of the sea's edge the last column was found nearest to ({@link Beaches#toSea}). */
        double edgeX, edgeZ;

        Nodes nodes(int i, int j) {
            int ti = i >> BLOCK, tj = j >> BLOCK, at = (ti & 3) << 2 | tj & 3;
            Nodes n = nodes[at];
            return n != null && n.ti == ti && n.tj == tj ? n : (nodes[at] = shared(of, ti, tj));
        }

        Shores shores(int i, int j) {
            int ti = i >> BLOCK, tj = j >> BLOCK, at = (ti & 3) << 2 | tj & 3;
            Shores n = shores[at];
            return n != null && n.ti == ti && n.tj == tj ? n : (shores[at] = sharedShores(ti, tj));
        }

        private Shores sharedShores(int ti, int tj) {
            int slot = slot(ti, tj, KEPT_SHORES);
            while (true) {
                Shores n = shoresOf.get(slot);
                if (n != null && n.ti == ti && n.tj == tj) return n;
                Shores made = new Shores(ti, tj);
                if (shoresOf.compareAndSet(slot, n, made)) return made;
            }
        }
    }

    private static Nodes shared(java.util.concurrent.atomic.AtomicReferenceArray<Nodes> of, int ti, int tj) {
        int slot = slot(ti, tj, KEPT);
        while (true) {
            Nodes n = of.get(slot);
            if (n != null && n.ti == ti && n.tj == tj) return n;
            Nodes made = new Nodes(ti, tj);
            if (of.compareAndSet(slot, n, made)) return made;
        }
    }

    private static int slot(int ti, int tj, int kept) {
        return (int) ((com.jeladastudios.ftsgeology.util.ColumnCache.key(ti, tj) * 0x9E3779B97F4A7C15L) >>> 40) & kept - 1;
    }

    /** A node's place in its block. */
    private static int at(int i, int j) {
        return (i & SIDE - 1) << BLOCK | j & SIDE - 1;
    }

    private static final ThreadLocal<Window> WINDOW = ThreadLocal.withInitial(Window::new);

    /** This thread's window on the nodes, emptied where another world has been opened since it was last asked for. */
    static Window window() {
        Window w = WINDOW.get();
        java.util.concurrent.atomic.AtomicReferenceArray<Nodes> now = nodes;
        if (w.of != now) {
            java.util.Arrays.fill(w.nodes, null);
            java.util.Arrays.fill(w.shores, null);
            w.of = now;
            w.shoresOf = shores;
        }
        return w;
    }

    static void clear() {
        java.util.concurrent.atomic.AtomicReferenceArray<Nodes> was = nodes;
        java.util.concurrent.atomic.AtomicReferenceArray<Shores> wasShores = shores;
        // The nodes last: a thread that sees the new ones sees the new shores as well.
        shores = new java.util.concurrent.atomic.AtomicReferenceArray<>(KEPT_SHORES);
        nodes = new java.util.concurrent.atomic.AtomicReferenceArray<>(KEPT);
        // Emptied as well as let go: a worker with nothing more to do keeps its window, and with it a closed world's tables.
        for (int k = 0; k < KEPT; k++) was.set(k, null);
        for (int k = 0; k < KEPT_SHORES; k++) wasShores.set(k, null);
    }

    /** The running world's table of nodes, for a tile to take before it reads the world's seed ({@link #known}). */
    static java.util.concurrent.atomic.AtomicReferenceArray<Nodes> table() {
        return nodes;
    }

    /**
     * The ground at a node ({@link ReliefGround#openAt}), for a tile that has worked it out for itself on its way. Into the
     * table the tile began with, never the running one: a tile still under way as another world opens would leave the old
     * world's ground there.
     */
    static void known(java.util.concurrent.atomic.AtomicReferenceArray<Nodes> table, int i, int j, double ground) {
        shared(table, i >> BLOCK, j >> BLOCK).height[at(i, j)] = (float) ground;
    }

    /** Whether a column is a node's own. */
    static boolean node(int x, int z) {
        return (x & NODE - 1) == 0 && (z & NODE - 1) == 0;
    }

    /**
     * How steep the low country round a column is, blocks up a block: the ground's slope averaged over some hundred blocks,
     * read at nodes {@value #NODE} blocks apart and between them smoothly. The ground before its valleys, a plain function of the
     * place. Writes over what the last broad shape read on this thread left behind (ReliefGround.raise).
     */
    static double steep(int x, int z) {
        return steep(window(), x, z);
    }

    static double steep(Window w, int x, int z) {
        // A spline over the nine nodes round the column, even in its slope: eased from node to node, the shaped ground had
        // the nodes' own squares in it, a faint quilt over every hillside by the sea.
        double gx = x / (double) NODE, gz = z / (double) NODE;
        int i = (int) Math.floor(gx + 0.5), j = (int) Math.floor(gz + 0.5);
        double u = gx - i, v = gz - j, s = 0.0, v0 = spline(-1, v), v1 = spline(0, v), v2 = spline(1, v);
        for (int a = -1; a <= 1; a++) {
            double ua = spline(a, u);
            s += ua * v0 * slope(w, i + a, j - 1);
            s += ua * v1 * slope(w, i + a, j);
            s += ua * v2 * slope(w, i + a, j + 1);
        }
        return s;
    }

    /** The weight of the node {@code k} (-1, 0 or 1) from the nearest one, for a place {@code t} (-0.5 to 0.5) past that. */
    private static double spline(int k, double t) {
        return k == 0 ? 0.75 - t * t : 0.5 * (0.5 + k * t) * (0.5 + k * t);
    }

    /** How much a node so far off counts for the slope round another ({@link #slope}). */
    private static final double[] NEARNESS = new double[(2 * SPREAD + 1) * (2 * SPREAD + 1)];

    static {
        for (int a = -SPREAD, k = 0; a <= SPREAD; a++) {
            for (int b = -SPREAD; b <= SPREAD; b++) NEARNESS[k++] = Math.exp(-(a * a + b * b) / (0.5 * SPREAD * SPREAD));
        }
    }

    private static double slope(Window n, int i, int j) {
        float[] kept = n.nodes(i, j).slope;
        int at = at(i, j);
        float known = kept[at];
        if (known == known) return known;
        double sum = 0.0, weights = 0.0;
        for (int a = -SPREAD, k = 0; a <= SPREAD; a++) {
            for (int b = -SPREAD; b <= SPREAD; b++, k++) {
                double h = height(n, i + a, j + b), off = Math.abs(h - WATER);
                if (off >= COUNTED) continue;
                double w = NEARNESS[k];
                w *= 1.0 - ReliefGround.smooth((off - 0.5 * COUNTED) / (0.5 * COUNTED));
                if (w <= 0.0) continue;
                double dx = height(n, i + a + 1, j + b) - h, dz = height(n, i + a, j + b + 1) - h;
                sum += w * Math.sqrt(dx * dx + dz * dz) / NODE;
                weights += w;
            }
        }
        // Little of it near the sea's level: no shore, and no slope of one.
        float s = (float) (sum / Math.max(1.0, weights));
        kept[at] = s;
        return s;
    }

    private static double height(Window n, int i, int j) {
        float[] kept = n.nodes(i, j).height;
        int at = at(i, j);
        float h = kept[at];
        if (h == h) return h;
        h = (float) ReliefGround.openAt(i * NODE, j * NODE, n.scratch);
        kept[at] = h;
        return h;
    }

    /** Whether ground of this height is near enough the sea's level to be shaped at all. */
    static boolean near(double ground) {
        double t = ground - WATER;
        return t > -REACH_DOWN && t < REACH_UP;
    }

    /** The ground's height, blocks, shaped by a {@code share} of 0 to 1 where the country is as {@code steep} as told. */
    static double shaped(double ground, double share, double steep) {
        share *= ReliefGround.smooth((steep - STEEP_FROM) / (STEEP_TO - STEEP_FROM));
        if (share <= 0.0 || !near(ground)) return ground;
        double t = ground - WATER;
        return ground + share * (curve(t, 1.0 + (STRETCH - 1.0) * ReliefGround.smooth((steep - STRETCH_FROM) / (STRETCH_TO - STRETCH_FROM))) - t);
    }

    /**
     * The curve itself: a cubic between each two of its points, meeting in height and slope, those past the first block
     * either way drawn {@code k} times as far out, and the pressed ground between them so much flatter.
     */
    static double curve(double t, double k) {
        int n = FROM.length;
        if (t <= k * FROM[0] || t >= k * FROM[n - 1]) return t;
        int i = 0;
        while (t > from(i + 1, k)) i++;
        double a = from(i, k), w = from(i + 1, k) - a, u = (t - a) / w, u2 = u * u, u3 = u2 * u;
        return (2 * u3 - 3 * u2 + 1) * to(i, k) + (u3 - 2 * u2 + u) * w * slope(i, k)
                + (3 * u2 - 2 * u3) * to(i + 1, k) + (u3 - u2) * w * slope(i + 1, k);
    }

    private static double from(int i, double k) {
        double f = FROM[i];
        return Math.abs(f) <= 1.0 ? f : i == 0 || i == FROM.length - 1 ? k * f : Math.signum(f) * (1.0 + k * (Math.abs(f) - 1.0));
    }

    private static double to(int i, double k) {
        return i == 0 || i == FROM.length - 1 ? k * TO[i] : TO[i];
    }

    private static double slope(int i, double k) {
        return i == 0 || i == FROM.length - 1 || FROM[i] == 0.0 ? SLOPE[i] : SLOPE[i] / k;
    }

    /** How wide the sand lies at a column, blocks from the water, where the coast is quiet by {@code quiet}. */
    static double width(long seed, int x, int z, double quiet) {
        if (quiet < LEAST) return 0.0;
        double n = ReliefGround.smooth(0.5 + 0.9 * Simplex.fbm(seed ^ 0xBEAC4L, x, z, WIDTH_SCALE, 2, 0.5));
        return ReliefGround.smooth((quiet - LEAST) / (0.7 - LEAST)) * (WIDTH_MIN + (WIDTH_MAX - WIDTH_MIN) * n)
                + EDGE_WANDER * Simplex.fbm(seed ^ 0x5A9DL, x, z, EDGE_SCALE, 2, 0.5);
    }

    /** More than any beach is wide ({@link #width}), blocks: past it a column is ruled out before its width is asked. */
    private static final double WIDTH_CAP = WIDTH_MAX + 3.0 * EDGE_WANDER;

    /**
     * Whether a column lies on a quiet coast's beach: low ground within the beach's width of the open sea's edge, or the
     * shallows by it. The height is the ground's own, uncut by any river; the edge is read off the nodes round about,
     * never off another chunk or tile.
     */
    public static boolean beach(int x, int z) {
        double ground = ReliefGround.groundAt(x, z), t = ground - WATER;
        if (t < -SAND_DEEP || t >= SAND_RISE) return false;
        Window n = window();
        // The nearest edge first: the coast's quiet and the beach's width cost more than it, and most columns fall here.
        double most = t < 0.0 ? SHALLOWS : WIDTH_CAP, d = toSea(n, x, z, most);
        if (d > most || dryRound(n, Math.floorDiv(x, NODE), Math.floorDiv(z, NODE))) return false;
        long seed = Relief.seed();
        double[] f = n.fields;
        LargeForm.sample(seed, Relief.params(), x, z, f);
        double width = width(seed, x, z, quiet(f));
        if (t < 0.0) {
            width = Math.min(width, SHALLOWS);
            return width >= 4.0 && d <= width;
        }
        if (width < 4.0 || d > width) return false;
        double top = SAND_TOP + SAND_WANDER * Simplex.fbm(seed ^ 0x70BL, x, z, EDGE_SCALE, 2, 0.5);
        // Higher than that only where a dune stands, on ground low enough itself.
        if (t >= top && t - dune(x, z, ground - 0.5 * DUNE, quiet(f)) >= top) return false;
        return d <= OF_BREADTH * breadth(n, x, z, width / OF_BREADTH, d);
    }

    /** How high the low dunes at a beach's back stand at most, blocks, how big they are, and how far they run on behind it. */
    static final double DUNE = 1.7;
    private static final double DUNE_SCALE = 42.0, DUNE_BACK = 14.0;
    /** The farthest from the sea's edge anything here asks about it, blocks. */
    private static final double FARTHEST = WIDTH_MAX + EDGE_WANDER + DUNE_BACK;

    /**
     * The low dunes the wind heaps at the back of a quiet coast's beach, blocks over the ground {@code ground} already
     * shaped: hummocks of a block or two from the middle of the sand to a little behind it, dying away toward the water
     * and up a slope. Nothing stands lower for them.
     */
    static double dune(int x, int z, double ground, double share) {
        return dune(window(), x, z, ground, share);
    }

    static double dune(Window w, int x, int z, double ground, double share) {
        double t = ground - WATER;
        if (share < LEAST || t <= 0.4 || t >= 4.5) return 0.0;
        long seed = Relief.seed();
        double n = ReliefGround.smooth((Simplex.fbm(seed ^ 0xD0E5L, x, z, DUNE_SCALE, 2, 0.4) - 0.08) / 0.5);
        if (n <= 0.0) return 0.0;
        double width = width(seed, x, z, share);
        if (width <= 0.25 * WIDTH_MIN) return 0.0;
        double d = toSea(w, x, z, width + DUNE_BACK);
        if (d >= width + DUNE_BACK || dryRound(w, Math.floorDiv(x, NODE), Math.floorDiv(z, NODE))) return 0.0;
        // On narrow land the beach is narrower, and its dunes lower and then none.
        width = Math.min(width, OF_BREADTH * breadth(w, x, z, width / OF_BREADTH, d));
        double sand = ReliefGround.smooth(width / WIDTH_MIN - 0.25);
        if (sand <= 0.0) return 0.0;
        double back = ReliefGround.smooth((d - 0.35 * width) / (0.3 * width)) * (1.0 - ReliefGround.smooth((d - width) / DUNE_BACK));
        double low = ReliefGround.smooth((t - 0.4) / 0.6) * (1.0 - ReliefGround.smooth((t - 2.8) / 1.7));
        return DUNE * n * sand * back * low;
    }

    /** The points of the open sea's edge that may be the nearest to a column of one square of the nodes: x and z in turn. */
    private record Edge(double[] at) {}

    /** Over how many blocks a square's own middle and any of its columns can disagree on which point is nearest: twice the half diagonal. */
    private static final double ASIDE = 1.415 * NODE;

    /**
     * How far a column is from the open sea's edge, blocks, as {@link #offSea} has it; the most there is where that is
     * further than {@code reach}. Off the few points of the edge the column's square keeps, as a tile asks for all of a
     * square's columns; or off how far round the square's middle there is known to be none.
     */
    private static double toSea(Window w, int x, int z, double reach) {
        int i = Math.floorDiv(x, NODE), j = Math.floorDiv(z, NODE), at = at(i, j);
        Shores s = w.shores(i, j);
        Edge e = s.edges[at];
        if (e == null) {
            // As far as the last round of nodes it takes anyway goes (offSea), so the next column need not look again.
            double r = reach + 0.51 * ASIDE;
            if (s.clear[at] >= r) return Double.MAX_VALUE;
            r = Math.ceil(r / NODE) * NODE - 0.01;
            double off = offSea(w, i * NODE + NODE / 2, j * NODE + NODE / 2, r);
            if (off > r) {
                s.clear[at] = (float) r;
                return Double.MAX_VALUE;
            }
            s.edges[at] = e = edges(w, i, j, off);
        }
        double best = Double.MAX_VALUE;
        double[] p = e.at;
        for (int k = 0; k < p.length; k += 2) {
            double dx = p[k] - x, dz = p[k + 1] - z, d = dx * dx + dz * dz;
            if (d >= best) continue;
            best = d;
            w.edgeX = p[k];
            w.edgeZ = p[k + 1];
        }
        best = Math.sqrt(best);
        return best > reach ? Double.MAX_VALUE : best;
    }

    /** The points a square keeps, its middle standing {@code off} blocks from the nearest of them. */
    private static Edge edges(Window w, int i0, int j0, double off) {
        int x = i0 * NODE + NODE / 2, z = j0 * NODE + NODE / 2;
        double reach = off + ASIDE;
        int n = (int) Math.floor(reach / NODE) + 1, count = 0;
        double[] found = new double[16];
        for (int i = i0 - n; i <= i0 + n; i++) {
            for (int j = j0 - n; j <= j0 + n; j++) {
                double h = height(w, i, j) - WATER;
                for (int k = 0; k < 2; k++) {
                    int a = i + 1 - k, b = j + k;
                    double g = height(w, a, b) - WATER;
                    if (h < 0.0 == g < 0.0) continue;
                    double u = h / (h - g) * NODE;
                    double px = i * NODE + (k == 0 ? u : 0.0), pz = j * NODE + (k == 0 ? 0.0 : u);
                    double dx = px - x, dz = pz - z;
                    if (dx * dx + dz * dz > reach * reach || !(h < 0.0 ? sea(w, i, j) : sea(w, a, b))) continue;
                    if (count == found.length) found = java.util.Arrays.copyOf(found, 2 * count);
                    found[count++] = px;
                    found[count++] = pz;
                }
            }
        }
        return new Edge(java.util.Arrays.copyOf(found, count));
    }

    /**
     * How broad the land is at a column, blocks: the breadth of the widest round of dry ground, clear of the open sea,
     * that takes the column in. On a long straight coast that is as broad as asked; on a spit or a small island it is the
     * land's own breadth from shore to shore, and the land over a strait does not count. A round a little short of the
     * column counts for less, so the answer changes smoothly and a ragged shore is not taken for a row of spits. Stops at
     * {@code enough}. Read off the nodes, like the sea's edge.
     */
    static double breadth(int x, int z, double enough) {
        return breadth(window(), x, z, enough, 0.0);
    }

    /** The same for a column just found {@code off} blocks from the sea's edge, or 0 where it was not asked. */
    private static double breadth(Window w, int x, int z, double enough, double off) {
        enough = Math.min(enough, BREADTH_MOST);
        int n = (int) Math.ceil(0.5 * enough / NODE) + 1;
        int i0 = Math.floorDiv(x, NODE), j0 = Math.floorDiv(z, NODE);
        // On broad land one node is enough: the one the last column found, or one straight inland of the edge, no further
        // than it must be; then one that far off any way round.
        double best = Math.abs(w.broadI - i0) <= n && Math.abs(w.broadJ - j0) <= n ? broad(w, w.broadI, w.broadJ, x, z) : 0.0;
        if (best >= enough) return enough;
        if (off > 0.0) {
            double out = Math.max(0.0, 0.5 * enough - off + 0.75 * NODE) / off;
            int i = (int) Math.round((x + out * (x - w.edgeX)) / NODE), j = (int) Math.round((z + out * (z - w.edgeZ)) / NODE);
            if (Math.abs(i - i0) <= n && Math.abs(j - j0) <= n) best = better(w, i, j, x, z, best);
            if (best >= enough) return enough;
        }
        for (int[] way : WAYS) {
            best = better(w, i0 + Math.round(way[0] * (n - 1) * 0.25F), j0 + Math.round(way[1] * (n - 1) * 0.25F), x, z, best);
            if (best >= enough) return enough;
        }
        // Narrow land: every node round about, but for those that stand no further inland than half the best so far.
        for (int i = i0 - n; i <= i0 + n + 1; i++) {
            for (int j = j0 - n; j <= j0 + n + 1; j++) {
                if (2.0 * w.shores(i, j).inland[at(i, j)] <= best) continue;
                if (off > 0.0) {
                    // Nor is it further inland than it is from the edge the column itself is nearest to.
                    double ex = i * NODE - w.edgeX, ez = j * NODE - w.edgeZ;
                    if (4.0001 * (ex * ex + ez * ez) < best * best) continue;
                }
                best = better(w, i, j, x, z, best);
                if (best >= enough) return enough;
            }
        }
        return best;
    }

    /** The more of {@code best} and how broad the land is by a node ({@link #broad}), the node kept for the next column where it is more. */
    private static double better(Window w, int i, int j, int x, int z, double best) {
        double b = broad(w, i, j, x, z);
        if (b <= best) return best;
        w.broadI = i;
        w.broadJ = j;
        return b;
    }

    /** Eight ways round, in quarters of the way out. */
    private static final int[][] WAYS = {{4, 0}, {-4, 0}, {0, 4}, {0, -4}, {3, 3}, {3, -3}, {-3, 3}, {-3, -3}};

    /** How broad the land at a column is by the round of dry ground about one node, blocks; 0 where the column lies out of it. */
    private static double broad(Window n, int i, int j, int x, int z) {
        double dx = i * NODE - x, dz = j * NODE - z, away = Math.sqrt(dx * dx + dz * dz);
        // No node is told to be further inland than this, so a round further off than it cannot reach the column.
        if (away - INLAND_MOST >= 0.75 * NODE + 0.1 * INLAND_MOST) return 0.0;
        double r = inland(n, i, j);
        double gap = away - r, slack = 0.75 * NODE + 0.1 * r;
        if (gap >= slack) return 0.0;
        return 2.0 * r * (gap <= 0.5 * slack ? 1.0 : (slack - gap) / (0.5 * slack));
    }

    /** The furthest inland a node is told to stand, blocks: as far as {@link #breadth} asks. */
    private static final double INLAND_MOST = 0.5 * BREADTH_MOST;

    /** How far inland a node stands, blocks from the open sea's edge, kept: {@link #INLAND_MOST} at most, nothing under water. */
    private static double inland(Window n, int i, int j) {
        float[] kept = n.shores(i, j).inland;
        int at = at(i, j);
        float known = kept[at];
        if (known == known) return known;
        float d = height(n, i, j) < WATER ? 0.0F : (float) Math.min(INLAND_MOST, offSea(n, i * NODE, j * NODE, INLAND_MOST));
        kept[at] = d;
        return d;
    }

    /**
     * Whether no ground lies under the water's level anywhere the open sea would have to be for a node to be near its
     * edge, by one node in nine: a sea fills nearly half of a square seven nodes across, so one of these stands in it.
     */
    private static boolean dryRound(Window w, int i, int j) {
        byte[] kept = w.shores(i, j).dry;
        int at = at(i, j);
        byte known = kept[at];
        if (known != 0) return known == YES;
        int n = (int) Math.ceil((FARTHEST + 2 * NODE) / NODE) + 1;
        boolean dry = true;
        // The nodes known already first: by a shore one of them mostly settles it.
        for (int pass = 0; pass < 2 && dry; pass++) {
            for (int a = Math.floorDiv(i - n, 3); a <= Math.floorDiv(i + n, 3) + 1 && dry; a++) {
                for (int b = Math.floorDiv(j - n, 3); b <= Math.floorDiv(j + n, 3) + 1 && dry; b++) {
                    dry = !((pass == 0 ? w.nodes(3 * a, 3 * b).height[at(3 * a, 3 * b)] : height(w, 3 * a, 3 * b)) < WATER);
                }
            }
        }
        kept[at] = dry ? YES : NO;
        return dry;
    }

    /**
     * How far a column is from the open sea's edge, blocks, on either side of it; more than {@code reach} where there is
     * none within that. The edge is where the ground between two nodes, one of them the sea's, crosses the water's level.
     */
    static double offSea(int x, int z, double reach) {
        return offSea(window(), x, z, reach);
    }

    private static double offSea(Window w, int x, int z, double reach) {
        int n = (int) Math.ceil(reach / NODE) + 1;
        int i0 = Math.floorDiv(x, NODE), j0 = Math.floorDiv(z, NODE);
        double best = Double.MAX_VALUE;
        // Round by round outward: an edge from the next round's nodes lies at least as many squares off as there were
        // rounds, so the search ends as soon as nothing further out can be nearer, or as near as asked.
        for (int r = 0; r <= n; r++) {
            double least = (r - 1) * NODE;
            if (r > 1 && (best <= least * least || least > reach)) break;
            for (int i = i0 - r; i <= i0 + r; i++) {
                int step = r == 0 || i == i0 - r || i == i0 + r ? 1 : 2 * r;
                for (int j = j0 - r; j <= j0 + r; j += step) best = edge(w, i, j, x, z, best);
            }
        }
        return Math.sqrt(best);
    }

    /** The nearer of {@code best} and the open sea's edge on the two lines from a node to the next ones, blocks squared. */
    private static double edge(Window w, int i, int j, int x, int z, double best) {
        double h = height(w, i, j) - WATER;
        for (int k = 0; k < 2; k++) {
            int a = i + 1 - k, b = j + k;
            double g = height(w, a, b) - WATER;
            if (h < 0.0 == g < 0.0) continue;
            double u = h / (h - g) * NODE;
            double dx = i * NODE + (k == 0 ? u : 0.0) - x, dz = j * NODE + (k == 0 ? 0.0 : u) - z;
            double d = dx * dx + dz * dz;
            if (d < best && (h < 0.0 ? sea(w, i, j) : sea(w, a, b))) best = d;
        }
        return best;
    }

    /** Whether the water at a node is the open sea's. */
    private static boolean sea(Window w, int i, int j) {
        byte[] kept = w.shores(i, j).sea;
        int at = at(i, j);
        byte known = kept[at];
        if (known != 0) return known == YES;
        // The node itself first: it mostly is.
        boolean open = broadWater(w, i, j);
        for (int a = -SEA_NEAR; a <= SEA_NEAR && !open; a++) {
            for (int b = -SEA_NEAR; b <= SEA_NEAR && !open; b++) open = broadWater(w, i + a, j + b);
        }
        kept[at] = open ? YES : NO;
        return open;
    }

    /** The nodes of {@link #SEA_LOOK}'s square, and how many of them under water make {@link #SEA_SHARE}. */
    private static final int LOOKED = (2 * SEA_LOOK + 1) * (2 * SEA_LOOK + 1), SEA_LEAST = (int) Math.ceil(SEA_SHARE * LOOKED);

    /** Whether a node lies under water, and with it as many of the nodes round it as an open sea's would. */
    private static boolean broadWater(Window w, int i, int j) {
        if (height(w, i, j) >= WATER) return false;
        byte[] kept = w.shores(i, j).broad;
        int at = at(i, j);
        byte known = kept[at];
        if (known != 0) return known == YES;
        int wet = 0, dry = 0;
        for (int a = -SEA_LOOK; a <= SEA_LOOK && wet < SEA_LEAST && dry <= LOOKED - SEA_LEAST; a++) {
            for (int b = -SEA_LOOK; b <= SEA_LOOK; b++) {
                if (height(w, i + a, j + b) < WATER) wet++;
                else dry++;
            }
        }
        kept[at] = wet >= SEA_LEAST ? YES : NO;
        return wet >= SEA_LEAST;
    }

    /** How big the patches of shingle on a beach are, blocks, and over what of their noise there is one. */
    private static final double SHINGLE_SCALE = 48.0, SHINGLE_FROM = 0.28;
    /** From how far under the water's level to how far over it the waves throw shingle up, blocks. */
    private static final double SHINGLE_LOW = -1.6, SHINGLE_HIGH = 0.7;

    /**
     * Whether the sand of a wide beach is shingle at a column whose ground stands at {@code ground}: patches along the
     * water's edge, where the waves break, narrowing up the beach.
     */
    public static boolean shingle(int x, int z, double ground) {
        double t = ground - WATER;
        if (t < SHINGLE_LOW || t > SHINGLE_HIGH) return false;
        double n = Simplex.fbm(Relief.seed() ^ 0x54196L, x, z, SHINGLE_SCALE, 2, 0.4);
        return n > SHINGLE_FROM + 0.3 * Math.max(0.0, t) / SHINGLE_HIGH;
    }
}
