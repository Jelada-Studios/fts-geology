package com.jeladastudios.ftsgeology.worldgen.relief;

import net.minecraftforge.fml.ModList;

/**
 * FT's Geology (Relief) as the world type a new world starts with: on the Create World screen (client.ReliefByDefault)
 * and on a dedicated server whose server.properties is written for the first time (mixin.ServerReliefDefaultMixin).
 *
 * <p>Left as vanilla's when another terrain mod is loaded, whose own world the player came for. A server keeps what its
 * server.properties says: the default only fills in a {@code level-type} the file does not have yet, as on a new
 * server, and a world already made keeps its own type whatever the file says.</p>
 */
public final class ReliefDefault {

    private ReliefDefault() {}

    /** The relief world's preset, as server.properties names it. */
    public static final String LEVEL_TYPE = "fts_geology:geology_relief";

    /** Terrain mods whose own world the player came for, by mod id. */
    private static final String[] TERRAIN_MODS = {"tectonic", "terralith", "tfc"};

    /** Whether another terrain mod is loaded, which keeps vanilla's default. */
    public static boolean otherTerrain() {
        ModList mods = ModList.get();
        if (mods == null) return false;
        for (String mod : TERRAIN_MODS) {
            if (mods.isLoaded(mod)) return true;
        }
        return false;
    }

    /** The {@code level-type} a server.properties without one gets: the relief world, or vanilla's with another terrain mod. */
    public static String levelType(String vanilla) {
        return otherTerrain() ? vanilla : LEVEL_TYPE;
    }
}
