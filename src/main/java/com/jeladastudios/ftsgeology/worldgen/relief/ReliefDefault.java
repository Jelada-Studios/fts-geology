// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import net.minecraftforge.fml.ModList;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

/**
 * FT's Geology (Relief) as the world type a new world starts with: on the Create World screen (client.ReliefByDefault)
 * and on a dedicated server whose server.properties is written for the first time (mixin.ServerReliefDefaultMixin).
 *
 * <p>Left as vanilla's when another terrain mod is loaded, whose own world the player came for. A server keeps what its
 * server.properties says: the default only fills in a {@code level-type} the file does not have yet, as on a new
 * server, and a world already made keeps its own type whatever the file says.</p>
 *
 * <p>Vanilla's Default world type itself is vanilla's again (round 316, GitHub #14): the mod no longer ships a data
 * pack that put the relief world under {@code minecraft:normal}, so a world made as Default opens without the mod.
 * Relief is only the type picked for the player. A world made under the old pack keeps the relief generator written
 * into its level.dat. On a dedicated server vanilla's default as written ({@code minecraft:normal}) still counts as no
 * choice for a world still to be made, so a server that wants vanilla's world is started with the Java option
 * {@code -Dfts_geology.reliefDefault=false} ({@link #SWITCH}), which leaves server.properties as it is.</p>
 */
public final class ReliefDefault {

    private ReliefDefault() {}

    /** The Java system property that turns the server default off when set to {@code false}. */
    public static final String SWITCH = "fts_geology.reliefDefault";

    /** The relief world's preset, as server.properties names it. */
    public static final String LEVEL_TYPE = "fts_geology:geology_relief";

    /**
     * Terrain mods whose own world the player came for, by mod id. Not Terralith: in the relief world its biomes come in
     * through TerraBlender with the land's (compat.TerraBlenderRegions), and players run the two together.
     */
    private static final String[] TERRAIN_MODS = {"tectonic", "tfc"};

    /** The ways server.properties names vanilla's default world, which a hosting panel writes before the first start. */
    private static final Set<String> VANILLA_DEFAULT = Set.of("minecraft:normal", "normal", "default", "minecraft:default", "");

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
        return otherTerrain() || switchedOff() ? vanilla : LEVEL_TYPE;
    }

    /**
     * The {@code level-type} a dedicated server makes its world with, given what server.properties says: the relief
     * world's where the file has vanilla's default and the world {@code levelName} is still to be made (no level.dat),
     * whatever it says otherwise. A world already made keeps its own type (the file is only read when a world is made),
     * another terrain mod keeps vanilla's, and a type named outright is kept.
     */
    public static String levelTypeFor(String written, String levelName) {
        if (written == null || otherTerrain() || switchedOff()) return written;
        if (!isVanillaDefault(written)) return written;
        try {
            if (Files.exists(Path.of(levelName, "level.dat"))) return written;
        } catch (RuntimeException e) {
            // A name the file system will not take: the server goes on as it would have.
            return written;
        }
        // Through levelType, so that an addon giving the relief world's place to its own (as FT's Deep Waters does)
        // is asked here too, where a hosting panel wrote vanilla's default before the first start.
        return levelType(written);
    }

    /** Whether the server was started with {@code -Dfts_geology.reliefDefault=false}. */
    static boolean switchedOff() {
        return "false".equalsIgnoreCase(System.getProperty(SWITCH, "").trim());
    }

    /** Whether a level-type as server.properties writes it is vanilla's default world. */
    static boolean isVanillaDefault(String written) {
        return VANILLA_DEFAULT.contains(written.trim().replace("\\:", ":").toLowerCase(Locale.ROOT));
    }
}
