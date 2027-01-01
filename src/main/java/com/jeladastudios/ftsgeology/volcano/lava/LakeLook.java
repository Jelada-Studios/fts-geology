// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * The face of a crater's lava lake (round 375, the owner's fourth point), with nothing of the game in it, so that it
 * can be tested on its own: which of the molten lava's three looks each column of the lake shows.
 *
 * <p>The owner found the lake a flat orange disc from afar. A real lava lake (Erta Ale, Nyiragongo, Halemaumau in
 * 2008 to 2018) is mostly dark: plates of chilled crust a few metres to tens of metres across ride on it, split by
 * bright cracks where the lava wells through; they are born where the lava wells up, over the feeding conduit, and
 * drift away across the lake to founder at its far shore; along the shore the crust sticks and piles into a dark rim.
 * So here:</p>
 * <ul>
 * <li><b>Upwelling.</b> Within {@link #UPWELL} blocks of the vent: open lava.</li>
 * <li><b>The rim.</b> A column a seeded one to three columns from the lake's shore: hot crust. The rim's seeded width
 *     makes the open lake's shore ragged, not a circle.</li>
 * <li><b>Plates.</b> Elsewhere (round 399: open lava but for a seeded {@link #PLATE_SHARE} of the cells, the
 *     pattern wobbled by {@link #WARP}, a plate by the shore stuck to the rim), cells of a seeded Voronoi pattern some {@link #PLATE} blocks across, crusted lava
 *     (vanilla's magma: black with glowing cracks), split by lines of open lava where two cells meet
 *     ({@link #CRACK}). The pattern drifts from the vent towards the lake's outlet at {@link #DRIFT} blocks a second, so
 *     that the plates move on across the lake as a lake's plates do (some decimetres a second on Erta Ale; here a
 *     tenth of that, so the server rewrites only a few columns at a time).</li>
 * </ul>
 */
public final class LakeLook {

    private LakeLook() {}

    /** The looks, as the molten block's stages: open, crusted, hot crust. */
    public static final int OPEN = 0, CRUSTED = 1, HOT = 2;
    /** Radius of the open upwelling over the vent, blocks. */
    static final double UPWELL = 2.5;
    /** Size of a plate's cell, blocks. */
    static final double PLATE = 7.0;
    /**
     * Share of the cells that carry a plate (round 399, the owner's L5): the rest is open lava. With a plate in every
     * cell the lake was a dark grid split by thin cracks, and the lava poured into it looked set at once.
     */
    static final double PLATE_SHARE = 0.3;
    /** How far the pattern is wobbled, blocks, so the plates are ragged and lie on no lattice (round 399). */
    static final double WARP = 2.5;
    /** Width of the open cracks between plates: where the nearest two cell centres lie within this of each other's distance. */
    static final double CRACK = 1.2;
    /** How fast the plates drift, blocks a second: slow, as the owner asks (round 399; 0.04 before). */
    public static final double DRIFT = 0.012;
    /** The widest the hot crust rim was before round 399, columns; the dome's lid still grows inward over this. */
    public static final int RIM_MOST = 3;
    /**
     * The widest the hot crust rim is, columns (round 399, the owner's L6): a large lake's rim one to six columns
     * wide in seeded bays, so its open face is no circle inside a ring of crust of even width.
     */
    public static final int SHORE_MOST = 6;

    /**
     * The widest the rim of a lake of {@code columns} columns is: a third of its radius, one column at least and
     * {@link #SHORE_MOST} at most, so that a small lake keeps open lava and plates inside its ring of crust.
     */
    public static int rimFor(int columns) {
        double r = Math.sqrt(Math.max(0, columns) / Math.PI);
        return Math.max(1, Math.min(SHORE_MOST, (int) Math.floor(r / 3.0)));
    }

    /** The rim's width at a column, 1 to {@link #SHORE_MOST}: seeded, in patches some four columns long. */
    public static int rimWidth(int x, int z, long seed) {
        // Two scales (round 399, L6): short ragged stretches on long bays, so the open lake's shore is no circle.
        double n = 0.55 * value(x / 3.0, z / 3.0, seed ^ 0x51A7L) + 0.45 * value(x / 9.0, z / 9.0, seed ^ 0x6B2L);
        n = Math.min(0.999, Math.max(0.0, (n - 0.5) * 1.6 + 0.5));
        return 1 + (int) Math.min(SHORE_MOST - 1, Math.floor(n * SHORE_MOST));
    }

    /**
     * The look of column {@code (x, z)} of a lake whose vent is at {@code (vx, vz)}, {@code seconds} into its life
     * (any clock that runs on: the drift is its product with {@link #DRIFT}), the plates drifting along
     * {@code (dirX, dirZ)} (a unit vector, or none), {@code edge} columns from the shore (1 for a shore column; as
     * far as was looked for when no shore is near).
     */
    public static int look(int x, int z, int vx, int vz, double seconds, double dirX, double dirZ, int edge, long seed) {
        return look(x, z, vx, vz, seconds, dirX, dirZ, edge, seed, RIM_MOST);
    }

    /**
     * The same, the rim no wider than {@code rimMost} columns ({@link #rimFor}): a small crater's lake was all rim
     * (round 395: a lake 7 columns across showed 34 of its 35 columns as hot crust), so it looked set.
     */
    public static int look(int x, int z, int vx, int vz, double seconds, double dirX, double dirZ, int edge, long seed,
                           int rimMost) {
        if (edge <= Math.min(rimMost, rimWidth(x, z, seed))) return HOT;
        double dx = x + 0.5 - (vx + 0.5), dz = z + 0.5 - (vz + 0.5);
        if (dx * dx + dz * dz <= UPWELL * UPWELL) return OPEN;
        double d = seconds * DRIFT;
        double wx = x + 0.5 - dirX * d, wz = z + 0.5 - dirZ * d;
        // The wobble rides with the plates, so a plate keeps its ragged shape as it drifts.
        double qx = wx + WARP * 2.0 * (value(wx / 4.0, wz / 4.0, seed ^ 0x3C1L) - 0.5);
        double qz = wz + WARP * 2.0 * (value(wx / 4.0, wz / 4.0, seed ^ 0x5D7L) - 0.5);
        double px = qx / PLATE, pz = qz / PLATE;
        int cx = (int) Math.floor(px), cz = (int) Math.floor(pz);
        double d1 = Double.MAX_VALUE, d2 = Double.MAX_VALUE;
        int nx = cx, nz = cz;
        for (int j = -1; j <= 1; j++) {
            for (int i = -1; i <= 1; i++) {
                int gx = cx + i, gz = cz + j;
                double ox = gx + 0.05 + 0.9 * hash(gx, gz, seed), oz = gz + 0.05 + 0.9 * hash(gx, gz, seed ^ 0x2B1DL);
                double e = Math.hypot(px - ox, pz - oz);
                if (e < d1) {
                    d2 = d1;
                    d1 = e;
                    nx = gx;
                    nz = gz;
                } else if (e < d2) {
                    d2 = e;
                }
            }
        }
        if (hash(nx, nz, seed ^ 0x7E3L) >= PLATE_SHARE) return OPEN;
        if ((d2 - d1) * PLATE < CRACK) return OPEN;
        // A plate by the shore has stuck to the rim: its crust, a ragged bay on the shore, not a ring.
        return edge <= rimMost ? HOT : CRUSTED;
    }

    /** A seeded number in [0, 1) for a lattice point. */
    static double hash(int x, int z, long seed) {
        long h = x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL ^ seed * 0x165667B19E3779F9L;
        h ^= h >>> 29;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 32;
        return (h >>> 11) / (double) (1L << 53);
    }

    /** Smooth seeded value noise in [0, 1). */
    static double value(double x, double z, long seed) {
        int ix = (int) Math.floor(x), iz = (int) Math.floor(z);
        double fx = x - ix, fz = z - iz;
        fx = fx * fx * (3 - 2 * fx);
        fz = fz * fz * (3 - 2 * fz);
        double a = hash(ix, iz, seed), b = hash(ix + 1, iz, seed), c = hash(ix, iz + 1, seed), e = hash(ix + 1, iz + 1, seed);
        return (a + (b - a) * fx) + ((c + (e - c) * fx) - (a + (b - a) * fx)) * fz;
    }

    /**
     * Whether a crater's lake stays molten for good (as Erta Ale's and Nyiragongo's have for decades) rather than
     * crusting over and setting once its vent stops: about one crater in five, seeded by where its floor is.
     */
    public static boolean permanent(int ventX, int ventZ, long worldSeed) {
        return hash(ventX >> 2, ventZ >> 2, worldSeed ^ 0x1A4EL) < 0.2;
    }
}
