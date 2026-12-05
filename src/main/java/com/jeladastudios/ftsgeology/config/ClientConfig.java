package com.jeladastudios.ftsgeology.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * The player's own settings, kept on their machine (config/fts_geology-client.toml): how the sky and the rain are drawn,
 * what is shown on the rivers, and how many sounds the game may stream. The world's weather itself is the server's (see
 * {@link GeyserConfig}). The rain and the wind are heard through the Feel the Nature addon, which has settings of its own.
 */
public final class ClientConfig {

    private ClientConfig() {}

    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue STORM_CLOUDS;
    public static final ModConfigSpec.BooleanValue PMWEATHER_YIELD;
    public static final ModConfigSpec.BooleanValue PMWEATHER_THUNDER;
    public static final ModConfigSpec.BooleanValue PMWEATHER_LIGHTNING;
    public static final ModConfigSpec.BooleanValue SHADER_OVERCAST;
    public static final ModConfigSpec.IntValue RELIEF_CLOUD_HEIGHT;
    public static final ModConfigSpec.DoubleValue RAIN_SLANT;
    public static final ModConfigSpec.DoubleValue SCREEN_SHAKE;
    public static final ModConfigSpec.BooleanValue RIVER_FOAM;
    public static final ModConfigSpec.BooleanValue RIVER_FOAM_SHEET;
    public static final ModConfigSpec.BooleanValue RIVER_DEBRIS;
    public static final ModConfigSpec.BooleanValue ERUPTION_CLOUDS;
    public static final ModConfigSpec.DoubleValue ERUPTION_WEATHER_HAZE;
    public static final ModConfigSpec.BooleanValue VOLCANIC_WINTER_HAZE;
    public static final ModConfigSpec.EnumValue<CloudQuality> ERUPTION_CLOUD_QUALITY;
    public static final ModConfigSpec.IntValue ERUPTION_CLOUD_BUDGET;
    public static final ModConfigSpec.BooleanValue ERUPTION_CLOUD_TIMINGS;
    public static final ModConfigSpec.DoubleValue ERUPTION_DETAIL_DISTANCE;
    public static final ModConfigSpec.BooleanValue SMALL_ERUPTION_CLOUDS;
    public static final ModConfigSpec.BooleanValue ERUPTION_HINT_SHOWN;
    public static final ModConfigSpec.IntValue SOUND_STREAMS;
    public static final ModConfigSpec.DoubleValue GEYSER_STEAM_DENSITY;
    public static final ModConfigSpec.IntValue GEYSER_STEAM_MAX_PARTICLES;
    public static final ModConfigSpec.BooleanValue GEYSER_STEAM_SHADER_REDUCTION;
    public static final ModConfigSpec.EnumValue<SteamShaderMode> GEYSER_STEAM_SHADER_MODE;
    public static final ModConfigSpec.DoubleValue GEYSER_STEAM_WIND_DRIFT;
    public static final ModConfigSpec.BooleanValue RELIEF_BY_DEFAULT;

    public enum SteamShaderMode { AUTO, VANILLA, CUSTOM }

    /** How finely the caldera preview's cloud is drawn: its picture's size, its steps and its finest billows. */
    public enum CloudQuality { LOW, MEDIUM, HIGH, ULTRA }

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("sky");
        STORM_CLOUDS = b
                .comment("Draw the weather's own clouds, which drift with the wind and gather into storms, in place of",
                        "vanilla's flat cloud layer. A shader pack that draws its own clouds keeps them, darkened by the rain.")
                .define("stormClouds", true);
        PMWEATHER_YIELD = b
                .comment("With PMWeather installed, draw none of this mod's weather: no storm clouds of ours, no darkening",
                        "or fog from our rain, PMWeather's rain and sky as it draws them. The ash in the sky and its fog stay.",
                        "Nothing changes without PMWeather.")
                .define("pmweatherYield", true);
        PMWEATHER_THUNDER = b
                .comment("With PMWeather installed, the thunder of an eruption's lightning is played with PMWeather's own",
                        "thunder recordings, picked by how far off the stroke fell. Off, or if PMWeather's sounds are not",
                        "found, it is this mod's thunder. Nothing changes without PMWeather.")
                .define("pmweatherThunder", true);
        PMWEATHER_LIGHTNING = b
                .comment("With PMWeather installed, a strong stroke of an eruption's lightning also brings down one of",
                        "PMWeather's own bolts from the cloud to the ground near the vent, drawn by PMWeather: for the eye",
                        "alone, with this mod's thunder, burning and hurting nothing. The strokes in the column stay this",
                        "mod's. Nothing changes without PMWeather.")
                .define("pmweatherLightning", true);
        SHADER_OVERCAST = b
                .comment("Under a shader pack, a sky that is overcast wherever it rains: the pack is told the rain is full as",
                        "soon as it really rains where you stand, as vanilla's one weather tells it, and draws its cloud",
                        "cover, darkness and wet ground from that. Off, it is told how hard it rains, and a steady rain",
                        "is half a sky of cloud. The rain itself follows how hard it rains either way.")
                .define("shaderOvercast", true);
        RELIEF_CLOUD_HEIGHT = b
                .comment("How high the clouds lie in the worlds 960 blocks tall, FT's Geology (Relief) and FT's Geology (Tall), in",
                        "blocks: their mountains rise far over vanilla's cloud level of 192, where the clouds cut through their",
                        "sides. Every other world keeps 192. The weather's clouds, their lightning, the rain's ceiling and the",
                        "mist inside a cloud follow it, and so do vanilla's own clouds and a shader pack that asks the game",
                        "for the height. Clouds this high are past the edge of the view from the lowlands at a render",
                        "distance under six chunks: set them lower there.")
                .defineInRange("reliefCloudHeight", 320, 192, 640);
        RAIN_SLANT = b
                .comment("How far the wind may drive the rain aslant: the most a drop moves sideways for each block it falls",
                        "(0.35 is about 20 degrees, in a gale; 0 keeps it upright).")
                .defineInRange("rainSlant", 0.35, 0.0, 1.0);
        SCREEN_SHAKE = b
                .comment("How hard earthquakes, eruptions and their blasts shake the camera: 1 is the full shake, 0.5 half of it,",
                        "0 none, for anyone the swaying makes unwell. Only the camera: the ground still moves and things still fall.")
                .defineInRange("screenShake", 1.0, 0.0, 1.0);
        b.pop();
        b.push("rivers");
        RIVER_FOAM = b
                .comment("Foam on the rivers where they come down a step, and a little on fast water and in rain.")
                .define("riverFoam", true);
        RIVER_FOAM_SHEET = b
                .comment("Draw the foam as a sheet lying on the water, thick at the foot of a fall and drawn out down the",
                        "current, in place of foam particles. Off, the foam is particles, as before.")
                .define("riverFoamSheet", true);
        RIVER_DEBRIS = b
                .comment("Leaves and bits of twig drifting down the rivers, more under trees and in wind and rain.")
                .define("riverDebris", true);
        b.pop();
        b.push("volcanoes");
        ERUPTION_CLOUDS = b
                .comment("The cloud spreading off the top of an explosive eruption's column, seen from a long way off, and the",
                        "lightning in it. Big and few: turn it off if an eruption on the horizon costs you frames.")
                .define("eruptionClouds", true);
        ERUPTION_WEATHER_HAZE = b
                .comment("Under PMWeather the far eruption cloud takes the colour of the air drawn round it: PMWeather lays its",
                        "clouds and the grey of its rain over the land before the eruption's cloud is drawn, so without this",
                        "the column stands sharp and sunlit in front of a hazy, grey distance. The farther the cloud, the more",
                        "of the air round it it takes (about three tenths at 1200 blocks); its fire keeps its own glow. Under a",
                        "shader pack, whose fog never reaches the cloud, it takes the colour of the haze instead (about a third",
                        "at 1200 blocks) and the pack grades it with the land. Seen from within 400 blocks of the vent, or from",
                        "inside the ash, the cloud is as it always was. How strongly: 1 as made, 0 not at all, up to 1.5.",
                        "Nothing changes without PMWeather.")
                .defineInRange("eruptionWeatherHaze", 1.0, 0.0, 1.5);
        VOLCANIC_WINTER_HAZE = b
                .comment("The slight haze in the sky through a volcanic winter (the years after Yellowstone's eruption): the",
                        "daylight a little dimmer, the sun a little paler. Turn it off if it troubles a shader pack.")
                .define("volcanicWinterHaze", true);
        ERUPTION_CLOUD_QUALITY = b
                .comment("How finely the great caldera eruption's ash cloud is drawn. LOW: a smaller picture of it (at most",
                        "640 pixels across), longer steps and less shade, for a slow graphics card. MEDIUM: half the",
                        "screen's size up to 1000 pixels across, as it always was. HIGH: three fifths of the screen up to",
                        "1280 pixels, shorter steps, sharper lobes, and the finest billows on them to some six kilometres",
                        "off; some one and a half times MEDIUM. ULTRA:",
                        "the screen's own size, the shortest steps and the most shade; costs four to five times MEDIUM.")
                .defineEnum("eruptionCloudQuality", CloudQuality.MEDIUM);
        ERUPTION_CLOUD_BUDGET = b
                .comment("The most milliseconds of the graphics card's time a frame the caldera eruption's ash cloud may take.",
                        "Over it, the cloud is drawn at a smaller size, down to half its quality's, softer but cheaper; well",
                        "under it, back up. A quarter of a frame at 60 frames a second is 4. 0 keeps the quality's size",
                        "always. Needs OpenGL 3.3 timer queries; without them the quality's size is kept.")
                .defineInRange("eruptionCloudBudget", 4, 0, 20);
        ERUPTION_CLOUD_TIMINGS = b
                .comment("Writes what the eruptions' ash clouds cost to the log every five seconds while one is drawn: the",
                        "graphics card's milliseconds a frame and the size the picture is drawn at. For a test or a report;",
                        "needs eruptionCloudBudget over 0.")
                .define("eruptionCloudTimings", false);
        ERUPTION_DETAIL_DISTANCE = b
                .comment("How far off an eruption keeps its particles in full: its smoke, ash puffs, thrown lava and the cloud",
                        "over a pyroclastic flow. 1 is the usual: all of them within about 100 blocks, half to 250, a third",
                        "past that, and the small things (fumarole wisps, the lava fountain, thrown rock) within 250 to 400.",
                        "0.5 halves those distances, for more frames near an eruption; 2 doubles them. The shader-drawn ash",
                        "cloud is not changed by this (eruptionCloudQuality and eruptionCloudBudget are for that).")
                .defineInRange("eruptionDetailDistance", 1.0, 0.25, 2.0);
        SMALL_ERUPTION_CLOUDS = b
                .comment("Draw the two nearest small eruptions (a volcano's own, not the great caldera's) with the great",
                        "eruptions' shaded ash cloud in place of particles. Finer to look at and dearer: most machines draw",
                        "the particles faster, so it is off. Needs eruptionClouds on. Also on the settings screen",
                        "(Mods, FT's Geology, Config, Eruptions).")
                .define("smallEruptionClouds", false);
        ERUPTION_HINT_SHOWN = b
                .comment("Whether the one line of chat telling where the eruption settings are has been shown, at the first",
                        "eruption seen. Set it to false to see it once more.")
                .define("eruptionHintShown", false);
        b.pop();
        b.push("geysers");
        GEYSER_STEAM_DENSITY = b
                .comment("Density of geyser steam: zero hides it, one is the normal amount.")
                .defineInRange("geyserSteamDensity", 1.0, 0.0, 2.0);
        GEYSER_STEAM_MAX_PARTICLES = b
                .comment("Maximum number of geyser steam puffs alive on this client at once.")
                .defineInRange("geyserSteamMaxParticles", 1500, 0, 1500);
        GEYSER_STEAM_SHADER_REDUCTION = b
                .comment("Draw fewer steam puffs while a shader pack is active.")
                .define("geyserSteamShaderReduction", true);
        GEYSER_STEAM_SHADER_MODE = b
                .comment("Steam particle pass. AUTO and VANILLA write depth as the vanilla pass does, which keeps the column in",
                        "front of clouds; without a shader pack or PMWeather AUTO also keeps far columns out of the fog. CUSTOM",
                        "uses the soft pass, which a cloud behind the column paints over.")
                .defineEnum("geyserSteamShaderMode", SteamShaderMode.AUTO);
        GEYSER_STEAM_WIND_DRIFT = b
                .comment("Scale how far the wind bends the upper half of a geyser's steam column (at most four blocks at 1). Zero keeps it upright.")
                .defineInRange("geyserSteamWindDrift", 1.0, 0.0, 2.0);
        b.pop();
        b.push("sound");
        SOUND_STREAMS = b
                .comment("How many sounds the game may stream at once: long loops, music and records. Vanilla keeps eight, and",
                        "a pack with ambience, music and weather mods fills them, after which a new loop -- the rain's, the",
                        "wind's -- is not heard at all. Taken from the plain sounds, of which there are some 240. 8 is vanilla.",
                        "Takes effect when the sound engine starts (on launch, or F3+T).")
                .defineInRange("soundStreams", 16, 8, 32);
        b.pop();
        b.push("worlds");
        RELIEF_BY_DEFAULT = b
                .comment("A new world starts as FT's Geology (Relief) on the Create World screen, in place of vanilla's Default.",
                        "The other world types stay in the list. Left as vanilla's when another terrain mod is loaded",
                        "(Tectonic, TerraFirmaCraft), whose own terrain the player came for; with Terralith Relief stays. Worlds already made",
                        "keep their type; Default itself stays vanilla's world. A new dedicated server starts with it too, unless",
                        "its server.properties names another level-type or the server runs with -Dfts_geology.reliefDefault=false.")
                .define("reliefByDefault", true);
        b.pop();
        SPEC = b.build();
    }
}
