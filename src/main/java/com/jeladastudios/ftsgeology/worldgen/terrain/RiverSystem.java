package com.jeladastudios.ftsgeology.worldgen.terrain;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.minecraftforge.fml.ModList;

/**
 * Whose rivers a world has: the mod's own, or Streams Reflowing's streams round the mod's big rivers (round 163).
 * Chosen when the world is made, on the world creation screen or by the server config, and kept with the world beside
 * its worldgen revision, so a world never changes system under its player: one made with the mod's rivers keeps them
 * if Streams is added later.
 *
 * <p>With Streams the mod keeps only its trunks: the rivers as wide as the river biome is painted on, and its lakes,
 * cut and filled with its own running water. The smaller courses are neither cut nor filled; those are Streams' to
 * draw. Streams was tried on the mod's whole network left dry: its streams ran beside the channels, which stood empty;
 * and with the trunks in plain water, which Streams was expected to set running, the water stood still.</p>
 *
 * <p>With Dynamic Waters (round 308) the mod lays no river water of its own in a new world of its older world types, the
 * ones on Minecraft's own noise. There Dynamic Waters carves its rivers and valleys into the ground after the mod has
 * planned its own, often tens of blocks deeper, and the mod's water, laid at the height it planned, stood in the air as
 * walls of water over the new valleys. The mod's channels are still cut; Dynamic Waters' rivers are the ones with water.
 * The relief world is left as it is: Dynamic Waters does not reshape its ground, and the mod's rivers there stay.</p>
 */
public final class RiverSystem {

    private RiverSystem() {}

    public enum Kind { OURS, STREAMS, DYNAMIC_WATERS }

    /** Streams Reflowing's mod id. */
    public static final String STREAMS_MOD = "streamsreflowing";
    /** Dynamic Waters' mod id. */
    public static final String DYNAMIC_WATERS_MOD = "dynamicwaters";

    private static volatile Kind current = Kind.OURS;
    /** What the world creation screen chose for the next world made in this game; null when it was not asked. */
    private static volatile Kind chosen;

    public static boolean streamsLoaded() {
        return ModList.get() != null && ModList.get().isLoaded(STREAMS_MOD);
    }

    public static boolean dynamicWatersLoaded() {
        return ModList.get() != null && ModList.get().isLoaded(DYNAMIC_WATERS_MOD);
    }

    public static Kind current() {
        return current;
    }

    /**
     * Whether the mod lays its water in the channels it cuts (off, they are left dry for another mod to fill): not in a
     * world whose rivers are Dynamic Waters'.
     */
    public static boolean ourWater() {
        return GeyserConfig.RIVER_WATER.get() && current != Kind.DYNAMIC_WATERS;
    }

    /** Whether only the trunks and lakes are the mod's in the world running, the streams Streams'. */
    public static boolean trunksOnly() {
        return current == Kind.STREAMS;
    }

    /** From the world creation screen: the system the next world made in this game gets. */
    public static void choose(Kind kind) {
        chosen = kind;
    }

    /**
     * A new world: Dynamic Waters' rivers in a world of the older types with Dynamic Waters installed; else what the
     * screen chose, or the server config; the mod's own without Streams.
     */
    static Kind forNewWorld(boolean relief) {
        Kind c = chosen;
        chosen = null;
        if (!relief && dynamicWatersLoaded()) return Kind.DYNAMIC_WATERS;
        if (!streamsLoaded()) return Kind.OURS;
        if (c != null) return c;
        return GeyserConfig.NEW_WORLD_RIVERS.get();
    }

    static void set(Kind kind) {
        current = kind;
    }
}
