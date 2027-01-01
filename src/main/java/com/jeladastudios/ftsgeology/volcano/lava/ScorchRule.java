// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * How far past a flow's edge the lava's heat browns the ground, pure: a seeded one to three columns, the same for two by
 * two columns, so the ring is ragged and never a line. The fissure's dressing had it since it was made; since round 406
 * the flow model's lava scorches its rim by the same rule as it stands there molten ({@code LavaTouch}).
 */
public final class ScorchRule {

    private ScorchRule() {}

    /** The furthest a column of lava scorches, columns, and the most the ground may lie over its top or under its foot. */
    public static final int MOST = 3;
    /** Ticks a column has held lava when it scorches round itself: a front moving on has covered its own way by then. */
    public static final int AFTER = 60;

    /** The columns the lava at {@code (x, z)} scorches out to: 1 to {@link #MOST}. */
    public static int reach(int x, int z) {
        return 1 + Math.floorMod((x >> 1) * 31 + (z >> 1) * 17, MOST);
    }

    /** Whether a column {@code dx, dz} away lies within {@code reach}, the lava's own column aside. */
    public static boolean within(int dx, int dz, int reach) {
        return (dx != 0 || dz != 0) && dx * dx + dz * dz <= reach * reach;
    }

    /** Whether ground at {@code y} is near enough in height to lava standing from {@code foot} to {@code top}. */
    public static boolean level(int y, int foot, int top) {
        return y >= foot - 1 - MOST && y <= top + MOST;
    }
}
