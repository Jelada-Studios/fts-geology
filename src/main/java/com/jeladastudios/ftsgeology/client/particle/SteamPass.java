// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.particle;

import com.jeladastudios.ftsgeology.config.ClientConfig;

/**
 * Which of the particle passes a geyser's steam column is drawn in, and the light it is drawn with.
 *
 * <p>Clouds, the mod's own and vanilla's, are drawn after the particles and tested against the depth they find there. A
 * pass that writes no depth lets a cloud behind the column paint over it; a pass that writes depth keeps the column in
 * front. The game's translucent particles write depth, but they also take the terrain fog, which ends at the render
 * distance: a large geyser is drawn from further off than that, and past the fog's end its column is the colour of the
 * sky and cannot be seen at all. So the automatic choice, with no shader pack, is the game's translucent pass with the
 * fog pushed back while it draws, as the volcanoes' far smoke has it: depth like the game's, distance like the smoke's.
 * Under a shader pack the pack draws the fog and the particles its own way, so there the plain game pass is left alone.</p>
 *
 * <p>This is pure choice and arithmetic, independent of the particle engine, so it can be tested on its own.</p>
 */
public enum SteamPass {
    /** The soft pass: the far fog, no depth written. A cloud behind the column paints over it. */
    SOFT,
    /** The game's own translucent particle pass, fog and all. */
    VANILLA,
    /** The game's translucent pass, depth written as there, with the far fog of the volcanoes' smoke while the air is open. */
    VANILLA_FAR_FOG;

    /** The pass for the client's setting, and whether a shader pack is drawing the world. */
    public static SteamPass choose(ClientConfig.SteamShaderMode mode, boolean shaderPack) {
        return switch (mode) {
            case AUTO -> shaderPack ? VANILLA : VANILLA_FAR_FOG;
            case VANILLA -> VANILLA;
            case CUSTOM -> SOFT;
        };
    }

    /** Where a packed light value keeps its sky light, as the game packs it (block light four bits up, sky twenty). */
    private static final int SKY_SHIFT = 20;

    /**
     * The light a column is drawn with, from the light read at its mouth. Steam rises into open air, and where the block
     * over the mouth sees the sky that air has full sky light, which the game still darkens at night. The mouth's own
     * block can read darker than the air over it (a vent block, or the water of its pool), and a column lit by that
     * would stand dark against the sky; so there the sky part is full, and the block light is kept.
     */
    public static int columnLight(int packed, boolean openSky) {
        return openSky ? (packed & ~(0xF << SKY_SHIFT)) | (15 << SKY_SHIFT) : packed;
    }

    /** Where the terrain fog ends, as a share of the render distance: closed in at and under the first, open from the second. */
    private static final float CLOSED_IN = 0.88f, OPEN = 0.98f;

    /**
     * How much of the far fog the automatic pass may take, 0 to 1, from where the terrain fog ends and the render
     * distance. In clear air the fog ends at the render distance and the column takes the far fog whole. Where
     * something has closed the view in (the mod's ground fog, the mist inside a cloud, rain, a volcanic winter, another
     * mod's fog) the column goes into that fog as the ground under it does, so none of it is taken; in the narrow band
     * between the two it is taken by degrees ({@link #fogBetween}), so that a fog coming on does not make the column
     * jump.
     */
    public static float farFogShare(float fogEnd, float renderDistance) {
        if (!(renderDistance > 0)) return 1.0f;
        float t = (fogEnd / renderDistance - CLOSED_IN) / (OPEN - CLOSED_IN);
        return !(t > 0) ? 0.0f : Math.min(t, 1.0f);
    }

    /** The thickness of the ash in the air, 0 to 1, at which nothing shows through it but what the fog shows. */
    private static final double ASH_CLOSED = 0.8;

    /** How much of the far fog is left to what is seen through ash in the air of a thickness, 0 to 1: all of it in clear air. */
    public static float throughAsh(double thick) {
        return (float) Math.max(0, Math.min(1, 1 - thick / ASH_CLOSED));
    }

    /**
     * A fog distance a share of the way from the one found out to the far fog's, 0 to 1. By ratio and not by blocks:
     * the far fog lies some thirty times further off than the terrain's, and a twentieth of that way in blocks would
     * already clear a column that the fog should still hold. A fog found beyond the far one is left where it is.
     */
    public static float fogBetween(float share, float found, float far) {
        if (!(share > 0)) return found;
        if (share >= 1) return far;
        if (!(found < far)) return found;
        return found > 1.0f ? found * (float) Math.pow(far / found, share) : found + share * (far - found);
    }
}
