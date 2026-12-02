package com.jeladastudios.ftsgeology.compat.pmweather;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.ClientConfig;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.neoforged.fml.ModList;

/**
 * The weather stepping aside for PMWeather (mod id {@code pmweather}), where it is installed. PMWeather keeps a weather
 * of its own: its own storms, its own rain and snow drawn as its own particles, its own clouds and sky, and it answers
 * the game's questions about the rain itself. Two weathers in one world fight: our storms said where it rained on the
 * server while its rain fell somewhere else, our sky darkened under clouds that were never drawn, our rain fog closed in
 * under a sky it had cleared. So with it installed, and the setting left on, this mod's own weather is not run at all:
 * no regional rain or storms of ours, no storm lightning, the rain left to PMWeather's answers, none of our storm clouds,
 * their darkening or the rain's fog. What is the ground's and not the weather's stays: the ash in the sky and its fog, a
 * volcanic winter, an eruption's lightning and thunder, the geysers and the earthquakes.
 *
 * <p>Nothing of PMWeather is read or bound to (it is all rights reserved): only whether it is loaded, asked once. The
 * server's setting ({@link GeyserConfig#PMWEATHER_YIELD}) stops our weather being made; the client's
 * ({@link ClientConfig#PMWEATHER_YIELD}) stops it being drawn, for a server that kept it on.</p>
 */
public final class PmWeatherCompat {

    private PmWeatherCompat() {}

    /** Whether PMWeather is installed: the mod list does not change once the game is up, so asked once. */
    private static final boolean LOADED = ModList.get() != null && ModList.get().isLoaded("pmweather");

    /** Whether the server's side has said it steps aside, so it is said in the log once. */
    private static boolean told;

    /** Whether PMWeather is installed. */
    public static boolean active() {
        return LOADED;
    }

    /**
     * Whether this mod's weather is not made on the server: PMWeather installed and the server's setting on. Asked
     * often (every block that asks whether it rains), so cheap: a field and a cached config value.
     */
    public static boolean serverYields() {
        if (!LOADED || !GeyserConfig.PMWEATHER_YIELD.get()) return false;
        if (!told) {
            told = true;
            GeysersMod.LOGGER.info("FT's Geology weather yields to PMWeather: no regional rain, storms or storm clouds of ours");
        }
        return true;
    }

    /**
     * Whether this client draws none of this mod's weather: PMWeather installed and the client's setting on. Asked from
     * client code only; the client's config is not loaded on a dedicated server.
     */
    public static boolean clientYields() {
        return LOADED && ClientConfig.PMWEATHER_YIELD.get();
    }
}
