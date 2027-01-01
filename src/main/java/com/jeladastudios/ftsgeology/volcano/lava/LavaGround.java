// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * Where the ground is, for the lava model. In the game the driver answers from the world (heightmap, then down
 * through air, plants, snow and tree parts, with partial basalt layers counting their eighths); in tests a plane, a
 * staircase or a pit answers. The model asks once per cell, the first time lava could reach it, and never again while
 * the flow lives.
 */
@FunctionalInterface
public interface LavaGround {

    /**
     * Top of the ground at a block column, in metres on the same vertical scale as the cell size (10 m a block in the
     * mod's own worlds), or {@code Double.NaN} when the column cannot be read now (its chunk is not in memory). Lava
     * does not flow into a column that cannot be read.
     */
    double top(int x, int z);
}
