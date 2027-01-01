// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * How high a lava flow's vent fountains (round 375, the owner's sixth point), with nothing of the game in it.
 *
 * <p>A Hawaiian fountain's height grows with the rate the vent pours, as the gas that drives it comes up with the
 * lava (Head and Wilson 1987: the height goes with the square of the exit speed). Pu'u O'o's episodes of 1983 to 1986
 * poured some 100 to 300 m3/s from fountains 200 to 400 m high, and a fissure feeding a sheet at ten or twenty m3/s
 * plays some tens of metres (Wolfe et al. 1988, recalled, not read this round). A power law through those,
 * {@code H = 15 q^0.6} m, gives 76 m at the default 15 m3/s and 360 m at 200 m3/s. The kind of lava scales it: a hot
 * fluid basalt lets its gas go freely and fountains a third higher; a viscous basaltic andesite only spatters, at
 * three tenths of the height.</p>
 */
public final class Fountain {

    private Fountain() {}

    /** Metres of fountain at one m3/s, and the power of the rate. */
    static final double AT_ONE = 15.0, POWER = 0.6;

    /** The fountain's height in blocks for a vent pouring {@code q} m3/s of this lava, {@code metresPerBlock} a block. */
    public static double blocks(double q, LavaType type, double metresPerBlock) {
        if (!(q > 0)) return 0.0;
        double kind = type == LavaType.FLUID_BASALT ? 1.3 : type == LavaType.BASALTIC_ANDESITE ? 0.3 : 1.0;
        return AT_ONE * Math.pow(q, POWER) * kind / metresPerBlock;
    }
}
