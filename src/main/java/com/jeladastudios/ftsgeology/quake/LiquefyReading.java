// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.panel.GeoMath;

/**
 * The one reading of whether a column's ground liquefies: the shaking's own ({@link Liquefaction#susceptible}) and the
 * live panel's ground tab ({@link Liquefaction#condition}) both come here, so the two can never tell a column apart.
 * Pure: it is handed the column's blocks and the wet round it ({@link Ground}) and decides by
 * {@link GeoMath#liquefies}.
 *
 * <p>The shaking reads quickly: it stops at the first thing that settles the answer (rock on top, too little loose
 * ground, water beside it, a wet biome) and asks the water table for sand and gravel only. The panel reads every part,
 * to show them. The answer is the same either way: each part the quick reading skips could not change it.</p>
 */
public final class LiquefyReading {

    private LiquefyReading() {}

    /** What a block of the column is: open (air or water), loose soil, loose sand (sand, gravel, mud), anything else. */
    public static final int OPEN = 0, SOIL = 1, SAND = 2, SOLID = 3;
    /** How far round the column water beside it is looked for: the squared reach across, and the layers down and up. */
    static final int BESIDE_REACH = 3, BESIDE_SQUARED = 10, BESIDE_DOWN = 2, BESIDE_UP = 1;

    /** The column and the ground round it, as the reading asks for them. */
    public interface Ground {
        /** What the column's block at {@code y} is ({@link #OPEN}, {@link #SOIL}, {@link #SAND}, {@link #SOLID}). */
        int block(int y);

        /** Whether water stands at this offset from the column; false where its chunk is not loaded. */
        boolean water(int dx, int y, int dz);

        /** Whether the biome at the column's top is a wet one (river, lake shore, beach, swamp, alluvial plain). */
        boolean wetland(int top);

        /** How far the water table stands under {@code top}, blocks (less than 0 over it), or {@link Integer#MIN_VALUE} where not known. */
        int tableDepth(int top);
    }

    /**
     * The column's liquefaction inputs and answer, the ground's top at {@code top}. {@code every}: read every part (the
     * panel); otherwise the parts that cannot change the answer are left at no (false, {@link Integer#MIN_VALUE}).
     */
    public static Liquefaction.Condition read(Ground g, int top, boolean every) {
        int loose = 0;
        boolean sandy = false, rockTop = false;
        for (int y = top; y > top - GeoMath.LIQUEFY_DEPTH; y--) {
            int k = g.block(y);
            if (k == SOIL || k == SAND) {
                loose++;
                if (k == SAND) sandy = true;
            } else if (k == SOLID && y >= top - 1) {
                rockTop = true;
                if (!every) break;
            }
        }
        boolean beside = false, wetland = false;
        int depth = Integer.MIN_VALUE;
        if (every || !rockTop && loose >= GeoMath.LIQUEFY_LOOSE) {
            beside = besideWater(g, top);
            if (every || !beside) {
                wetland = g.wetland(top);
                if (every || !wetland && sandy) depth = g.tableDepth(top);
            }
        }
        return new Liquefaction.Condition(loose, sandy, rockTop, beside, wetland, depth,
                GeoMath.liquefies(rockTop, loose, sandy, beside, wetland, depth));
    }

    /**
     * Wet enough to liquefy: water beside the column at the surface, or a wet biome, or, for sand and gravel only
     * ({@code sandy}), the water table within {@link GeoMath#LIQUEFY_WET} blocks of the surface.
     */
    public static boolean wet(Ground g, int top, boolean sandy) {
        if (besideWater(g, top) || g.wetland(top)) return true;
        if (!sandy) return false;
        int depth = g.tableDepth(top);
        return depth != Integer.MIN_VALUE && depth <= GeoMath.LIQUEFY_WET;
    }

    /** Water within reach of the column's top: a river, a lake, the sea beside it. */
    static boolean besideWater(Ground g, int top) {
        for (int dx = -BESIDE_REACH; dx <= BESIDE_REACH; dx++) {
            for (int dz = -BESIDE_REACH; dz <= BESIDE_REACH; dz++) {
                if (dx * dx + dz * dz > BESIDE_SQUARED) continue;
                for (int dy = -BESIDE_DOWN; dy <= BESIDE_UP; dy++) {
                    if (g.water(dx, top + dy, dz)) return true;
                }
            }
        }
        return false;
    }
}
