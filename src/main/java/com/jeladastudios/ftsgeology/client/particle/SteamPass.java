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
 * Under a shader pack the pack draws the fog and the particles its own way, and PMWeather draws its own clouds and sky
 * after the particles, so with either the plain game pass is left alone.</p>
 *
 * <p>This is pure choice and arithmetic, independent of the particle engine, so it can be tested on its own.</p>
 */
public enum SteamPass {
    /** The soft pass: the far fog, no depth written. A cloud behind the column paints over it. */
    SOFT,
    /** The game's own translucent particle pass, fog and all. */
    VANILLA,
    /** The game's translucent pass, depth written as there, with the far fog of the volcanoes' smoke. */
    VANILLA_FAR_FOG;

    /** The pass for the client's setting, whether a shader pack is drawing the world and whether PMWeather is there. */
    public static SteamPass choose(ClientConfig.SteamShaderMode mode, boolean shaderPack, boolean pmWeather) {
        return switch (mode) {
            case AUTO -> shaderPack || pmWeather ? VANILLA : VANILLA_FAR_FOG;
            case VANILLA -> VANILLA;
            case CUSTOM -> SOFT;
        };
    }

    /** Where a packed light value keeps its sky light, as the game packs it (block light four bits up, sky twenty). */
    private static final int SKY_SHIFT = 20;

    /**
     * The light a column is drawn with, from the light read at its mouth. Steam rises into open air, and where the mouth
     * sees the sky that air has full sky light, which the game still darkens at night. A chunk at the very edge of what
     * the client holds can answer no sky light at all before its light has come in, and a column lit by that would stand
     * black against the sky; so where the mouth is open to the sky the sky part is full, and the block light is kept.
     */
    public static int columnLight(int packed, boolean openSky) {
        return openSky ? (packed & ~(0xF << SKY_SHIFT)) | (15 << SKY_SHIFT) : packed;
    }
}
