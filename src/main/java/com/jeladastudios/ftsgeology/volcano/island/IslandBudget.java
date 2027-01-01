// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

/**
 * How many blocks an island takes for each height of its crest (round 409), and so how high the crest stands once a
 * number of blocks is laid. An eruption throws out rock at a steady rate, not height: a cone twice as high takes some
 * eight times the rock, so an island fed steadily grows fast at first and slower and slower. Nothing else is written
 * about its height anywhere. With a steady rate the peak then goes as the time to the power 0.6 to 0.7, and Surtsey's
 * was measured to go as its power 0.62.
 *
 * <p>Worked out once for an island over its own sea floor, on every fourth block each way: a few thousand columns times
 * fifty heights, some tens of milliseconds, off the server thread. The floor is kept as it was read before the first
 * block was laid: afterwards it lies buried.</p>
 */
public final class IslandBudget {

    /** Blocks between the columns the volume is summed on, and what one of them stands for. */
    public static final int STEP = 4;
    private static final double AREA = STEP * STEP;
    /** How far over the sea's floor the first crest is, blocks. */
    private static final double FIRST = 3;

    /** The sea's floor on a square of points {@link #STEP} blocks apart, blocks over the sea, the corner first, by rows of x. */
    public static final class Bed {
        final int x0, z0, n;
        final short[] h;

        public Bed(int x0, int z0, int n, short[] h) {
            this.x0 = x0;
            this.z0 = z0;
            this.n = n;
            this.h = h;
        }

        /** The square an island needs, its corner on a whole number of steps. */
        public static Bed empty(IslandShape.Plan p) {
            int half = p.reach();
            int x0 = Math.floorDiv(p.x() - half, STEP) * STEP, z0 = Math.floorDiv(p.z() - half, STEP) * STEP;
            int n = (2 * half) / STEP + 2;
            return new Bed(x0, z0, n, new short[n * n]);
        }

        public int size() {
            return n;
        }

        public int x(int i) {
            return x0 + i * STEP;
        }

        public int z(int j) {
            return z0 + j * STEP;
        }

        public void set(int i, int j, int height) {
            h[i * n + j] = (short) height;
        }

        public short[] raw() {
            return h;
        }

        public int cornerX() {
            return x0;
        }

        public int cornerZ() {
            return z0;
        }

        /** The floor between the points, blocks over the sea. */
        public double at(int x, int z) {
            double fx = Math.max(0, Math.min(n - 1.001, (x - x0) / (double) STEP));
            double fz = Math.max(0, Math.min(n - 1.001, (z - z0) / (double) STEP));
            int i = (int) fx, j = (int) fz;
            double ax = fx - i, az = fz - j;
            return (h[i * n + j] * (1 - ax) + h[(i + 1) * n + j] * ax) * (1 - az)
                    + (h[i * n + j + 1] * (1 - ax) + h[(i + 1) * n + j + 1] * ax) * az;
        }
    }

    /** What an island is at one height of its crest: blocks laid, those of them over the sea, its dry ground and its peak. */
    public record Stand(double crest, double blocks, double dry, double area, double peak) {
        /** The half width of a disc as large as its dry ground. */
        public double radius() {
            return Math.sqrt(area / Math.PI);
        }
    }

    private final Stand[] stands;
    private final double foot;

    /** Sums the island of a plan over a floor. The breach stands open all the way up ({@link IslandShape}). */
    public IslandBudget(IslandShape.Plan p, Bed bed) {
        int n = bed.n, cells = n * n;
        float[] c = new float[cells * IslandShape.SIZE];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) IslandShape.column(p, bed.x(i), bed.z(j), c, (i * n + j) * IslandShape.SIZE);
        }
        double first = Math.min(-p.depth() + FIRST, p.end() - 1);
        int count = (int) Math.ceil(p.end() - first) + 1;
        stands = new Stand[count + 1];
        stands[0] = new Stand(first - 1, 0, 0, 0, -p.depth());
        double[] high = new double[cells];
        for (int i = 0; i < cells; i++) high[i] = bed.h[i];
        double reach2 = 0;
        for (int s = 0; s < count; s++) {
            double crest = Math.min(p.end(), first + s), blocks = 0, dry = 0, area = 0, peak = -1e9;
            for (int i = 0; i < cells; i++) {
                double was = high[i];
                double t = IslandShape.top(p, c, i * IslandShape.SIZE, bed.h[i], crest, 1.0);
                if (t > was) high[i] = was = t;
                long h = Math.round(was);
                blocks += h - bed.h[i];
                if (h >= 1) {
                    dry += h;
                    area++;
                }
                if (h > peak) peak = h;
                if (s == count - 1 && h > bed.h[i]) {
                    double dx = bed.x(i / n) - p.x(), dz = bed.z(i % n) - p.z();
                    reach2 = Math.max(reach2, dx * dx + dz * dz);
                }
            }
            stands[s + 1] = new Stand(crest, blocks * AREA, dry * AREA, area * AREA, peak);
        }
        foot = Math.sqrt(reach2) + STEP;
    }

    /** How far from the vent its foot reaches when it is done, blocks. */
    public double foot() {
        return foot;
    }

    /** Every height summed, lowest first. */
    public Stand[] stands() {
        return stands.clone();
    }

    /** The blocks a whole island takes. */
    public double all() {
        return stands[stands.length - 1].blocks;
    }

    /** What it is at its end, the breach still open. */
    public Stand last() {
        return stands[stands.length - 1];
    }

    /** The blocks laid when the crest stands at {@code crest}. */
    public double blocks(double crest) {
        if (crest <= stands[0].crest) return 0;
        for (int i = 1; i < stands.length; i++) {
            if (crest <= stands[i].crest) {
                double t = (crest - stands[i - 1].crest) / (stands[i].crest - stands[i - 1].crest);
                return stands[i - 1].blocks + t * (stands[i].blocks - stands[i - 1].blocks);
            }
        }
        return all();
    }

    /** How high the crest stands once {@code blocks} are laid: the other way round. */
    public double crest(double blocks) {
        if (blocks <= 0) return stands[0].crest;
        for (int i = 1; i < stands.length; i++) {
            if (blocks <= stands[i].blocks) {
                double d = stands[i].blocks - stands[i - 1].blocks;
                double t = d <= 0 ? 1 : (blocks - stands[i - 1].blocks) / d;
                return stands[i - 1].crest + t * (stands[i].crest - stands[i - 1].crest);
            }
        }
        return last().crest;
    }

    /** The island at {@code crest}, between the heights summed. */
    public Stand at(double crest) {
        if (crest <= stands[0].crest) return stands[0];
        for (int i = 1; i < stands.length; i++) {
            if (crest <= stands[i].crest) {
                Stand a = stands[i - 1], b = stands[i];
                double t = (crest - a.crest) / (b.crest - a.crest);
                return new Stand(crest, a.blocks + t * (b.blocks - a.blocks), a.dry + t * (b.dry - a.dry),
                        a.area + t * (b.area - a.area), a.peak + t * (b.peak - a.peak));
            }
        }
        return last();
    }
}
