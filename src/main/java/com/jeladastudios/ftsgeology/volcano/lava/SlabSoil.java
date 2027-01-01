// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * The half steps of soil a lava flow's edge scorches and the weather gives back (round 402): the pure rule, by block
 * id, kept apart so it can be tested without a world. A flow scorches the grass and dirt just past its edge to coarse
 * dirt (LavaDress), and the coarse dirt loosens to dirt beside grass, which the grass takes again (LavaWeathering).
 * The relief world's grass half steps go the same way in their own forms: a grass slab or a dirt slab scorched is a
 * coarse dirt slab, a coarse dirt slab loosens to a dirt slab, and the grass near a dirt slab takes it back to a grass
 * slab (the dirt slab's own tick). Asked by id, so the lava needs no slab of its own: where a world's mod set has no
 * such slabs, nothing changes. The slab's half and its water are kept by the caller.
 */
public final class SlabSoil {

    private SlabSoil() {}

    public static final String GRASS = "fts_geology:grass_slab", DIRT = "fts_geology:dirt_slab",
            COARSE = "fts_geology:coarse_dirt_slab";

    /** The slab a scorched slab of this id becomes, or null where the lava's edge leaves it. */
    public static String scorched(String id) {
        return GRASS.equals(id) || DIRT.equals(id) ? COARSE : null;
    }

    /** The slab a weathered slab of this id loosens to, or null where it is no coarse dirt slab. */
    public static String loosened(String id) {
        return COARSE.equals(id) ? DIRT : null;
    }

    /** Whether a slab of this id is grass, for the weather's "grass near" (as a grass block is). */
    public static boolean grass(String id) {
        return GRASS.equals(id);
    }

    /** Whether a slab of this id is soil: natural ground for the weather's open edge, as dirt is. */
    public static boolean soil(String id) {
        return GRASS.equals(id) || DIRT.equals(id) || COARSE.equals(id);
    }
}
