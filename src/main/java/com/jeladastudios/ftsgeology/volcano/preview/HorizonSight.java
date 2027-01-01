// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

/**
 * The skyline round an eye, kept so a bomb's smoke behind a hill is hidden however far the hill is (round 259).
 *
 * <p>Under a shader pack the puffs are hidden by the mod's own test of the line from the eye to each of them, and that
 * test read the ground at a dozen or so points along the line, spread out the farther they went: a hundred and fifty
 * blocks apart a kilometre off, so a ridge between two of them was not there, and smoke behind a mountain showed
 * through it. Here the ground is read once round the eye, in {@link #BINS} directions and at points no farther apart
 * than {@link #STEP_SHARE} of their distance, and for each direction and distance the steepest rise of the ground seen
 * so far is kept: a puff is behind the skyline when the line to it climbs less steeply than the ground in front of it.
 * One look-up a puff, whatever its distance; the reading is done a few directions a tick and again when the eye moves.</p>
 */
public final class HorizonSight {

    /** Directions round the eye: half a degree apart. */
    public static final int BINS = 720;
    /** Where the skyline starts, blocks from the eye: nearer, the walk through the blocks round the eye answers. */
    public static final double FROM = 32;
    /** The farthest the skyline is read, blocks. */
    public static final double REACH = 6000;
    /**
     * Points along each direction: a block apart out to {@link #BLOCKWISE} (a wall or a house a few dozen blocks off is
     * a block or two thick), then this share of their distance apart, and never less than {@link #STEP_MIN}.
     */
    static final double STEP_MIN = 2, STEP_SHARE = 0.025, BLOCKWISE = 96;

    /** The distances read along each direction, blocks, nearest first. */
    static final double[] DIST = distances();

    private static double[] distances() {
        java.util.ArrayList<Double> d = new java.util.ArrayList<>();
        for (double x = FROM; x <= REACH; x += step(x)) d.add(x);
        double[] out = new double[d.size()];
        for (int i = 0; i < out.length; i++) out[i] = d.get(i);
        return out;
    }

    /** How far on from a point at {@code d} the next is read, blocks. */
    static double step(double d) {
        return d < BLOCKWISE ? 1 : Math.max(STEP_MIN, d * STEP_SHARE);
    }

    /** For each direction and point: the steepest rise of the ground from the eye up to that point (dy / distance). */
    private final float[] steepest = new float[BINS * DIST.length];
    /** And the distance of the ground that rise is to, blocks. */
    private final float[] at = new float[BINS * DIST.length];
    private final boolean[] read = new boolean[BINS];
    private int readCount;
    private double ex = Double.NaN, ey, ez;

    /** The eye the skyline is read for. */
    public double eyeX() { return ex; }
    public double eyeY() { return ey; }
    public double eyeZ() { return ez; }

    /** Starts reading the skyline round a new eye: nothing is known until the directions are read again. */
    public void restart(double x, double y, double z) {
        ex = x;
        ey = y;
        ez = z;
        java.util.Arrays.fill(read, false);
        readCount = 0;
    }

    /** Whether every direction has been read for this eye. */
    public boolean complete() {
        return readCount == BINS && !Double.isNaN(ex);
    }

    /** The next direction still to read, or -1. */
    public int nextUnread() {
        if (Double.isNaN(ex)) return -1;
        for (int b = 0; b < BINS; b++) if (!read[b]) return b;
        return -1;
    }

    /** Reads one direction's ground. Unknown ground (NaN) hides nothing. */
    public void readBin(int bin, CalderaSight.Ground ground) {
        double angle = (bin + 0.5) * (2 * Math.PI / BINS);
        double ux = Math.cos(angle), uz = Math.sin(angle);
        float best = Float.NEGATIVE_INFINITY, bestAt = 0;
        int base = bin * DIST.length;
        for (int k = 0; k < DIST.length; k++) {
            double d = DIST[k];
            double g = ground.at(ex + ux * d, ez + uz * d);
            if (!Double.isNaN(g)) {
                float rise = (float) ((g - ey) / d);
                if (rise > best) {
                    best = rise;
                    bestAt = (float) d;
                }
            }
            steepest[base + k] = best;
            at[base + k] = bestAt;
        }
        if (!read[bin]) {
            read[bin] = true;
            readCount++;
        }
    }

    /**
     * How much of a puff is in sight past the skyline, 0 to 1, or NaN where the skyline does not answer (its direction
     * not read yet, or the puff nearer than {@link #FROM}). As {@link CalderaSight#visibility}: the ground has to
     * stand over the line by about the puff's own breadth to hide it all, and a puff fades as the line nears the ground.
     */
    public float visibility(double tx, double ty, double tz, double radius) {
        return visibility(tx, ty, tz, radius, ex, ey, ez);
    }

    /**
     * As {@link #visibility(double, double, double, double)} from an eye a few blocks from the one the skyline was read
     * for (the player moved since): the line is the present eye's, and each rise of the ground is taken from the present
     * eye's height ({@code (ground - eye) / distance} shifts by the climb over the distance).
     */
    public float visibility(double tx, double ty, double tz, double radius, double px, double py, double pz) {
        if (Double.isNaN(ex)) return Float.NaN;
        double dx = tx - px, dz = tz - pz;
        double flat = Math.sqrt(dx * dx + dz * dz);
        // The ground just under the puff is not in front of it.
        double end = flat - Math.max(6, flat * 0.02);
        if (end < FROM) return Float.NaN;
        double angle = Math.atan2(dz, dx);
        if (angle < 0) angle += 2 * Math.PI;
        int bin = Math.min(BINS - 1, (int) (angle / (2 * Math.PI / BINS)));
        if (!read[bin]) return Float.NaN;
        int k = indexBefore(end);
        if (k < 0) return 1;
        float stored = steepest[bin * DIST.length + k];
        if (stored == Float.NEGATIVE_INFINITY) return 1;
        double occluder = at[bin * DIST.length + k];
        double rise = stored - (py - ey) / occluder;
        double line = (ty - py) / flat;
        double length = Math.sqrt(flat * flat + (ty - py) * (ty - py));
        double breadth = Math.max(0, radius) / length;
        double soft = Math.max(CalderaSight.softness(occluder) / occluder, breadth);
        double over = (rise - line) / soft;
        if (over >= 0.5) return 0;
        double t = Math.max(0, Math.min(1, 0.5 - over));
        return (float) (t * t * (3 - 2 * t));
    }

    /** The last point read at or before a distance, or -1. */
    static int indexBefore(double d) {
        int lo = 0, hi = DIST.length - 1, found = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (DIST[mid] <= d) {
                found = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return found;
    }
}
