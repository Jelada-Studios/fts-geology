// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.config;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * The player's own settings, kept on their machine (config/fts_geology-client.toml): how the sky and the rain are drawn,
 * what is shown on the rivers, and how many sounds the game may stream. The world's weather itself is the server's (see
 * {@link GeyserConfig}). The rain and the wind are heard through the Feel the Nature addon, which has settings of its own.
 */
public final class ClientConfig {

    private ClientConfig() {}

    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue STORM_CLOUDS;
    public static final ForgeConfigSpec.BooleanValue SHADER_OVERCAST;
    public static final ForgeConfigSpec.EnumValue<MorningFog> MORNING_FOG;
    public static final ForgeConfigSpec.IntValue RELIEF_CLOUD_HEIGHT;
    public static final ForgeConfigSpec.DoubleValue RAIN_SLANT;
    public static final ForgeConfigSpec.DoubleValue SCREEN_SHAKE;
    public static final ForgeConfigSpec.BooleanValue HAZARD_MESSAGES;
    public static final ForgeConfigSpec.BooleanValue RIVER_FOAM;
    public static final ForgeConfigSpec.BooleanValue RIVER_FOAM_SHEET;
    public static final ForgeConfigSpec.BooleanValue RIVER_DEBRIS;
    public static final ForgeConfigSpec.EnumValue<WaterfallMist> WATERFALL_MIST;
    public static final ForgeConfigSpec.BooleanValue ERUPTION_CLOUDS;
    public static final ForgeConfigSpec.BooleanValue VOLCANIC_WINTER_HAZE;
    public static final ForgeConfigSpec.BooleanValue RED_SUNSETS;
    public static final ForgeConfigSpec.EnumValue<CloudQuality> ERUPTION_CLOUD_QUALITY;
    public static final ForgeConfigSpec.IntValue ERUPTION_CLOUD_BUDGET;
    public static final ForgeConfigSpec.BooleanValue ERUPTION_CLOUD_TIMINGS;
    public static final ForgeConfigSpec.DoubleValue ERUPTION_DETAIL_DISTANCE;
    public static final ForgeConfigSpec.BooleanValue SMALL_ERUPTION_CLOUDS;
    public static final ForgeConfigSpec.BooleanValue ERUPTION_PRECURSOR;
    public static final ForgeConfigSpec.BooleanValue ERUPTION_HINT_SHOWN;
    public static final ForgeConfigSpec.BooleanValue LAVA_MESH;
    public static final ForgeConfigSpec.BooleanValue LAVA_CRUST_PLATES;
    public static final ForgeConfigSpec.BooleanValue LAVA_SMOOTH_RISE;
    public static final ForgeConfigSpec.BooleanValue LAVA_RISE_LOG;
    public static final ForgeConfigSpec.EnumValue<LavaSteam> LAVA_STEAM;
    public static final ForgeConfigSpec.IntValue SOUND_STREAMS;
    public static final ForgeConfigSpec.DoubleValue GEYSER_STEAM_DENSITY;
    public static final ForgeConfigSpec.IntValue GEYSER_STEAM_MAX_PARTICLES;
    public static final ForgeConfigSpec.BooleanValue GEYSER_STEAM_SHADER_REDUCTION;
    public static final ForgeConfigSpec.EnumValue<SteamShaderMode> GEYSER_STEAM_SHADER_MODE;
    public static final ForgeConfigSpec.DoubleValue GEYSER_STEAM_WIND_DRIFT;
    public static final ForgeConfigSpec.EnumValue<LeafColour> LEAF_COLOUR;
    public static final ForgeConfigSpec.BooleanValue RELIEF_BY_DEFAULT;

    /** The leaves of the larches, aspens and maples where there are no seasons. */
    public enum LeafColour { AUTUMN, SUMMER }

    public enum SteamShaderMode { AUTO, VANILLA, CUSTOM }

    /** How finely the caldera preview's cloud is drawn: its picture's size, its steps and its finest billows. */
    public enum CloudQuality { LOW, MEDIUM, HIGH, ULTRA }

    /**
     * How much white steam is drawn where lava runs into water, on this client (round 395): off, none at all; low, three
     * wisps of it at a time at most and 80 puffs alive; normal, six and 180; high, fourteen and 420. The shares are
     * small since round 407: the server sends a dozen puffs twice a second for every few blocks of shore, and one in a
     * hundred of them starts a wisp (three in five were drawn before, up to 1500, and stood along the shore as a wall).
     */
    public enum LavaSteam {
        OFF(false, 0.0f, 0, 0), LOW(true, 0.005f, 3, 80), NORMAL(true, 0.01f, 6, 180), HIGH(true, 0.03f, 14, 420);

        /** Whether any steam is drawn. */
        public final boolean drawn;
        /** The share of the puffs the server sends that start a wisp, and the most wisps rising at once. */
        public final float share;
        public final int wisps;
        /** The most puffs alive on this client at once. */
        public final int cap;

        LavaSteam(boolean drawn, float share, int wisps, int cap) {
            this.wisps = wisps;
            this.drawn = drawn;
            this.share = share;
            this.cap = cap;
        }
    }

    /**
     * How much mist hangs at the foot of the rivers' falls, on this client: off, none at all and nothing is looked for;
     * low, less than half the usual and at most 200 puffs alive; normal, 500; high, nearly twice the
     * usual and at most 1000.
     */
    public enum WaterfallMist {
        OFF(false, 0.0, 0, 0), LOW(true, 0.4, 200, 30), NORMAL(true, 1.0, 500, 80), HIGH(true, 1.8, 1000, 180);

        /** Whether any mist is drawn. */
        public final boolean drawn;
        /** The mist against the usual. */
        public final double share;
        /** The most puffs, and the most fine drops off the lip, alive on this client at once. */
        public final int cap, drops;

        WaterfallMist(boolean drawn, double share, int cap, int drops) {
            this.drawn = drawn;
            this.share = share;
            this.cap = cap;
            this.drops = drops;
        }
    }

    /** The morning fog in the valleys, on this client: none, half as thick as usual, or the usual. */
    public enum MorningFog {
        OFF(0f), LOW(0.5f), NORMAL(1f);

        /** How thick it is against the usual. */
        public final float share;

        MorningFog(float share) {
            this.share = share;
        }
    }

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.push("sky");
        STORM_CLOUDS = b
                .comment("Draw the weather's own clouds, which drift with the wind and gather into storms, in place of",
                        "vanilla's flat cloud layer. A shader pack that draws its own clouds keeps them, darkened by the rain.",
                        "The game's Clouds option still decides: turned off by you, no clouds are drawn. Distant Horizons turns",
                        "it off by itself at every start (its overrideVanillaGraphicsSettings); then its own Clouds setting",
                        "decides instead: on, the weather's clouds are drawn in place of its own; off, none.")
                .define("stormClouds", true);
        SHADER_OVERCAST = b
                .comment("Under a shader pack, a sky that is overcast wherever it rains: the pack is told the rain is full as",
                        "soon as it really rains where you stand, as vanilla's one weather tells it, and draws its cloud",
                        "cover, darkness and wet ground from that. Off, it is told how hard it rains, and a steady rain",
                        "is half a sky of cloud. The rain itself follows how hard it rains either way.")
                .define("shaderOvercast", true);
        MORNING_FOG = b
                .comment("Fog lying on the valley floors, the lakes and the rivers before dawn, after a clear, still, damp night,",
                        "gone an hour or two after sunrise; seen from a ridge it lies below you. None in deserts, in wind or in",
                        "rain. OFF draws none, LOW (the default) half as thick as NORMAL. Not under a shader pack.")
                .defineEnum("morningFog", MorningFog.LOW);
        RELIEF_CLOUD_HEIGHT = b
                .comment("How high the clouds lie in the worlds 960 blocks tall, FT's Geology (Relief) and FT's Geology (Tall), in",
                        "blocks: their mountains rise far over vanilla's cloud level of 192, where the clouds cut through their",
                        "sides. Every other world keeps 192. The weather's clouds, their lightning, the rain's ceiling and the",
                        "mist inside a cloud follow it, and so do vanilla's own clouds and a shader pack that asks the game",
                        "for the height. The weather's clouds are drawn past the edge of the view at short render distances;",
                        "vanilla's clouds this high are not, from the lowlands under six chunks: set them lower there.")
                .defineInRange("reliefCloudHeight", 320, 192, 640);
        RAIN_SLANT = b
                .comment("How far the wind may drive the rain aslant: the most a drop moves sideways for each block it falls",
                        "(0.35 is about 20 degrees, in a gale; 0 keeps it upright).")
                .defineInRange("rainSlant", 0.35, 0.0, 1.0);
        SCREEN_SHAKE = b
                .comment("How hard earthquakes, eruptions and their blasts shake the camera: 1 is the full shake, 0.5 half of it,",
                        "0 none, for anyone the swaying makes unwell. Only the camera: the ground still moves and things still fall.")
                .defineInRange("screenShake", 1.0, 0.0, 1.0);
        HAZARD_MESSAGES = b
                .comment("Show the lines about earthquakes and volcanoes, over the hotbar and in the chat: the P and S waves",
                        "and the early warning, a quake's size and place read off a seismograph, being woken by the shaking,",
                        "a pyroclastic flow coming down, a great volcano waking, Yellowstone erupting and the volcanic",
                        "winter. Off, they are hidden on this machine; the sounds, the shaking and the instruments' screens",
                        "stay. What a command answers is always shown.")
                .define("hazardMessages", true);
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
        WATERFALL_MIST = b
                .comment("The white mist at the foot of the rivers' falls, three blocks high and more, within 64 blocks, and the",
                        "fine drops off their lips: thicker at a higher and a wider fall, and carried off by the wind. OFF draws",
                        "none. LOW is under half the usual, at most 200 puffs. NORMAL (the default) at most 500. HIGH is nearly",
                        "twice the usual, at most 1000.")
                .defineEnum("waterfallMist", WaterfallMist.NORMAL);
        b.pop();
        b.push("trees");
        LEAF_COLOUR = b
                .comment("The leaves of the larches, aspens and maples: AUTUMN, gold and red (the default), or SUMMER, green.",
                        "Only where the world has no seasons: with Serene Seasons installed the season decides, and this does",
                        "nothing. Seen at once.")
                .defineEnum("leafColour", LeafColour.AUTUMN);
        b.pop();
        b.push("volcanoes");
        ERUPTION_CLOUDS = b
                .comment("The cloud spreading off the top of an explosive eruption's column, seen from a long way off, and the",
                        "lightning in it. Big and few: turn it off if an eruption on the horizon costs you frames.")
                .define("eruptionClouds", true);
        VOLCANIC_WINTER_HAZE = b
                .comment("The slight haze in the sky through a volcanic winter (the years after Yellowstone's eruption): the",
                        "daylight a little dimmer, the sun a little paler. Turn it off if it troubles a shader pack.")
                .define("volcanicWinterHaze", true);
        RED_SUNSETS = b
                .comment("Deep orange and red sunsets and sunrises with a purple sky over them, everywhere, for as long as the",
                        "haze of a great eruption lasts (the volcanic winter): strongest after Yellowstone's, less after a",
                        "large volcano's. Noon and night stay as they are. A shader pack may show little of it.")
                .define("redSunsets", true);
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
        ERUPTION_PRECURSOR = b
                .comment("The steam and ash that rise over a volcano or Yellowstone in the hours before a great eruption: thin",
                        "steam first, then grey bursts, then a growing column. Off: nothing shows until the eruption starts.",
                        "Drawn with fewer puffs where eruptionDetailDistance is under 1 (half of them at 0.5).")
                .define("eruptionPrecursor", true);
        ERUPTION_HINT_SHOWN = b
                .comment("Whether the one line of chat telling where the eruption settings are has been shown, at the first",
                        "eruption seen. Set it to false to see it once more.")
                .define("eruptionHintShown", false);
        LAVA_MESH = b
                .comment("Draw the molten surface of a running lava flow smoothly over the blocks: its edge creeping on a",
                        "pixel at a time and its surface sloping between the blocks, in vanilla's own lava textures. Off,",
                        "the flow is the blocks alone and moves on in whole blocks. Flows of the new lava model",
                        "(/geology lava start) and the made-up flow of /ftsdebug lava start draw it. Off by default since",
                        "the flow's open lava is a fluid the game draws itself, with sides and eased corners.")
                .define("lavaMeshOverFluid", false);
        LAVA_CRUST_PLATES = b
                .comment("Draw the crust on the smooth surface as the older made-up picture of plates and glowing cracks that",
                        "skins over step by step and rafts along fast channels. Off (the default), the surface looks as the",
                        "blocks do: open lava, then vanilla's magma where it has crusted, then the darker hot crust.")
                .define("lavaCrustPlates", false);
        LAVA_SMOOTH_RISE = b
                .comment("Draw the lava of a flow, open and crusted, rising smoothly between the server's writes: a",
                        "block of new lava comes as a film and swells, and a level written higher rises to it over about the time",
                        "till the next write, rather than jumping an eighth or two at once. Builds the chunk sections",
                        "where lava is rising again once a tick while it rises, within 128 blocks. Off, the lava is drawn",
                        "at the height the server wrote, at once.")
                .define("lavaSmoothRise", true);
        LAVA_RISE_LOG = b
                .comment("For testing: a line a second in the log (LAVA_RISE) while lava changes near: blocks come and",
                        "changed, the largest step of the drawn height from one tick to the next, the sections built",
                        "again for it, the frame rate, and the puffs of smoke over a crater's lake; and while such a lake is near. Every five",
                        "seconds another line on what the lava's smooth surface costs to draw.")
                .define("lavaRiseLog", false);
        LAVA_STEAM = b
                .comment("The white steam where lava runs into water, on this client: a campfire's smoke drawn white, on the",
                        "wind. OFF draws none. LOW at most three wisps at a time (80 puffs). NORMAL (the default) at most six",
                        "(180 puffs). HIGH at most fourteen (420 puffs). It also sets the thin dark smoke over a crater's lava",
                        "lake near you: none, at most 130, 400 and 700 puffs.")
                .defineEnum("lavaSteam", LavaSteam.NORMAL);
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
                        "front of clouds; without a shader pack AUTO also keeps far columns out of the fog. CUSTOM uses the soft",
                        "pass, which a cloud behind the column paints over.")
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
