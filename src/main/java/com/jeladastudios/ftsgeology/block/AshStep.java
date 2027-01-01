// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.block;

import net.minecraft.util.StringRepresentable;

/**
 * The half step a slope had under its ash. No ash lies on a half block, so the first ash on a step takes the step's own
 * place, as deep as the step was and a layer over it, and the ash keeps in its state which step went under it. When the
 * ash over the step is gone, by the weather, a spade or a lahar, the step is there again and the slope climbs as it did.
 * Without it the step went with the ash and every slope an eruption had greyed came out in whole blocks.
 *
 * <p>What comes back is what lay there: the earth under a grass step (its grass is dead under the ash, and the grass
 * beside it takes it again, the dirt slab's own tick), the coarse earth of a scorched one, or a rock's or a sand's own
 * slab, which is found again by the block it lies on. A spring's crust and its mats are of that last kind, each colour's
 * step on a block of the same colour, so they need no states of their own. Kept apart from the block so its counting can be tested without
 * the game.</p>
 */
public enum AshStep implements StringRepresentable {

    /** No step under it: the ash lies on whole ground, or a player laid it. */
    NONE("none"),
    /** A step of grass or bare earth. */
    EARTH("earth"),
    /** A step scorched before the ash came down on it. */
    SCORCHED("scorched"),
    /** A step of the ground's own rock, sand or clay, or of a spring's crust and mats. */
    ROCK("rock");

    /** Layers of ash as deep as a half step. */
    public static final int LAYERS = 4;

    private final String name;

    AshStep(String name) {
        this.name = name;
    }

    @Override
    public String getSerializedName() {
        return name;
    }

    /** The step a slab of this id is, {@code null} read as none. */
    public static AshStep of(String slab) {
        if (slab == null || slab.isEmpty()) return NONE;
        return switch (slab) {
            case "fts_geology:grass_slab", "fts_geology:dirt_slab" -> EARTH;
            case "fts_geology:coarse_dirt_slab" -> SCORCHED;
            default -> ROCK;
        };
    }

    /** How many of a block's {@code layers} are ash that fell: all of them, or those over the step under it. */
    public int fallen(int layers) {
        return this == NONE ? layers : Math.max(0, layers - LAYERS);
    }

    /** The layers left of {@code layers} with {@code off} of them taken; 0 when the last of the fallen ash is gone. */
    public int less(int layers, int off) {
        int left = fallen(layers) - Math.max(0, off);
        return left <= 0 ? 0 : this == NONE ? left : left + LAYERS;
    }
}
