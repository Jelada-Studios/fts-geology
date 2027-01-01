// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

/**
 * An island's columns by chunk, with what each one's place decides kept ({@link IslandShape#column}), so that a whole
 * chunk's heights for a new crest cost some microseconds. A chunk's numbers are worked out the first time it is asked;
 * a few megabytes for the largest island, and let go with it.
 */
public final class IslandField {

    private final IslandShape.Plan plan;
    private final IslandBudget.Bed bed;
    /** The first chunk each way and how many. */
    final int cx0, cz0, nx, nz;
    private final float[][] cells;

    public IslandField(IslandShape.Plan plan, IslandBudget.Bed bed, double foot) {
        this.plan = plan;
        this.bed = bed;
        int half = (int) Math.ceil(foot);
        cx0 = (plan.x() - half) >> 4;
        cz0 = (plan.z() - half) >> 4;
        nx = ((plan.x() + half) >> 4) - cx0 + 1;
        nz = ((plan.z() + half) >> 4) - cz0 + 1;
        cells = new float[nx * nz][];
    }

    public int chunks() {
        return nx * nz;
    }

    public int chunkX(int i) {
        return cx0 + i / nz;
    }

    public int chunkZ(int i) {
        return cz0 + i % nz;
    }

    /** The number of a chunk, or -1 outside the square. */
    public int index(int cx, int cz) {
        int a = cx - cx0, b = cz - cz0;
        return a < 0 || b < 0 || a >= nx || b >= nz ? -1 : a * nz + b;
    }

    /**
     * The heights of a chunk's 256 columns, blocks over the sea, by rows of x, into {@code out}; the sea's floor where
     * the island does not reach. Returns the highest rise over the floor.
     */
    public double heights(int i, double crest, double open, double[] out) {
        int x0 = chunkX(i) << 4, z0 = chunkZ(i) << 4;
        float[] c = cells[i];
        if (c == null) {
            c = new float[256 * IslandShape.SIZE];
            for (int a = 0; a < 16; a++) {
                for (int b = 0; b < 16; b++) IslandShape.column(plan, x0 + a, z0 + b, c, (a * 16 + b) * IslandShape.SIZE);
            }
            cells[i] = c;
        }
        double most = 0;
        for (int a = 0; a < 16; a++) {
            for (int b = 0; b < 16; b++) {
                double floor = bed.at(x0 + a, z0 + b);
                double t = IslandShape.top(plan, c, (a * 16 + b) * IslandShape.SIZE, floor, crest, open);
                out[a * 16 + b] = t;
                most = Math.max(most, t - floor);
            }
        }
        return most;
    }
}
