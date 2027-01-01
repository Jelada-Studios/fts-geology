// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

/**
 * Which built blocks under a column make its footing, the one reading the shaking ({@link Structural#groundwork}), the
 * experiment's house record ({@code footing_depth}) and the risk score's h ({@link Structural#footingDepth}) all share.
 * Pure: it is handed what each block round the column is ({@link Cells}) and gives back how far up the footing goes.
 *
 * <p>A footing is a run of built blocks over the natural ground, each standing in the ground: on all four sides of it
 * natural ground or another block of footing (stone, brick, concrete or metal), never air, water, a plant or other
 * built work, nor a block in a chunk not loaded. A wide slab of footing is so buried at its edges only, and its inner
 * blocks through their neighbours.</p>
 *
 * <p><b>The floor is never footing.</b> The run ends at the first block that does not stand in the ground. Where that
 * block is the building's own (a wooden floor, a wall's first block) it is the floor, and the whole run under it
 * counts. Where open air stands over the run (a room or the sky over a slab laid in the ground), the run's top layer is
 * the floor and does not count. Only that one layer is ever taken away, so a stair down to a cellar, a trench or a
 * terrace face beside a deep footing leaves its buried layers counted. In normal play: a house whose floor is a
 * concrete slab, laid on the ground or flush in it, gains nothing from the slab, and footing dug in under its floor
 * counts. What this cannot tell from a floor: walls set on the slab's edge stand on its strip, which counts one block
 * under the walls only; and a floor of another block (planks, a carpet wall to wall) over a slab makes the slab read
 * as footing there, one block, whether the slab lies in the ground or on it.</p>
 *
 * <p>A seismic isolator in the run is read here as a block of footing (the blocks beside it stay buried), but the
 * counting leaves it out ({@link Structural#isolator}): its work is the isolation's.</p>
 */
public final class FootingRule {

    private FootingRule() {}

    /**
     * What a block is to the rule: open (air, water, or a block no one built with nothing to stand on: a plant, a thin
     * snow layer, a carpet), natural ground, built footing, other built, or not known (in a chunk not loaded, never
     * read). Only natural ground and footing keep a block beside them buried.
     */
    public static final int OPEN = 0, GROUND = 1, FOOTING = 2, BUILT = 3, UNKNOWN = 4;
    /** The highest a footing is followed up from the ground: twice the blocks the shaking credits. */
    public static final int REACH = Structural.FOOTING_MOST * 2;

    /** The blocks round a column, from the column's own block ({@code dx}, {@code dz} 0), as the rule sees them. */
    @FunctionalInterface
    public interface Cells {
        int at(int dx, int y, int dz);
    }

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /**
     * The column's built run and its footing, over the natural ground's top {@code ground}: {end, top}. {@code end} is
     * the first block over the run of built blocks standing in the ground (where the shaking looks for a course and
     * bracing); the footing is the run's blocks under {@code top}, from {@code ground + 1} up, the floor and all over
     * it left out.
     */
    public static int[] span(Cells c, int ground) {
        int end = ground + 1;
        for (; end <= ground + REACH; end++) {
            int k = c.at(0, end, 0);
            if ((k != FOOTING && k != BUILT) || !buried(c, end)) break;
        }
        // The floor: the block ending the run, or the run's own top layer where open air stands over it.
        int top = end;
        if (end - 1 > ground && c.at(0, end, 0) == OPEN) top = end - 1;
        return new int[]{end, top};
    }

    /** Whether the column's block at {@code y} stands in the ground: natural ground or footing on all four sides. */
    static boolean buried(Cells c, int y) {
        for (int[] d : SIDES) {
            int k = c.at(d[0], y, d[1]);
            if (k != GROUND && k != FOOTING) return false;
        }
        return true;
    }
}
