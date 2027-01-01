// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The shape of an old volcano's worn-down plumbing, as pure arithmetic over the seed (DIKES): a volcanic neck, the hard
 * lava that set in the volcano's pipe and stands on when the soft cone round it is long gone (Shiprock), and the dikes
 * round it, sheets of the same rock that once filled the cracks running out from the pipe. Nothing here reads the world:
 * {@link VolcanicNecks} decides where a candidate may stand and lays the blocks; this class says how tall a column of
 * the neck or of its talus is, how far a column lies from a dike's line and what stands there, so every chunk works its
 * own part out alike.
 *
 * <p>Both are worn shapes, not built ones. The neck is a steep column that rises out of a broad apron of its own fallen
 * blocks, steep under the column and flattening out into the plain (a concave slope, as talus lies).</p>
 *
 * <p>The dikes follow what the lidar of Ship Rock and the Spanish Peaks shows (round 382, docs DIKE_DATA): three large
 * ones and a few short ones to a neck, the large ones five to seventeen times the neck's width long. Two kinds stand
 * out of the plain. A wall dike is a sheer wall of its hard core, a block or so thick, standing on a ridge of its own
 * fallen blocks about half as high, whose flanks fall away concave at the talus's angle. A low ridge dike wore about as
 * fast as the rock round it: a rounded ridge a few blocks high with only a small lip of the core along its top. Neither
 * is even along its line. Its height is a new one every four to eight blocks, so its crest is jagged, over a longer
 * swell of a hundred blocks or so; it starts low inside the neck's talus, is tallest along its middle and fades out
 * over its last tenth to third. Its length is worn into stretches: standing, fallen into a low heap of rubble, or gone
 * into the plain (on a wall dike gaps are rare and short, on a low ridge common), and the talus lies only at the foot
 * of the standing stretches. Its line runs in segments a little apart, stepping a block sideways now and then (en
 * echelon), and bends gently over its length.</p>
 *
 * <p>Every formula is frozen with the revision it came with: a world made with it would seam with the chunks of a
 * later jar that drew it otherwise.</p>
 */
public final class NeckShape {

    private NeckShape() {}

    /** The side of a cell of the lattice the candidates are laid on, in blocks: one candidate at most to a cell. */
    public static final int CELL = 2560;
    /** How far a candidate's middle keeps from its cell's edge, so two necks never stand closer than twice this. */
    static final int CELL_MARGIN = 360;
    /** The share of the cells that hold a candidate at all; the country then has to suit it. */
    static final double CHANCE = 0.3;
    /** The neck's radius, in blocks: twenty to sixty across. */
    static final int RADIUS_MIN = 10, RADIUS_MAX = 30;
    /** How high the neck stands over the plain, in blocks. */
    static final int HEIGHT_MIN = 40, HEIGHT_MAX = 150;

    /** The large dikes to a neck (Ship Rock's three), and how many short ones run out besides. */
    static final int LARGE = 3, SHORT_MIN = 2, SHORT_MAX = 4;
    /**
     * The large dikes' lengths, longest first, in widths of the neck, from its middle: Ship Rock's are about eighteen,
     * eight and six times its width (9, 4 and 3 km from a neck 500 m across).
     */
    static final double[][] LARGE_LENGTH = {{11.0, 17.0}, {6.5, 10.0}, {4.5, 7.0}};
    /** The least a large dike runs past the neck's talus, in blocks. */
    static final double PAST_FOOT = 80.0;
    /** A short dike's length past where it starts, in widths of the neck. */
    static final double SHORT_LENGTH_MIN = 1.0, SHORT_LENGTH_MAX = 3.0;
    /** The longest a dike can be: the longest large one round the widest neck. */
    static final double LENGTH_MAX = LARGE_LENGTH[0][1] * 2 * RADIUS_MAX;
    /** The farthest any part of a site reaches from its middle: the longest dike, its bow and its flanks, with room to spare. */
    public static final int REACH = (int) LENGTH_MAX + 120;
    /**
     * How tall a wall dike's crest stands over the ground at its tallest (its ninth tenth), as a share of the neck's
     * height, and the least and most in blocks. Ship Rock's walls reach eight to ten hundredths of the neck's height;
     * these stand about half as tall again, as the first walls did.
     */
    static final double WALL_SHARE_MIN = 0.11, WALL_SHARE_SPAN = 0.05, WALL_LOWEST = 6.0, WALL_HIGHEST = 24.0;
    /** How high a low ridge dike stands at its tallest, in blocks. */
    static final double LOW_MIN = 2.0, LOW_SPAN = 2.0;
    /** The share of the short dikes that are walls; of the large ones, one is mostly a low ridge. */
    static final double SHORT_WALLS = 0.4, ONE_LOW = 0.8;
    /** How far a dike's line bows off the straight, as a share of its length: mostly one or two in a hundred. */
    static final double BEND_MIN = 0.012, BEND_SPAN = 0.05;
    /** The short wave on the line's bow, in blocks. */
    static final double WOBBLE = 2.0;
    /** The most the line steps sideways from its straight by its segments' steps, in blocks. */
    static final int SHIFT_MAX = 3;

    /** The column's height at its rim, as a share of the neck's height: the column falls this far over its radius. */
    static final double CORE_RIM = 0.45;
    /** How high the talus is piled against the column, as a share of the neck's height. */
    static final double TALUS_SHARE = 0.40;
    /** How far the talus reaches past the column: a fixed part and a part for each block it is piled high. */
    static final double TALUS_RUN_FIXED = 8.0, TALUS_RUN = 1.7;
    /** The most the talus's reach swells past its middle round the neck (two waves). */
    static final double TALUS_WAVE = 0.18;

    /** The farthest a neck's talus can reach from its middle, for any candidate. */
    public static final int FOOT_MAX = (int) Math.ceil(RADIUS_MAX * (1.0 + 1.5 * (0.12 + 0.08 + 0.05)))
            + (int) Math.ceil(talusRun(TALUS_SHARE * HEIGHT_MAX) * (1.0 + TALUS_WAVE)) + 1;

    /** A candidate neck: its middle, its size, and its dikes. */
    public record Candidate(int x, int z, int radius, int height, double[] lobes, Dike[] dikes, long salt) {
        /** How far its talus reaches past the column's foot, in blocks, at the middle of its wave. */
        public int screeReach() {
            return NeckShape.screeReach(height);
        }

        /** The farthest column the neck or its talus takes, from the middle. */
        public int footReach() {
            return NeckShape.footReach(radius, height);
        }
    }

    /** How far the talus of a neck so high reaches past the column's foot, in blocks, at the middle of its wave. */
    static int screeReach(int height) {
        return (int) Math.round(talusRun(TALUS_SHARE * height));
    }

    /** The farthest column a neck so wide and high or its talus takes, from the middle. */
    static int footReach(int radius, int height) {
        return (int) Math.ceil(radius * (1.0 + LOBE_MAX)) + (int) Math.ceil(screeReach(height) * (1.0 + TALUS_WAVE)) + 1;
    }

    // === The candidates ======================================================

    /** The candidate in a cell, or null where the cell holds none. The country is not asked here. */
    public static Candidate candidate(long seed, int cellX, int cellZ) {
        if (unit(seed, cellX, cellZ, 1) >= CHANCE) return null;
        int span = CELL - 2 * CELL_MARGIN;
        int x = cellX * CELL + CELL_MARGIN + (int) (unit(seed, cellX, cellZ, 2) * span);
        int z = cellZ * CELL + CELL_MARGIN + (int) (unit(seed, cellX, cellZ, 3) * span);
        double size = unit(seed, cellX, cellZ, 4);
        int radius = RADIUS_MIN + (int) Math.round(size * (RADIUS_MAX - RADIUS_MIN));
        // A wide neck is mostly a tall one, but not always.
        double tall = 0.6 * size + 0.4 * unit(seed, cellX, cellZ, 5);
        int height = HEIGHT_MIN + (int) Math.round(tall * (HEIGHT_MAX - HEIGHT_MIN));
        double[] lobes = new double[6];
        for (int i = 0; i < 3; i++) {
            lobes[2 * i] = unit(seed, cellX, cellZ, 10 + i) * Math.PI * 2;
            lobes[2 * i + 1] = LOBE[i] * (0.5 + unit(seed, cellX, cellZ, 13 + i));
        }
        double width = 2.0 * radius, foot = footReach(radius, height);
        int shorts = SHORT_MIN + (int) (unit(seed, cellX, cellZ, 6) * (SHORT_MAX - SHORT_MIN + 1));
        shorts = Math.min(shorts, SHORT_MAX);
        Dike[] dikes = new Dike[LARGE + shorts];
        double turn = unit(seed, cellX, cellZ, 7) * Math.PI * 2;
        // Which large dike is the low ridge, if one is.
        int low = unit(seed, cellX, cellZ, 8) < ONE_LOW ? (int) (unit(seed, cellX, cellZ, 20) * LARGE) : -1;
        for (int k = 0; k < dikes.length; k++) {
            int s = 100 + 10 * k;
            boolean large = k < LARGE;
            double angle = large
                    ? turn + Math.PI * 2 * k / LARGE + (unit(seed, cellX, cellZ, s) - 0.5) * 0.7 * Math.PI * 2 / LARGE
                    : unit(seed, cellX, cellZ, s) * Math.PI * 2;
            double u = unit(seed, cellX, cellZ, s + 1), start, length;
            if (large) {
                start = radius * 0.7;
                length = width * (LARGE_LENGTH[k][0] + (LARGE_LENGTH[k][1] - LARGE_LENGTH[k][0]) * u);
                length = Math.max(length, foot + PAST_FOOT);
            } else {
                // The short ones start out at the talus's edge or past it, as the Spanish Peaks' start away from the stock.
                start = 0.7 * foot + width * unit(seed, cellX, cellZ, s + 5);
                length = start + width * (SHORT_LENGTH_MIN + (SHORT_LENGTH_MAX - SHORT_LENGTH_MIN) * u);
            }
            double t = unit(seed, cellX, cellZ, s + 2);
            double half = (t < 0.6 ? 1.0 : t < 0.9 ? 2.0 : 3.0) / 2.0;
            boolean wall = large ? k != low : unit(seed, cellX, cellZ, s + 6) < SHORT_WALLS;
            double v = unit(seed, cellX, cellZ, s + 3);
            double crest = wall
                    ? Math.max(WALL_LOWEST, Math.min(WALL_HIGHEST, height * (WALL_SHARE_MIN + WALL_SHARE_SPAN * v)))
                    : LOW_MIN + LOW_SPAN * v;
            double b = unit(seed, cellX, cellZ, s + 7);
            double bend = length * (BEND_MIN + BEND_SPAN * b * b * b);
            double fadeFrom = 0.7 + 0.2 * unit(seed, cellX, cellZ, s + 8);
            double rise = Math.max(start, large ? foot : start) + 0.08 * (length - start);
            dikes[k] = new Dike(angle, start, length, half, wall, crest, rise, fadeFrom, bend, mix(seed, cellX, cellZ, s + 4));
        }
        return new Candidate(x, z, radius, height, lobes, dikes, mix(seed, cellX, cellZ, 9));
    }

    // === The neck ============================================================

    /** The three waves round the neck's outline: their share of the radius, at their middle strength. */
    private static final double[] LOBE = {0.12, 0.08, 0.05};
    /** The most the outline swells past the radius. */
    static final double LOBE_MAX = 1.5 * (0.12 + 0.08 + 0.05);

    /** The neck's radius at an angle round its middle: lobed by three waves, two, three and five to the round. */
    public static double radiusAt(Candidate c, double angle) {
        double[] l = c.lobes();
        double f = 1.0 + l[1] * Math.sin(2 * angle + l[0]) + l[3] * Math.sin(3 * angle + l[2]) + l[5] * Math.sin(5 * angle + l[4]);
        return c.radius() * f;
    }

    /**
     * How tall the column stands at a share {@code t} of the way out from its middle to its rim (0 to 1), as a share of
     * the neck's height, before its broken top: a low dome over the middle, steepening outward to the rim, where it
     * meets its talus a little over the talus's top ({@link #CORE_RIM}).
     */
    public static double profile(double t) {
        if (t < 0 || t >= 1) return 0.0;
        return 1.0 - (1.0 - CORE_RIM) * Math.pow(t, 2.5);
    }

    /** How high the talus is piled against the column, in blocks. */
    static double talusTop(Candidate c) {
        return TALUS_SHARE * c.height();
    }

    /** How far a talus piled {@code top} blocks high runs out over the plain, in blocks. */
    static double talusRun(double top) {
        return TALUS_RUN_FIXED + TALUS_RUN * top;
    }

    /**
     * The talus's height at a share {@code u} of the way out from the column's foot to its edge, as a share of its top:
     * concave, steepest against the column, flattening out to nothing at its edge, where it meets the plain level.
     */
    public static double talusProfile(double u) {
        if (u < 0) return 1.0;
        if (u >= 1) return 0.0;
        double f = 1.0 - u;
        return f * f;
    }

    /**
     * The neck's top over the plain at a column, in blocks, or 0 where the column is not on the neck: its profile,
     * roughened by the jointing's columns and notched where slabs fell away, never under its own talus.
     */
    public static double neckHeight(Candidate c, int x, int z) {
        double dx = x - c.x(), dz = z - c.z();
        double d = Math.sqrt(dx * dx + dz * dz);
        double r = radiusAt(c, Math.atan2(dz, dx));
        double t = d / r;
        if (t >= 1.0) return 0.0;
        double h = c.height() * profile(t);
        // The jointing's columns standing a little apart in height, and broader shoulders.
        h *= 0.92 + 0.05 * noise2(c.salt() + 1, x, z, 6.0) + 0.03 * noise2(c.salt() + 4, x, z, 15.0);
        // Notches where whole slabs of the columns fell away.
        double notch = noise2(c.salt() + 2, x, z, 13.0);
        if (notch > 0.5) h -= (notch - 0.5) * 0.35 * c.height();
        return Math.max(talusTop(c), h);
    }

    /** How far the talus reaches past the column at an angle round the middle: its reach, swelling in two waves. */
    static double talusReachAt(Candidate c, double angle) {
        long s = c.salt();
        double p1 = ((s >>> 8) & 0xFFFF) * (Math.PI * 2 / 65536.0), p2 = ((s >>> 24) & 0xFFFF) * (Math.PI * 2 / 65536.0);
        return c.screeReach() * (1.0 + 0.11 * Math.sin(2 * angle + p1) + 0.07 * Math.sin(3 * angle + p2));
    }

    /** The talus's height over the plain at a column, in blocks; 0 off it and on the column itself. */
    public static double screeHeight(Candidate c, int x, int z) {
        return talus(c, x, z, null);
    }

    /**
     * The talus's height over the plain at a column, in blocks, 0 off it and on the column itself; and into
     * {@code share[0]}, when given, how far out across the talus the column lies (0 at the column's foot, 1 at its edge).
     */
    public static double talus(Candidate c, int x, int z, double[] share) {
        double dx = x - c.x(), dz = z - c.z();
        double d = Math.sqrt(dx * dx + dz * dz);
        double a = Math.atan2(dz, dx);
        double r = radiusAt(c, a);
        double s = d - r;
        if (s < 0) return 0.0;
        double reach = talusReachAt(c, a);
        if (s >= reach) return 0.0;
        double u = s / reach;
        if (share != null) share[0] = u;
        double p = talusProfile(u);
        // A little roughness of fallen blocks, fading out where the talus thins to the plain.
        double h = talusTop(c) * p + 1.2 * noise2(c.salt() + 3, x, z, 5.0) * Math.min(1.0, 4.0 * p);
        return Math.max(0.0, h);
    }

    // === The dikes ===========================================================

    /** The kinds of stretch along a dike as its rock has worn: gone into the plain, fallen into a low heap, standing. */
    public static final byte GAP = 0, RUBBLE = 1, STAND = 2;
    /** What a column of a dike takes: nothing, the ground's own surface raised, loose fallen rock, the dike's core. */
    public static final int NOTHING = 0, GROUND = 1, LOOSE = 2, CORE = 3;

    /** How far apart the knots of a dike's height are, in blocks: its height is a new one every four to eight. */
    static final double KNOT_MIN = 4.0, KNOT_SPAN = 4.0;
    /**
     * A wall's height at a knot, as a share of its tall height, by how often it is lower (from 0 to 1 in tenths): the
     * lidar walls are under a quarter of it a quarter of the time, under half of it half the time.
     */
    static final double[] WALL_JAG = {0.06, 0.15, 0.19, 0.25, 0.33, 0.45, 0.57, 0.69, 0.82, 1.0, 1.2};
    /** The same for a low ridge, which wears more evenly. */
    static final double[] LOW_JAG = {0.45, 0.6, 0.68, 0.75, 0.82, 0.9, 0.96, 1.02, 1.1, 1.2, 1.35};
    /** The swell along the line: its share either side of the middle and its length, in blocks. */
    static final double SWELL = 0.22, SWELL_LENGTH = 90.0;
    /** The share of its tall height a dike starts at, low inside the neck's talus, and keeps at its very end. */
    static final double START_SHARE = 0.25, END_SHARE = 0.08;

    /**
     * A standing stretch's length, in blocks: the middle of its spread and how wide that is (a lognormal), for walls and
     * for low ridges. The lidar's standing stretches are 3, 10 and 41 blocks at their quartiles, the walls' far longer.
     */
    static final double WALL_STAND = 40.0, WALL_STAND_SPREAD = 1.0, LOW_STAND = 10.0, LOW_STAND_SPREAD = 1.2;
    /** A fallen stretch's length, in blocks, the middle of its spread and its width. */
    static final double RUBBLE_RUN = 6.0, RUBBLE_SPREAD = 0.7;
    /** A gap's length, in blocks: one, two and four at the quartiles, nine at the ninth tenth. */
    static final double GAP_RUN = 2.0, GAP_SPREAD = 1.03;
    /** How often a gap is a long buried stretch instead, and how long that is, in blocks. */
    static final double LONG_GAP_WALL = 0.03, LONG_GAP_LOW = 0.06, LONG_GAP_MIN = 30.0, LONG_GAP_SPAN = 90.0;
    /** How often a standing stretch ends in a gap rather than in rubble, on a wall and on a low ridge. */
    static final double WALL_GAP_ODDS = 0.2, LOW_GAP_ODDS = 0.6;
    /** A segment's length within a standing stretch, in blocks: the middle of its spread, its width, its bounds. */
    static final double SEGMENT = 18.0, SEGMENT_SPREAD = 0.5, SEGMENT_MIN = 8.0, SEGMENT_MAX = 60.0;
    /** How often a segment's join steps the line sideways by one block, and by two. */
    static final double STEP_ONE = 0.27, STEP_TWO = 0.03;

    /** The lowest a wall stands: under this it has fallen to rubble. */
    static final double WALL_FLOOR = 2.0;
    /** A rubble heap's height on a wall dike, in blocks: the least and what it gains where the wall stood tallest. */
    static final double HEAP_MIN = 1.0, HEAP_SPAN = 1.5;
    /** How often a fallen wall leaves a stump of its core standing a block over its heap. */
    static final double STUMPS = 0.2;
    /** How high the talus lies against a wall, as a share of the wall's height round it, and over how far it is averaged. */
    static final double FOOT_SHARE = 0.5;
    static final int FOOT_SPAN = 5;
    /** The talus's curve (a power of its fall, so concave) and its slope next to the wall: about the angle of rest. */
    static final double FOOT_POWER = 1.6, FOOT_SLOPE = 0.75;
    /** A low ridge's lip of core over its crest, as a share of the ridge, and the share a fallen stretch keeps. */
    static final double LIP_SHARE = 0.5, LOW_FALLEN = 0.6;
    /** A low ridge's mean flank slope and over how far its height is averaged along. */
    static final double LOW_SLOPE = 0.25;
    static final int LOW_SPAN_ALONG = 3;
    /** The share of the way out across a flank that is loose rock, on a wall's talus and on a low ridge. */
    static final double WALL_LOOSE = 0.45, LOW_LOOSE = 0.12;

    /**
     * A dike: the angle its line runs out at and that line's direction, where along it the dike begins and ends, its
     * core's half thickness, whether it is a wall or a low ridge, how high it stands at its tallest, where it has risen
     * to its full height and where it starts to fade, how far its line bows, and the salt its draws are made with. Its
     * stretches, heights and steps along its line are worked out once, when first asked ({@link #profile}).
     */
    public static final class Dike {
        private final double angle, start, length, half, crest, rise, fadeFrom, bend, dirX, dirZ;
        private final boolean wall;
        private final long salt;
        private volatile Profile profile;

        Dike(double angle, double start, double length, double half, boolean wall, double crest, double rise,
             double fadeFrom, double bend, long salt) {
            this.angle = angle;
            this.start = start;
            this.length = length;
            this.half = half;
            this.wall = wall;
            this.crest = crest;
            this.rise = rise;
            this.fadeFrom = fadeFrom;
            this.bend = bend;
            this.salt = salt;
            this.dirX = Math.cos(angle);
            this.dirZ = Math.sin(angle);
        }

        public double angle() { return angle; }
        public double start() { return start; }
        public double length() { return length; }
        public double half() { return half; }
        /** Whether it stands as a wall on its talus; else a low ridge. */
        public boolean wall() { return wall; }
        /** How tall it stands at its tallest (the ninth tenth of its heights), in blocks over the ground. */
        public double crest() { return crest; }
        public double rise() { return rise; }
        public double fadeFrom() { return fadeFrom; }
        public double bend() { return bend; }
        public long salt() { return salt; }
        public double dirX() { return dirX; }
        public double dirZ() { return dirZ; }

        /** Its stretches along its line, worked out once; two threads asking at once work out the same. */
        public Profile profile() {
            Profile p = profile;
            if (p == null) profile = p = buildProfile(this);
            return p;
        }
    }

    /**
     * A dike along its line, block by block from the neck's middle: each block's kind of stretch, the core's top over
     * the ground, the height of the ridge under it (the talus or the rubble heap of a wall, the rounded ridge of a low
     * one) and the line's sideways step there.
     */
    public static final class Profile {
        final byte[] state;
        final float[] crest, ridge;
        final byte[] shift;

        Profile(byte[] state, float[] crest, float[] ridge, byte[] shift) {
            this.state = state;
            this.crest = crest;
            this.ridge = ridge;
            this.shift = shift;
        }

        public int size() { return state.length; }
        public byte state(int i) { return state[i]; }
        public double crest(int i) { return crest[i]; }
        public double ridge(int i) { return ridge[i]; }
        public int shift(int i) { return shift[i]; }
    }

    /** A plain sequence of draws from a salt (SplitMix64), the same every time. */
    static final class Draws {
        private long s;

        Draws(long salt) {
            s = salt;
        }

        double next() {
            s += 0x9E3779B97F4A7C15L;
            return (fmix(s) >>> 11) * 0x1.0p-53;
        }

        /** A length from a lognormal spread: its middle and its width (of the logarithm). */
        double lognormal(double middle, double spread) {
            double a = Math.max(1e-12, next()), b = next();
            double g = Math.sqrt(-2.0 * Math.log(a)) * Math.cos(Math.PI * 2 * b);
            return middle * Math.exp(spread * g);
        }
    }

    /** A value by how often it is lower, read off a table in tenths, straight between them. */
    static double quantile(double[] table, double q) {
        double f = Math.max(0.0, Math.min(1.0, q)) * (table.length - 1);
        int i = Math.min(table.length - 2, (int) f);
        return table[i] + (table[i + 1] - table[i]) * (f - i);
    }

    /**
     * A dike's height along its line before it wears, as a share of its tall height: rising from low inside the neck's
     * talus to full by {@link Dike#rise}, fading from {@link Dike#fadeFrom} of its length to a little at its end.
     */
    static double envelope(Dike k, double along) {
        if (along < k.start() || along > k.length()) return 0.0;
        double up = START_SHARE + (1.0 - START_SHARE) * smooth((along - k.start()) / Math.max(1.0, k.rise() - k.start()));
        double share = along / k.length();
        double down = 1.0 - (1.0 - END_SHARE) * smooth((share - k.fadeFrom()) / (1.0 - k.fadeFrom()));
        return up * down;
    }

    /** The long swell along the line, round 1: where its tallest stretches bunch. */
    static double swell(Dike k, double along) {
        return 1.0 + SWELL * noise1(k.salt() + 2, along / SWELL_LENGTH);
    }

    /** The tallest a dike's crest or ridge can stand, every factor at its most, in blocks. */
    static double tallest(Dike k) {
        double[] jag = k.wall() ? WALL_JAG : LOW_JAG;
        return k.crest() * (1.0 + SWELL) * jag[jag.length - 1];
    }

    /** The highest the ridge under a dike's core can lie: the wall's talus or heap, or the low ridge. */
    static double ridgeMax(Dike k) {
        return k.wall() ? Math.max(FOOT_SHARE * tallest(k), HEAP_MIN + HEAP_SPAN) : tallest(k);
    }

    /** How far a flank under a ridge so high runs out from the core, in blocks. */
    static double flankWidth(Dike k, double ridge) {
        return k.wall() ? 1.0 + ridge * FOOT_POWER / FOOT_SLOPE : 1.0 + ridge / LOW_SLOPE;
    }

    /** The height of a flank, as a share of the ridge, a share {@code u} of the way out: concave talus, rounded ridge. */
    static double flank(Dike k, double u) {
        if (u >= 1.0) return 0.0;
        if (u <= 0.0) return 1.0;
        return k.wall() ? Math.pow(1.0 - u, FOOT_POWER) : 1.0 - smooth(u);
    }

    /** The next sideways step of the line at a join, kept within {@link #SHIFT_MAX} of the straight. */
    static int step(int shift, Draws d) {
        double r = d.next();
        int by = r < STEP_TWO ? 2 : r < STEP_TWO + STEP_ONE ? 1 : 0;
        if (by == 0) return shift;
        int way = d.next() < 0.5 ? -1 : 1;
        if (Math.abs(shift + way * by) > SHIFT_MAX) way = -way;
        return shift + way * by;
    }

    /** Works a dike's stretches, heights and steps out along its line. */
    static Profile buildProfile(Dike k) {
        int n = (int) Math.ceil(k.length()) + 1;
        byte[] state = new byte[n], shift = new byte[n];
        float[] raw = new float[n], crest = new float[n], ridge = new float[n];
        double[] jag = k.wall() ? WALL_JAG : LOW_JAG;
        // The height at knots four to eight blocks apart, straight between them: jagged, not wavy.
        Draws knots = new Draws(k.salt() ^ 0x4B4E4F54L);
        double p0 = 0.0, v0 = quantile(jag, knots.next());
        double p1 = KNOT_MIN + KNOT_SPAN * knots.next(), v1 = quantile(jag, knots.next());
        for (int i = 0; i < n; i++) {
            while (i > p1) {
                p0 = p1;
                v0 = v1;
                p1 += KNOT_MIN + KNOT_SPAN * knots.next();
                v1 = quantile(jag, knots.next());
            }
            double v = v0 + (v1 - v0) * (i - p0) / (p1 - p0);
            raw[i] = (float) (k.crest() * envelope(k, i) * swell(k, i) * v);
        }
        // The stretches: a standing one in segments, each join stepping the line or not, then rubble or a gap.
        Draws runs = new Draws(k.salt() ^ 0x52554E53L);
        int i = Math.max(0, (int) Math.floor(k.start())), sh = 0;
        while (i < n) {
            int stand = (int) Math.round(k.wall() ? runs.lognormal(WALL_STAND, WALL_STAND_SPREAD)
                    : runs.lognormal(LOW_STAND, LOW_STAND_SPREAD));
            int end = Math.min(n, i + Math.max(2, stand));
            while (i < end) {
                int seg = (int) Math.round(Math.max(SEGMENT_MIN, Math.min(SEGMENT_MAX, runs.lognormal(SEGMENT, SEGMENT_SPREAD))));
                int stop = Math.min(end, i + seg);
                for (; i < stop; i++) {
                    state[i] = STAND;
                    shift[i] = (byte) sh;
                }
                sh = step(sh, runs);
            }
            if (i >= n) break;
            boolean gap = runs.next() < (k.wall() ? WALL_GAP_ODDS : LOW_GAP_ODDS);
            int len;
            if (!gap) {
                len = (int) Math.round(Math.max(2.0, runs.lognormal(RUBBLE_RUN, RUBBLE_SPREAD)));
            } else if (runs.next() < (k.wall() ? LONG_GAP_WALL : LONG_GAP_LOW)) {
                len = (int) Math.round(LONG_GAP_MIN + LONG_GAP_SPAN * runs.next());
            } else {
                len = (int) Math.round(Math.max(1.0, runs.lognormal(GAP_RUN, GAP_SPREAD)));
            }
            int stop = Math.min(n, i + len);
            for (; i < stop; i++) {
                state[i] = gap ? GAP : RUBBLE;
                shift[i] = (byte) sh;
            }
            sh = step(sh, runs);
        }
        for (int j = 0; j < n; j++) {
            if (raw[j] <= 0f) state[j] = GAP;
            // A wall worn under its floor is a heap of its rubble.
            else if (k.wall() && state[j] == STAND && raw[j] < WALL_FLOOR) state[j] = RUBBLE;
        }
        // The ridge under the core: on a wall, its talus, averaged from the standing wall round it, so it lies only at
        // the foot of standing stretches and tails off past their ends; on a low ridge, the ridge itself, rounded.
        int span = k.wall() ? FOOT_SPAN : LOW_SPAN_ALONG;
        double[] sum = new double[n + 1];
        for (int j = 0; j < n; j++) {
            double r = 0.0;
            if (k.wall()) {
                if (state[j] == STAND) r = raw[j];
            } else if (state[j] != GAP) {
                r = state[j] == STAND ? raw[j] : LOW_FALLEN * raw[j];
            }
            sum[j + 1] = sum[j] + r;
        }
        Draws stumps = new Draws(k.salt() ^ 0x5354554DL);
        for (int j = 0; j < n; j++) {
            int a = Math.max(0, j - span), b = Math.min(n - 1, j + span);
            double mean = (sum[b + 1] - sum[a]) / (2 * span + 1);
            double stump = stumps.next();
            if (k.wall()) {
                double foot = FOOT_SHARE * mean;
                switch (state[j]) {
                    case STAND -> {
                        crest[j] = raw[j];
                        ridge[j] = (float) Math.max(0.0, Math.min(foot, raw[j] - 1.0));
                    }
                    case RUBBLE -> {
                        double heap = HEAP_MIN + HEAP_SPAN * Math.min(1.0, raw[j] / k.crest());
                        ridge[j] = (float) Math.max(foot, heap);
                        // Now and then a stump of the core still stands a block over its heap.
                        crest[j] = (float) (stump < STUMPS ? ridge[j] + 1.0 : 0.0);
                    }
                    default -> ridge[j] = (float) foot;
                }
            } else {
                // A gap in a low ridge is where the dike is buried: the ridge's rounding does not fill it with rock.
                ridge[j] = state[j] == GAP ? 0f : (float) mean;
                if (state[j] == STAND) crest[j] = (float) (mean * (1.0 + LIP_SHARE));
            }
        }
        return new Profile(state, crest, ridge, shift);
    }

    /**
     * Where a column lies against a dike's line: {@code out[0]} how far along it from the neck's middle, {@code out[1]}
     * how far off it across, with the line's bow taken off (its segments' steps are taken off in {@link #section}).
     */
    public static void place(Candidate c, Dike k, int x, int z, double[] out) {
        double px = x + 0.5 - c.x(), pz = z + 0.5 - c.z();
        double ux = k.dirX(), uz = k.dirZ();
        double along = px * ux + pz * uz, across = -px * uz + pz * ux;
        out[0] = along;
        out[1] = across - wander(k, along);
    }

    /**
     * The line's bow off the straight at a distance along it, in blocks: one or two long waves over its length, a share
     * of it (most dikes keep within one or two hundredths of their length of the straight, a few bow by five or more),
     * and a small short wave; eased in over its first stretch so the line still leaves the neck's middle.
     */
    static double wander(Dike k, double along) {
        double ease = Math.min(1.0, Math.max(0.0, along) / Math.min(300.0, 0.25 * k.length()));
        return ease * (k.bend() * noise1(k.salt() + 5, along / (0.5 * k.length())) + WOBBLE * noise1(k.salt() + 7, along / 137.0 + 0.37));
    }

    /** The site's longest dike, or null if it has none. */
    public static Dike longest(Candidate c) {
        Dike best = null;
        for (Dike d : c.dikes()) if (best == null || d.length() > best.length()) best = d;
        return best;
    }

    /**
     * The least a dike's top must stand over the ground along a stretch for {@code /geology find dike} to set a player
     * by it, and over the foothold beside it, in blocks.
     */
    static final double FOOT_STANDS = 2.0;
    /** The fewest columns a standing stretch must run for a foothold beside it: a stub of a wall is not worth the trip. */
    static final int FOOT_RUN = 5;
    /** How far out from the core's side a foothold lies, in blocks: on the loose rock at the wall's foot. */
    static final double FOOT_OFF = 1.5;

    /** The generator's distance from a column to a river's or a lake's water, in blocks ({@link #footholds}). */
    public interface WaterEdge {
        double at(int x, int z);
    }

    /**
     * A place to stand by a dike: the dike; the column along its line, counted from the neck's middle, at the middle of
     * a standing stretch, and how many columns that stretch runs; the side of the line it is on (1 or -1); the core's
     * column the player faces and the foothold's column beside it; and the way to face the wall, a yaw in degrees.
     */
    public record Foothold(Dike dike, int along, int run, int side, int coreX, int coreZ, int footX, int footZ,
                           float yaw) {}

    /**
     * Where {@code /geology find dike} may set a player down by a neck's dikes, the likeliest first. The dike once went
     * by its longest line a third of the way along, and stood the player in a river there: a dike is broken where a
     * river or a valley cuts it, so a spot is now taken only beside a stretch that stands. Each stretch of a dike whose
     * top stands {@link #FOOT_STANDS} over the ground for {@link #FOOT_RUN} columns or more, on one segment (no sideways
     * step in it), gives a foothold on each side of its middle, {@link #FOOT_OFF} out from the core on the loose rock,
     * where the wall stands {@link #FOOT_STANDS} over the player's feet; the longest stretches come first, then those of
     * the longer dikes, then those nearer the neck. A foothold whose core or foot lies within {@code clear} blocks of the
     * water by the generator's own distance ({@code water}, none if null) is left out. At most {@code most} of them.
     * This is the arithmetic only: the command still looks at the loaded blocks before it sets anyone down.
     */
    public static List<Foothold> footholds(Candidate c, WaterEdge water, double clear, int most) {
        List<Foothold> all = new ArrayList<>();
        double[] at = new double[2], sec = new double[2];
        for (Dike d : c.dikes()) {
            Profile p = d.profile();
            int i = Math.max(0, (int) Math.ceil(d.start()));
            while (i < p.size()) {
                if (standing(p, i) < FOOT_STANDS) {
                    i++;
                    continue;
                }
                int from = i;
                while (i < p.size() && standing(p, i) >= FOOT_STANDS && p.shift[i] == p.shift[from]) i++;
                int run = i - from;
                if (run < FOOT_RUN) continue;
                for (int side = 1; side >= -1; side -= 2) {
                    Foothold f = foothold(c, d, from + run / 2, run, side, at, sec);
                    if (f != null) all.add(f);
                }
            }
        }
        all.sort(Comparator.comparingInt((Foothold f) -> -f.run())
                .thenComparingDouble(f -> -f.dike().length())
                .thenComparingInt(Foothold::along));
        // The water is asked last, and only of as many as are needed: the generator's rivers are not free to ask.
        List<Foothold> out = new ArrayList<>();
        for (Foothold f : all) {
            if (out.size() >= most) break;
            if (water != null && (water.at(f.coreX(), f.coreZ()) < clear || water.at(f.footX(), f.footZ()) < clear)) continue;
            out.add(f);
        }
        return out;
    }

    /** How high a dike's top stands over the ground at a column along it, where it stands; 0 where it has fallen. */
    static double standing(Profile p, int i) {
        return p.state[i] == STAND ? Math.max(p.crest[i], p.ridge[i]) : 0.0;
    }

    /**
     * The foothold beside a dike's column {@code m} on one side, or null where the columns it rounds to do not give
     * a core with the wall standing {@link #FOOT_STANDS} over the foot (a line on the slant can round the foot onto the
     * core).
     */
    static Foothold foothold(Candidate c, Dike d, int m, int run, int side, double[] at, double[] sec) {
        double along = m + 0.5;
        double line = wander(d, along) + d.profile().shift[m];
        double ux = d.dirX(), uz = d.dirZ();
        double off = line + side * (effectiveHalf(d) + FOOT_OFF);
        int coreX = (int) Math.floor(c.x() + ux * along - uz * line);
        int coreZ = (int) Math.floor(c.z() + uz * along + ux * line);
        int footX = (int) Math.floor(c.x() + ux * along - uz * off);
        int footZ = (int) Math.floor(c.z() + uz * along + ux * off);
        place(c, d, coreX, coreZ, at);
        section(d, at[0], at[1], 0.5, sec);
        if (sec[1] != CORE) return null;
        double top = sec[0];
        place(c, d, footX, footZ, at);
        section(d, at[0], at[1], 0.5, sec);
        if (sec[1] == CORE || top - sec[0] < FOOT_STANDS) return null;
        // Facing back across to the line: the foot lies on the side's hand of it.
        double fx = side * uz, fz = -side * ux;
        float yaw = (float) Math.toDegrees(Math.atan2(-fx, fz));
        return new Foothold(d, m, run, side, coreX, coreZ, footX, footZ, yaw);
    }

    /** The most the line bows off the straight. */
    static double wanderMax(Dike k) {
        return k.bend() + WOBBLE;
    }

    /** How far off the straight line a dike's column can lie at most, flanks, bow and steps with it, for a quick test. */
    static double reachAcross(Dike k) {
        return wanderMax(k) + SHIFT_MAX + effectiveHalf(k) + flankWidth(k, ridgeMax(k)) + 1.0;
    }

    /** How far off its bowed line a dike's column can lie at most. */
    static double reachOffLine(Dike k) {
        return SHIFT_MAX + effectiveHalf(k) + flankWidth(k, ridgeMax(k)) + 1.0;
    }

    /**
     * The half thickness a column is tested against: a core a block thick laid by the test {@code |across| <= 0.5} would
     * touch only at its corners where it runs on the slant, a core one could see through; a little more keeps it whole.
     */
    static double effectiveHalf(Dike k) {
        return Math.max(k.half(), 0.6);
    }

    static double smooth(double v) {
        if (v <= 0) return 0.0;
        if (v >= 1) return 1.0;
        return v * v * (3.0 - 2.0 * v);
    }

    /**
     * What a dike puts on a column, from where the column lies against its bowed line ({@link #place}) and a roll for
     * the loose rock's edge: {@code out[0]} how high over the ground, {@code out[1]} what ({@link #NOTHING},
     * {@link #GROUND}, {@link #LOOSE}, {@link #CORE}). On the core: the wall's top where it stands, its heap or a stump
     * where it fell, its talus's tail in a short gap. Off it: the flank of the ridge under it, loose near the core and the
     * ground's own surface farther out. Where a segment steps aside, both segments run on a block past the join.
     */
    public static void section(Dike k, double along, double across, double roll, double[] out) {
        out[0] = 0.0;
        out[1] = NOTHING;
        Profile p = k.profile();
        int i = (int) Math.floor(along);
        if (i < 0 || i >= p.size()) return;
        double half = effectiveHalf(k);
        byte st = p.state[i];
        double off = Math.abs(across - p.shift[i]);
        boolean core = st != GAP && (off <= half
                || i + 1 < p.size() && p.state[i + 1] != GAP && Math.abs(across - p.shift[i + 1]) <= half
                || i > 0 && p.state[i - 1] != GAP && Math.abs(across - p.shift[i - 1]) <= half);
        double ridge = p.ridge[i];
        if (core) {
            double c = p.crest[i];
            if (c > ridge) {
                out[0] = c;
                out[1] = CORE;
            } else {
                out[0] = ridge;
                out[1] = st == STAND ? CORE : LOOSE;
            }
            return;
        }
        if (ridge <= 0.0) return;
        double u = Math.max(0.0, off - half) / flankWidth(k, ridge);
        if (u >= 1.0) return;
        out[0] = ridge * flank(k, u);
        out[1] = u < (k.wall() ? WALL_LOOSE : LOW_LOOSE) + 0.25 * (roll - 0.5) ? LOOSE : GROUND;
    }

    // === The body under the ground and under the water =====================

    /**
     * How deep a dike's body runs down under a column's top, in blocks. The dike is a sheet of lava set in a crack that
     * goes on down far below what the plain wore away to; what stands is only its top. Under the ground it is still
     * there, so a valley's side, a river's bank or a pit dug beside a wall shows its dark rock in the face.
     */
    public static final int BODY_DEPTH = 14;
    /** How high a drowned ridge stands over the bed at the least and how much more it may, in blocks. */
    static final double DROWNED_LOW = 2.0, DROWNED_SPAN = 4.0;
    /** The most a drowned ridge stands over the bed, in blocks, however deep the water. */
    static final int DROWNED_MAX = 8;
    /** The deepest water a dike breaks out of as islets, in blocks, and the noise over which it does. */
    static final int ISLET_DEPTH = 5;
    static final double ISLET_EDGE = 0.35;

    /**
     * Whether a column lies in a dike's body, the sheet of its rock under the ground: within its core's half thickness
     * of its stepped, bowed line, along all its length past where it begins, through its gaps and its fallen stretches
     * as well as where it stands.
     */
    public static boolean inBody(Dike k, double along, double across) {
        Profile p = k.profile();
        int i = (int) Math.floor(along);
        if (along < k.start() || i < 0 || i >= p.size()) return false;
        return Math.abs(across - p.shift[i]) <= effectiveHalf(k);
    }

    /**
     * The top of a dike's ridge where water stands over its line, from the bed's top {@code bed} and the top water
     * block {@code water}: the water wore the wall down but not away, so it runs on under the lake or the river as a
     * low ridge of its core, a block to three under the surface and at most {@link #DROWNED_MAX} over the bed, and in
     * shallow water it breaks the surface here and there as islets a block or two high. {@code bed} where nothing
     * stands.
     */
    public static int drownedTop(Dike k, double along, int bed, int water) {
        if (water <= bed) return bed;
        double n = 0.5 + 0.5 * noise1(k.salt() + 21, along / 9.0);
        int under = 1 + (int) Math.floor(n * 2.999);
        int top = Math.min(bed + DROWNED_MAX, water - under);
        top = Math.max(top, bed + (int) Math.round(DROWNED_LOW + DROWNED_SPAN * n));
        if (top >= water) top = water - 1;
        if (water - bed <= ISLET_DEPTH) {
            double isle = noise1(k.salt() + 23, along / 13.0);
            if (isle > ISLET_EDGE) top = water + (isle > 0.7 ? 2 : 1);
        }
        return Math.max(top, bed);
    }

    // === The shore's taper ===================================================

    /** How often along its line a dike asks whether water stands there, in blocks. */
    static final int SHORE_STEP = 2;
    /** How steeply a wall sinks down to the water it runs into, in blocks of height to a block along. */
    static final double SHORE_SLOPE = 1.5;

    /**
     * The most a dike's ridge or wall stands over the ground a distance along its line from the nearest water, in
     * blocks: where a wall runs into a lake or a river it does not stop sheer at the shore but sinks down over its last
     * blocks, a block and a half a block, to the drowned ridge it runs on as under the water ({@link #drownedTop}).
     */
    public static double shoreCap(int fromWater) {
        return SHORE_SLOPE * (Math.max(1, fromWater) - 0.5);
    }

    /**
     * For each place on a line, how far it lies from the nearest wet one, {@code reach + 1} where none lies within
     * {@code reach}; 0 on a wet one.
     */
    static int[] shoreDistance(boolean[] wet, int reach) {
        int n = wet.length;
        int[] out = new int[n];
        int last = Integer.MIN_VALUE / 2;
        for (int i = 0; i < n; i++) {
            if (wet[i]) last = i;
            out[i] = Math.min(reach + 1, i - last);
        }
        last = Integer.MAX_VALUE / 2;
        for (int i = n - 1; i >= 0; i--) {
            if (wet[i]) last = i;
            out[i] = Math.min(out[i], Math.min(reach + 1, last - i));
        }
        return out;
    }

    // === Noise and hashing ===================================================

    /** A 64-bit mix of the seed, a cell and a salt. */
    static long mix(long seed, int cellX, int cellZ, int salt) {
        long h = seed ^ 0x5DEECE66DL * (salt + 1L);
        h ^= (long) cellX * 0x9E3779B97F4A7C15L;
        h = Long.rotateLeft(h, 29) ^ (long) cellZ * 0xC2B2AE3D27D4EB4FL;
        return fmix(h);
    }

    private static long fmix(long h) {
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        h *= 0xC4CEB9FE1A85EC53L;
        h ^= h >>> 33;
        return h;
    }

    /** A number in 0 to 1 from the seed, a cell and a salt. */
    static double unit(long seed, int cellX, int cellZ, int salt) {
        return (mix(seed, cellX, cellZ, salt) >>> 11) * 0x1.0p-53;
    }

    /** A number in 0 to 1 from a salt and a column, for the block a column takes. */
    public static double roll(long salt, int x, int y, int z) {
        long h = salt ^ (long) x * 0x9E3779B97F4A7C15L;
        h = Long.rotateLeft(h, 31) ^ (long) z * 0xC2B2AE3D27D4EB4FL;
        h = Long.rotateLeft(h, 17) ^ (long) y * 0x165667B19E3779F9L;
        return (fmix(h) >>> 11) * 0x1.0p-53;
    }

    private static double lattice1(long salt, long i) {
        return (fmix(salt ^ i * 0x9E3779B97F4A7C15L) >>> 11) * 0x1.0p-52 - 1.0;
    }

    /** Smooth value noise along a line, -1 to 1, features one unit of {@code t} apart. */
    static double noise1(long salt, double t) {
        long i = (long) Math.floor(t);
        double f = t - i;
        f = f * f * (3.0 - 2.0 * f);
        double a = lattice1(salt, i), b = lattice1(salt, i + 1);
        return a + (b - a) * f;
    }

    private static double lattice2(long salt, long i, long j) {
        return (fmix(salt ^ i * 0x9E3779B97F4A7C15L ^ Long.rotateLeft(j * 0xC2B2AE3D27D4EB4FL, 23)) >>> 11) * 0x1.0p-52 - 1.0;
    }

    /** Smooth value noise over the ground, -1 to 1, features about {@code scale} blocks across. */
    static double noise2(long salt, int x, int z, double scale) {
        double fx = x / scale, fz = z / scale;
        long i = (long) Math.floor(fx), j = (long) Math.floor(fz);
        double ax = fx - i, az = fz - j;
        ax = ax * ax * (3.0 - 2.0 * ax);
        az = az * az * (3.0 - 2.0 * az);
        double a = lattice2(salt, i, j), b = lattice2(salt, i + 1, j), c = lattice2(salt, i, j + 1), d = lattice2(salt, i + 1, j + 1);
        double top = a + (b - a) * ax, bottom = c + (d - c) * ax;
        return top + (bottom - top) * az;
    }
}
