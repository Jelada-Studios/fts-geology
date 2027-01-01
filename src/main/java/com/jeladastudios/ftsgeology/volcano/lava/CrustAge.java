// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * How fast the glowing crust of set lava goes cold into its rock (round 394, T8): crust in minutes, rock in a few game
 * days. Pure, so it can be tested on its own; {@code block.CoolingCrustBlock} asks it on each random tick.
 */
public final class CrustAge {

    private CrustAge() {}

    /** Game ticks in a game day. */
    public static final double DAY_TICKS = 24000.0;
    /** Blocks in a chunk section: a random tick picks one of them, randomTickSpeed times a tick. */
    public static final double SECTION_BLOCKS = 4096.0;

    /**
     * The chance a random tick turns an ageing crust to its rock: one in the random ticks a block gets in {@code days}
     * game days at the level's random tick speed (a block gets one every 4096 / speed game ticks on average), times the
     * timelapse factor; at most 1. Was one in 20, about a game day at speed 3.
     */
    public static double coldChance(double days, int tickSpeed, int lapse) {
        double ticksPerDay = DAY_TICKS * Math.max(1, tickSpeed) / SECTION_BLOCKS;
        return Math.min(1.0, Math.max(1, lapse) / (ticksPerDay * Math.max(0.01, days)));
    }

    /** Game days a crust takes on average at this chance and tick speed: the inverse, for the tests and the status. */
    public static double meanDays(double chance, int tickSpeed) {
        return 1.0 / (chance * DAY_TICKS * Math.max(1, tickSpeed) / SECTION_BLOCKS);
    }
}
