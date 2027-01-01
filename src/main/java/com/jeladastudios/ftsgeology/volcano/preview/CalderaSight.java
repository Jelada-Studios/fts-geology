// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

/**
 * Whether the ground stands between the viewer and a point of the caldera preview: the arithmetic of the clients' test
 * that hides a bomb's smoke behind a hill, kept apart from the game so it can be checked on its own.
 *
 * <p>The line from the eye to the point is read at some places, one every hundred blocks or so and
 * {@link #SAMPLES} at most, closer together near the eye (where a nearby rise hides the most sky) and spread out
 * farther on, and at each the ground there is set against the line's
 * height. Where the line passes well clear of every one, the point is in sight; where it runs into the ground at any,
 * it is hidden; in between, partly, so a trail sinking behind a ridge fades out rather than winking off. How clear is
 * "well clear" grows with the distance, since the ground far off is known only coarsely ({@link Grid}).</p>
 */
public final class CalderaSight {

    /** Places read along a line, at most. */
    public static final int SAMPLES = 28;
    /** Where along a line its places are read, for each count of them: s^1.6 of the way, s evenly spread. */
    private static final double[][] PLACES = new double[SAMPLES + 1][];

    static {
        for (int n = 1; n <= SAMPLES; n++) {
            PLACES[n] = new double[n];
            for (int k = 0; k < n; k++) PLACES[n][k] = Math.pow((k + 0.5) / n, 1.6);
        }
    }

    private CalderaSight() {}

    /** Places read along a line through the cloud ({@link #throughCloud}). */
    private static final int CLOUD_SAMPLES = 32;
    /**
     * How far the column's lobes stand out past its smooth shape, as a share of its radius there and at most, units:
     * the cloud is drawn out to them, and a bomb just behind them showed through where only the smooth shape was read.
     */
    private static final double LOBE_SHARE = 0.4, LOBE_MOST = 0.08;

    /**
     * How much of a point the eruption's own cloud leaves in sight, 0 to 1: its main column and its umbrella, the shapes
     * the cloud shader draws (caldera_cloud.fsh, columnShape and umbrellaShape, without their lobes), which are opaque
     * where they are thick. A bomb behind the column or over the umbrella is hidden, wholly: the ash is opaque, and
     * a glowing head left a twentieth in sight still showed on black ash. One in front of it, or that has just left it
     * on the near side, is not. The line is read from the eye to a little short of the point, so a bomb in
     * the column's skin is still seen leaving it. Positions are blocks from the main vent, at its height.
     *
     * @param top the column's top, blocks (0 before it rises)
     * @param linger how much of the column is left as it wanes, 0 to 1
     * @param umbrella the umbrella's radius, blocks (0 before it spreads)
     * @param driftX the wind's carry of the high cloud, blocks
     * @param opacity the whole cloud's opacity, 0 to 1
     */
    public static float throughCloud(double ex, double ey, double ez, double px, double py, double pz,
                                     double top, double linger, double umbrella, double driftX, double driftZ,
                                     double opacity) {
        return throughCloud(ex, ey, ez, px, py, pz, top, linger, umbrella, driftX, driftZ, opacity, null);
    }

    /**
     * The ground current's cloud as {@link #throughCloud} reads it: the dark billows rolling out over the land, an
     * ellipse {@code frontX} by {@code frontZ} blocks across lying along the caldera ({@code turnCos}, {@code turnSin}),
     * and {@code ground} under it, blocks over the vent's height at blocks from the vent. {@code place} is where a
     * point lies in it where it runs over the land (CurrentRunout), null for the ellipse.
     */
    public record Current(double frontX, double frontZ, double left, double turnCos, double turnSin, Ground ground,
                          double lowBlocks, boolean caldera, Place place) {
        /** One that keeps to its ellipse. */
        public Current(double frontX, double frontZ, double left, double turnCos, double turnSin, Ground ground,
                       double lowBlocks, boolean caldera) {
            this(frontX, frontZ, left, turnCos, turnSin, ground, lowBlocks, caldera, null);
        }

        /** A caldera's: its ground at least 200 blocks under the vent, unknown ground at the vent's height. */
        public Current(double frontX, double frontZ, double left, double turnCos, double turnSin, Ground ground) {
            this(frontX, frontZ, left, turnCos, turnSin, ground, -200, true);
        }
    }

    /**
     * The main column's own look, units (EruptionProfile): its radius at the vent, its jet's top (0 none), and how far
     * under the origin its vent stands now; and as the cloud draws its start (EruptionProfile.columnGrow, the shader's
     * ColumnGrow), the share of its width it has grown to and whether its head is drawn yet (1, or 0 before the main
     * blast).
     */
    public record Column(double base, double jet, double drop, double grow, double head) {
        /** The caldera's: a column BASE wide at the origin, no jet. */
        public static final Column CALDERA = new Column(0.30, 0, 0);

        /** One grown to its full width, its head drawn. */
        public Column(double base, double jet, double drop) {
            this(base, jet, drop, 1, 1);
        }
    }

    /**
     * As {@link #throughCloud(double, double, double, double, double, double, double, double, double, double, double,
     * double)}, the ground current's cloud too ({@code current}, none if null): a bomb seen from inside the current, or
     * through it, is hidden in its ash as the cloud is drawn over it.
     */
    public static float throughCloud(double ex, double ey, double ez, double px, double py, double pz,
                                     double top, double linger, double umbrella, double driftX, double driftZ,
                                     double opacity, Current current) {
        return throughCloud(ex, ey, ez, px, py, pz, top, linger, umbrella, driftX, driftZ, opacity, current, 1_000);
    }

    /**
     * The same for a cloud whose shapes are drawn {@code unit} blocks to the shader's unit (EruptionProfile.unitBlocks:
     * a smaller eruption's are the caldera's shrunk).
     */
    public static float throughCloud(double ex, double ey, double ez, double px, double py, double pz,
                                     double top, double linger, double umbrella, double driftX, double driftZ,
                                     double opacity, Current current, double unit) {
        return throughCloud(ex, ey, ez, px, py, pz, top, linger, umbrella, driftX, driftZ, opacity, current, unit,
                Column.CALDERA);
    }

    /** The same with the column's own look ({@code shape}). */
    public static float throughCloud(double ex, double ey, double ez, double px, double py, double pz,
                                     double top, double linger, double umbrella, double driftX, double driftZ,
                                     double opacity, Current current, double unit, Column shape) {
        if (opacity <= 0) return 1;
        double covered = 0;
        for (int k = 0; k < CLOUD_SAMPLES; k++) {
            double f = (k + 0.5) / CLOUD_SAMPLES * 0.95;
            double x = (ex + (px - ex) * f) / unit, y = (ey + (py - ey) * f) / unit, z = (ez + (pz - ez) * f) / unit;
            double inside = Math.max(column(x, y, z, top / unit, linger, driftX / unit, driftZ / unit, shape,
                            umbrella / unit),
                    umbrella(x, y, z, umbrella / unit, driftX / unit, driftZ / unit));
            if (current != null) inside = Math.max(inside, surge(x, y, z, current, unit));
            // A soft edge some 40 blocks deep, so a trail slipping behind the column fades rather than winks out.
            covered = Math.max(covered, Math.min(1, Math.max(0, inside / 0.04)));
            if (covered >= 1) break;
        }
        return (float) (1 - covered * Math.min(1, opacity));
    }

    /** Places read along the stretch of a line that may lie in the cloud ({@link #behindCloud}): so far apart, and at most. */
    private static final double BEHIND_STEP = 20;
    private static final int BEHIND_MOST = 24;

    /**
     * How far a point lies behind the eruption's own cloud or in it, 0 to 1, for a drawing that has the cloud's own
     * picture to go by: what this gives is only whether ash that is drawn at the point's place on the screen stands
     * before it, and how much of it that ash hides is read from the picture, pixel by pixel. So the shapes may be
     * taken at their fullest, lobes, tallest billows and all, and still hide nothing where no ash is drawn: by
     * {@link #throughCloud} alone the low billows round the vent hid the first two hundred blocks of every bomb's way,
     * and the trails began in the air. A point in front of the cloud is 0, and is drawn over it.
     *
     * <p>Only the stretch of the line within the cloud's reach of the vent is read, a place every twenty blocks of it;
     * a line that passes the cloud by, or ends before it, costs nothing. Arguments as {@link #throughCloud}'s.</p>
     */
    public static float behindCloud(double ex, double ey, double ez, double px, double py, double pz, double top,
                                    double linger, double umbrella, double driftX, double driftZ, double opacity,
                                    Current current, double unit, Column shape) {
        if (opacity <= 0) return 0;
        double drift = Math.hypot(driftX, driftZ), topU = top / unit;
        double wide = shape.base() * 1.6 + 0.15 * Math.max(topU + shape.drop() - shape.jet(), 0);
        double reach = (wide * 1.5 * shape.grow() + LOBE_MOST) * unit + drift * 0.5 * Math.min(1, topU * topU / 16);
        if (umbrella > 0.02 * unit) reach = Math.max(reach, umbrella * 1.9 + drift * 0.55);
        if (current != null) reach = Math.max(reach, 2 * Math.max(current.frontX(), current.frontZ()));
        double dx = px - ex, dy = py - ey, dz = pz - ez, flat = dx * dx + dz * dz;
        double from = 0, to = 1;
        if (flat < 1) {
            if (ex * ex + ez * ez > reach * reach) return 0;
        } else {
            // Where the line, seen from above, enters and leaves the circle of the cloud's reach round the vent.
            double mid = -(ex * dx + ez * dz) / flat;
            double cx = ex + dx * mid, cz = ez + dz * mid, inside = (reach * reach - cx * cx - cz * cz) / flat;
            if (inside <= 0) return 0;
            double half = Math.sqrt(inside);
            from = Math.max(0, mid - half);
            to = Math.min(1, mid + half);
        }
        double run = (to - from) * Math.sqrt(flat + dy * dy);
        if (to <= from || run < 1) return 0;
        int n = Math.max(3, Math.min(BEHIND_MOST, (int) Math.ceil(run / BEHIND_STEP)));
        double covered = 0;
        for (int k = 0; k < n; k++) {
            // From the point's own end: a point well behind the cloud is known for it at once.
            double f = to - (to - from) * k / (n - 1);
            double x = (ex + dx * f) / unit, y = (ey + dy * f) / unit, z = (ez + dz * f) / unit;
            double inside = Math.max(column(x, y, z, topU, linger, driftX / unit, driftZ / unit, shape, umbrella / unit),
                    umbrella(x, y, z, umbrella / unit, driftX / unit, driftZ / unit));
            if (current != null && inside < 0.04) inside = Math.max(inside, surge(x, y, z, current, unit));
            covered = Math.max(covered, Math.min(1, Math.max(0, inside / 0.04)));
            if (covered >= 1) return 1;
        }
        return (float) covered;
    }

    /**
     * How deep in the eruption's own cloud a point stands, 0 to 1: its main column (to its smooth shape, without the
     * lobes {@link #throughCloud} reads out to), its umbrella and the ground current, as the cloud shader read its
     * shapes at the eye before (shapeAt, eased in from twenty blocks outside to five), times the cloud's opacity.
     * The ring's vents' columns are the shader's own to add. Positions as {@link #throughCloud}'s.
     */
    public static float inCloud(double x, double y, double z, double top, double linger, double umbrella,
                                double driftX, double driftZ, double opacity, Current current, double unit,
                                Column shape) {
        if (opacity <= 0) return 0;
        double ux = x / unit, uy = y / unit, uz = z / unit;
        double inside = Math.max(column(ux, uy, uz, top / unit, linger, driftX / unit, driftZ / unit, shape,
                        umbrella / unit, false),
                umbrella(ux, uy, uz, umbrella / unit, driftX / unit, driftZ / unit));
        if (current != null) inside = Math.max(inside, surge(ux, uy, uz, current, unit));
        return (float) (step(-0.02, -0.005, inside) * Math.min(1, opacity));
    }

    /** How far inside the main column a point is, units (negative outside). */
    static double column(double x, double y, double z, double top, double linger, double driftX, double driftZ) {
        return column(x, y, z, top, linger, driftX, driftZ, Column.CALDERA);
    }

    /** The same for a column of its own look (caldera_cloud.fsh's columnShape, without its head). */
    static double column(double x, double y, double z, double top, double linger, double driftX, double driftZ,
                         Column shape) {
        if (top <= 0 || linger <= 0) return -10;
        double yc = Math.max(-shape.drop(), Math.min(top, y));
        double k = Math.max(yc, 0) / 4.0;
        double cx = driftX * k * k * 0.5, cz = driftZ * k * k * 0.5;
        double h = yc + shape.drop();
        double jet = shape.jet() > 0 ? shape.base() * 0.6 * Math.min(h, shape.jet()) / shape.jet() : 0;
        double r = (shape.base() + jet + 0.15 * Math.max(h - shape.jet(), 0)) * linger * shape.grow();
        double dy = (y - yc) * 1.15;
        double d = r - Math.sqrt((x - cx) * (x - cx) + dy * dy + (z - cz) * (z - cz));
        return shape.jet() > 0 ? Math.min(d, y + shape.drop()) : d;
    }

    /**
     * The column as it is drawn, for what it hides: with the wide head it climbs with until its umbrella spreads
     * ({@code umbrella}, units), and out to its lobes.
     */
    static double column(double x, double y, double z, double top, double linger, double driftX, double driftZ,
                         Column shape, double umbrella) {
        return column(x, y, z, top, linger, driftX, driftZ, shape, umbrella, true);
    }

    /** The same, out to its lobes ({@code lobes}) or only to its smooth shape, as the shader's columnShape draws it. */
    static double column(double x, double y, double z, double top, double linger, double driftX, double driftZ,
                         Column shape, double umbrella, boolean lobes) {
        if (top <= 0 || linger <= 0) return -10;
        double yc = Math.max(-shape.drop(), Math.min(top, y));
        double k = Math.max(yc, 0) / 4.0;
        double cx = driftX * k * k * 0.5, cz = driftZ * k * k * 0.5;
        double h = yc + shape.drop();
        // No head before the main blast: the narrow column the scene starts from has none (ColumnGrow).
        double head = (1 - step(0.2, 1.2, umbrella)) * step(top - 1.0, top, yc) * 0.5 * shape.head();
        if (shape.jet() > 0) head *= step(shape.jet(), shape.jet() + 1.0, h);
        double jet = shape.jet() > 0 ? shape.base() * 0.6 * Math.min(h, shape.jet()) / shape.jet() : 0;
        double r = (shape.base() + jet + 0.15 * Math.max(h - shape.jet(), 0)) * (1 + head) * linger * shape.grow();
        if (lobes) r += Math.min(LOBE_MOST, LOBE_SHARE * r);
        double dy = (y - yc) * 1.15;
        double d = r - Math.sqrt((x - cx) * (x - cx) + dy * dy + (z - cz) * (z - cz));
        return shape.jet() > 0 ? Math.min(d, y + shape.drop()) : d;
    }

    /**
     * How far inside the ground current's cloud a point is, units (negative outside): caldera_cloud.fsh's surgeShape
     * without its noise, its wall's heads and its rising thermals at their tallest. Read at a middling height (and the
     * thermals at two thirds), the drawn cloud stood over this one wherever its noise rose: a bomb behind it showed as
     * soon as it climbed a little way out of the current's middle, through the billows that were still in front of it.
     */
    static double surge(double x, double y, double z, Current c, double unit) {
        double fx = c.frontX() / unit, fz = c.frontZ() / unit;
        if (fx <= 0.02 || c.left() <= 0.02 || y > 800 / unit) return -10;
        double qx = x * c.turnCos() - z * c.turnSin(), qz = x * c.turnSin() + z * c.turnCos();
        double e = c.place() != null ? c.place().at(x * unit, z * unit)
                : Math.sqrt((qx / fx) * (qx / fx) + (qz / fz) * (qz / fz));
        if (e >= 1.0) return -10;
        double wall = 0.06 + 0.20 * step(0.55, 0.97, e) * 1.35 + 0.08 * Math.min(1, fx / 2);
        double top, guard;
        if (oldCurrentShape) {
            double lofting = 0.55 * step(0.25, 0.7, e) * (1 - step(0.8, 0.97, e)) * Math.min(1, fx / 1.5);
            top = wall * c.left() * step(1.0, 0.78, e) + lofting * c.left();
            guard = (1 - e) * Math.min(fx, fz);
        } else {
            // As the shader's: the lofting clouds faded from halfway out to nine tenths, the wall to the rim from seven
            // tenths, the top gone by the rim, and the rim's guard loose (four times), so the top slopes down to the
            // rim and does not stand as a wall round it. The shader lobes the rim's outline by its noise; here none.
            double lofting = 0.55 * step(0.25, 0.7, e) * (1 - step(0.55, 0.90, e)) * Math.min(1, fx / 1.5);
            top = (wall * step(1.0, 0.70, e) + lofting) * c.left() * (1 - step(0.97, 1.0, e));
            guard = (1 - e) * Math.min(fx, fz) * 4.0;
        }
        // Over the cloud's top wherever the ground under it stands: no need to ask for the ground.
        if (y - 500 / unit >= top) return -10;
        double g = c.ground() == null ? Double.NaN : c.ground().at(x * unit, z * unit);
        // As the shader's groundAt: down to its lowest ground (GroundLow); where none is known, the vent's height for a
        // caldera, the lowest ground for a summit's eruption.
        double low = c.lowBlocks() / unit;
        g = Double.isNaN(g) ? (c.caldera() ? 0 : low) : Math.max(low, Math.min(500 / unit, g / unit));
        return Math.min(top - (y - g), guard);
    }

    /**
     * The ground current's old shape, as the shader draws it while AshDebug's bit 4096 is set: so the bombs are hidden
     * in the current that is drawn. Set by the client; false (the shape drawn now) wherever nothing sets it.
     */
    public static volatile boolean oldCurrentShape;

    /**
     * How far inside the ground current's cloud a point is, blocks from the vent at its height (as {@link Current}),
     * in units of {@code unit} blocks; negative outside, and outside where there is no current ({@code c} null).
     */
    public static double inCurrent(double x, double y, double z, Current c, double unit) {
        return c == null ? -10 : surge(x / unit, y / unit, z / unit, c, unit);
    }

    /** GLSL's smoothstep, edges either way round. */
    static double step(double a, double b, double x) {
        double t = Math.max(0, Math.min(1, (x - a) / (b - a)));
        return t * t * (3 - 2 * t);
    }

    /** How far inside the umbrella a point is, units (negative outside). */
    static double umbrella(double x, double y, double z, double u, double driftX, double driftZ) {
        if (u <= 0.02) return -10;
        double mx = x - driftX * 0.55, mz = z - driftZ * 0.55;
        // Drawn out downwind as the shader draws it and the server lays its ash (without the rim's lobes).
        double rho = AshSky.umbrellaDistance(mx, mz, driftX, driftZ, u);
        double e = rho / u;
        double th = 0.16 + 0.30 * Math.sqrt(Math.max(0, 1 - e * e)) * Math.min(1, u * 1.5);
        double mid = 2.7 + 0.15 * (1 - Math.min(e, 1));
        return Math.min(th - Math.abs(y - mid), (u - rho) * 0.7);
    }

    /** Where a point, blocks from the vent, lies in the ground current: 0 at the vent, 1 at its front, more outside. */
    @FunctionalInterface
    public interface Place {
        double at(double x, double z);
    }

    /** The ground's top at a column, blocks, as a heightmap has it; NaN where it is not known. */
    @FunctionalInterface
    public interface Ground {
        double at(double x, double z);
    }

    /**
     * How much of a point is in sight, 0 to 1, as far as the ground goes, the line read from {@code from} blocks out
     * from the eye (what lies nearer is the caller's) to a little short of the point (so the ground the point stands on
     * does not hide it).
     *
     * @param ceiling no ground is higher than this: past where the rest of the line is over it, it is not read on
     */
    public static float visibility(Ground ground, double ceiling, double ex, double ey, double ez,
                                   double tx, double ty, double tz, double from) {
        return visibility(ground, ceiling, ex, ey, ez, tx, ty, tz, from, 0);
    }

    /**
     * As {@link #visibility(Ground, double, double, double, double, double, double, double, double)}, for a puff
     * {@code radius} blocks across each way: it fades over at least as much of the view as it fills, so the ground has to
     * stand over the line by about its own breadth there (so much of it as the line's distance takes off) to hide it
     * all, and a big puff whose middle is just under a ridge still shows its top.
     */
    public static float visibility(Ground ground, double ceiling, double ex, double ey, double ez,
                                   double tx, double ty, double tz, double from, double radius) {
        double dx = tx - ex, dy = ty - ey, dz = tz - ez;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double end = length - Math.max(6, length * 0.02);
        if (end <= from || Math.min(ey, ty) > ceiling) return 1;
        double worst = Double.NEGATIVE_INFINITY;
        int samples = Math.max(6, Math.min(SAMPLES, 4 + (int) ((end - from) / 100)));
        double[] places = PLACES[samples];
        double breadth = Math.max(0, radius) / length;
        for (int k = 0; k < samples; k++) {
            // Closer together near the eye: from + (end - from) * s^1.6.
            double along = from + (end - from) * places[k];
            double f = along / length;
            double y = ey + dy * f;
            // The rest of the line is over every hill.
            if (Math.min(y, ty) > ceiling) break;
            double g = ground.at(ex + dx * f, ez + dz * f);
            if (Double.isNaN(g)) continue;
            double over = (g - y) / Math.max(softness(along), breadth * along);
            if (over > worst) {
                worst = over;
                if (worst >= 0.5) return 0;
            }
        }
        if (worst == Double.NEGATIVE_INFINITY) return 1;
        return smooth(0.5 - worst);
    }

    /** How near the line may pass over the ground at this distance before the point starts to fade, blocks. */
    public static double softness(double along) {
        return 4 + along * 0.008;
    }

    private static float smooth(double t) {
        double c = Math.max(0, Math.min(1, t));
        return (float) (c * c * (3 - 2 * c));
    }

    /**
     * A square of ground heights {@code cell} blocks apart, {@code cells} a side, centred on {@code ox, oz} (as
     * CalderaGround lays them out), read between with a bilinear blend; NaN off the square, and next to any height
     * still {@link CalderaGround#UNKNOWN}.
     */
    public static final class Grid implements Ground {
        private final int ox, oz, cells, cell;
        private final short[] heights;
        private final int highest;

        public Grid(int ox, int oz, int cells, int cell, short[] heights) {
            this.ox = ox;
            this.oz = oz;
            this.cells = cells;
            this.cell = cell;
            this.heights = heights;
            int top = Integer.MIN_VALUE;
            for (short h : heights) if (h != CalderaGround.UNKNOWN) top = Math.max(top, h);
            this.highest = top;
        }

        /** The highest height known on the square; Integer.MIN_VALUE where none is. */
        public int highest() {
            return highest;
        }

        @Override
        public double at(double x, double z) {
            double gx = (x - ox) / cell + (cells - 1) / 2.0, gz = (z - oz) / cell + (cells - 1) / 2.0;
            if (gx < 0 || gz < 0 || gx > cells - 1 || gz > cells - 1) return Double.NaN;
            if (cells == 1) return heights[0] == CalderaGround.UNKNOWN ? Double.NaN : heights[0];
            int i = Math.min(cells - 2, (int) gx), j = Math.min(cells - 2, (int) gz);
            double fx = gx - i, fz = gz - j;
            double a = heights[j * cells + i], b = heights[j * cells + i + 1];
            double c = heights[(j + 1) * cells + i], d = heights[(j + 1) * cells + i + 1];
            double u = CalderaGround.UNKNOWN;
            if (a == u || b == u || c == u || d == u) return Double.NaN;
            return (a + (b - a) * fx) * (1 - fz) + (c + (d - c) * fx) * fz;
        }
    }
}
