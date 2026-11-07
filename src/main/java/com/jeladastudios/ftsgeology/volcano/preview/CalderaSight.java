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

    private CalderaSight() {}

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
        double dx = tx - ex, dy = ty - ey, dz = tz - ez;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double end = length - Math.max(6, length * 0.02);
        if (end <= from || Math.min(ey, ty) > ceiling) return 1;
        double worst = Double.NEGATIVE_INFINITY;
        int samples = Math.max(6, Math.min(SAMPLES, 4 + (int) ((end - from) / 100)));
        for (int k = 0; k < samples; k++) {
            // Closer together near the eye: from + (end - from) * s^1.6.
            double s = (k + 0.5) / samples;
            double along = from + (end - from) * Math.pow(s, 1.6);
            double f = along / length;
            double y = ey + dy * f;
            // The rest of the line is over every hill.
            if (Math.min(y, ty) > ceiling) break;
            double g = ground.at(ex + dx * f, ez + dz * f);
            if (Double.isNaN(g)) continue;
            double over = (g - y) / softness(along);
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
     * CalderaGround lays them out), read between with a bilinear blend; NaN off the square.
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
            for (short h : heights) top = Math.max(top, h);
            this.highest = top;
        }

        /** The highest height on the square. */
        public int highest() {
            return highest;
        }

        @Override
        public double at(double x, double z) {
            double gx = (x - ox) / cell + (cells - 1) / 2.0, gz = (z - oz) / cell + (cells - 1) / 2.0;
            if (gx < 0 || gz < 0 || gx > cells - 1 || gz > cells - 1) return Double.NaN;
            if (cells == 1) return heights[0];
            int i = Math.min(cells - 2, (int) gx), j = Math.min(cells - 2, (int) gz);
            double fx = gx - i, fz = gz - j;
            double a = heights[j * cells + i], b = heights[j * cells + i + 1];
            double c = heights[(j + 1) * cells + i], d = heights[(j + 1) * cells + i + 1];
            return (a + (b - a) * fx) * (1 - fz) + (c + (d - c) * fx) * fz;
        }
    }
}
