// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

/**
 * Why a house on a hilltop is shaken harder than one in the valley below it, at the same distance from the fault.
 *
 * <p>Waves coming up under a hill are bent toward its top and pile up there, as light is gathered by a lens: ridge
 * crests and hilltops are shaken harder than the flat ground and the valleys round them. In the 1994 Northridge quake a
 * small hill in Tarzana recorded about 1.8 g, near twice what the flat ground round it had; a ridge crest commonly
 * has one and a half to two times the peak acceleration of its foot, and the more so the higher and steeper it stands
 * over its surroundings (Geli, Bard and Jullien 1988; Rai, Rodriguez-Marek and Asimaki 2017, who read the shaking off
 * a hill's height over the ground round it, its "relative elevation"). Valleys and flat ground are left as they are
 * here: their own shaking is the soft ground's (see {@link SiteResponse#ground}).</p>
 *
 * <p>The game reads a hill the same way: the ground at a place against the mean of the ground in a ring round it,
 * {@link #DIRECTIONS} ways at {@link #RADII} blocks. Up to {@link #FLAT} blocks over its ring a place counts as flat;
 * from there the shaking grows in a straight line to the most the config allows at {@link #FULL} blocks over it (a
 * crest standing three quarters of the inner ring's radius over its surroundings, a steep hill), and no further. In a hollow
 * it is nothing. The most is in Mercalli units: by Worden et al. 2012, MMI = 3.70 log10(PGA) - 1.60 for strong shaking,
 * so one and a half times the acceleration is about +0.65 and twice it +1.1; the default 0.6 is the common crest, a
 * little under one and a half times.</p>
 *
 * <p>Pure: the game's side, where the ground is read, is {@link SiteResponse#relief}.</p>
 */
public final class Topography {

    private Topography() {}

    /** The rings' radii, blocks. */
    public static final int[] RADII = {16, 32};
    /** How many ways each ring is read: the four sides and the four corners. */
    public static final int DIRECTIONS = 8;
    /** Blocks over the ring up to which a place counts as flat. */
    public static final double FLAT = 2.0;
    /** Blocks over the ring at which the increase reaches its most. */
    public static final double FULL = 12.0;
    /** The fewest ring columns kept (read, and their opposite read too) for a reading at all; fewer, and the relief is not known. */
    public static final int FEWEST = 6;

    /**
     * The columns of the rings, {dx, dz} from the middle: for each radius, the four sides and the four corners (a
     * corner as far out as a side, rounded to the nearest block).
     */
    public static int[][] ring() {
        int[][] out = new int[RADII.length * DIRECTIONS][];
        int k = 0;
        for (int r : RADII) {
            for (int i = 0; i < DIRECTIONS; i++) {
                double a = i * (2.0 * Math.PI / DIRECTIONS);
                out[k++] = new int[]{(int) Math.round(r * Math.cos(a)), (int) Math.round(r * Math.sin(a))};
            }
        }
        return out;
    }

    /**
     * The local relief: the ground at the middle less the mean of the ring's ground, blocks; above zero on a hill, below
     * in a hollow. The ring is read in opposite pairs, each column with the one across the middle from it at the same
     * radius ({@link #DIRECTIONS} columns to a radius, as {@link #ring} lays them out): a column not read (NaN) passes
     * over its partner too, so a ring read on its downhill side alone does not make a slope look like a hill. NaN where
     * the middle was not read or fewer than {@link #FEWEST} columns were kept.
     */
    public static double relief(double middle, double[] ring) {
        if (Double.isNaN(middle) || ring == null) return Double.NaN;
        int half = DIRECTIONS / 2;
        double sum = 0.0;
        int n = 0;
        for (int g = 0; g + DIRECTIONS <= ring.length; g += DIRECTIONS) {
            for (int i = 0; i < half; i++) {
                double a = ring[g + i], b = ring[g + i + half];
                if (Double.isNaN(a) || Double.isNaN(b)) continue;
                sum += a + b;
                n += 2;
            }
        }
        return n < FEWEST ? Double.NaN : middle - sum / n;
    }

    /**
     * How much the relief adds to the shaking, in Mercalli units: nothing up to {@link #FLAT} blocks and in a hollow,
     * rising straight to {@code most} at {@link #FULL} blocks, {@code most} beyond. Nothing for an unknown relief (NaN)
     * or a most of zero or less.
     */
    public static double mercalliIncrease(double relief, double most) {
        if (Double.isNaN(relief) || !(most > 0)) return 0.0;
        double t = (relief - FLAT) / (FULL - FLAT);
        return most * Math.max(0.0, Math.min(1.0, t));
    }
}
