// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.util.ValueNoise;

/**
 * How snow gives way towards warm ground, as numbers on a grid of columns: heights in eighths of a block, as a layer of
 * snow is one. Nothing here reads a world, so the shape can be tried on made up land ({@link SnowBelt} lays it).
 *
 * <p>Next to the warm ground a few columns are bare, more in one place and fewer in the next ({@link #fringe}). From
 * there the snow comes up by about an eighth a block until it is as deep as it lay. What is taken off a column is worked
 * out from the walls the snow stands in round the bare ground: each of them lowers the snow round it by a cone, highest
 * at the wall and falling away with distance, and a column takes the deepest of the cones over it. So the snow keeps the
 * fall of the land under it, the taking off never changes by more than a step or so from a column to the next, and where
 * the snow already lies level with the warm ground nothing is taken at all.</p>
 */
public final class SnowThinning {

    private SnowThinning() {}

    /** The farthest a wall lowers the snow, in blocks: a whole block of it at the gentlest slope. */
    public static final int REACH = 11;
    /** The widest the bare fringe gets, in blocks. */
    public static final double FRINGE = 2.6;
    /** The most one wall takes off, in eighths: a wall higher than a block is the land's own. */
    static final int MOST = 8;

    /** How far round warm ground its height holds the snow up, in blocks. */
    private static final int HOLD = 4;

    /** What a column of the grid is: nothing to do with it, snow, warm ground. */
    public static final byte OTHER = 0, SNOW = 1, WARM = 2, BARE = 3;

    /** How far from warm ground a column still lies bare, in blocks: 0 to {@link #FRINGE}, in patches a few blocks wide. */
    public static double fringe(int x, int z) {
        double n = 0.5 + 0.5 * ValueNoise.noise(x + 911, z - 4057, 5.0);
        return FRINGE * Math.max(0.0, Math.min(1.0, n));
    }

    /** How fast the snow comes up from the bare ground, eighths a block: slowly here and faster there. */
    static double climb(int x, int z) {
        return 1.0 + 0.2 * Math.max(-1.0, Math.min(1.0, ValueNoise.noise(x - 2309, z + 777, 14.0)));
    }

    /** The most layers that may lie at a distance from warm ground, 0 to 8: what falling snow fills the belt up to. */
    public static int most(int x, int z, double distance) {
        double off = distance - fringe(x, z);
        return off <= 0 ? 0 : (int) Math.max(1, Math.min(8, Math.floor(off * climb(x, z))));
    }

    /**
     * Works out a grid of {@code w} by {@code h} columns (index {@code i * h + j}, its corner at {@code x0, z0}).
     * {@code kind} comes in with {@link #SNOW} and {@link #WARM} and goes out with the fringe marked {@link #BARE};
     * {@code top} is each column's surface, {@code block} the top of the block its layers of snow lie on and {@code base}
     * the top of the ground under all its snow, in eighths.
     *
     * @return the surface every column is to have, in eighths; as it was where nothing is taken off
     */
    public static int[] plan(int x0, int z0, int w, int h, byte[] kind, int[] top, int[] block, int[] base) {
        int[] out = top.clone();
        int near = (int) Math.ceil(FRINGE);
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < h; j++) {
                int c = i * h + j;
                if (kind[c] != SNOW) continue;
                double f = fringe(x0 + i, z0 + j);
                search:
                for (int a = Math.max(0, i - near); a <= Math.min(w - 1, i + near); a++) {
                    for (int b = Math.max(0, j - near); b <= Math.min(h - 1, j + near); b++) {
                        if (kind[a * h + b] != WARM || Math.hypot(a - i, b - j) > f) continue;
                        kind[c] = BARE;
                        // The block the snow lay on stays, as under the crust, and is turned to earth.
                        out[c] = Math.max(base[c], block[c]);
                        break search;
                    }
                }
            }
        }
        double[] off = new double[w * h];
        // How low the snow may get beside a piece of warm ground: where the crust climbs a block, the wall round its lower
        // part took the snow beside the upper part down under it.
        int[] low = new int[w * h];
        java.util.Arrays.fill(low, Integer.MIN_VALUE);
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < h; j++) {
                int c = i * h + j;
                if (kind[c] != WARM && kind[c] != BARE) continue;
                for (int a = Math.max(0, i - HOLD); a <= Math.min(w - 1, i + HOLD); a++) {
                    for (int b = Math.max(0, j - HOLD); b <= Math.min(h - 1, j + HOLD); b++) {
                        if (kind[a * h + b] == SNOW) low[a * h + b] = Math.max(low[a * h + b], out[c] - (int) Math.round(2 * Math.hypot(a - i, b - j)));
                    }
                }
                int wall = 0;
                for (int a = Math.max(0, i - 1); a <= Math.min(w - 1, i + 1); a++) {
                    for (int b = Math.max(0, j - 1); b <= Math.min(h - 1, j + 1); b++) {
                        if (kind[a * h + b] == SNOW) wall = Math.max(wall, Math.min(MOST, top[a * h + b] - out[c]));
                    }
                }
                // Two eighths is as low as the belt itself ends: a belt looked at again stays as it is.
                if (wall <= 2) continue;
                for (int a = Math.max(0, i - REACH); a <= Math.min(w - 1, i + REACH); a++) {
                    for (int b = Math.max(0, j - REACH); b <= Math.min(h - 1, j + REACH); b++) {
                        int p = a * h + b;
                        if (kind[p] != SNOW) continue;
                        double d = wall - 1 - (Math.hypot(a - i, b - j) - 1) * climb(x0 + a, z0 + b);
                        if (d > off[p]) off[p] = d;
                    }
                }
            }
        }
        for (int p = 0; p < off.length; p++) {
            if (kind[p] == SNOW && off[p] > 0) out[p] = Math.min(top[p], Math.max(low[p], Math.max(base[p], top[p] - (int) Math.round(off[p]))));
        }
        return out;
    }
}
