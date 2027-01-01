// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.tectonics;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;

/**
 * Every number the seeded geology model uses: the plate grid, the plumes, and the terrain the plates shape.
 *
 * <p>The model itself is a pure function of the seed and a column, and the density functions call it millions of
 * times while a world generates. Reading the config there would tie the model to a running server and to Forge;
 * instead the numbers are taken once, when a server is about to start, and handed down. That keeps the model
 * testable on its own: {@link #defaults()} builds the same picture with no config and no server.</p>
 */
public record GeologyParams(
        // Plates
        double plateScale,
        double plateJitter,
        double faultWidth,
        /** Share of plates that are oceanic crust, where the mod's own terrain decides crust from the seed. */
        double oceanShare,
        // Plumes
        boolean hotspots,
        double hotspotScale,
        double hotspotDensity,
        double hotspotRadius,
        // Terrain
        /** Blocks between the seed points of a plume's geyser basins. */
        double hotspotBasinScale,
        /** How far the terrain's shapes reach from a boundary, in fault widths. */
        double beltFactor,
        /** Blocks a collision lifts the ground at the boundary, where no real mountain ground shapes it. */
        double uplift,
        /** What the real mountain crops' heights are multiplied by: 1 is true scale, higher exaggerates. */
        double demScale,
        /**
         * How many times wider than the config says the whole picture is laid out: plates, fault zones, plumes and
         * the terrain's own noises. 1 in the normal world type; the tall one is scaled up sideways as much as its
         * mountains are scaled up, or a mountain three times as high stood on the same footing as a wall.
         */
        double horizontal,
        /** How the rock under the ground is laid: layer thickness and dip, plutons, dikes, how far contacts wander. */
        Layers layers) {

    /**
     * Scales on the rock sequences of {@link com.jeladastudios.ftsgeology.worldgen.lithology.Lithology}; all 1 lays
     * them as they always were.
     */
    public record Layers(double thickness, double tilt, double plutons, double dikes, double wander) {
        public static final Layers DEFAULT = new Layers(1.0, 1.0, 1.0, 1.0, 1.0);
    }

    private static final GeologyParams DEFAULTS = new GeologyParams(
            3000.0, 0.8, 220.0, 0.4,
            true, 8500.0, 0.18, 700.0, 320.0,
            2.5, 140.0, 1.0, 1.0, Layers.DEFAULT);

    /** The same picture {@code h} times wider: every length in blocks scaled, every share and height kept. */
    public GeologyParams scaled(double h) {
        return new GeologyParams(plateScale * h, plateJitter, faultWidth * h, oceanShare,
                hotspots, hotspotScale * h, hotspotDensity, hotspotRadius * h, hotspotBasinScale * h,
                beltFactor, uplift, demScale, horizontal * h, layers);
    }

    /** The numbers with no config behind them: the config's own defaults, for tests and tools. */
    public static GeologyParams defaults() {
        return DEFAULTS;
    }

    public static GeologyParams fromConfig() {
        return new GeologyParams(
                GeyserConfig.PLATE_SCALE.get(),
                GeyserConfig.PLATE_JITTER.get(),
                GeyserConfig.FAULT_WIDTH.get(),
                GeyserConfig.OCEAN_SHARE.get(),
                GeyserConfig.HOTSPOTS_ENABLED.get(),
                GeyserConfig.HOTSPOT_SCALE.get(),
                GeyserConfig.HOTSPOT_DENSITY.get(),
                GeyserConfig.HOTSPOT_RADIUS.get(),
                GeyserConfig.HOTSPOT_BASIN_SCALE.get(),
                GeyserConfig.TERRAIN_BELT_FACTOR.get(),
                GeyserConfig.TERRAIN_UPLIFT.get(),
                GeyserConfig.DEM_HEIGHT_SCALE.get(),
                1.0,
                new Layers(GeyserConfig.LAYER_THICKNESS.get(), GeyserConfig.LAYER_TILT.get(), GeyserConfig.PLUTONS.get(),
                        GeyserConfig.DIKES.get(), GeyserConfig.CONTACT_WANDER.get()));
    }

    // === The running server's numbers =======================================

    private static volatile GeologyParams current;
    private static volatile boolean warned;

    /**
     * Takes the numbers for a server about to start, laid out {@code horizontal} times wider than the config says.
     * Its config is loaded by then.
     */
    public static void take(double horizontal) {
        current = fromConfig().scaled(horizontal);
    }

    /** Takes a set of numbers as they are: the relief world widens the tall world's. */
    public static void take(GeologyParams p) {
        current = p;
    }

    public static void forget() {
        current = null;
    }

    /**
     * The numbers in force. Falls back to the config, and then to {@link #defaults()} with one warning, so a tool
     * or a test that never starts a server still gets a coherent model.
     */
    public static GeologyParams current() {
        GeologyParams p = current;
        if (p != null) return p;
        try {
            p = fromConfig();
        } catch (RuntimeException e) {
            if (!warned) {
                warned = true;
                GeysersMod.LOGGER.warn("Geology asked for its numbers before the config was loaded; using defaults");
            }
            p = DEFAULTS;
        }
        return p;
    }
}
