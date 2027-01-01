// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.tectonics;

import com.jeladastudios.ftsgeology.config.GeyserConfig;

import java.util.Locale;

/**
 * Maps Minecraft blocks onto real geological depths.
 *
 * <h2>Why this exists</h2>
 * A vanilla world is only 384 blocks tall, but the crust it is standing in for is tens of
 * kilometres thick and the mantle below it hundreds. Rather than deepening the world - which would
 * mean overriding the dimension height AND the noise settings that Terralith and Tectonic install,
 * breaking both of them and every existing save - the mod keeps the world exactly as it is and
 * treats it as a SCALED crust. One block stands for {@code metresPerBlock} metres.
 *
 * <p>Everything below bedrock is then modelled numerically instead of being built: an earthquake
 * hypocentre at 300 km, a convection cell, the slab pulling a plate along. None of that needs
 * blocks to exist, and reporting it in real units is far more useful for teaching than counting
 * blocks would be.</p>
 *
 * <p>That is the story for a world someone else made. The mod's own worlds are drawn to a scale of their own, and
 * what an instrument reads there is that: see {@link #readingMetresPerBlock()}.</p>
 */
public final class DepthScale {

    private DepthScale() {}


    /** How many metres one block of depth represents, for where a volcano's magma lies: not a reading, in any world. */
    public static double metresPerBlock() {
        return GeyserConfig.METRES_PER_BLOCK.get();
    }

    /**
     * What a block of depth reads on an instrument: the world's own scale in the mod's own worlds, where a bed five
     * blocks thick is fifty metres and not four hundred and fifty, and the setting in another's.
     *
     * <p>Server only, as the world's scale is known there; a core keeps the scale it was drilled at for its tooltip.</p>
     */
    public static double readingMetresPerBlock() {
        double own = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.ownMetresPerBlock();
        return own > 0 ? own : GeyserConfig.METRES_PER_BLOCK.get();
    }

    /**
     * How many metres one block of HORIZONTAL distance represents.
     *
     * <p>Deliberately a different number from {@link #metresPerBlock()}. The world is squashed
     * vertically - 384 blocks standing in for tens of kilometres of crust - but it is not squashed
     * horizontally: a Minecraft biome is already kilometres across. Feeding the vertical scale into
     * surface-rupture length made an M5.5 rift earthquake tear only 42 blocks, which is why fault
     * ruptures looked far too short for their magnitude.</p>
     *
     * <p>The mod's own worlds are laid out at a scale of their own, and that is the one: ten metres a block in the
     * tall and relief worlds, twenty-five in the normal one. The setting is for other worlds. Read off the setting's
     * twenty-five everywhere, the tall worlds' quakes had their shaking reach and their ruptures run two and a half
     * times too few blocks.</p>
     */
    public static double metresPerBlockHorizontal() {
        double own = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.ownMetresPerBlock();
        return own > 0 ? own : GeyserConfig.METRES_PER_BLOCK_HORIZONTAL.get();
    }


    /**
     * Formats a depth for display, switching to kilometres once it gets large - so a shallow
     * transform quake reads as "12.4 km" and a deep slab quake as "310 km".
     */
    public static String format(double metres) {
        double abs = Math.abs(metres);
        if (abs >= 1000.0) return String.format(Locale.ROOT, "%.1f km", metres / 1000.0);
        return String.format(Locale.ROOT, "%.0f m", metres);
    }
}
