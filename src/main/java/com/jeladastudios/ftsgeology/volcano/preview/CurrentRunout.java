// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import java.util.function.DoubleBinaryOperator;

/**
 * Where a great eruption's pyroclastic current runs over the ground, worked out from the lie of the land round the vent.
 *
 * <p>Until round 389 the current of a caldera's (Yellowstone's) and a Plinian eruption covered every column inside a
 * fixed ellipse ({@link CalderaTimeline#FRONT_X} by {@link CalderaTimeline#FRONT_Z} blocks, times the eruption's space)
 * alike, a hill as a hollow. A real one is a flow of hot ash and gas heavier than the air: its dense base runs down the
 * steepest way from the vent, gathers in the valleys and carries far along them, ponds in the hollows, and thins and
 * stops on rising ground; a ridge high enough holds the dense base back, so the land behind it, turned away from the
 * vent, is sheltered, and only the dilute surge over the base tops it to scorch that land and dust it with ash. This
 * is that, on a grid of the ground's heights round the vent, in the current's own frame (its long way along the
 * caldera's, as the ellipse was).</p>
 *
 * <p>Two runs out from the vent, each the cheapest way to every cell: the <b>dense</b> base's, which may not climb more
 * than {@link #HIGH} blocks over the lowest ground it lately ran on (the ridge it cannot top), and the <b>surge</b>'s,
 * which may, at a cost. A step costs its length in the ellipse's own measure (so on flat ground the runs give the
 * ellipse back), times a factor for its grade (dearer uphill, cheaper down), for the ground's place in its
 * neighbourhood (a valley floor carries it, a ridge's back slows it), and for going on past the ellipse's rim; and a
 * climb costs its height over {@link #HEAD} besides. Then each run is scaled so that it covers as much ground as the
 * ellipse did (the dense base the bed's, out to {@link CalderaFallout#BEHIND}; the surge the scorch's, out to
 * {@link CalderaFallout#BURN}): what the hills hold back runs on further along the valleys, the whole reach about
 * today's, so the scene still reads as a super-eruption.</p>
 *
 * <p>Last, the hills the runs went round ({@link #topIslands}): one with the current on all its sides is no shelter unless it
 * is a mountain, for the surge comes over it from every side at once. Left out, a wood on a low ridge stood green, whole,
 * in the midst of the dead land.</p>
 *
 * <p>The heights are the generator's own broad ground (RawGround.coarseAt: no chunk read, the same every time it is
 * asked, so the land loaded after the eruption is bedded by the same field), worked out once per eruption off the
 * server's thread (CurrentShape). The valleys' own cut, which that broad ground leaves out, is read column by column
 * as the current sweeps them ({@link #valleyFactor}), against the real ground round the column as the land loaded
 * there has it (the broad ground itself stands some blocks off the real one, over a whole plateau alike): a column
 * sunk under the ground round it is a valley floor or a hollow, reached a little further and bedded deeper; one
 * standing over it is a ridge's back, thinner.</p>
 *
 * <p>Pure: no game classes, so the rule is tested on its own (CurrentRunoutTest).</p>
 */
public final class CurrentRunout {

    /** How far past the ellipse's half-widths the grid reaches: nothing lies past it. */
    public static final double CAP = 1.15;
    /** Blocks between heights at a caldera's full size; an eruption's own times its space (never under {@link #MIN_CELL}). */
    public static final double CELL = 64, MIN_CELL = 16;
    /**
     * The cost of a step's grade: each unit of rise over run adds {@link #UP} to its factor, each of fall takes
     * {@link #DOWN} off it, the factor kept between {@link #FLOOR} and {@link #CEIL}.
     */
    static final double UP = 6.0, DOWN = 2.0, FLOOR = 0.45, CEIL = 6.0;
    /** Blocks of climb that cost the whole of a caldera's reach (an eruption's own: times the root of its space). */
    static final double HEAD = 250.0;
    /** Blocks the dense base can climb over the lowest ground it lately ran on (times the root of the space). */
    static final double HIGH = 60.0;
    /** How fast that lowest ground is forgotten, blocks a block run: a long gentle rise is no ridge. */
    static final double RECOVER = 0.04;
    /**
     * The ground's place in its neighbourhood ({@link #NEAR} blocks round): a cell {@link #RELIEF} blocks under the mean
     * costs {@link #CHANNEL} less a step, one as far over it as much more.
     */
    static final double CHANNEL = 0.3, RELIEF = 30.0, NEAR = 200.0;
    /** Past this share of the ellipse a step costs more, {@link #OUT} times as much again for each whole one further. */
    static final double OUT_FROM = 0.95, OUT = 8.0;
    /** What the surge pays of the dense base's climbing costs: lighter, it tops what the base cannot. */
    static final double SURGE_CLIMB = 0.5;
    /** Blocks across, at its broadest, from which ground the current ran round on every side stays out of it: a mountain. */
    static final double ISLAND = 200.0;
    /**
     * How the surge climbs such a hill: its arrival rises from the ground round it no faster than this many times the
     * ellipse's own; the ground this far down its sides (blocks) is taken with it; and it is there at the latest at
     * {@link #ISLAND_LAST} of the reach, so that its back too burns within the run whatever {@link #RIDGE} adds.
     */
    static final double ISLAND_CLIMB = 3.0, ISLAND_SIDES = 48.0, ISLAND_LAST = 0.92;
    /**
     * How far the broad heights may be out in telling whether a back is left out, in reach units, and in how many steps the
     * ground is looked over again down to that; and the cells of the outer rim kept out of it.
     */
    static final double ISLAND_DOUBT = 0.045;
    private static final int ISLAND_LOOKS = 3, ISLAND_RIM = 2;
    /** A cell neither run reaches, in reach units: out past everything. */
    public static final float NEVER = 3.0f;
    /**
     * The column's own cut: {@link #VALLEY} off its place in a valley floor {@link #VALLEY_DEPTH} blocks or more under the
     * ground round it ({@link #AROUND} blocks each way), {@link #RIDGE} on for a back {@link #RIDGE_RISE} blocks or more
     * over it; and the layers of ash more the deepest hollow is bedded with ({@link #HOLLOW_LAYERS}).
     */
    public static final double VALLEY = 0.12, RIDGE = 0.08, VALLEY_DEPTH = 16.0, RIDGE_RISE = 12.0;
    public static final int AROUND = 48;
    public static final int HOLLOW_LAYERS = 6;
    /** Blocks between the points of the lattice the live current's own cut is read on ({@link #factors}). */
    public static final int LATTICE = 8;
    /**
     * How far behind the current's front line its touch on the ground follows while it runs, as a share of its reach
     * then: the cloud thins away toward that line, and only some way inside it is it a few blocks high, enough to be
     * seen coming. Eased out over the last tenth of the run, so at its full reach it burns all the ground it covers.
     */
    public static final double LAG = 0.04;

    /** The sixteen steps out of a cell: its eight neighbours and the eight a knight's move away (rounder runs). */
    private static final int[] DU = {1, -1, 0, 0, 1, 1, -1, -1, 2, 2, -2, -2, 1, -1, 1, -1};
    private static final int[] DV = {0, 0, 1, -1, 1, -1, 1, -1, 1, -1, 1, -1, 2, 2, -2, -2};

    private CurrentRunout() {}

    /** The runs worked out on a grid: where they reach, in reach units (1 the rim at full reach), and the ground. */
    public static final class Field {
        public final int nu, nv;
        public final double cell, ox, oz, turn, cos, sin;
        /** Per cell, u fastest: where the current first comes (either run), and how it leaves the ground (the bed's). */
        final float[] arrive, bed;
        /** The broad ground at each cell. */
        final float[] ground;
        /** 1 at the cells of high ground only the surge came over ({@link #topIslands}), 0 elsewhere; null where not told. */
        final float[] hills;

        Field(int nu, int nv, double cell, double ox, double oz, double turn, float[] arrive, float[] bed, float[] ground, float[] hills) {
            this.nu = nu;
            this.nv = nv;
            this.cell = cell;
            this.ox = ox;
            this.oz = oz;
            this.turn = turn;
            this.cos = Math.cos(turn);
            this.sin = Math.sin(turn);
            this.arrive = arrive;
            this.bed = bed;
            this.ground = ground;
            this.hills = hills;
        }

        /** Where the current first comes over a place, in reach units: under {@link CalderaFallout#BURN} it is reached. */
        public double arrive(double x, double z) {
            return sample(arrive, x, z, NEVER);
        }

        /**
         * How the current leaves the ground at a place, in the units of the ellipse's place it stands for: under
         * {@link CalderaFallout#BEHIND} bedded, up to {@link CalderaFallout#BURN} only scorched (and dusted).
         */
        public double bed(double x, double z) {
            return sample(bed, x, z, NEVER);
        }

        /** Whether a place is on high ground only the surge came over: scorched and dusted, never bedded. */
        public boolean hill(double x, double z) {
            return hills != null && sample(hills, x, z, 0) > 0.5;
        }

        /** A field of arrivals alone, as a client is told it (CurrentFieldPacket): no bed and no ground. */
        public static Field arrivals(int nu, int nv, double cell, double ox, double oz, double turn, float[] arrive) {
            float[] none = new float[arrive.length];
            java.util.Arrays.fill(none, Float.NaN);
            return new Field(nu, nv, cell, ox, oz, turn, arrive, arrive, none, null);
        }

        /** A cell's arrival, in reach units. */
        public float arriveAt(int i, int j) {
            return arrive[j * nu + i];
        }

        /** The steepest {@link #steep} tells, and the latest arrival it counts (a place never reached is as this). */
        private static final double STEEPEST = 6, STEEP_LEVEL = 1.5;

        /**
         * How many times faster the arrival rises over a cell than along the ellipse's short way, 1 to
         * {@link #STEEPEST}: where the ground holds the current back its front stands steep, and a place's arrival says
         * less of how far, in blocks, it lies from that front.
         *
         * @param rim the ellipse's short way at the full reach, blocks
         */
        public float steep(int i, int j, double rim) {
            double du = level(i + 1, j) - level(i - 1, j), dv = level(i, j + 1) - level(i, j - 1);
            return (float) Math.max(1, Math.min(STEEPEST, Math.hypot(du, dv) / (2 * cell) * rim));
        }

        private double level(int i, int j) {
            return i < 0 || j < 0 || i >= nu || j >= nv ? STEEP_LEVEL : Math.min(STEEP_LEVEL, arrive[j * nu + i]);
        }

        /**
         * How fast the arrival can change from each cell on the way to any other, at the most, in the measure of
         * {@link #steep}: the greatest difference to a cell over how far off that cell lies. An arrival {@code d} blocks
         * away is never further from this cell's than {@code d / rim} times it. What the cloud's march strides by: the
         * slope at the cell alone says nothing of the front behind the next ridge. Found from the least and the most in
         * squares round each cell, each twice as wide as the last, so a little high, never low.
         */
        public float[] reachSlopes(double rim) {
            int n = nu * nv;
            float[] here = new float[n], least = new float[n], most = new float[n], out = new float[n];
            for (int k = 0; k < n; k++) here[k] = (float) Math.min(STEEP_LEVEL, arrive[k]);
            System.arraycopy(here, 0, least, 0, n);
            System.arraycopy(here, 0, most, 0, n);
            // Squares of 1, 3, 7, 15 ... cells round each: from one to the next by its values a step of r off, all round.
            int inner = 0;
            for (int r = 1; inner < Math.max(nu, nv); r *= 2) {
                float[] l = new float[n], m = new float[n];
                for (int j = 0; j < nv; j++) {
                    for (int i = 0; i < nu; i++) {
                        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
                        for (int dj = -r; dj <= r; dj += r) {
                            int jj = Math.max(0, Math.min(nv - 1, j + dj));
                            for (int di = -r; di <= r; di += r) {
                                int k = jj * nu + Math.max(0, Math.min(nu - 1, i + di));
                                lo = Math.min(lo, least[k]);
                                hi = Math.max(hi, most[k]);
                            }
                        }
                        int k = j * nu + i;
                        l[k] = lo;
                        m[k] = hi;
                        float far = Math.max(here[k] - lo, hi - here[k]);
                        out[k] = Math.max(out[k], (float) (far * rim / ((inner + 1) * cell)));
                    }
                }
                least = l;
                most = m;
                inner += r;
            }
            return out;
        }

        /** How far out a cell of each arrival lies at most, blocks, {@link #OUTS} of them up to {@link #OUT_MOST}. */
        private float[] outs;
        private static final int OUTS = 256;
        private static final double OUT_MOST = 1.3;

        /** How far from the vent the ground reached at {@code level} (reach units) lies at most, blocks, a cell over. */
        public double out(double level) {
            float[] o = outs;
            if (o == null) {
                o = new float[OUTS + 1];
                for (int j = 0; j < nv; j++) {
                    for (int i = 0; i < nu; i++) {
                        int k = (int) Math.ceil(arrive[j * nu + i] / OUT_MOST * OUTS);
                        if (k > OUTS) continue;
                        double du = (i - (nu - 1) / 2.0) * cell, dv = (j - (nv - 1) / 2.0) * cell;
                        o[k] = Math.max(o[k], (float) Math.hypot(du, dv));
                    }
                }
                for (int k = 1; k <= OUTS; k++) o[k] = Math.max(o[k], o[k - 1]);
                outs = o;
            }
            int k = (int) Math.ceil(Math.max(0, Math.min(1, level / OUT_MOST)) * OUTS);
            return o[k] + 1.5 * cell;
        }

        /** The broad ground at a place, blocks (NaN off the grid). */
        public double ground(double x, double z) {
            return sample(ground, x, z, Float.NaN);
        }

        /**
         * The least {@link #arrive} anywhere in a box of blocks (a chunk): the least of the heights at the corners of
         * every cell it touches, which bound what lies between them.
         */
        public double lowest(double minX, double minZ, double maxX, double maxZ) {
            double uMin = Double.MAX_VALUE, uMax = -Double.MAX_VALUE, vMin = Double.MAX_VALUE, vMax = -Double.MAX_VALUE;
            for (int k = 0; k < 4; k++) {
                double x = (k & 1) == 0 ? minX : maxX, z = (k & 2) == 0 ? minZ : maxZ;
                double u = u(x, z), v = v(x, z);
                uMin = Math.min(uMin, u);
                uMax = Math.max(uMax, u);
                vMin = Math.min(vMin, v);
                vMax = Math.max(vMax, v);
            }
            int i0 = Math.max(0, (int) Math.floor(uMin)), i1 = Math.min(nu - 1, (int) Math.ceil(uMax));
            int j0 = Math.max(0, (int) Math.floor(vMin)), j1 = Math.min(nv - 1, (int) Math.ceil(vMax));
            double best = NEVER;
            for (int j = j0; j <= j1; j++) {
                for (int i = i0; i <= i1; i++) best = Math.min(best, arrive[j * nu + i]);
            }
            return best;
        }

        /** A place's u on the grid, in cells (0 the first). */
        double u(double x, double z) {
            double dx = x - ox, dz = z - oz;
            return (dx * cos - dz * sin) / cell + (nu - 1) / 2.0;
        }

        double v(double x, double z) {
            double dx = x - ox, dz = z - oz;
            return (dx * sin + dz * cos) / cell + (nv - 1) / 2.0;
        }

        private double sample(float[] a, double x, double z, float off) {
            double u = u(x, z), v = v(x, z);
            if (u < 0 || v < 0 || u > nu - 1 || v > nv - 1) return off;
            int i = Math.min(nu - 2, (int) u), j = Math.min(nv - 2, (int) v);
            double fu = u - i, fv = v - j;
            int k = j * nu + i;
            return (a[k] * (1 - fu) + a[k + 1] * fu) * (1 - fv) + (a[k + nu] * (1 - fu) + a[k + nu + 1] * fu) * fv;
        }
    }

    /** The grid's cell size for an eruption of this space, blocks. */
    public static double cellFor(double space) {
        return Math.max(MIN_CELL, CELL * space);
    }

    /** Cells along each side of the grid for an eruption of this space: u (the long way) then v, both odd. */
    public static int[] sizeFor(double space) {
        double cell = cellFor(space);
        int hu = (int) Math.ceil(CalderaTimeline.FRONT_X * space * CAP / cell);
        int hv = (int) Math.ceil(CalderaTimeline.FRONT_Z * space * CAP / cell);
        return new int[] {2 * hu + 1, 2 * hv + 1};
    }

    /** The block x and z of a grid cell's middle. */
    public static double[] place(double ox, double oz, double turn, double cell, int nu, int nv, int i, int j) {
        double u = (i - (nu - 1) / 2.0) * cell, v = (j - (nv - 1) / 2.0) * cell;
        double c = Math.cos(turn), s = Math.sin(turn);
        // The inverse of Field.u/v: u = dx c - dz s, v = dx s + dz c.
        return new double[] {ox + u * c + v * s, oz - u * s + v * c};
    }

    /**
     * The field of an eruption at {@code ox, oz} turned by {@code turn} radians, of space {@code space}, over the ground
     * {@code height} gives (blocks, at a block's x and z; never under {@code sea}, where the current runs over the water).
     */
    public static Field build(double ox, double oz, double turn, double space, double sea, DoubleBinaryOperator height) {
        double cell = cellFor(space);
        int[] size = sizeFor(space);
        int nu = size[0], nv = size[1];
        double[] h = new double[nu * nv];
        for (int j = 0; j < nv; j++) {
            for (int i = 0; i < nu; i++) {
                double[] p = place(ox, oz, turn, cell, nu, nv, i, j);
                double g = height.applyAsDouble(p[0], p[1]);
                h[j * nu + i] = Double.isNaN(g) ? sea : Math.max(sea, g);
            }
        }
        float[][] run = run(h, nu, nv, cell, CalderaTimeline.FRONT_X * space, CalderaTimeline.FRONT_Z * space, space);
        float[] ground = new float[h.length];
        for (int k = 0; k < h.length; k++) ground[k] = (float) h[k];
        return new Field(nu, nv, cell, ox, oz, turn, run[0], run[1], ground, run[2]);
    }

    /**
     * The two runs over a grid of heights {@code h} ({@code nu} by {@code nv} cells {@code cell} blocks apart, u
     * fastest, the vent at the middle cell), for an ellipse of half-widths {@code ax} along u and {@code az} along v:
     * where the current first comes, and how it leaves the ground (see {@link Field}), per cell, in reach units; and the
     * hills only the surge came over.
     */
    static float[][] run(double[] h, int nu, int nv, double cell, double ax, double az, double space) {
        double root = Math.sqrt(Math.max(0.05, space));
        double head = HEAD * root, high = HIGH * root;
        int near = (int) Math.max(1, Math.min(4, Math.round(NEAR / cell)));
        double[] mean = boxMean(h, nu, nv, near);
        double[] dense = cheapest(h, mean, nu, nv, cell, ax, az, head, high, 1.0);
        double[] surge = cheapest(h, mean, nu, nv, cell, ax, az, head, Double.POSITIVE_INFINITY, SURGE_CLIMB);
        // Scaled to cover the ground the ellipse covered: the dense base its bed, the surge its scorch.
        double[] ellipse = new double[h.length];
        for (int j = 0; j < nv; j++) {
            for (int i = 0; i < nu; i++) ellipse[j * nu + i] = ellipse(i, j, nu, nv, cell, ax, az);
        }
        scale(dense, ellipse, CalderaFallout.BEHIND);
        scale(surge, ellipse, CalderaFallout.BURN);
        float[] arrive = new float[h.length], bed = new float[h.length];
        double behind = CalderaFallout.BEHIND, burn = CalderaFallout.BURN;
        for (int k = 0; k < h.length; k++) {
            double d = dense[k], s = surge[k];
            arrive[k] = (float) Math.min(NEVER, Math.min(d, s));
            // Where the dense base does not come first, the surge only scorches and dusts: its place moved out into
            // the band between the bed's end and the scorch's.
            bed[k] = (float) Math.min(NEVER, Math.min(d, Math.max(s, behind + (burn - behind) * s)));
        }
        return new float[][] {arrive, bed, topIslands(h, arrive, bed, nu, nv, cell, ax, az, space)};
    }

    /**
     * Lets the surge over the high ground it ran round on every side, unless that is {@link #ISLAND} blocks across or
     * more. Such ground is only scorched and dusted, as all the surge reaches alone: its place on the bed is put where a
     * back's own cut and the rim's tongues ({@link CalderaFallout#rim}) still leave it burnt.
     *
     * <p>Which ground is left out is told by its place with its own cut, as the broad heights have it: most of the hills
     * that stood green lay just inside the scorch's end and were put past it by {@link #RIDGE} alone. Those heights know
     * the real ground only roughly, so it is looked at with the scorch's end a little further in too
     * ({@link #ISLAND_DOUBT}). What is joined to the land outside is left as it is, and so is a mountain with all its spurs.</p>
     */
    static float[] topIslands(double[] h, float[] arrive, float[] bed, int nu, int nv, double cell, double ax, double az, double space) {
        double last = lastBed(space);
        double[] round = boxMean(h, nu, nv, (int) Math.max(1, Math.round(AROUND / cell)));
        float[] place = new float[h.length], hills = new float[h.length];
        for (int k = 0; k < h.length; k++) place[k] = (float) (bed[k] * valleyFactor(h[k], round[k]));
        int sides = (int) Math.max(1, Math.round(ISLAND_SIDES / cell)), n = nu * nv;
        int[] queue = new int[n];
        boolean[] rim = outerRim(place, nu, nv, queue);
        for (int look = 0; look <= ISLAND_LOOKS; look++) {
            double level = CalderaFallout.BURN - look * ISLAND_DOUBT / ISLAND_LOOKS;
            boolean[] seen = new boolean[n];
            for (int k = 0; k < n; k++) {
                if (seen[k] || rim[k] || !(place[k] > level)) continue;
                // One piece of ground left out.
                int size = 0;
                boolean[] piece = new boolean[n];
                queue[size++] = k;
                seen[k] = piece[k] = true;
                for (int q = 0; q < size; q++) {
                    for (int s = 0; s < 8; s++) {
                        int b = queue[q] + DV[s] * nu + DU[s];
                        if (seen[b] || rim[b] || !(place[b] > level)) continue;
                        seen[b] = piece[b] = true;
                        queue[size++] = b;
                    }
                }
                if (across(piece, queue, size, nu, cell) < ISLAND) top(arrive, bed, place, hills, piece, queue, size, nu, nv, cell, ax, az, sides, last, rim);
            }
        }
        return hills;
    }

    /**
     * The cells the current leaves out that are joined to the land outside, and {@link #ISLAND_RIM} cells on into the
     * burnt land: its outer rim, which stays as ragged as it ran. A hill hanging on it by a narrow neck is not of it.
     */
    private static boolean[] outerRim(float[] place, int nu, int nv, int[] queue) {
        int size = 0;
        boolean[] out = new boolean[place.length];
        for (int k = 0; k < place.length; k++) {
            int i = k % nu, j = k / nu;
            if (i != 0 && j != 0 && i != nu - 1 && j != nv - 1) continue;
            out[k] = true;
            queue[size++] = k;
        }
        for (int q = 0; q < size; q++) {
            int i = queue[q] % nu, j = queue[q] / nu;
            for (int s = 0; s < 8; s++) {
                int bi = i + DU[s], bj = j + DV[s], b = bj * nu + bi;
                if (bi < 0 || bj < 0 || bi >= nu || bj >= nv || out[b] || !open(place, nu, nv, bi, bj)) continue;
                out[b] = true;
                queue[size++] = b;
            }
        }
        boolean[] rim = out.clone();
        for (int q = 0; q < size; q++) {
            int i = queue[q] % nu, j = queue[q] / nu;
            for (int bj = Math.max(0, j - ISLAND_RIM); bj <= Math.min(nv - 1, j + ISLAND_RIM); bj++) {
                for (int bi = Math.max(0, i - ISLAND_RIM); bi <= Math.min(nu - 1, i + ISLAND_RIM); bi++) rim[bj * nu + bi] = true;
            }
        }
        return rim;
    }

    /** Whether a cell and those beside it are all left out: by less than three cells in a row no hill is joined to the outside. */
    private static boolean open(float[] place, int nu, int nv, int i, int j) {
        for (int s = -1; s < 4; s++) {
            int bi = s < 0 ? i : i + DU[s], bj = s < 0 ? j : j + DV[s];
            if (bi < 0 || bj < 0 || bi >= nu || bj >= nv) continue;
            if (!(place[bj * nu + bi] > CalderaFallout.BURN)) return false;
        }
        return true;
    }

    /**
     * The furthest place on the bed that is burnt on a back too, wherever the rim's tongues run. A hill's own columns are
     * held in the scorched band besides ({@link CurrentShape#bed}), so that its trees stand.
     */
    static double lastBed(double space) {
        double tongues = (CalderaFallout.RIM_LOBES + CalderaFallout.RIM_FINE + CalderaFallout.RIM_SPECK)
                / (CalderaTimeline.FRONT_Z * Math.max(0.05, space));
        return (CalderaFallout.BURN - tongues) / (1 + RIDGE);
    }

    /** How broad a piece of ground is where it is broadest: across the largest circle that lies in it, blocks. */
    private static double across(boolean[] piece, int[] cells, int size, int nu, double cell) {
        double most = 0;
        for (int q = 0; q < size; q++) {
            int c = cells[q];
            // The nearest cell outside it, looked for in rings: none is wanted past the breadth asked for.
            int far = (int) Math.ceil((ISLAND + cell) / 2 / cell) + 1;
            double near = far;
            for (int r = 1; r < near; r++) {
                for (int dj = -r; dj <= r; dj++) {
                    for (int di = -r; di <= r; di += Math.abs(dj) == r ? 1 : 2 * r) {
                        int b = c + dj * nu + di, i = c % nu + di;
                        if (i < 0 || i >= nu || b < 0 || b >= piece.length || !piece[b]) near = Math.min(near, Math.hypot(di, dj));
                    }
                }
            }
            most = Math.max(most, near);
        }
        return (2 * most - 1) * cell;
    }

    /** The surge over one piece of ground and down its sides, from the ground round them. */
    private static void top(float[] arrive, float[] bed, float[] place, float[] hills, boolean[] piece, int[] cells, int size, int nu, int nv, double cell,
                            double ax, double az, int sides, double last, boolean[] rim) {
        java.util.BitSet hill = new java.util.BitSet(arrive.length);
        for (int q = 0; q < size; q++) {
            int i = cells[q] % nu, j = cells[q] / nu;
            for (int bj = Math.max(1 + sides, j - sides); bj <= Math.min(nv - 2 - sides, j + sides); bj++) {
                for (int bi = Math.max(1 + sides, i - sides); bi <= Math.min(nu - 2 - sides, i + sides); bi++) {
                    int b = bj * nu + bi;
                    if (piece[b] || bed[b] <= CalderaFallout.BURN && !rim[b]) hill.set(b);
                }
            }
        }
        double[] at = new double[arrive.length];
        java.util.Arrays.fill(at, Double.POSITIVE_INFINITY);
        Heap heap = new Heap(4 * hill.cardinality() + 16);
        // From every cell round it that the current comes to of itself.
        for (int c = hill.nextSetBit(0); c >= 0; c = hill.nextSetBit(c + 1)) {
            if (!piece[c]) at[c] = arrive[c];
            for (int s = 0; s < 8; s++) {
                int b = c + DV[s] * nu + DU[s];
                if (!hill.get(b) && arrive[b] <= CalderaFallout.BURN) at[c] = Math.min(at[c], arrive[b] + rise(s, cell, ax, az));
            }
            if (at[c] < Double.POSITIVE_INFINITY) heap.push(at[c], c);
        }
        while (heap.size > 0) {
            double v = heap.topKey();
            int c = heap.pop();
            if (v > at[c]) continue;
            for (int s = 0; s < 8; s++) {
                int b = c + DV[s] * nu + DU[s];
                if (b < 0 || b >= at.length || !hill.get(b)) continue;
                double next = v + rise(s, cell, ax, az);
                if (next < at[b]) {
                    at[b] = next;
                    heap.push(next, b);
                }
            }
        }
        for (int c = hill.nextSetBit(0); c >= 0; c = hill.nextSetBit(c + 1)) {
            arrive[c] = (float) Math.min(arrive[c], Math.min(ISLAND_LAST, at[c]));
            if (bed[c] > last) {
                bed[c] = (float) last;
                hills[c] = 1;
            }
            place[c] = Math.min(place[c], bed[c]);
        }
    }

    private static double rise(int step, double cell, double ax, double az) {
        return ISLAND_CLIMB * Math.hypot(DU[step] * cell / ax, DV[step] * cell / az);
    }

    /** The ellipse's own place of a cell (the round-229 current at full reach). */
    static double ellipse(int i, int j, int nu, int nv, double cell, double ax, double az) {
        double u = (i - (nu - 1) / 2.0) * cell, v = (j - (nv - 1) / 2.0) * cell;
        return Math.sqrt(u * u / (ax * ax) + v * v / (az * az));
    }

    /**
     * Scales a run so that as many cells lie at or under {@code edge} as the ellipse has there; with fewer reached at
     * all, so that the furthest reached lies at it.
     */
    static void scale(double[] run, double[] ellipse, double edge) {
        int want = 0;
        for (double e : ellipse) if (e <= edge) want++;
        double[] sorted = run.clone();
        java.util.Arrays.sort(sorted);
        int reached = 0;
        while (reached < sorted.length && sorted[reached] < Double.POSITIVE_INFINITY) reached++;
        if (reached == 0) return;
        double at = sorted[Math.max(0, Math.min(want, reached) - 1)];
        if (!(at > 0)) return;
        double k = edge / at;
        for (int n = 0; n < run.length; n++) run[n] *= k;
    }

    /** The mean height of the box of cells {@code r} round each, by a table of sums. */
    static double[] boxMean(double[] h, int nu, int nv, int r) {
        double[] sum = new double[(nu + 1) * (nv + 1)];
        for (int j = 0; j < nv; j++) {
            for (int i = 0; i < nu; i++) {
                sum[(j + 1) * (nu + 1) + i + 1] = h[j * nu + i] + sum[j * (nu + 1) + i + 1]
                        + sum[(j + 1) * (nu + 1) + i] - sum[j * (nu + 1) + i];
            }
        }
        double[] out = new double[h.length];
        for (int j = 0; j < nv; j++) {
            for (int i = 0; i < nu; i++) {
                int i0 = Math.max(0, i - r), i1 = Math.min(nu, i + r + 1), j0 = Math.max(0, j - r), j1 = Math.min(nv, j + r + 1);
                double s = sum[j1 * (nu + 1) + i1] - sum[j0 * (nu + 1) + i1] - sum[j1 * (nu + 1) + i0] + sum[j0 * (nu + 1) + i0];
                out[j * nu + i] = s / ((i1 - i0) * (j1 - j0));
            }
        }
        return out;
    }

    /**
     * The cheapest way from the vent to every cell (Dijkstra's), each cell keeping the lowest ground its way lately ran
     * on, a step refused that climbs more than {@code high} over it; {@code climb} the share of the climbing costs paid.
     * Unreached cells are infinite.
     */
    static double[] cheapest(double[] h, double[] mean, int nu, int nv, double cell, double ax, double az, double head,
                             double high, double climb) {
        int n = h.length, vent = (nv / 2) * nu + nu / 2;
        double[] cost = new double[n], low = new double[n];
        java.util.Arrays.fill(cost, Double.POSITIVE_INFINITY);
        boolean[] done = new boolean[n];
        Heap heap = new Heap(n * 4);
        cost[vent] = 0;
        low[vent] = h[vent];
        heap.push(0, vent);
        double up = UP * climb;
        while (heap.size > 0) {
            double c = heap.topKey();
            int a = heap.pop();
            if (done[a] || c > cost[a]) continue;
            done[a] = true;
            int ai = a % nu, aj = a / nu;
            for (int s = 0; s < DU.length; s++) {
                int bi = ai + DU[s], bj = aj + DV[s];
                if (bi < 0 || bj < 0 || bi >= nu || bj >= nv) continue;
                int b = bj * nu + bi;
                if (done[b]) continue;
                double run = cell * Math.hypot(DU[s], DV[s]);
                // A knight's move passes between the two cells beside it: over the lower of them, at least.
                double over = h[b];
                if (Math.abs(DU[s]) + Math.abs(DV[s]) == 3) {
                    int m1 = (aj + Integer.signum(DV[s]) * (Math.abs(DV[s]) == 2 ? 1 : 0)) * nu
                            + ai + Integer.signum(DU[s]) * (Math.abs(DU[s]) == 2 ? 1 : 0);
                    int m2 = (aj + Integer.signum(DV[s])) * nu + ai + Integer.signum(DU[s]);
                    over = Math.max(over, Math.min(h[m1], h[m2]));
                }
                double lowB = Math.min(h[b], low[a] + RECOVER * run);
                if (over - lowB > high) continue;
                double rise = over - h[a], grade = (h[b] - h[a]) / run;
                double f = 1 + up * Math.max(0, Math.max(grade, rise / run)) - DOWN * Math.max(0, -grade);
                f = Math.max(FLOOR, Math.min(CEIL, f));
                double place = Math.max(-1, Math.min(1, (h[b] - mean[b]) / RELIEF));
                double ch = 1 + CHANNEL * place;
                double e = ellipse(bi, bj, nu, nv, cell, ax, az);
                double out = 1 + OUT * Math.max(0, e - OUT_FROM);
                double step = Math.hypot(DU[s] * cell / ax, DV[s] * cell / az);
                double next = c + step * f * ch * out + climb * Math.max(0, rise) / head;
                if (next < cost[b]) {
                    cost[b] = next;
                    low[b] = lowB;
                    heap.push(next, b);
                }
            }
        }
        return cost;
    }

    /**
     * The column's own factor on its place in the current: under 1 in a valley floor sunk under the ground round it,
     * over 1 on a ridge's back standing over it; 1 where either is not known.
     *
     * @param real  the column's own ground, blocks
     * @param broad the mean ground round it ({@link #AROUND} blocks each way), blocks
     */
    public static double valleyFactor(double real, double broad) {
        if (Double.isNaN(real) || Double.isNaN(broad)) return 1;
        double d = real - broad;
        return 1 - VALLEY * hollow(real, broad) + RIDGE * Math.max(0, Math.min(1, d / RIDGE_RISE));
    }

    /**
     * The live current's own cut, on a lattice {@link #LATTICE} blocks apart over the loaded land: at each point
     * {@link #valleyFactor} of the ground within a step of it against the ground {@link #AROUND} blocks round, points
     * not known (NaN) left out of both. The server times what the current burns by it and the clients draw the cloud by
     * it, each from its own chunks' heights, so the wall and its fire run down a valley together. Column by column (the
     * bed's rule) a single block's step would move the time by seconds, and the fire would come in specks.
     *
     * @param h    the ground's heights, {@code side} by {@code side}, x by x
     * @return the factor at each point, 1 where no ground near it is known
     */
    public static float[] factors(double[] h, int side) {
        int n = side + 1;
        double[] sum = new double[n * n];
        int[] cnt = new int[n * n];
        for (int i = 0; i < side; i++) {
            for (int j = 0; j < side; j++) {
                double v = h[i * side + j];
                boolean known = !Double.isNaN(v);
                int k = (i + 1) * n + j + 1;
                sum[k] = (known ? v : 0) + sum[k - n] + sum[k - 1] - sum[k - n - 1];
                cnt[k] = (known ? 1 : 0) + cnt[k - n] + cnt[k - 1] - cnt[k - n - 1];
            }
        }
        float[] out = new float[side * side];
        for (int i = 0; i < side; i++) {
            for (int j = 0; j < side; j++) {
                out[i * side + j] = (float) valleyFactor(mean(sum, cnt, side, i, j, 1),
                        mean(sum, cnt, side, i, j, AROUND / LATTICE));
            }
        }
        return out;
    }

    /** The mean of the lattice's known points within {@code r} steps of one, NaN with none. */
    private static double mean(double[] sum, int[] cnt, int side, int i, int j, int r) {
        int n = side + 1;
        int i0 = Math.max(0, i - r), i1 = Math.min(side, i + r + 1), j0 = Math.max(0, j - r), j1 = Math.min(side, j + r + 1);
        int c = cnt[i1 * n + j1] - cnt[i0 * n + j1] - cnt[i1 * n + j0] + cnt[i0 * n + j0];
        return c == 0 ? Double.NaN : (sum[i1 * n + j1] - sum[i0 * n + j1] - sum[i1 * n + j0] + sum[i0 * n + j0]) / c;
    }

    /** A lattice's value at a place on it (in steps from its first point), blended between its points. */
    public static double between(float[] a, int side, double gx, double gz) {
        int i = Math.max(0, Math.min(side - 2, (int) gx)), j = Math.max(0, Math.min(side - 2, (int) gz));
        double fx = gx - i, fz = gz - j;
        int k = i * side + j;
        return (a[k] * (1 - fx) + a[k + side] * fx) * (1 - fz) + (a[k + 1] * (1 - fx) + a[k + side + 1] * fx) * fz;
    }

    /** How far behind its front line the current's touch follows at a front of {@code grown} of its full reach ({@link #LAG}). */
    public static double lag(double grown) {
        double t = Math.max(0, Math.min(1, (grown - 0.9) / 0.1));
        return LAG * (1 - t * t * (3 - 2 * t));
    }

    /** How deep in a hollow the column lies, 0 (level with the ground round it or over it) to 1 ({@link #VALLEY_DEPTH} under). */
    public static double hollow(double real, double broad) {
        if (Double.isNaN(real) || Double.isNaN(broad)) return 0;
        return Math.max(0, Math.min(1, (broad - real) / VALLEY_DEPTH));
    }

    /** A plain binary heap of cells by cost, stale entries left in it and skipped. */
    private static final class Heap {
        double[] key;
        int[] val;
        int size;

        Heap(int cap) {
            key = new double[cap];
            val = new int[cap];
        }

        void push(double k, int v) {
            if (size == key.length) {
                key = java.util.Arrays.copyOf(key, size * 2);
                val = java.util.Arrays.copyOf(val, size * 2);
            }
            int i = size++;
            while (i > 0) {
                int p = (i - 1) / 2;
                if (key[p] <= k) break;
                key[i] = key[p];
                val[i] = val[p];
                i = p;
            }
            key[i] = k;
            val[i] = v;
        }

        double topKey() {
            return key[0];
        }

        int pop() {
            int out = val[0];
            double k = key[--size];
            int v = val[size];
            int i = 0;
            while (true) {
                int c = 2 * i + 1;
                if (c >= size) break;
                if (c + 1 < size && key[c + 1] < key[c]) c++;
                if (key[c] >= k) break;
                key[i] = key[c];
                val[i] = val[c];
                i = c;
            }
            key[i] = k;
            val[i] = v;
            return out;
        }
    }
}
