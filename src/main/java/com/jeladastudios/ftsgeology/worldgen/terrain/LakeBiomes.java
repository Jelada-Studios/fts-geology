// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

/**
 * Which lake biome a drawn lake of the relief world takes (LAKE_BIOMES), worked out once for the whole lake, never
 * column by column, so one lake is one biome however far it reaches across the climate.
 *
 * <p>A lake used to take the biome of the land round each of its columns: a long lake across the line between two
 * climates was half taiga and half plains, frozen at one end and open at the other, and a pack had nothing to name a
 * lake by for its fish and plants. Now the lake's own middle decides: its climate, cooled for the height its water
 * stands at as the mountain belts are ({@link GeologyBiomeSource#riverTemperature}), puts it in one of vanilla's
 * temperature bands, and what the generator already knows of the lake goes first. A lake held under its brim with no
 * way out (an arid basin's, where the water only leaves by drying) is a salt lake, as the Great Salt Lake and Tuz Golu
 * are; one in a geothermal basin or in Yellowstone's caldera is a volcanic lake, fed by hot springs, as Yellowstone
 * Lake is; a dead volcano's crater lake is painted by the volcano itself (VolcanoGround).</p>
 *
 * <p>A cold or a temperate lake that enough of the ice country over it drains to is a glacial lake, milky turquoise with
 * the rock flour the glaciers grind, as Moraine Lake, Peyto and Pukaki are: see {@link #GLACIAL_FROM}.</p>
 *
 * <p>Small water keeps the land's biome: a pond a few chunks across is part of the meadow it lies in (see
 * {@link #LEAST_AREA}).</p>
 */
public final class LakeBiomes {

    private LakeBiomes() {}

    /** The lake biomes, by the key the world preset names each under. */
    public enum Kind {
        FROZEN("frozen_lake"), COLD("cold_lake"), TEMPERATE("lake"), WARM("warm_lake"), SALT("salt_lake"), VOLCANIC("volcanic_lake"),
        GLACIAL("glacial_lake");

        /** The name this biome goes by in the world preset, and its file. */
        public final String key;

        Kind(String key) {
            this.key = key;
        }
    }

    /**
     * The least water surface a lake has to have to take a lake biome, blocks squared: about four chunks' worth, a lake
     * some seventy blocks across. A drawn lake is never smaller than a hollow four blocks deep a river leaves, and the
     * relief world draws hundreds of such tarns and ponds; called a lake biome each, every valley floor came out
     * spotted with them. Counted off the lake's own grid (its points under the water, a grid step squared each).
     */
    public static final double LEAST_AREA = 4096.0;

    /**
     * Vanilla's temperature bands, as its climate table cuts the temperature parameter: under the first the frozen
     * biomes (snowy plains, frozen river, frozen ocean), then the cold ones (taiga, cold ocean), the temperate (plains,
     * forest, ocean), and from the last up the lukewarm and warm (savanna, jungle, lukewarm and warm ocean).
     */
    static final double FROZEN_UNDER = -0.45, COLD_UNDER = -0.15, WARM_FROM = 0.2;

    /**
     * How much of the country that drains to a lake has to lie under glaciers for its water to be milky with their flour
     * ({@link com.jeladastudios.ftsgeology.hydrology.RiverNetwork#meltShare}): a tenth. The lakes known for the colour
     * have more (Pukaki some sixth of its catchment, Brienz a fifth, Peyto and Louise a third and over); with a few
     * hundredths, as Lake Geneva and Lake Constance have, the flour is thinned and sunk, and the water is blue.
     */
    static final double GLACIAL_FROM = 0.1;

    /** Whether a lake of this kind can be a glacial one at all: not a salt one, a hot one, a warm country's or one frozen over. */
    public static boolean mayBeGlacial(Kind k) {
        return k == Kind.COLD || k == Kind.TEMPERATE;
    }

    /** A lake's kind with its glaciers: {@code melt} is their share of the country it drains, 0 to 1. */
    public static Kind withMelt(Kind k, double melt) {
        return mayBeGlacial(k) && melt >= GLACIAL_FROM ? Kind.GLACIAL : k;
    }

    /** Whether a lake of this water surface, blocks squared, takes a lake biome at all. */
    public static boolean bigEnough(double area) {
        return area >= LEAST_AREA;
    }

    /**
     * A lake's biome from what is known of it: held under its brim (salt), in hot ground (volcanic), and its middle's
     * temperature parameter already cooled for the height of its water. The salt and the hot ground go first, whatever
     * the climate: a brine freezes far colder than fresh water, and a lake on hot springs keeps open water through the
     * winter round it (Yellowstone Lake's thermal areas, the Kuril crater lakes).
     */
    public static Kind classify(double cooled, boolean held, boolean hot) {
        if (held) return Kind.SALT;
        if (hot) return Kind.VOLCANIC;
        return byTemperature(cooled);
    }

    /**
     * A lake's biome with its height: {@code sea} the climate's own temperature parameter at its middle, {@code cooled}
     * the same cooled for the height of its water and {@code summer} the mean summer there, degrees Celsius (the
     * parameter itself stops short of a summer the snow lies through). Frozen where the country is frozen from the sea
     * up, or where the belts round the lake have turned to snow ({@link AltitudeBelts}); short of that a lake up among
     * the meadows is a cold one. Vanilla's band alone froze every big lake a hundred blocks and more under the
     * snow line, solid ice all year round in green country.
     */
    public static Kind classify(double sea, double cooled, double summer, boolean held, boolean hot) {
        Kind k = classify(cooled, held, hot);
        if (k != Kind.FROZEN || sea < FROZEN_UNDER) return k;
        return AltitudeBelts.belt(summer) == AltitudeBelts.Belt.SNOW ? Kind.FROZEN : Kind.COLD;
    }

    /** The lake kind a biome of the mod's is, by its name; null for any other. */
    public static Kind ofPath(String path) {
        for (Kind k : Kind.values()) if (k.key.equals(path)) return k;
        return null;
    }

    /**
     * Whether a lake is frozen over at a column, {@code at} its water's top block and {@code biome} the biome there: a lake
     * with a biome of its own only where that is the frozen one, whatever the height, so one lake is ice or water as a
     * whole; smaller water in the land's biome where it is cold enough to snow. The cold lake's own warmth, cooled by
     * the game for the height, came under the snow's from some hundred and forty blocks over the sea.
     */
    public static boolean iced(net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> biome, net.minecraft.core.BlockPos at) {
        Kind k = biome.unwrapKey().filter(r -> r.location().getNamespace().equals(com.jeladastudios.ftsgeology.GeysersMod.MODID))
                .map(r -> ofPath(r.location().getPath())).orElse(null);
        return k == null ? biome.value().coldEnoughToSnow(at) : k == Kind.FROZEN;
    }

    /** The band of vanilla's climate a temperature parameter falls in, as a lake: see {@link #FROZEN_UNDER}. */
    public static Kind byTemperature(double t) {
        if (t < FROZEN_UNDER) return Kind.FROZEN;
        if (t < COLD_UNDER) return Kind.COLD;
        if (t < WARM_FROM) return Kind.TEMPERATE;
        return Kind.WARM;
    }
}
