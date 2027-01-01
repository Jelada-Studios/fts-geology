// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * Whether a volcano still has lava under it, when its vent is not open lava (round 406). A caldera's and a fissure's
 * core have one lava cell beside them, the vent over them, and that cell is part of the lake: once the quiet lake had
 * crusted over, or the flow model had left set rock in it, the core found no lava anywhere round it and never erupted
 * again. A crust the volcano itself made, and what its own flow left, is a lid with lava under it; what a player dug
 * out or put there is not. Pure, so its cases can be tested.
 */
public final class VentFeed {

    private VentFeed() {}

    /**
     * @param open    lava stands beside the core
     * @param crusted the vent is a cell of the crust this volcano's lake was given ({@code crustCells})
     * @param poured  an eruption's lava went through the flow model here, and nobody has dug the vent out since
     * @param built   a player's block, or one that is no ground, stands in the vent
     */
    public static boolean fed(boolean open, boolean crusted, boolean poured, boolean built) {
        return open || (crusted || poured) && !built;
    }

    /**
     * Whether an old save's volcano, which did not keep {@code poured}, had an eruption through the flow model: the
     * tick its last one was seeded from is saved.
     */
    public static boolean pouredBefore(long modelSeedTick) {
        return modelSeedTick != 0L;
    }
}
