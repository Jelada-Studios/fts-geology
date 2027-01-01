// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.config;

import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Central, hot-reloadable configuration backed by {@code fts_geology.toml}.
 *
 * <p>All thermodynamic tuning constants live here so server admins can rebalance
 * eruption cadence and violence without recompiling. Values are read once per tick
 * from the cached {@code .get()} accessors, which is cheap.</p>
 */
public final class GeyserConfig {

    public static final ForgeConfigSpec SPEC;

    // --- Thermodynamics -----------------------------------------------------
    public static final ForgeConfigSpec.DoubleValue HEAT_PER_LAVA_NEIGHBOR;
    public static final ForgeConfigSpec.DoubleValue AMBIENT_COOLING_PER_TICK;
    public static final ForgeConfigSpec.DoubleValue BOILING_POINT_C;
    public static final ForgeConfigSpec.DoubleValue MAX_TEMPERATURE_C;
    public static final ForgeConfigSpec.IntValue STEAM_EXPANSION_RATIO; // water:steam volume, ~1:1600

    // --- Pressure / eruption thresholds ------------------------------------
    public static final ForgeConfigSpec.DoubleValue PRESSURE_ERUPTION_THRESHOLD;
    public static final ForgeConfigSpec.DoubleValue PRESSURE_SAFE_THRESHOLD;
    public static final ForgeConfigSpec.DoubleValue CRUST_EROSION_PRESSURE;
    public static final ForgeConfigSpec.DoubleValue EXPLOSION_POWER;
    public static final ForgeConfigSpec.DoubleValue JET_UPWARD_VELOCITY;       // sustained flow
    public static final ForgeConfigSpec.DoubleValue JET_BURST_VELOCITY;        // extra kick at onset
    public static final ForgeConfigSpec.IntValue JET_BURST_DECAY_TICKS;        // how fast the burst fades
    public static final ForgeConfigSpec.DoubleValue ONSET_LAUNCH_VELOCITY;     // one-time blast at breakthrough
    public static final ForgeConfigSpec.IntValue ONSET_WATER_SCATTER;          // pool cells flung at onset
    public static final ForgeConfigSpec.BooleanValue VENT_BREAKS_OBSTRUCTIONS;  // blast through deliberate caps
    public static final ForgeConfigSpec.BooleanValue ERUPTIONS_START_FIRES;     // default ON
    public static final ForgeConfigSpec.BooleanValue ERUPTIONS_FELL_TREES;      // default ON
    public static final ForgeConfigSpec.BooleanValue CALDERA_PREVIEW_IMPACTS;   // default ON
    public static final ForgeConfigSpec.BooleanValue CALDERA_BOMB_SCARS;        // default ON
    public static final ForgeConfigSpec.BooleanValue CALDERA_FAR_VILLAGES;        // default true
    public static final ForgeConfigSpec.BooleanValue CALDERA_RUINS;               // default true
    public static final ForgeConfigSpec.DoubleValue CALDERA_BACKGROUND_WORK;      // default 1.5 ms a tick; 0 = off
    public static final ForgeConfigSpec.BooleanValue PLINIAN_AFTERMATH;           // default true
    public static final ForgeConfigSpec.DoubleValue CALDERA_BOMB_AMOUNT;          // default 2; 1 = the eruption's own
    public static final ForgeConfigSpec.DoubleValue PLINIAN_BOMB_AMOUNT;          // default 1
    public static final ForgeConfigSpec.IntValue BURNT_LAND_GREEN_DAYS;         // default 50; 0 = burnt land stays bare
    public static final ForgeConfigSpec.IntValue CALDERA_BOMB_SCAR_HEAL_DAYS;   // default 4; 0 = the scars never heal
    public static final ForgeConfigSpec.BooleanValue ASH_CASTS;                 // default ON
    public static final ForgeConfigSpec.BooleanValue HOT_SPRING_GREENHOUSE;     // default ON
    public static final ForgeConfigSpec.BooleanValue HOT_SPRING_COOKING;        // default ON
    public static final ForgeConfigSpec.BooleanValue ASH_CASTS_OF_PLAYERS;      // default ON
    public static final ForgeConfigSpec.BooleanValue CALDERA_SHOCK_BREAKS_BUILDS; // default OFF
    public static final ForgeConfigSpec.EnumValue<com.jeladastudios.ftsgeology.volcano.preview.CalderaFallout.Razes> CALDERA_CURRENT_RAZES; // default ALL
    public static final ForgeConfigSpec.BooleanValue CALDERA_CURRENT_FOLLOWS_GROUND; // default ON
    public static final ForgeConfigSpec.BooleanValue YELLOWSTONE_ERUPTIONS;       // default OFF
    public static final ForgeConfigSpec.DoubleValue YELLOWSTONE_ERUPTION_DAYS_MIN;
    public static final ForgeConfigSpec.DoubleValue VOLCANO_FLANK_SHARE;
    public static final ForgeConfigSpec.DoubleValue STRATO_PLINIAN_CHANCE;        // default 0: never by itself
    public static final ForgeConfigSpec.DoubleValue STRATO_PLINIAN_GAP_DAYS;
    public static final ForgeConfigSpec.DoubleValue STRATO_PLINIAN_UNREST_MINUTES;
    public static final ForgeConfigSpec.DoubleValue STRATO_PLINIAN_MIN_WORLD_DAYS;  // 0: from the start
    public static final ForgeConfigSpec.IntValue STRATO_PLINIAN_REACH;             // blocks; 0: only volcanoes a player is near
    public static final ForgeConfigSpec.DoubleValue YELLOWSTONE_ERUPTION_DAYS_MAX;
    public static final ForgeConfigSpec.DoubleValue YELLOWSTONE_UNREST_DAYS;
    public static final ForgeConfigSpec.IntValue ASH_VEIL_THICK_DAYS;        // a caldera's ash veil, thick
    public static final ForgeConfigSpec.IntValue ASH_VEIL_THIN_DAYS;         // and thin after
    public static final ForgeConfigSpec.IntValue VOLCANIC_WINTER_YEARS;      // the cold years after Yellowstone's eruption
    public static final ForgeConfigSpec.DoubleValue VOLCANIC_WINTER_COOLING;
    public static final ForgeConfigSpec.IntValue VOLCANIC_WINTER_DAYS_PER_YEAR;
    public static final ForgeConfigSpec.DoubleValue VOLCANIC_WINTER_CROP_SLOWDOWN;
    public static final ForgeConfigSpec.BooleanValue VOLCANIC_WINTER_SNOW_SETTLES;
    public static final ForgeConfigSpec.DoubleValue VENT_FORCE_BREACH_PRESSURE; // P needed to blast a hard cap
    public static final ForgeConfigSpec.BooleanValue VENT_LAUNCHES_PLUGS;       // an eruption throws a thin plug out

    // --- Retrogen / worldgen ------------------------------------------------
    public static final ForgeConfigSpec.IntValue RETROGEN_MAX_Y;      // never touch above this
    public static final ForgeConfigSpec.IntValue RETROGEN_MIN_Y;      // deepest scan level
    public static final ForgeConfigSpec.IntValue CHAMBER_TARGET_HEIGHT;
    public static final ForgeConfigSpec.DoubleValue CHAMBER_SPAWN_CHANCE; // per candidate column
    public static final ForgeConfigSpec.BooleanValue SURFACE_CATCHUP_AUTO;
    public static final ForgeConfigSpec.BooleanValue RETROGEN_ENABLED;
    public static final ForgeConfigSpec.IntValue RETROGEN_CHUNKS_PER_TICK;
    public static final ForgeConfigSpec.IntValue IGNITER_DELAY_TICKS;      // placed igniter -> geyser delay

    // --- Basin water budget -------------------------------------------------
    public static final ForgeConfigSpec.IntValue CHAMBER_DRAIN_INTERVAL_TICKS; // 1 water cell lost per N ticks while erupting
    public static final ForgeConfigSpec.IntValue CHAMBER_REFILL_INTERVAL_TICKS; // 1 water cell regained per N ticks while recharging/cooling

    // --- Emergent (player-built) geysers -----------------------------------
    public static final ForgeConfigSpec.BooleanValue EMERGENT_ENABLED;
    public static final ForgeConfigSpec.BooleanValue EMERGENT_DESTRUCTIVE;
    public static final ForgeConfigSpec.IntValue EMERGENT_SCAN_INTERVAL_TICKS;
    public static final ForgeConfigSpec.IntValue EMERGENT_SCAN_RADIUS;
    public static final ForgeConfigSpec.IntValue EMERGENT_MIN_WATER;
    public static final ForgeConfigSpec.IntValue EMERGENT_LAVA_DEPTH;
    public static final ForgeConfigSpec.IntValue EMERGENT_MIN_SPACING;   // don't place cores this close together
    public static final ForgeConfigSpec.IntValue EMERGENT_DESTROY_RADIUS; // base block-break radius on eruption

    // --- Branching root-vents ----------------------------------------------
    public static final ForgeConfigSpec.BooleanValue BRANCHING_VENTS_ENABLED;
    public static final ForgeConfigSpec.IntValue BRANCH_MAX_COUNT;
    public static final ForgeConfigSpec.IntValue BRANCH_MAX_LENGTH;
    public static final ForgeConfigSpec.IntValue BRANCH_CARVE_BUDGET;  // total cells across all branches
    public static final ForgeConfigSpec.DoubleValue BRANCH_SPLIT_CHANCE;

    // --- Hot springs --------------------------------------------------------
    public static final ForgeConfigSpec.DoubleValue HOT_SPRING_SPAWN_CHANCE; // per-chunk surface pool
    public static final ForgeConfigSpec.IntValue HOT_SPRING_RADIUS;          // warmth / melt radius
    public static final ForgeConfigSpec.DoubleValue TRAVERTINE_TERRACE_CHANCE; // per fitting chunk, new worlds
    public static final ForgeConfigSpec.BooleanValue DYNAMIC_TREES;            // our trees as Dynamic Trees, where installed
    public static final ForgeConfigSpec.DoubleValue BIG_TREES, AUTUMN_TREES, FOREST_FLOOR, WILD_PLANTS;   // share of the designed number, new worlds
    public static final ForgeConfigSpec.DoubleValue EXPLOSION_CRATER_CHANCE;   // per 64-block cell of basin, new worlds
    public static final ForgeConfigSpec.BooleanValue HOT_SPRING_REGEN;       // grant regeneration while soaking
    public static final ForgeConfigSpec.BooleanValue HOT_SPRING_CURE;        // a long soak gives a five-minute cure

    // --- Volcanoes ----------------------------------------------------------
    public static final ForgeConfigSpec.IntValue VOLCANO_DORMANT_MIN_TICKS; // quiet time between eruptions
    public static final ForgeConfigSpec.IntValue VOLCANO_DORMANT_MAX_TICKS;
    public static final ForgeConfigSpec.IntValue VOLCANO_RUMBLE_TICKS;      // black-smoke warning before it blows
    public static final ForgeConfigSpec.IntValue VOLCANO_ERUPT_TICKS;       // how long lava fountains
    public static final ForgeConfigSpec.IntValue VOLCANO_BOMBS_PER_ERUPTION;
    public static final ForgeConfigSpec.IntValue VOLCANO_RESERVOIR_RADIUS;  // deep magma-chamber radius
    public static final ForgeConfigSpec.DoubleValue VOLCANO_BOMB_REACH;
    public static final ForgeConfigSpec.BooleanValue VOLCANO_BOMBS_MELT_IN_LAVA;
    public static final ForgeConfigSpec.BooleanValue LARGE_SUMMIT_LOADS_GROUND; // a large summit loads its own ground to be finished
    public static final ForgeConfigSpec.IntValue VOLCANO_CRATER_RADIUS;     // summit crater/lava-pool radius
    public static final ForgeConfigSpec.IntValue VOLCANO_LAVA_BUDGET;       // lava cells per eruption
    public static final ForgeConfigSpec.IntValue VOLCANO_LAVA_COOL_SECONDS; // seconds a flow runs before its front freezes
    public static final ForgeConfigSpec.BooleanValue QUAKE_TRIGGERS_ERUPTIONS; // big quakes set nearby volcanoes off
    public static final ForgeConfigSpec.DoubleValue QUAKE_ERUPTION_CHANCE;
    public static final ForgeConfigSpec.IntValue QUAKE_ERUPTION_DELAY_MIN_TICKS;
    public static final ForgeConfigSpec.IntValue QUAKE_ERUPTION_DELAY_MAX_TICKS;
    public static final ForgeConfigSpec.DoubleValue DORMANT_VOLCANO_QUIET_FACTOR; // how much longer a dormant one sleeps
    public static final ForgeConfigSpec.BooleanValue VOLCANIC_ASHFALL;      // default ON
    public static final ForgeConfigSpec.BooleanValue VOLCANO_GROUND_BIOME;
    public static final ForgeConfigSpec.BooleanValue ASHFALL_BURIES_CROPS;  // default ON
    public static final ForgeConfigSpec.BooleanValue VOLCANO_ERUPTIONS;     // off: volcanoes sleep for good
    public static final ForgeConfigSpec.DoubleValue SEA_ISLAND_HOURS;       // an island's birth out of the sea, hours (SeaIslands)
    public static final ForgeConfigSpec.IntValue SEA_ISLAND_RADIUS;         // half its width, blocks
    public static final ForgeConfigSpec.IntValue SEA_ISLAND_WRITES;         // blocks it lays a tick at most
    public static final ForgeConfigSpec.DoubleValue SEA_ISLAND_MS;          // and the milliseconds it may take
    public static final ForgeConfigSpec.IntValue SEA_ISLAND_KEEP_AWAY;      // from the spawn and from beds, blocks
    public static final ForgeConfigSpec.BooleanValue SEA_ISLANDS;           // islands born at sea by themselves
    public static final ForgeConfigSpec.BooleanValue SEA_ISLAND_BURSTS;     // a birth in bursts and rests, not one even growth
    public static final ForgeConfigSpec.DoubleValue SEA_ISLAND_AGAIN_DAYS;  // between two later eruptions of one, game days
    public static final ForgeConfigSpec.DoubleValue SEA_ISLAND_DAYS;        // game days between two, on average
    public static final ForgeConfigSpec.DoubleValue SEA_ISLAND_ORDINARY_DAYS; // how long one waits for a volcanic sea
    public static final ForgeConfigSpec.DoubleValue SEA_ISLAND_EROSION;     // how fast the waves cut a young island
    public static final ForgeConfigSpec.BooleanValue PLAYER_FINDING;        // players may ask find/field, told roughly (PlayerFinding)
    public static final ForgeConfigSpec.IntValue PLAYER_FIND_COOLDOWN;      // seconds between two of a player's searches, 0 = none
    public static final ForgeConfigSpec.IntValue PLAYER_FIND_SECONDS;       // seconds of work a player's find may do
    public static final ForgeConfigSpec.BooleanValue VOLCANO_UNREST;        // swarm, warming springs before an eruption
    public static final ForgeConfigSpec.IntValue VOLCANO_UNREST_TICKS;
    public static final ForgeConfigSpec.BooleanValue FISSURE_ERUPTIONS;     // Reykjanes-style events on rifts
    public static final ForgeConfigSpec.DoubleValue FISSURE_ERUPTION_DAYS;
    public static final ForgeConfigSpec.IntValue FISSURE_UNREST_TICKS;
    public static final ForgeConfigSpec.IntValue FISSURE_LAVA;
    public static final ForgeConfigSpec.IntValue PYROCLASTIC_FLOWS;         // per eruption of an explosive volcano
    public static final ForgeConfigSpec.DoubleValue PYROCLASTIC_FLOW_REACH;
    public static final ForgeConfigSpec.BooleanValue VOLCANIC_GAS;          // CO2 in hollows while restless
    public static final ForgeConfigSpec.DoubleValue ASH_WEATHERING;         // how fast ash washes off, 0 never
    public static final ForgeConfigSpec.BooleanValue ASH_LOAD_COLLAPSES_ROOFS;
    public static final ForgeConfigSpec.BooleanValue SOIL_FROM_BEDROCK;     // default ON
    public static final ForgeConfigSpec.BooleanValue SOIL_UNDER_GRASS;      // that soil under its turf, by the climate

    // --- Cooldown / recharge cycle -----------------------------------------
    public static final ForgeConfigSpec.IntValue COOLDOWN_TICKS_MIN;  // seconds, whatever the name: 6000 is about 100 min
    public static final ForgeConfigSpec.IntValue COOLDOWN_TICKS_MAX;  // 12000 is about 200 min
    public static final ForgeConfigSpec.DoubleValue GEYSER_INTERVAL_SCALE; // natural core intervals, 1 = class ranges
    public static final ForgeConfigSpec.DoubleValue RECHARGE_INTAKE_FRACTION; // % of surface water sucked back (0.20)
    public static final ForgeConfigSpec.IntValue CONE_BUILD_ERUPTIONS; // eruptions before cone forms
    public static final ForgeConfigSpec.IntValue ERUPTION_TICKS_PER_MAGNITUDE; // spout duration per size unit
    public static final ForgeConfigSpec.IntValue WATER_SPOUT_MAX_TICKS;         // hard cap on the water phase
    public static final ForgeConfigSpec.BooleanValue TRAVERTINE_ENABLED;        // sinter terraces on runoff
    public static final ForgeConfigSpec.DoubleValue TRAVERTINE_DEPOSIT_CHANCE;  // per-attempt deposit odds


    // --- Steam scalds -------------------------------------------------------
    public static final ForgeConfigSpec.BooleanValue STEAM_DAMAGE;
    public static final ForgeConfigSpec.DoubleValue STEAM_DAMAGE_SCALE;
    public static final ForgeConfigSpec.BooleanValue STEAM_HURTS_MOBS;
    public static final ForgeConfigSpec.BooleanValue HOT_CRUST_BREAKS;          // default ON
    public static final ForgeConfigSpec.DoubleValue HOT_CRUST_CHANCE;           // default 0.03
    public static final ForgeConfigSpec.BooleanValue HOT_CRUST_SCALD;           // default ON
    public static final ForgeConfigSpec.BooleanValue HOT_POOL_SCALD;

    // --- Tectonics (plate + fault-line model) -------------------------------
    public static final ForgeConfigSpec.BooleanValue TECTONICS_ENABLED;
    public static final ForgeConfigSpec.DoubleValue PLATE_SCALE;  // blocks per plate cell
    public static final ForgeConfigSpec.DoubleValue PLATE_JITTER; // 0 = square grid, 1 = very irregular
    public static final ForgeConfigSpec.DoubleValue FAULT_WIDTH;  // blocks either side counted as "on the fault"

    // --- Hotspots (intraplate mantle plumes) --------------------------------
    public static final ForgeConfigSpec.BooleanValue HOTSPOTS_ENABLED;
    public static final ForgeConfigSpec.DoubleValue HOTSPOT_SCALE;        // grid cell size, blocks
    public static final ForgeConfigSpec.DoubleValue HOTSPOT_DENSITY;      // fraction of cells with a plume
    public static final ForgeConfigSpec.DoubleValue HOTSPOT_RADIUS;       // active dome radius, blocks
    public static final ForgeConfigSpec.DoubleValue HOTSPOT_TRAIL_LENGTH; // extinct chain length, blocks
    public static final ForgeConfigSpec.BooleanValue BIOME_ANCHORING;      // settle on thermal biomes
    public static final ForgeConfigSpec.DoubleValue HOTSPOT_FEATURE_BOOST; // geyser-basin density multiplier
    public static final ForgeConfigSpec.DoubleValue HOTSPOT_BASIN_SCALE;   // geyser basin grid, blocks
    public static final ForgeConfigSpec.DoubleValue HOTSPOT_BASIN_DENSITY; // fraction of cells that are basins

    // --- Depth scale (blocks to real metres) --------------------------------
    public static final ForgeConfigSpec.DoubleValue METRES_PER_BLOCK;
    public static final ForgeConfigSpec.DoubleValue METRES_PER_BLOCK_HORIZONTAL;

    // --- Tectonic feature placement ----------------------------------------
    public static final ForgeConfigSpec.BooleanValue TECTONIC_PLACEMENT;   // gate geysers/springs on geology
    public static final ForgeConfigSpec.DoubleValue VOLCANO_SPAWN_CHANCE;  // per-chunk, before suitability
    public static final ForgeConfigSpec.BooleanValue LARGE_VOLCANOES;      // raised with new terrain
    public static final ForgeConfigSpec.DoubleValue LARGE_VOLCANO_CHANCE;  // share of suitable sites
    public static final ForgeConfigSpec.BooleanValue OCEAN_VOLCANOES;      // islands, atolls, guyots

    public static final ForgeConfigSpec.DoubleValue OCEAN_TRAIL_LENGTH;    // a plume's track through the sea, blocks
    public static final ForgeConfigSpec.BooleanValue DEEP_STRUCTURE_ENABLED;
    public static final ForgeConfigSpec.BooleanValue DEEP_SURFACE_OUTCROP;  // boundary rock reaches daylight
    public static final ForgeConfigSpec.IntValue DEEP_SOIL_DEPTH;           // topsoil left untouched
    public static final ForgeConfigSpec.BooleanValue OCEANIC_RIDGE_ENABLED;
    public static final ForgeConfigSpec.BooleanValue GEOLOGY_AT_GENERATION; // deep geology written as chunks generate
    public static final ForgeConfigSpec.EnumValue<com.jeladastudios.ftsgeology.worldgen.relief.ParallelFeatures.Mode> RELIEF_PARALLEL_FEATURES; // relief world: features off the one queue
    public static final ForgeConfigSpec.BooleanValue ORE_GENESIS_ENABLED;   // ore laid down by tectonic setting
    public static final ForgeConfigSpec.BooleanValue ORE_OUTCROPS;          // large ore bodies that crop out, their float
    public static final ForgeConfigSpec.BooleanValue ROCK_ORES;             // vanilla ores in the mod's rocks, in the rock's own look
    public static final ForgeConfigSpec.BooleanValue COAL_IN_BASINS;        // coal veins keep to the basins, slate outside them
    public static final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> DISABLED_ORES; // ore kinds a pack turns off (OreFilter)
    public static final ForgeConfigSpec.BooleanValue PETROLEUM;             // oil and gas fields in the basins
    public static final ForgeConfigSpec.DoubleValue PETROLEUM_CHANCE;       // share of basin grid cells with a field
    public static final ForgeConfigSpec.BooleanValue FOSSIL_BEDS;            // Jurassic Reborn fossils laid by the geology

    // --- Earthquakes --------------------------------------------------------
    public static final ForgeConfigSpec.BooleanValue QUAKES_ENABLED;
    public static final ForgeConfigSpec.BooleanValue QUAKES_BREAK_BUILDS;  // default OFF
    public static final ForgeConfigSpec.BooleanValue UNSUPPORTED_BLOCKS_FALL;   // default ON
    public static final ForgeConfigSpec.BooleanValue FALLING_INCLUDES_BUILDS;   // default ON
    public static final ForgeConfigSpec.BooleanValue QUAKE_CAVE_COLLAPSE;       // cave roofs come down
    public static final ForgeConfigSpec.BooleanValue QUAKE_PRESERVES_ORES;      // ore stays put in a quake
    public static final ForgeConfigSpec.IntValue CAVE_COLLAPSE_DEPTH;           // how deep a probe looks
    public static final ForgeConfigSpec.IntValue QUAKE_BLOCKS_PER_TICK;    // main-thread apply budget
    public static final ForgeConfigSpec.IntValue QUAKE_WARNING_TICKS;      // alert window before the ground moves
    public static final ForgeConfigSpec.BooleanValue QUAKE_CHAT;           // quake alerts in chat, not over the hotbar
    public static final ForgeConfigSpec.IntValue QUAKE_FELT_RANGE;         // farthest a quake's shaking is felt
    public static final ForgeConfigSpec.IntValue QUAKE_DAMAGE_RANGE;       // farthest the shaking loosens builds
    public static final ForgeConfigSpec.BooleanValue QUAKE_AFTERSHOCKS;
    public static final ForgeConfigSpec.BooleanValue EXPERIMENT_MODE; // default false: quakes for a science experiment
    public static final ForgeConfigSpec.BooleanValue QUAKE_LIQUEFACTION;
    public static final ForgeConfigSpec.BooleanValue QUAKE_LANDSLIDES;
    public static final ForgeConfigSpec.IntValue QUAKE_REPAIR_WAIT_SECONDS; // most a spring/river waits on settling
    public static final ForgeConfigSpec.BooleanValue RAIN_LANDSLIDES;
    public static final ForgeConfigSpec.DoubleValue RAIN_LANDSLIDE_RATE;
    public static final ForgeConfigSpec.BooleanValue SLOPE_SUPPORT;          // retaining walls, anchors, drains, trees
    public static final ForgeConfigSpec.DoubleValue AFTERSHOCK_RATE;
    public static final ForgeConfigSpec.IntValue AFTERSHOCK_MAX;
    public static final ForgeConfigSpec.DoubleValue AFTERSHOCK_DAYS;
    public static final ForgeConfigSpec.DoubleValue FORESHOCK_SHARE;
    public static final ForgeConfigSpec.IntValue QUAKE_AMBIENT_INTERVAL;   // ticks between ambient rolls
    public static final ForgeConfigSpec.DoubleValue QUAKE_RECURRENCE_DAYS; // mean interval between ruptures
    public static final ForgeConfigSpec.BooleanValue STRESS_TRANSFER;      // a rupture brings on the stretches beyond it
    public static final ForgeConfigSpec.DoubleValue STRESS_TRANSFER_SHARE; // by this share of their cycle at most
    public static final ForgeConfigSpec.IntValue STRESS_TRANSFER_REACH;    // out to this many stretches past its ends
    public static final ForgeConfigSpec.BooleanValue SMALL_QUAKES;         // magnitude 2.5 to 5 on the faults
    public static final ForgeConfigSpec.BooleanValue INDUCED_QUAKES;       // small quakes under a producing oil field
    public static final ForgeConfigSpec.DoubleValue INDUCED_QUAKE_RATE;
    public static final ForgeConfigSpec.DoubleValue SMALL_QUAKE_RATE;      // small quakes a day per stretch
    public static final ForgeConfigSpec.DoubleValue QUAKE_FELT_FLOOR;      // the faintest shaking felt
    public static final ForgeConfigSpec.BooleanValue QUAKE_FAINT_AT_REST;  // faint quakes felt only standing still
    public static final ForgeConfigSpec.BooleanValue TOPOGRAPHIC_AMPLIFICATION; // hilltops shaken harder
    public static final ForgeConfigSpec.DoubleValue TOPOGRAPHIC_AMPLIFICATION_MAX; // its most, Mercalli units
    public static final ForgeConfigSpec.DoubleValue QUAKE_WAKES_SLEEPERS;  // Mercalli that wakes a sleeping player
    public static final ForgeConfigSpec.BooleanValue QUAKE_INFO_NEEDS_INSTRUMENT; // size and place only off an instrument
    public static final ForgeConfigSpec.IntValue QUAKE_MAX_FISSURE_DEPTH;  // divergent rift depth cap
    public static final ForgeConfigSpec.IntValue QUAKE_MAX_RUPTURE;        // cap on rupture length, blocks
    public static final ForgeConfigSpec.IntValue QUAKE_PENDING_LIMIT;      // deferred edits held for unloaded chunks
    public static final ForgeConfigSpec.IntValue QUAKE_MAX_EDITS;          // hard cap on one quake
    public static final ForgeConfigSpec.IntValue TICK_BUDGET_MS;           // wall-clock brake, whole mod
    public static final ForgeConfigSpec.BooleanValue QUAKE_LAYERED;        // move the whole fault at once
    public static final ForgeConfigSpec.IntValue DEEP_STRUCTURE_BUDGET;    // block edits per chunk

    // --- Sulfur -------------------------------------------------------------
    public static final ForgeConfigSpec.BooleanValue SULFUR_ENABLED;
    public static final ForgeConfigSpec.DoubleValue SULFUR_DEPOSIT_CHANCE;

    // --- Integration with other mods ----------------------------------------
    public static final ForgeConfigSpec.BooleanValue SUGGEST_OPTIONAL_MODS;   // default ON
    public static final ForgeConfigSpec.BooleanValue TFC_COMPAT;             // write TFC blocks on a TFC world
    public static final ForgeConfigSpec.IntValue STALL_REPORT_SECONDS;       // default 30, 0 = off
    public static final ForgeConfigSpec.BooleanValue UPDATE_NOTICE;
    public static final ForgeConfigSpec.BooleanValue OLDER_WORLD_NOTICE;
    public static final ForgeConfigSpec.BooleanValue LOW_MEMORY_NOTICE;
    public static final ForgeConfigSpec.BooleanValue DH_STATS;
    public static final ForgeConfigSpec.BooleanValue DH_TERRAIN;
    public static final ForgeConfigSpec.BooleanValue REMOVED_MOD_BLOCKS;     // a removed mod's rock stays rock
    public static final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> REMOVED_MOD_BLOCK_RULES;
    public static final ForgeConfigSpec.BooleanValue UNIFY_ORES;                 // one ore of a kind in new chunks
    public static final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> UNIFY_ORES_ORDER;
    public static final ForgeConfigSpec.BooleanValue UNIFY_EXISTING_CHUNKS;
    public static final ForgeConfigSpec.BooleanValue GEOLOGICAL_MOD_ORES;         // mod ores in their deposits
    public static final ForgeConfigSpec.BooleanValue TAN_STONE_HOUSE;             // Tough As Nails: volcanic stone rooms ease the temperature
    public static final ForgeConfigSpec.DoubleValue TAN_STONE_SHARE;              // share of the walls and roof that must be volcanic stone
    public static final ForgeConfigSpec.IntValue TAN_SHELTER_REACH;               // blocks the look round reaches for walls and roof
    public static final ForgeConfigSpec.BooleanValue TAN_VOLCANIC_WINTER;         // Tough As Nails: a volcanic winter makes it colder
    public static final ForgeConfigSpec.DoubleValue TAN_WINTER_STEP;              // degrees C of winter cold for each step colder
    public static final ForgeConfigSpec.BooleanValue VERBOSE_LOG;            // default OFF
    public static final ForgeConfigSpec.BooleanValue SERVER_REPORTS;         // default OFF (ServerReport)
    public static final ForgeConfigSpec.IntValue SERVER_REPORT_MINUTES;

    // --- Hydrology (groundwater) ---------------------------------------------
    public static final ForgeConfigSpec.BooleanValue RIVERS;                 // default ON, experimental
    public static final ForgeConfigSpec.BooleanValue RIVERS_REFILL;          // lost river water comes back
    public static final ForgeConfigSpec.BooleanValue RIVER_WATER;            // water in the channels (off: dry, for another mod)
    public static final ForgeConfigSpec.EnumValue<com.jeladastudios.ftsgeology.worldgen.terrain.RiverSystem.Kind> NEW_WORLD_RIVERS; // with Streams: whose rivers
    public static final ForgeConfigSpec.DoubleValue RELIEF_BIOME_SIZE;          // new relief worlds: how big the biome patches are
    public static final ForgeConfigSpec.DoubleValue RELIEF_TEMPERATURE_OFFSET;  // new relief worlds: colder or warmer climate
    public static final ForgeConfigSpec.BooleanValue LONE_MASSIFS;              // new relief worlds: lone fault-block massifs
    public static final ForgeConfigSpec.DoubleValue LONE_MASSIF_CHANCE;         // new relief worlds: how often they are tried
    public static final ForgeConfigSpec.EnumValue<com.jeladastudios.ftsgeology.worldgen.relief.StartPlace> RELIEF_START_PLACE; // new relief worlds: where the first spawn goes
    public static final ForgeConfigSpec.BooleanValue SOIL_WATER;             // the ground's water, kept per chunk
    public static final ForgeConfigSpec.BooleanValue SOIL_WATER_TINT;        // grass coloured by the water in the ground
    public static final ForgeConfigSpec.BooleanValue SOIL_WATER_GROUND;      // grass dying back, mud, rain-fed farmland
    public static final ForgeConfigSpec.BooleanValue SEA_WATER_SALTY;        // sea water waters no field
    public static final ForgeConfigSpec.BooleanValue DAMS;                   // dammed rivers fill; weak dams break
    public static final ForgeConfigSpec.IntValue DAM_MAX_AREA;               // most water surface one reservoir layer may cover
    public static final ForgeConfigSpec.IntValue DAM_MAX_REACH;              // how far from its dam a reservoir may reach
    public static final ForgeConfigSpec.BooleanValue WATER_LOAD_COLLAPSE;    // cave roofs under new water, drained karst
    public static final ForgeConfigSpec.DoubleValue SINKHOLE_WARNING_DAYS;    // days a drawn-down karst roof takes to fall
    public static final ForgeConfigSpec.DoubleValue SUBSIDENCE;               // clay settling over ground the wells drew down
    public static final ForgeConfigSpec.BooleanValue REGIONAL_RAIN;           // storms instead of one weather for the world
    public static final ForgeConfigSpec.DoubleValue RAIN_AMOUNT;              // how much of the land the weather keeps under rain
    public static final ForgeConfigSpec.DoubleValue RAIN_STRENGTH;            // how hard the storms rain
    public static final ForgeConfigSpec.DoubleValue STORM_LENGTH;             // how long the storms last
    public static final ForgeConfigSpec.DoubleValue STORM_SIZE;               // how wide the storms are
    public static final ForgeConfigSpec.BooleanValue PUDDLES;                 // the mod's own puddles, without Puddles & Floods
    public static final ForgeConfigSpec.BooleanValue RIVER_SPILLS;            // a river runs out through a bank taken away
    public static final ForgeConfigSpec.BooleanValue STREAMS_DRY_UP;          // a well's cone dries the small streams over it
    public static final ForgeConfigSpec.BooleanValue RIVER_FLOODS;            // rivers over their banks in heavy rain on soaked ground
    public static final ForgeConfigSpec.BooleanValue SEASONAL_RIVERS;         // the rivers' high water of their season (Serene Seasons)
    public static final ForgeConfigSpec.BooleanValue SEASONAL_HIGH_WATER;     // the high water laid as blocks over the banks (off: the river stands where it was made)
    public static final ForgeConfigSpec.BooleanValue SEASONAL_SNOW;           // the mountains' snow line down in winter, up in summer (Serene Seasons)
    public static final ForgeConfigSpec.BooleanValue HOLLOW_PONDS;            // rain running off into closed hollows stands there as ponds
    public static final ForgeConfigSpec.BooleanValue LAKE_LEVELS;             // lakes down a block in a long drought
    public static final ForgeConfigSpec.BooleanValue KARST;                  // rivers sink, caves, sinkholes
    public static final ForgeConfigSpec.BooleanValue WATER_TABLE_ENABLED;
    public static final ForgeConfigSpec.DoubleValue WATER_TABLE_SUBDUAL;      // relief it copies, 0..1
    public static final ForgeConfigSpec.IntValue WATER_TABLE_DEPTH_TEMPERATE; // blocks below the land
    public static final ForgeConfigSpec.IntValue WATER_TABLE_DEPTH_ARID;
    public static final ForgeConfigSpec.IntValue WATER_TABLE_DEPTH_HUMID;
    public static final ForgeConfigSpec.BooleanValue SPRING_RENEWAL_ENABLED;
    public static final ForgeConfigSpec.BooleanValue QUAKES_BREAK_STRUCTURES;
    public static final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> BUILDING_MODS;
    public static final ForgeConfigSpec.BooleanValue SHAKING_LOOSENS_BUILDS;
    public static final ForgeConfigSpec.BooleanValue RAILS_BREAK_ONLY_ON_RUPTURE;
    public static final ForgeConfigSpec.DoubleValue SHAKING_DAMAGE;
    public static final ForgeConfigSpec.DoubleValue ISOLATOR_SHAKING_SHARE;   // of the shaking a seismic isolator lets through
    public static final ForgeConfigSpec.IntValue ISOLATOR_NEAR_FAULT;          // blocks from the rupture where it lets more through
    public static final ForgeConfigSpec.DoubleValue ISOLATOR_NEAR_FAULT_SHARE;
    public static final ForgeConfigSpec.BooleanValue SHAKING_FELLS_TREES;
    // The risk score (quake/risk/RiskScore): a student's formula, every constant of it here so he can change it.
    public static final ForgeConfigSpec.DoubleValue RISK_WEIGHT_FAULT, RISK_WEIGHT_VOLCANO, RISK_WEIGHT_GROUND;
    public static final ForgeConfigSpec.DoubleValue RISK_FAULT_TOP, RISK_FAULT_OFFSET;
    public static final ForgeConfigSpec.DoubleValue RISK_VOLCANO_TOP, RISK_VOLCANO_OFFSET, RISK_ASH_FLOOR;
    public static final ForgeConfigSpec.EnumValue<com.jeladastudios.ftsgeology.quake.risk.RiskScore.VolcanoMode> RISK_VOLCANO_MODE;
    public static final ForgeConfigSpec.DoubleValue RISK_VOLCANO_POWER_REACH;
    public static final ForgeConfigSpec.DoubleValue RISK_SOIL_PEAK, RISK_SOIL_WIDTH;
    public static final ForgeConfigSpec.DoubleValue RISK_SOIL_ROCK, RISK_SOIL_SOIL, RISK_SOIL_WET_SOIL, RISK_SOIL_SAND,
            RISK_SOIL_SATURATED;
    public static final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> RISK_DURABILITY;
    public static final ForgeConfigSpec.DoubleValue RISK_FOOTING_SCALE, RISK_HEIGHT_SCALE, RISK_TOPOGRAPHY_SCALE;
    public static final ForgeConfigSpec.DoubleValue RISK_ISOLATOR_FAR, RISK_ISOLATOR_NEAR, RISK_ISOLATOR_NEAR_FAULT;
    public static final ForgeConfigSpec.DoubleValue RISK_ISOLATOR_SHARE;
    public static final ForgeConfigSpec.IntValue RISK_COOLDOWN;
    // The time terms beside the risk score (quake/DynamicRisk): the clock's window, and their weights (0: left out).
    public static final ForgeConfigSpec.DoubleValue RISK_CLOCK_DAYS, RISK_AFTERSHOCK_WEIGHT, RISK_CLOCK_WEIGHT;
    // The live data panel (panel/LivePanel): who may open it.
    public static final ForgeConfigSpec.EnumValue<com.jeladastudios.ftsgeology.panel.LivePanel.Access> LIVE_PANEL;
    public static final ForgeConfigSpec.DoubleValue SPRING_STAGE_ONE_DAYS;
    public static final ForgeConfigSpec.DoubleValue SPRING_STAGE_TWO_DAYS;
    public static final ForgeConfigSpec.DoubleValue SPRING_STAGE_THREE_DAYS;
    public static final ForgeConfigSpec.DoubleValue SPRING_MAT_DAYS;       // how long a dried spring's colours take to go
    public static final ForgeConfigSpec.BooleanValue QUAKES_OPEN_NEW_SPRINGS;
    public static final ForgeConfigSpec.DoubleValue QUAKE_SPRING_CHANCE;   // per magnitude over 3
    public static final ForgeConfigSpec.DoubleValue OCEAN_SHARE;           // share of plates that are oceanic (own terrain)
    public static final ForgeConfigSpec.DoubleValue TERRAIN_BELT_FACTOR;   // mountain belt width, in fault widths
    public static final ForgeConfigSpec.DoubleValue TERRAIN_UPLIFT;        // blocks a collision lifts the ground
    public static final ForgeConfigSpec.DoubleValue DEM_HEIGHT_SCALE;      // how much the real mountain crops are exaggerated
    public static final ForgeConfigSpec.BooleanValue LITHOLOGY;           // rock sequences under the ground (own terrain)
    public static final ForgeConfigSpec.DoubleValue LAYER_THICKNESS, LAYER_TILT, PLUTONS, DIKES, CONTACT_WANDER;
    public static final ForgeConfigSpec.IntValue STEEP_RISE;              // rise in two blocks that bares a slope
    public static final ForgeConfigSpec.IntValue HUMID_STEEP_RISE;        // the same, wet and under the tree line
    public static final ForgeConfigSpec.DoubleValue TALUS_GREENING;       // share of low scree grown over
    public static final ForgeConfigSpec.DoubleValue LEDGE_GREENING;       // share of a wet cliff's ledges green
    public static final ForgeConfigSpec.DoubleValue ALLUVIAL_CROP_GROWTH; // how much faster crops ripen on a floodplain
    public static final ForgeConfigSpec.DoubleValue VOLCANIC_CROP_GROWTH; // how much faster crops ripen on volcanic soil
    public static final ForgeConfigSpec.BooleanValue VOLCANIC_SOIL_EXTRA_TICKS; // extra random ticks for plants without the crop event
    public static final ForgeConfigSpec.DoubleValue ASH_FERTILISER_CHANCE; // chance a handful of ash feeds a crop

    // --- Lava flow model (round 306 prototype) ------------------------------
    public static final ForgeConfigSpec.BooleanValue LAHARS;              // default OFF
    public static final ForgeConfigSpec.BooleanValue LAHARS_BREAK_BUILDS; // default OFF
    public static final ForgeConfigSpec.BooleanValue LAHARS_DAM_RIVERS;   // default ON
    public static final ForgeConfigSpec.DoubleValue LAHAR_VOLUME_SCALE;
    public static final ForgeConfigSpec.IntValue LAHAR_VOLUME_MOST;
    public static final ForgeConfigSpec.DoubleValue LAHAR_DRY_DAYS;
    public static final ForgeConfigSpec.DoubleValue LAHAR_MS_PER_TICK;
    public static final ForgeConfigSpec.IntValue LAHAR_WRITES_PER_TICK;
    public static final ForgeConfigSpec.BooleanValue LAVA_FLOW_MODEL;     // volcanoes pour through the model
    public static final ForgeConfigSpec.DoubleValue LAVA_CRUST_QUIET_MINUTES; // quiet before a crater's lake crusts
    public static final ForgeConfigSpec.DoubleValue LAVA_TIME_SCALE;      // model seconds a game second
    public static final ForgeConfigSpec.DoubleValue LAVA_EFFUSION_SCALE;  // times the asked effusion rate
    public static final ForgeConfigSpec.DoubleValue LAVA_FLOW_MS_PER_TICK; // all flows' share of a tick
    public static final ForgeConfigSpec.IntValue LAVA_WRITES_PER_TICK;    // blocks set a tick per flow
    public static final ForgeConfigSpec.BooleanValue LAVA_FRONT_FIRST;    // front columns one by one (round 399)
    public static final ForgeConfigSpec.BooleanValue LAVA_FILLS_PONDS;    // lava fills small still ponds (round 400)
    public static final ForgeConfigSpec.IntValue LAVA_MAX_LIVE_CELLS;     // molten columns per flow
    public static final ForgeConfigSpec.IntValue LAVA_REACH_BLOCKS;       // furthest a flow runs from its crater (round 409)
    public static final ForgeConfigSpec.IntValue LAVA_MAX_FLOWS;          // flows at once
    public static final ForgeConfigSpec.DoubleValue LAVA_THICKNESS_SCALE; // written thicker than modelled
    public static final ForgeConfigSpec.DoubleValue LAVA_CRUST_COLD_DAYS; // game days a set flow's crust glows
    public static final ForgeConfigSpec.BooleanValue LAVA_WEATHERING;     // set flows weather back into the land
    public static final ForgeConfigSpec.IntValue LAVA_WEATHER_BREAK_DAYS; // days before thin layers break up
    public static final ForgeConfigSpec.IntValue LAVA_WEATHER_SOIL_DAYS;  // days before edge rock turns to soil
    public static final ForgeConfigSpec.IntValue LAVA_WEATHER_MOSS_DAYS;  // days before thick rock takes moss

    // --- Instruments ---------------------------------------------------------
    public static final ForgeConfigSpec.IntValue SEISMOGRAPH_RANGE;   // blocks a station can hear
    public static final ForgeConfigSpec.DoubleValue SEISMOGRAPH_SIREN; // magnitude from which a station wails, not chimes
    public static final ForgeConfigSpec.IntValue TURBINE_MAX_FE;      // FE/t of a turbine over the hottest ground
    public static final ForgeConfigSpec.IntValue TURBINE_MIN_FE;      // FE/t over the faintest heat it runs on
    public static final ForgeConfigSpec.IntValue TURBINE_WELL_DEPTH;  // lengths of casing a well may run to
    public static final ForgeConfigSpec.DoubleValue TURBINE_GEYSER_FACTOR; // how many full wells the largest geyser is worth
    public static final ForgeConfigSpec.IntValue WELL_PUMP_RATE;      // mB/t a well pump lifts at most
    public static final ForgeConfigSpec.IntValue WELL_PUMP_ENERGY;    // FE a bucket a block of lift
    public static final ForgeConfigSpec.IntValue CORE_DRILL_DEPTH;    // blocks the hand core drill bores down

    // --- Geothermal heating (round 277) ---------------------------------------
    public static final ForgeConfigSpec.BooleanValue HEATING_ENABLED;     // heat exchangers take heat at all
    public static final ForgeConfigSpec.DoubleValue HEATING_PER_SOURCE;   // radiators one full source keeps hot
    public static final ForgeConfigSpec.IntValue HEATING_MAX_PIPE;        // blocks of pipe and radiators a network reaches
    public static final ForgeConfigSpec.DoubleValue HEATING_LOSS;         // share of the heat lost each full 16 blocks of pipe
    public static final ForgeConfigSpec.DoubleValue HEATING_AMPLE;        // supply over need that counts as heat to spare
    public static final ForgeConfigSpec.IntValue HEATING_MELT;            // blocks round a hot radiator snow and ice melt
    public static final ForgeConfigSpec.IntValue HEATING_MELT_SAMPLES;    // cells a hot radiator looks at each five seconds
    public static final ForgeConfigSpec.IntValue HEATING_REACH;           // blocks round a hot radiator a player is warmed
    public static final ForgeConfigSpec.BooleanValue HEATING_TAN;         // Tough As Nails: a heated closed room warms its people
    public static final ForgeConfigSpec.BooleanValue TAN_GEOTHERMAL;      // Tough As Nails: geysers and hot springs warm those near them
    public static final ForgeConfigSpec.BooleanValue HEATING_GREENHOUSE;  // crops near a hot radiator keep growing through a winter

    // --- Building materials --------------------------------------------------
    public static final ForgeConfigSpec.DoubleValue ROMAN_CONCRETE_CURE_DAYS; // game days a mix out of water takes to set, 0 only in water
    public static final ForgeConfigSpec.DoubleValue PUMICE_FROM_TUFF_CHANCE;  // chance mined tuff also gives a lump of pumice
    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.push("thermodynamics");
        HEAT_PER_LAVA_NEIGHBOR = b
                .comment("Degrees Celsius added per tick for each adjacent lava/magma block.",
                        "Lowered so setups don't boil almost instantly -- gives time to react in a base.")
                .defineInRange("heatPerLavaNeighbor", 0.30D, 0.0D, 100.0D);
        AMBIENT_COOLING_PER_TICK = b
                .comment("Heat the chamber loses per tick, whether or not a heat source is beside it.")
                .defineInRange("ambientCoolingPerTick", 0.10D, 0.0D, 100.0D);
        BOILING_POINT_C = b
                .comment("Temperature at which water begins converting to steam pressure.")
                .defineInRange("boilingPointC", 100.0D, 0.0D, 1000.0D);
        MAX_TEMPERATURE_C = b
                .comment("Hard cap on chamber temperature.")
                .defineInRange("maxTemperatureC", 450.0D, 100.0D, 5000.0D);
        STEAM_EXPANSION_RATIO = b
                .comment("Abstract volume expansion of 1 water block flashing to steam (~1600).")
                .defineInRange("steamExpansionRatio", 1600, 1, 10000);
        b.pop();

        b.push("pressure");
        PRESSURE_ERUPTION_THRESHOLD = b
                .comment("Pressure P at which an eruption is triggered.")
                .defineInRange("eruptionThreshold", 4000.0D, 1.0D, 1.0E7D);
        PRESSURE_SAFE_THRESHOLD = b
                .comment("Pressure P below which the jet field is removed and venting stops.")
                .defineInRange("safeThreshold", 800.0D, 0.0D, 1.0E7D);
        CRUST_EROSION_PRESSURE = b
                .comment("Pressure at which the rock cap above the core starts cracking.")
                .defineInRange("crustErosionPressure", 2500.0D, 1.0D, 1.0E7D);
        EXPLOSION_POWER = b
                .comment("world.explode() power at the vent mouth. Kept low to spare builds.")
                .defineInRange("explosionPower", 1.5D, 0.0D, 20.0D);
        JET_UPWARD_VELOCITY = b
                .comment("Sustained updraft velocity in the active vent column (the gentle steady flow).")
                .defineInRange("jetUpwardVelocity", 0.5D, 0.0D, 10.0D);
        JET_BURST_VELOCITY = b
                .comment("Extra updraft at the very start of an eruption, decaying over time. The whole",
                        "jet is hard-capped so entities can't be flung to absurd heights even if several",
                        "vents overlap.")
                .defineInRange("jetBurstVelocity", 0.5D, 0.0D, 10.0D);
        JET_BURST_DECAY_TICKS = b
                .comment("Time constant (ticks) for the onset burst to fade. ~40 = burst lasts a couple seconds.")
                .defineInRange("jetBurstDecayTicks", 40, 1, 2000);
        ONSET_LAUNCH_VELOCITY = b
                .comment("One-time upward velocity given to entities caught in the initial breakthrough.",
                        "Scaled by size and hard-capped so it stays sane; ~1.2 throws a player ~8-10",
                        "blocks up. The violent first instant, distinct from the sustained flow.")
                .defineInRange("onsetLaunchVelocity", 1.2D, 0.0D, 10.0D);
        ONSET_WATER_SCATTER = b
                .comment("How many surrounding pool-water cells get flung/flashed at breakthrough",
                        "(scaled up by magnitude). This is the 'water in the pool sprays everywhere' effect.")
                .defineInRange("onsetWaterScatter", 6, 0, 128);
        VENT_BREAKS_OBSTRUCTIONS = b
                .comment("If you plug the vent with tough/placed blocks, let a high-pressure eruption",
                        "blast through them (small explosions) rather than being sealed forever. Natural",
                        "terrain in the path is always cleared; this governs deliberate caps. Bedrock is",
                        "never broken.")
                .define("ventBreaksObstructions", true);
        VENT_FORCE_BREACH_PRESSURE = b
                .comment("Pressure at which the vent force-breaches a tough cap it can't reroute around.",
                        "Higher = you can hold it down longer before it blows through.")
                .defineInRange("ventForceBreachPressure", 6000.0D, 1.0D, 1.0E7D);
        VENT_LAUNCHES_PLUGS = b
                .comment("An erupting geyser throws out whatever stops its vent a few blocks under open air (up to six",
                        "blocks, placed or natural) as falling blocks that land round about, instead of staying stuck",
                        "under it. Bedrock, unbreakable blocks, turbines, chests and other blocks with contents, doors",
                        "and beds are never thrown. Off: plugs are only blasted away by ventBreaksObstructions.")
                .define("ventLaunchesPlugs", true);
        b.pop();

        b.push("worldgen");
        RETROGEN_CHUNKS_PER_TICK = b
                .comment("How many chunks receive their geology per server tick.",
                        "Features write well outside their own chunk, so running them straight from",
                        "the chunk-load event forces neighbours to load and cascades. Queueing instead",
                        "keeps the work bounded and means nothing runs during world creation at all.")
                .defineInRange("retrogenChunksPerTick", 16, 1, 256);
        SURFACE_CATCHUP_AUTO = b.comment("Finish waiting surface work by itself after thirty quiet seconds, unless stopped by hand.")
                .define("surfaceCatchupAuto", true);
        RETROGEN_ENABLED = b
                .comment("Master switch for the geology laid once a chunk has loaded: into existing chunks, and in new ones",
                        "the springs, the geysers and the small volcanoes, which none of them get while it is off.")
                .define("retrogenEnabled", true);
        RETROGEN_MAX_Y = b
                .comment("The highest Y a geyser's chamber may be cut at, and the highest the deep rock goes where",
                        "deepStructureSurfaceOutcrop is off. Ores, springs and small volcanoes go above it. A world built in",
                        "before the mod was added is best backed up first: rock and ore are laid into its old chunks",
                        "too, up to the soil, unless retrogenEnabled is off.")
                .defineInRange("retrogenMaxY", -30, -64, 320);
        RETROGEN_MIN_Y = b
                .comment("Deepest Y scanned when carving a chamber.")
                .defineInRange("retrogenMinY", -60, -64, 0);
        CHAMBER_TARGET_HEIGHT = b
                .comment("Interior vertical size of a carved geyser chamber.")
                .defineInRange("chamberTargetHeight", 5, 3, 16);
        CHAMBER_SPAWN_CHANCE = b
                .comment("Per-chunk probability of a geyser BEFORE tectonic suitability is applied.",
                        "Suitability multiplies this down to near zero outside volcanic settings, so",
                        "the raw number is tuned for what you should see along an active arc or rift.")
                .defineInRange("chamberSpawnChance", 0.030D, 0.0D, 1.0D);
        IGNITER_DELAY_TICKS = b
                .comment("Ticks after a Geyser Igniter block is placed before it forms a geyser below",
                        "it and vanishes. 300 = 15 seconds.")
                .defineInRange("igniterDelayTicks", 300, 20, 24000);
        b.pop();

        b.push("branching");
        BRANCHING_VENTS_ENABLED = b
                .comment("Grow thin root-like side vents branching upward from the chamber. Their tips",
                        "that reach caves/air become weaker secondary fumaroles.")
                .define("branchingVentsEnabled", true);
        BRANCH_MAX_COUNT = b
                .comment("Upper bound on simultaneous growth heads. Higher = bushier root network.")
                .defineInRange("branchMaxCount", 10, 1, 32);
        BRANCH_MAX_LENGTH = b
                .comment("Maximum length of a single branch before it terminates.")
                .defineInRange("branchMaxLength", 24, 2, 128);
        BRANCH_CARVE_BUDGET = b
                .comment("Total cells that may be carved across ALL branches of one system (TPS guard).")
                .defineInRange("branchCarveBudget", 320, 0, 4096);
        BRANCH_SPLIT_CHANCE = b
                .comment("Per-step probability that a growing branch splits into two.")
                .defineInRange("branchSplitChance", 0.12D, 0.0D, 1.0D);
        b.pop();

        b.push("hotsprings");
        HOT_SPRING_SPAWN_CHANCE = b
                .comment("Per-chunk probability of a hot spring BEFORE tectonic suitability.",
                        "Hot springs occur at every kind of fault, so this stays comparatively high.")
                .defineInRange("hotSpringSpawnChance", 0.040D, 0.0D, 1.0D);
        HOT_SPRING_RADIUS = b
                .comment("Radius over which a hot spring warms soakers and melts snow/ice.")
                .defineInRange("hotSpringRadius", 4, 1, 16);
        HOT_SPRING_REGEN = b
                .comment("Grant brief Regeneration while soaking in a hot spring. The pool also keeps",
                        "you from freezing, and its hidden lava heat source reads as warm to Tough As",
                        "Nails (so it raises your body temperature there with no hard dependency).")
                .define("hotSpringRegen", true);
        HOT_SPRING_GREENHOUSE = b
                .comment("A crop on a watered field within 8 blocks of a hot spring grows through Serene Seasons' winter, as",
                        "Iceland's geothermal greenhouses do. Nothing without Serene Seasons.")
                .define("hotSpringGreenhouse", true);
        HOT_SPRING_COOKING = b
                .comment("Raw food dropped into a hot spring cooks in half a minute, as eggs are boiled in Japan's onsen:",
                        "whatever a furnace would cook into something to eat comes out cooked, the whole stack at once.")
                .define("hotSpringCooking", true);
        HOT_SPRING_CURE = b
                .comment("A player who soaks in a hot spring for half a minute takes the waters: five minutes of rest,",
                        "Regeneration for the first two and Health Boost for all five, and poison, nausea and weakness",
                        "washed off. The water's own kind adds to it: a sinter pool Absorption, a travertine pool Haste, a",
                        "mud pool Resistance, an acid sulphur pool washes off wither and hunger too. Once a game day.")
                .define("hotSpringCure", true);
        TRAVERTINE_TERRACE_CHANCE = b
                .comment("Chance of a warm spring with a stair of travertine terraces (Pamukkale) in a chunk of new land whose",
                        "first rock is limestone or marble and which slopes at least one in eight. Worlds made before 0.12 never",
                        "get them. 0 turns them off.")
                .defineInRange("travertineTerraceChance", 0.0002D, 0.0D, 1.0D);
        EXPLOSION_CRATER_CHANCE = b
                .comment("Chance that a 64-block square of new land tries for an old hydrothermal explosion crater: a round pit",
                        "15-30 blocks across full of water, with a rim of thrown rubble. Only deep in a geothermal basin, on flat",
                        "dry ground, away from rivers, a rift's crack and volcanoes. Worlds made before 0.12 never get them.",
                        "0 turns them off.")
                .defineInRange("explosionCraterChance", 0.2D, 0.0D, 1.0D);
        BIG_TREES = b
                .comment("How many big trees stand in new land of the Relief world, as a share of the usual number: cedars of",
                        "Lebanon on limestone mountains, sequoia groves, planes by the rivers, stone pines near warm coasts,",
                        "baobabs in the savanna. 0.5 gives about half as many groves, 2 about twice, 0 none. Worlds made before",
                        "they came never get them.")
                .defineInRange("bigTrees", 1.0D, 0.0D, 3.0D);
        AUTUMN_TREES = b
                .comment("The same for the forests of trees that turn gold, orange and red: Larch Forests down the sunny side of",
                        "cold, dry mountains and Autumn Forests of aspen and maple in the hills, each a biome of its own, few and",
                        "wide. 0.5 gives about half as many, 2 about twice as many. With Serene Seasons they turn in its autumn;",
                        "without it they keep their autumn colours all year. 0 for none.")
                .defineInRange("autumnTrees", 1.0D, 0.0D, 3.0D);
        FOREST_FLOOR = b
                .comment("How much lies on the floor of the woods in new land of the Relief world, as a share of the usual: fallen",
                        "logs, stumps, mossy stones, litter of podzol and bare earth, moss, ferns. Much in old damp woods, little",
                        "in dry pine and larch. 0 leaves the woods on bare grass. Worlds made before it came never get it.")
                .defineInRange("forestFloor", 1.0D, 0.0D, 2.0D);
        WILD_PLANTS = b
                .comment("How much grows in the rivers and lakes, on their banks and over the plains in new land of the Relief",
                        "world, as a share of the usual: seagrass in slow rivers, lakes and under a frozen sea's ice, lilies and",
                        "reeds at a lake's edge, turf on gravel bars, reeds, bushes and long grass on low banks, drifts of tall",
                        "grass, fields of flowers and low bushes on the plains. 0 leaves only what the biomes grow themselves.",
                        "Worlds made before it came never get it.")
                .defineInRange("wildPlants", 1.0D, 0.0D, 2.0D);
        DYNAMIC_TREES = b
                .comment("With Dynamic Trees installed, the forests of this mod's own biomes and its big trees (larch, aspen, maple,",
                        "cedar, sequoia, plane, stone pine, baobab) grow as trees of that mod. Off, they are ordinary trees of",
                        "blocks. Read as the world opens and meant for new land: trees already grown stay as they are. Without",
                        "Dynamic Trees it does nothing.")
                .translation("config.fts_geology.dynamicTrees")
                .define("dynamicTrees", true);
        b.pop();

        b.push("volcano");
        SEA_ISLAND_HOURS = b
                .comment("Hours of play an island takes to be born out of the sea (/geology volcano birth sea), from the first",
                        "tremor to its last lava. It lays the same island whatever the time: a short one lays more blocks a tick.",
                        "It grows only while a player is within a thousand blocks of it.")
                .defineInRange("seaIslandHours", 2.0D, 0.25D, 24.0D);
        SEA_ISLAND_RADIUS = b
                .comment("How wide such an island grows: half its width, blocks, more or less. Its height goes with it, a",
                        "quarter to a third of this. Twice as wide takes some six times the blocks.")
                .defineInRange("seaIslandRadius", 75, 50, 110);
        SEA_ISLAND_WRITES = b
                .comment("The most blocks an island being born lays a tick at speed 1; one that needs more grows slower.")
                .defineInRange("seaIslandWritesPerTick", 48, 4, 512);
        SEA_ISLAND_MS = b
                .comment("The most server time an island being born takes a tick at speed 1, milliseconds.")
                .defineInRange("seaIslandMsPerTick", 0.6D, 0.1D, 10.0D);
        SEA_ISLAND_KEEP_AWAY = b
                .comment("How far from the world's spawn and from players' beds an island may be born, blocks.")
                .defineInRange("seaIslandKeepAway", 500, 0, 10000);
        SEA_ISLANDS = b
                .comment("Islands are born at sea by themselves, now and then, one to four kilometres off a player: on by default.",
                        "They come only where such islands come in nature: over a live hot spot, in the volcanic arc behind a subduction",
                        "zone, now and then on a mid-ocean ridge; an ordinary sea will do after a long wait",
                        "(seaIslandOrdinaryDays). A line in the chat tells players within four kilometres which way the sea boils. A birth",
                        "changes the sea floor for good and holds 500 to 1400 chunks loaded while a player is near, more in",
                        "deeper water.",
                        "Four in ten grow whole, the others fail as most do in the real sea: some never reach the face,",
                        "some are washed away within a year. One nobody goes to see within ten days dies down with nothing",
                        "laid. The command /geology volcano birth works either way, and birth sea at any fit sea.")
                .define("seaIslands", true);
        SEA_ISLAND_DAYS = b
                .comment("Game days until the next island born by itself falls due, on average, while anyone is on. It then waits, also",
                        "over a restart, until a volcanic sea lies within four kilometres of a player, and the count starts anew",
                        "once it is born.")
                .defineInRange("seaIslandDays", 30.0D, 0.05D, 10000.0D);
        SEA_ISLAND_ORDINARY_DAYS = b
                .comment("Game days such a birth waits for a volcanic sea, while anyone is on, before it takes an ordinary open sea",
                        "of a fit depth as well: nature has seamounts far from every hot spot and plate edge too. A volcanic sea",
                        "within reach still goes first. 0: it waits for a volcanic sea for ever.")
                .defineInRange("seaIslandOrdinaryDays", 10.0D, 0.0D, 10000.0D);
        SEA_ISLAND_BURSTS = b
                .comment("An island's birth comes in bursts of different sizes with rests between them, the greatest of which blow",
                        "out its crater, as such eruptions do. Off, it grows evenly all the way. It takes as long and makes the",
                        "same island either way.")
                .define("seaIslandBursts", true);
        SEA_ISLAND_AGAIN_DAYS = b
                .comment("Game days an island born at sea rests, on average, before it erupts again and grows a little: a cone of",
                        "cinders in its crater or on its side, and some lava to its shore. The rests grow longer with its age. Each",
                        "makes more land than the waves took since the one before, so that an island that lives grows with the years. It",
                        "goes on only while a player is within a thousand blocks, never breaks out near or uphill of what players",
                        "built, and not at all while someone's bed is on it. By itself only with seaIslands on; the",
                        "command /geology volcano birth again works either way. 0: an island that fell quiet stays quiet.")
                .defineInRange("seaIslandAgainDays", 8.0D, 0.0D, 10000.0D);
        SEA_ISLAND_EROSION = b
                .comment("How fast the waves wear an island born at sea. At 1 its coast goes back about a block in the first ten",
                        "days of the game, some five in a hundred and ever slower after, a little here and a little there; lava",
                        "goes at less than half of that. An island with lava keeps half its ground whatever is set here; one of ash",
                        "alone is gone in some ten weeks. 0 leaves every island as it was born.")
                .defineInRange("seaIslandErosion", 1.0D, 0.0D, 10.0D);
        PLAYER_FINDING = b
                .comment("The /geology commands are for operators. Every player may still ask /geology find and /geology field where the",
                        "nearest setting (an oil field, a rift, a hot spot...) or large volcano is. They are told which way and",
                        "roughly how far (\"about 3200 blocks to the north-east\"), never the coordinates, and cannot teleport.",
                        "Operators get the full answer. A player sees a change of this setting when they join again.")
                .define("playerFinding", true);
        PLAYER_FIND_COOLDOWN = b
                .comment("Seconds a player without the full commands waits after a search with /geology find or field ends",
                        "before the next. Only one such search runs at a time on the whole server, on a thread of its own; one",
                        "refused costs no wait. 0 = no wait.")
                .defineInRange("playerFindCooldownSeconds", 60, 0, 86400);
        PLAYER_FIND_SECONDS = b
                .comment("Seconds of work a /geology find by such a player may do before it stops and tells them how far out",
                        "it looked. A setting the world has near is found well within it; one it lacks would otherwise be",
                        "sought about 21000 blocks out, which for a hot spot took minutes. The search waits, besides, while",
                        "the server falls behind, and that wait does not count, but the whole search lasts at most five",
                        "times this. Operators' searches have no such limit.")
                .defineInRange("playerFindSeconds", 20, 1, 600);
        VOLCANO_ERUPTIONS = b
                .comment("Volcanoes erupt. Off, every volcano sleeps for good, the ones already in the world too: no warning",
                        "signs, no eruption, no quake setting one off; they keep their lazy smoke and, with volcanicGas, the gas",
                        "in their craters. Rift fissure eruptions stop as well. To have no volcanoes in new land at all, turn",
                        "off largeVolcanoes and set volcanoSpawnChance to 0.")
                .define("volcanoEruptions", true);
        VOLCANO_DORMANT_MIN_TICKS = b
                .comment("Minimum quiet time between eruptions (12000 = 10 min).")
                .defineInRange("volcanoDormantMinTicks", 12000, 200, 720000);
        VOLCANO_DORMANT_MAX_TICKS = b
                .comment("Maximum quiet time between eruptions (36000 = 30 min).")
                .defineInRange("volcanoDormantMaxTicks", 36000, 200, 720000);
        VOLCANO_RUMBLE_TICKS = b
                .comment("Warning phase length: heavy black smoke + rumble before it erupts (600 = 30s).")
                .defineInRange("volcanoRumbleTicks", 600, 20, 12000);
        VOLCANO_ERUPT_TICKS = b
                .comment("How long the summit fountains lava and hurls bombs (1200 = 1 min).")
                .defineInRange("volcanoEruptTicks", 1200, 20, 24000);
        VOLCANO_BOMBS_PER_ERUPTION = b
                .comment("Roughly how many volcanic bombs (basalt/magma) are thrown over an eruption.")
                .defineInRange("volcanoBombsPerEruption", 40, 0, 400);
        VOLCANO_BOMB_REACH = b
                .comment("How far volcanic bombs are thrown: 1 lands them over the crater rim and down the flanks,",
                        "a large volcano's out to some eighty blocks past its rim; 2 twice as far.")
                .defineInRange("volcanoBombReach", 1.0, 0.2, 4.0);
        VOLCANO_BOMBS_MELT_IN_LAVA = b
                .comment("A bomb that comes down in lava, such as the volcano's own crater lake, sinks into it",
                        "instead of setting there as a block of basalt.")
                .define("volcanoBombsMeltInLava", true);
        LARGE_SUMMIT_LOADS_GROUND = b
                .comment("A large volcano's summit (its crater, lava lake or sleeping crust) is finished after the world",
                        "makes the mountain, once a player has been near it. On: the work loads the ground it needs round the",
                        "crater itself, for a minute or two, so it is finished on a server with a short view distance too.",
                        "Off: it waits until players have loaded all of it, which with a view distance under about ten chunks",
                        "may never happen, and the crater stays a flat white disc.")
                .define("largeSummitLoadsGround", true);
        VOLCANO_RESERVOIR_RADIUS = b
                .comment("Radius of the deep magma chamber carved under a volcano.")
                .defineInRange("volcanoReservoirRadius", 10, 2, 24);
        VOLCANO_CRATER_RADIUS = b
                .comment("Radius of the summit crater / lava pool.")
                .defineInRange("volcanoCraterRadius", 3, 1, 12);
        VOLCANO_LAVA_BUDGET = b
                .comment("0: volcanoes pour no lava at all, with lavaFlowModel on or off. Any other value counts only with",
                        "lavaFlowModel off (the model's flows are sized by lavaEffusionScale):",
                        "how many cells of lava one eruption may pour out of the summit, one a second while it",
                        "erupts (so volcanoEruptTicks / 20 caps it too). A real flow chills against the ground and",
                        "stops; left unbounded the crater kept welling until the whole flank was molten and the forest",
                        "was on fire. This sets how much ground the flows cover, not how far they run: for longer flows",
                        "lengthen the eruption (volcanoEruptTicks) and raise volcanoLavaCoolSeconds together.")
                .defineInRange("volcanoLavaBudget", 24, 0, 400);
        VOLCANO_LAVA_COOL_SECONDS = b
                .comment("How long a lava flow runs on before its front chills and stops, in seconds. While a volcano",
                        "erupts, the lava out of its crater is turned to rock this often, a tongue freezing behind its",
                        "own front. Lava is slow in Minecraft, so this matters only with a longer eruption: with the",
                        "default minute (volcanoEruptTicks 1200) the flows reach about 100 to 140 blocks from the summit",
                        "whatever this is; with three minutes (3600) and 30 here their tongues reach about 200. Over flat",
                        "ground lava runs only a few blocks, so the flows end near the volcano's foot.")
                .defineInRange("volcanoLavaCoolSeconds", 3, 1, 60);
        QUAKE_TRIGGERS_ERUPTIONS = b
                .comment("A large earthquake can set off volcanoes around it once the ground has settled, as the",
                        "1960 Chile earthquake did at Cordon Caulle. Only a volcano with magma to draw on erupts.")
                .define("quakeTriggersEruptions", true);
        QUAKE_ERUPTION_CHANCE = b
                .comment("Chance a volcano at the epicentre erupts after a magnitude 9 quake. Less for a smaller",
                        "quake (none under 6.5) and further away (none past twice the rupture length plus 200 blocks).")
                .defineInRange("quakeEruptionChance", 0.6, 0.0, 1.0);
        QUAKE_ERUPTION_DELAY_MIN_TICKS = b
                .comment("Shortest time from the quiet zone's release to the volcano starting to rumble (1200 = 1 min).")
                .defineInRange("quakeEruptionDelayMinTicks", 1200, 20, 720000);
        QUAKE_ERUPTION_DELAY_MAX_TICKS = b
                .comment("Longest time from the quiet zone's release to the volcano starting to rumble (6000 = 5 min).")
                .defineInRange("quakeEruptionDelayMaxTicks", 6000, 20, 720000);
        DORMANT_VOLCANO_QUIET_FACTOR = b
                .comment("How many times longer a dormant large volcano sleeps between eruptions than a live one. Its",
                        "crater is crusted over; it wakes on this long cycle, or after a big earthquake nearby.")
                .defineInRange("dormantVolcanoQuietFactor", 6.0, 1.0, 100.0);
        ASHFALL_BURIES_CROPS = b
                .comment("Let falling ash bury crops. A field downwind of an eruption loses its crop under",
                        "the ash, and under three layers or more its tilled soil goes back to dirt. Shovel",
                        "the ash off, till and sow again. Off, ash never settles on farmland.")
                .define("ashfallBuriesCrops", true);
        VOLCANO_UNREST = b
                .comment("Warning signs before an eruption, as magma rises under the volcano: a swarm of small",
                        "earthquakes under the mountain that seismographs record (and sound a warning for once it",
                        "comes thick and fast), hot springs and geysers round it warming, the ground swelling",
                        "(the geothermal probe measures it) and the fumaroles smoking harder.")
                .define("volcanoUnrest", true);
        VOLCANO_UNREST_TICKS = b
                .comment("How long before an eruption the unrest starts (3600 = 3 min). A dormant volcano, sealed",
                        "over, wakes twice as slowly.")
                .defineInRange("volcanoUnrestTicks", 3600, 200, 72000);
        FISSURE_ERUPTIONS = b
                .comment("Fissure eruptions on the rifts between continents and over hot spots, as on Iceland's",
                        "Reykjanes peninsula in 2023-24: for a day the ground swells and a swarm of small quakes",
                        "thickens, then a dike of magma runs along the rift, the swarm racing with it, and a narrow",
                        "graben drops a block or two over it, its edges cracking open. A few minutes later a fissure",
                        "some hundreds of blocks long opens in a curtain of lava fountains and its lava spreads over",
                        "the plain; the eruption then draws into a few vents that build small cinder cones, and it",
                        "ends, leaving a field of young basalt. Only near players, and rare.")
                .define("fissureEruptions", true);
        FISSURE_ERUPTION_DAYS = b
                .comment("Game days between fissure eruptions, on average, for a player who stays near a rift.")
                .defineInRange("fissureEruptionDays", 30.0, 1.0, 10000.0);
        FISSURE_UNREST_TICKS = b
                .comment("How long the swelling and the swarm last before the dike runs (24000 = a game day).")
                .defineInRange("fissureUnrestTicks", 24000, 200, 480000);
        FISSURE_LAVA = b
                .comment("The most blocks of lava one fissure eruption lays down.")
                .defineInRange("fissureLava", 8000, 0, 200000);
        PYROCLASTIC_FLOWS = b
                .comment("Pyroclastic flows an eruption of a stratovolcano or a caldera sends down its flanks: part",
                        "of the column falls back and runs down the valleys as a glowing avalanche of ash and gas,",
                        "faster than anyone can run. It burns whatever is caught in it, strips the plants and the",
                        "trees' leaves, shatters glass, sets wooden buildings alight and leaves a bed of ash along",
                        "the valley, deepest where it stops. Shields and fissures, with their runny lava, send none.",
                        "0 turns them off.")
                .defineInRange("pyroclasticFlows", 1, 0, 8);
        PYROCLASTIC_FLOW_REACH = b
                .comment("How much pyroclastic flows carry, and so how far they run: at 1 a large volcano's reach past",
                        "the foot of its flank and a small one's die on it. They spend it on the ash they leave, so",
                        "they run further down a narrow valley than over open ground.")
                .defineInRange("pyroclasticFlowReach", 1.0, 0.25, 3.0);
        VOLCANIC_GAS = b
                .comment("Carbon dioxide seeping out of a volcano collects, unseen, in its crater and round its vents,",
                        "and while it is restless or erupting in hollows on its flanks too. Breathing it makes you sick",
                        "and weak, and it suffocates whatever keeps its head down in it; torches, candles and campfires",
                        "go out in it, and the plants in it die.")
                .define("volcanicGas", true);
        ASH_WEATHERING = b
                .comment("How fast fallen ash wears away where the sky is open over it: the rain washes it off and the",
                        "wind takes it, a layer about every five game days, twice as fast in the rain, and the ground and its",
                        "grass come back out from under it. A deep bed goes a layer at a time, so it lasts for months.",
                        "0.2 is the default, 1 a layer a game day, 0 keeps it for good. The ash an eruption lets fall goes",
                        "by the land's own clock, near a player or not and under trees too: first where it lies thin and on",
                        "steep ground, last in hollows. On the land a great eruption's current burnt (burntLandGreenDays) it goes half as fast",
                        "again, so that the grass can come back in time.")
                .defineInRange("ashWeathering", 0.2, 0.0, 10.0);
        ASH_LOAD_COLLAPSES_ROOFS = b
                .comment("Ash piling up on a roof can bring it down, as it did round Pinatubo in 1991: glass and",
                        "wool give way under a couple of layers, wood under a few more, stone under most of a",
                        "block; less in the rain, since wet ash is twice as heavy. Obsidian and metal hold; a light",
                        "roof of tuff or pumice carries a layer or two more.")
                .define("ashLoadCollapsesRoofs", true);
        VOLCANIC_ASHFALL = b
                .comment("Let an eruption lay ash on the ground downwind of the volcano.",
                        "The eruption column is the thing you see from a distance, and what comes",
                        "down out of it is the thing you walk through afterwards: the ground greys",
                        "over in a lobe on the downwind side rather than a ring, so you can read",
                        "which way the wind was blowing: the weather's wind over the summit at the time.",
                        "In still air the lobe rounds out.",
                        "The ash settles as a layer on top of whatever is there, like snow, so it",
                        "destroys nothing: the grass is underneath it, the volcano's own rock stays",
                        "rock, repeat eruptions deepen the layer up to a full block, and it can be",
                        "dug off. Turn it off if you would rather the countryside around a volcano",
                        "stayed green.")
                .define("volcanicAshfall", true);
        VOLCANO_GROUND_BIOME = b
                .comment("A large volcano's own ground keeps its own biome. Its crater, its young lava and, round a",
                        "live one, the fresh ash strewn downwind of it are the bare volcanic highland, and the rest",
                        "of the mountain is belted by height wherever it stands, forest at its foot to snow on its",
                        "summit. An eruption's frozen lava and the ground a pyroclastic flow burns take the bare",
                        "highland's biome as they are made. New worlds only for the ground made with the world;",
                        "the mod's own world types only.")
                .define("volcanoPaintsBiome", true);
        SOIL_FROM_BEDROCK = b
                .comment("Let the soil show what rock it weathered out of.",
                        "Soil is the rotted top of whatever is underneath it, and its colour is the",
                        "clearest single clue about what a place is made of: iron-rich rock like",
                        "basalt, gabbro and peridotite oxidises and the ground goes red, which is",
                        "why tropical soils are that colour; limestone and marble give a thin pale",
                        "alkaline soil; granite and its relatives give an acid, leached one.",
                        "Only NAMED rock counts. Ordinary vanilla stone is left alone deliberately -",
                        "it is the bulk of the crust rather than a particular rock, and acting on it",
                        "would repaint every hillside in the world. So this shows up where the mod",
                        "has actually put geology, and nowhere else.")
                .define("soilFromBedrock", true);
        SOIL_UNDER_GRASS = b
                .comment("Lay that soil as real soil lies: under its turf. The grass and what grows on it stay, and the",
                        "soil's colour goes into the blocks under it, where a cutting, a bank or a river shows it; the",
                        "top is coloured only where it is bare earth already or too steep to hold its turf. The",
                        "climate counts as well as the rock: red laterite only where it is hot and wet, a brown earth",
                        "over the same basalt in cooler country; podzol on top only where it is cool and wet, a coarse",
                        "grus over granite where it is hot and dry; a rendzina's white rock a block under its turf.",
                        "Worlds made with an earlier version keep the old way, so no seam shows. Off: the old way,",
                        "the top block coloured, everywhere.")
                .define("soilUnderGrass", true);
        ERUPTIONS_FELL_TREES = b
                .comment("Let an eruption's blast and its pyroclastic flows knock trees down: a trunk in their way is",
                        "taken off its stump and laid on the ground pointing away from the volcano, its bark gone, as",
                        "the forests round Mount St Helens were in 1980. Some are left standing bare. Off: trees in the",
                        "blast vanish and trees in a flow stand as bare poles, as before. Only plain upright trunks are",
                        "laid down; another mod's own trees (Dynamic Trees) keep the old way.")
                .define("eruptionsFellTrees", true);
        ERUPTIONS_START_FIRES = b
                .comment("Let a lava flow set the countryside alight. A flow reaching the tree line",
                        "really does start a fire, and the lava budget above already stops the flow",
                        "itself from running away, so the burn stays a consequence of where the",
                        "eruption went rather than something that spreads forever on its own.",
                        "Fire was previously put out as the flow cooled; turn this off to get that",
                        "behaviour back. Worth leaving on alongside mods that model fire spread",
                        "properly, such as Burnt.")
                .define("eruptionsStartFires", true);
        CALDERA_PREVIEW_IMPACTS = b
                .comment("Let the caldera eruption change the world where it is loaded: its pressure wave, its pyroclastic",
                        "current and its ash, the caldera's collapse, and its volcanic bombs, which bring down what they hit",
                        "and hurt and throw what stands near. Off, the eruption changes nothing in the world.")
                .define("calderaPreviewImpacts", true);
        CALDERA_BOMB_SCARS = b
                .comment("Let each volcanic bomb of the caldera eruption (with calderaPreviewImpacts on) leave its scar where",
                        "it strikes: a crater three to ten blocks across its radius with a low rim, the ground round it",
                        "scorched, and the bomb itself in the middle, a rough ball of rock up to three blocks round whose skin",
                        "still glows and cools to basalt in time. The craters stay. Off, the bombs leave the ground as it was.")
                .define("calderaBombScars", true);
        CALDERA_BACKGROUND_WORK = b
                .comment("Milliseconds a server tick may spend, on average, finishing the caldera's eruption while no player is there:",
                        "once it is over, the chunks of its ring nobody has loaded are taken in turn, rim first, then the rest of the land",
                        "its current went over, and given what the eruption did to them, so a player coming back finds it whole",
                        "(Distant Horizons' far view too). Only land already made and saved is touched; nothing is generated.",
                        "0 leaves it to when a player goes there.")
                .defineInRange("calderaBackgroundWork", 1.5, 0.0, 20.0);
        PLINIAN_AFTERMATH = b
                .comment("Keep a stratovolcano's Plinian eruption with the world, as the caldera's is: its current runs out some",
                        "two kilometres down the mountain's flanks, far past any player's view, and the land it went over that",
                        "nobody had loaded is given what it did there (trees burnt and thrown down, the ground bedded in ash, the",
                        "ash fall downwind) when it is loaded, or in the background (calderaBackgroundWork). Off, only the land",
                        "round the players while it runs is touched, and a straight edge of green is left where their view ended.")
                .define("plinianAftermath", true);
        CALDERA_RUINS = b
                .comment("What the caldera's current razes leaves the foot of its stone walls standing, nought to three blocks",
                        "high and broken, as Pompeii's walls stand; timber and roofs are gone. Off, nothing built is left standing.")
                .define("calderaRuins", true);
        CALDERA_FAR_VILLAGES = b
                .comment("Villages in the way of the caldera's current that no player is near (seen from kilometres off, as with",
                        "Distant Horizons) are loaded a few chunks at a time as it comes, burnt and razed, their creatures killed,",
                        "and let go again, so they are seen destroyed from afar. Only land already made and saved is touched; nothing",
                        "is generated. Costs the server some half a second a village, spread over a minute. Off, they change only",
                        "when a player goes there.")
                .define("calderaFarVillages", true);
        CALDERA_BOMB_AMOUNT = b
                .comment("How many volcanic bombs the caldera's eruption throws, as a share of its own (1): 2 twice as many",
                        "(some 670 that strike, and about 2400 more only to look at), up to 8. A real great eruption",
                        "throws far more than any of these. Each that strikes loaded ground leaves a crater (calderaBombScars)",
                        "and each is drawn by every client near it: more bombs cost the server more block writes as they land",
                        "and the clients more frames near the vents. 0 throws none.")
                .defineInRange("calderaBombAmount", 2.0, 0.0, 8.0);
        PLINIAN_BOMB_AMOUNT = b
                .comment("How many volcanic bombs a stratovolcano's Plinian eruption throws, as a share of its own (1: some",
                        "650 that strike over six minutes, and about 2300 more only to look at), up to 8. Each that strikes",
                        "loaded ground leaves a crater, as the caldera's do. 0 throws none.")
                .defineInRange("plinianBombAmount", 1.0, 0.0, 8.0);
        BURNT_LAND_GREEN_DAYS = b
                .comment("In-game days until about half of the land burnt by a great eruption's pyroclastic current (the",
                        "caldera's or a stratovolcano's Plinian one) is green again; nearly all of it is after three times as",
                        "many. Nothing grows while ash lies on it. Then tufts and small patches of grass come up and grow",
                        "together, first at the living edge, along water and in hollows, last on steep slopes and near the",
                        "vent, slower in cold country and a little in dry; flowers, ferns and tall grass follow later. Deserts and",
                        "badlands keep their own bare ground. Trees do not come back by themselves. Counted in the world's",
                        "running time: randomTickSpeed and sleeping do not change it. What players place, dig or till is left",
                        "alone. Only loaded land changes, a few chunks at a time; land far away catches up when it loads.",
                        "Bomb scars on burnt land green with it, whatever calderaBombScarHealDays says.",
                        "The strips of ground an ordinary eruption's lava, gas and mud scorch green by the same clock.",
                        "0 leaves it bare for good.")
                .defineInRange("burntLandGreenDays", 50, 0, 10000);
        CALDERA_BOMB_SCAR_HEAL_DAYS = b
                .comment("In-game days before a bomb scar starts to heal (calderaBombScars): the scorched ring grows grass",
                        "again after this many days, the crater's floor and rim after four times as many, and grass and ferns",
                        "come up in it after ten times as many. The crater's hollow and the ball of rock in it stay, as a real",
                        "bomb crater does. Only scars in loaded ground heal, a few at a time. 0 keeps them scorched for good.")
                .defineInRange("calderaBombScarHealDays", 4, 0, 365);
        ASH_CASTS = b
                .comment("Leave whatever a pyroclastic current kills (a volcano's or the caldera eruption's) where it fell as a",
                        "cast of grey ash in its own shape, as at Pompeii: villagers, animals, monsters. Casts do not move,",
                        "despawn or burn, and crumble to ash when struck. At most 200 a minute in a dimension.")
                .define("ashCasts", true);
        ASH_CASTS_OF_PLAYERS = b
                .comment("With ashCasts on, a player the current kills leaves a cast too (their items drop as usual).")
                .define("ashCastsOfPlayers", true);
        CALDERA_SHOCK_BREAKS_BUILDS = b
                .comment("Let the pressure wave of /geology caldera_preview (with calderaPreviewImpacts on) strip what",
                        "players built near it of glass, doors, fences and torches. Off, it strips only the land: trees,",
                        "leaves, grass and plants.")
                .define("calderaShockBreaksBuilds", false);
        CALDERA_CURRENT_RAZES = b
                .comment("What the pyroclastic current of a caldera's eruption (Yellowstone's, or /geology caldera_preview",
                        "with calderaPreviewImpacts on) does to what was built in its way. ALL: everything burns and is",
                        "knocked down to rubble, players' builds too (what is in chests spills out). STRUCTURES: villages",
                        "and other structures of the world, not what players placed. NONE: it burns and buries the land",
                        "only, and what players built shelters what is under it. A box an addon has asked the quakes to",
                        "leave alone is always left.")
                .defineEnum("calderaCurrentRazes", com.jeladastudios.ftsgeology.volcano.preview.CalderaFallout.Razes.ALL);
        CALDERA_CURRENT_FOLLOWS_GROUND = b
                .comment("Let the pyroclastic current of a caldera's or a Plinian eruption follow the ground: down the",
                        "valleys and further along them, piled in the hollows, thin on the ridges and stopped by rising",
                        "ground, the land behind a high ridge only scorched. About as much land as before is covered. Off,",
                        "it covers every column inside a fixed ellipse round the vent, as before. Read as an eruption",
                        "begins (one already running keeps its own), in the mod's own worlds only.")
                .define("calderaCurrentFollowsGround", true);
        YELLOWSTONE_ERUPTIONS = b
                .comment("Let Yellowstone erupt by itself, once in a world: days of earthquake swarms under the caldera,",
                        "then the super-eruption, which strips and buries the land for kilometres round it. Off, it erupts",
                        "only by command: /geology yellowstone erupt at once, or /geology yellowstone unrest <minutes> with",
                        "its unrest first. This does not add Yellowstone to a world: only FT's Geology (Relief) worlds made",
                        "since 0.12 have one, and in any other world this setting does nothing. Off by default.")
                .define("yellowstoneEruptions", false);
        VOLCANO_FLANK_SHARE = b
                .comment("The share of a shield volcano's eruptions that open on its flank instead of in its crater: small",
                        "quakes and steam on one side as it wakes, then a row of lava fountains along a crack between a third",
                        "and three quarters of the way down, which closes to one vent and leaves a small cinder cone. A",
                        "stratovolcano's is a fifth of it (one eruption in ten at 0.5). 0 never. Not on a volcano too small",
                        "for it, on a caldera, near anything built or near water; needs lavaFlowModel and volcanoLavaBudget",
                        "over 0. /geology volcano erupt flank asks for one whatever this says.")
                .defineInRange("volcanoFlankShare", 0.5, 0.0, 1.0);
        STRATO_PLINIAN_CHANCE = b
                .comment("The share of a large stratovolcano's eruptions that are a great Plinian eruption instead: a",
                        "column kilometres high, an umbrella cloud, bombs over the mountain, a current down its flanks, and",
                        "its summit blown off for good, thirty to forty blocks. A warning goes out as the mountain wakes.",
                        "0 never; 0.03 rare (about one eruption in thirty); 1 every one. /geology plinian starts one at the",
                        "nearest whatever this says. Off (0) by default.")
                .defineInRange("stratoPlinianChance", 0.0, 0.0, 1.0);
        STRATO_PLINIAN_GAP_DAYS = b
                .comment("The fewest game days between two Plinian eruptions in one world (by stratoPlinianChance). The",
                        "ones started by /geology plinian do not count. A volcano's own Plinian eruption, once begun, is",
                        "stopped only from the server console: no player, an operator neither, stops it or cuts it off with",
                        "another eruption, and Yellowstone's waits for it to end.")
                .defineInRange("stratoPlinianGapDays", 3.0, 0.0, 10_000.0);
        STRATO_PLINIAN_MIN_WORLD_DAYS = b
                .comment("The fewest game days a world has run before a large stratovolcano erupts in a Plinian eruption by",
                        "itself (stratoPlinianChance), on the world's own clock: /time set does not move it, and sleeping",
                        "through the night does not skip it ahead. 0 from the start. /geology plinian starts one whatever",
                        "this says.")
                .defineInRange("stratoPlinianMinWorldDays", 0.0, 0.0, 10_000.0);
        STRATO_PLINIAN_REACH = b
                .comment("A large stratovolcano's clock runs on once its ground has been loaded, with nobody near it: when",
                        "its quiet runs out away from everyone, it may wake for a Plinian eruption (by stratoPlinianChance and",
                        "the days above), if a player is within this many blocks to see it; otherwise its eruption passes",
                        "unseen and leaves the world as it is. 0: only a volcano whose ground is loaded counts its quiet down.")
                .defineInRange("stratoPlinianReach", 4000, 0, 100_000);
        STRATO_PLINIAN_UNREST_MINUTES = b
                .comment("How long, in real minutes, a stratovolcano waking for a Plinian eruption shows its signs first:",
                        "fumaroles surging, ash puffing from the crater, steam blasts throwing rock, swarms of quakes,",
                        "growing until it goes off (a real one wakes over days to weeks).")
                .defineInRange("stratoPlinianUnrestMinutes", 10.0, 0.5, 240.0);
        YELLOWSTONE_ERUPTION_DAYS_MIN = b
                .comment("The fewest and the most game days after the world first runs with its Yellowstone that it",
                        "erupts by itself, the day drawn from the world's seed between them (60 to 200: two to seven",
                        "months of play). A world that has drawn its day keeps it.")
                .defineInRange("yellowstoneEruptionDaysMin", 60.0, 1.0, 100_000.0);
        YELLOWSTONE_ERUPTION_DAYS_MAX = b
                .comment("The most game days, as yellowstoneEruptionDaysMin says.")
                .defineInRange("yellowstoneEruptionDaysMax", 200.0, 1.0, 100_000.0);
        YELLOWSTONE_UNREST_DAYS = b
                .comment("How many game days the earthquake swarms under Yellowstone go on before it erupts.")
                .defineInRange("yellowstoneUnrestDays", 2.0, 0.05, 30.0);
        ASH_VEIL_THICK_DAYS = b
                .comment("In-game days the ash veil of a caldera eruption (/geology caldera_preview, /geology yellowstone",
                        "erupt) keeps the sky dark after its main blast: over the first day it spreads out from the caldera",
                        "across the world, then hangs there, a brown-grey overcast that never rains, dimming the daylight",
                        "and keeping the sun, moon and stars out, and reading a few degrees colder on the thermometers.",
                        "0 with ashVeilThinDays 0 leaves the sky alone after the scene. /geology ashveil clear ends one.")
                .defineInRange("ashVeilThickDays", 4, 0, 365);
        ASH_VEIL_THIN_DAYS = b
                .comment("In-game days the ash veil hangs on thinned after its thick days, the sun showing dimly through",
                        "it, before the sky clears.")
                .defineInRange("ashVeilThinDays", 25, 0, 365);
        VOLCANIC_WINTER_YEARS = b
                .comment("Game years the haze of Yellowstone's eruption keeps the world colder after its ash veil (a volcanic",
                        "winter): it builds over the first days, is at its worst through the first third, then fades to",
                        "nothing. A year is Serene Seasons' where installed, volcanicWinterDaysPerYear days otherwise.",
                        "A large stratovolcano's own Plinian eruption (stratoPlinianChance) brings a lesser one, a third as",
                        "long and a third as cold. 0 turns volcanic winters off. /geology winter shows one; /geology winter",
                        "stop ends it.")
                .defineInRange("volcanicWinterYears", 3, 0, 10);
        VOLCANIC_WINTER_COOLING = b
                .comment("Degrees C colder at the caldera at the winter's worst; far off 2.5 (five fourteenths of it under 7),",
                        "halfway some 11000 blocks out. The thermometers read it; where it brings the air under freezing,",
                        "rain is drawn as snow, and with Serene Seasons the snow settles and water freezes until its thaw.",
                        "At 18 that is the plains for some two kilometres round the caldera and forest for five, taiga and",
                        "mountains everywhere; at 7, as it was before 0.12, cool biomes only. Crops slow as at 7 whatever",
                        "this is. A world made before 0.12 keeps the 7 written in its own config file.")
                .defineInRange("volcanicWinterCooling", 18.0, 0.0, 25.0);
        VOLCANIC_WINTER_DAYS_PER_YEAR = b
                .comment("Days in a year of a volcanic winter without Serene Seasons (its own year otherwise; twelve",
                        "eight-day sub-seasons are 96).")
                .defineInRange("volcanicWinterDaysPerYear", 96, 1, 1000);
        VOLCANIC_WINTER_CROP_SLOWDOWN = b
                .comment("Share of their pace crops lose a degree of volcanic winter: 0.09 grows them at 37% at 7 degrees,",
                        "78% at 2.5, never under 30%. 0 leaves crops alone.")
                .defineInRange("volcanicWinterCropSlowdown", 0.09, 0.0, 0.2);
        VOLCANIC_WINTER_SNOW_SETTLES = b
                .comment("Whether a volcanic winter's snow settles and its cold freezes water. With Serene Seasons its own",
                        "thaw clears them again as the cold goes, and the mod reads its settings itself: with its snow and",
                        "ice (generate_snow_ice) or all its melting off, or the overworld not one of its dimensions,",
                        "nothing settles, since nothing would clear it. Without Serene Seasons the mod clears them itself,",
                        "a layer at a time round the players, while the winter runs and for as long again after it: never",
                        "the snow a place has by its own climate nor what it saw a player place, and of ice only the top",
                        "of frozen water. Off: nothing settles in any case, and snow is only drawn falling.")
                .define("volcanicWinterSnowSettles", true);
        b.pop();

        b.push("cycle");
        COOLDOWN_TICKS_MIN = b
                .comment("Minimum recharge time for player-built and command-spawned cores. Counted in seconds,",
                        "whatever the name says: 6000 is about 100 minutes. Natural cores use geyserIntervalScale.")
                .defineInRange("cooldownTicksMin", 6000, 20, 720000);
        COOLDOWN_TICKS_MAX = b
                .comment("Maximum recharge time for player-built and command-spawned cores, in seconds:",
                        "12000 is about 200 minutes. Natural cores use geyserIntervalScale.")
                .defineInRange("cooldownTicksMax", 12000, 20, 720000);
        GEYSER_INTERVAL_SCALE = b
                .comment("Natural core eruption intervals. 1.0 means small 20-45 min, medium 40-80 min, large 60-110 min;",
                        "a large eruption under 2.5 min uses 0.65 of that range, longer ones use its upper part.",
                        "Multiplies these intervals before groundwater and quake effects. Does not shorten the first wait",
                        "or preplay. Player-built and command-spawned cores still use cooldownTicksMin/Max (seconds).")
                .defineInRange("geyserIntervalScale", 1.0D, 0.01D, 100.0D);
        RECHARGE_INTAKE_FRACTION = b
                .comment("Fraction of erupted surface water that drains back into the vent (cone gates ~20%).")
                .defineInRange("rechargeIntakeFraction", 0.20D, 0.0D, 1.0D);
        CONE_BUILD_ERUPTIONS = b
                .comment("Deposit a mineral-cone ring every N eruptions (1 = every eruption, so the",
                        "cone grows fast and you see it build up quickly).")
                .defineInRange("coneBuildEruptions", 1, 1, 100);
        ERUPTION_TICKS_PER_MAGNITUDE = b
                .comment("Stretches the water phase of every size class (capped by waterSpoutMaxTicks).",
                        "200 keeps the classes' own: small 10-30 s, medium 30-60 s, large 1-2 min; 400 doubles them.")
                .defineInRange("eruptionTicksPerMagnitude", 200, 20, 720000);
        WATER_SPOUT_MAX_TICKS = b
                .comment("Hard cap on how long an eruption spouts water. 2400 = 2 minutes. After the",
                        "water stops, the vent still steams (weaker) through recharge/cooldown, then",
                        "the cooldown timer brings it back for the next burst.")
                .defineInRange("waterSpoutMaxTicks", 2400, 100, 72000);
        TRAVERTINE_ENABLED = b
                .comment("Precipitate sinter terraces where erupted water pools on runoff.",
                        "Deposits only under settled (source) water at pool edges -- never the fast",
                        "flowing channel -- so it complements Water Erosion instead of fighting it.")
                .define("travertineEnabled", true);
        TRAVERTINE_DEPOSIT_CHANCE = b
                .comment("Per-second, per-column probability of a travertine deposit during eruption.",
                        "Raised so terraces are visible quickly.")
                .defineInRange("travertineDepositChance", 0.35D, 0.0D, 1.0D);
        CHAMBER_DRAIN_INTERVAL_TICKS = b
                .comment("While erupting, the basin loses one water cell every N ticks (it visibly",
                        "empties as it spouts). Lower = drains faster. 60 = one cell every three seconds;",
                        "20 = one a second, the fastest there is.")
                .defineInRange("chamberDrainIntervalTicks", 60, 1, 72000);
        CHAMBER_REFILL_INTERVAL_TICKS = b
                .comment("While recharging/cooling, the basin regains one water cell every N ticks",
                        "(groundwater + surface intake refilling it between eruptions).")
                .defineInRange("chamberRefillIntervalTicks", 100, 1, 72000);
        b.pop();

        b.push("steam");
        STEAM_DAMAGE = b
                .comment("Enable damage from geothermal steam.")
                .define("steamDamage", true);
        STEAM_DAMAGE_SCALE = b
                .comment("Multiply all geothermal steam damage by this amount.")
                .defineInRange("steamDamageScale", 1.0D, 0.0D, 4.0D);
        STEAM_HURTS_MOBS = b
                .comment("Allow steam to hurt mobs. Off leaves steam damage to players only.")
                .define("steamHurtsMobs", true);
        HOT_POOL_SCALD = b
                .comment("Not used yet, changes nothing: kept for scalding at boiling hot spring mouths.")
                .define("hotPoolScald", false);
        HOT_CRUST_BREAKS = b
                .comment("Let the thin sinter crust of Yellowstone's hot ground give way under what walks on it (worlds made",
                        "since it was added). Under it is a pocket of scalding water or boiling mud. Sneaking over it is",
                        "safe; running, jumping onto it or a heavy body breaks it sooner. Off: the crust never breaks by",
                        "itself, and can still be dug.")
                .define("hotCrustBreaks", true);
        HOT_CRUST_CHANCE = b
                .comment("The chance each tick that thin crust gives way under a walking player. 0.03 is about one block",
                        "in eight walked over; a running player is two and a half times as likely to go through, and the",
                        "chance grows up to three times as Yellowstone wakes.")
                .defineInRange("hotCrustChance", 0.03D, 0.0D, 0.5D);
        HOT_CRUST_SCALD = b
                .comment("Let the boiling mud under Yellowstone's hot ground scald what stands in it (by steamDamage and",
                        "steamDamageScale).")
                .define("hotCrustScald", true);
        b.pop();

        b.push("emergent");
        EMERGENT_ENABLED = b
                .comment("Let PLAYER-BUILT water-over-rock-over-lava setups become live geysers.",
                        "OFF by default. Natural geysers, the geyser igniter and /geology place are not affected.",
                        "WARNING: with emergentDestructive=true such a geyser can blow up the base around it.",
                        "While this is off, a player-built geyser lit before lies still.")
                .define("emergentEnabled", false);
        EMERGENT_DESTRUCTIVE = b
                .comment("If true, emergent eruptions use a block-breaking explosion (the 'it blows up",
                        "your house' behaviour). If false they vent harmlessly like natural geysers.")
                .define("emergentDestructive", true);
        EMERGENT_SCAN_INTERVAL_TICKS = b
                .comment("How often (ticks) each loaded player's surroundings are scanned for a setup.")
                .defineInRange("emergentScanIntervalTicks", 60, 20, 12000);
        EMERGENT_SCAN_RADIUS = b
                .comment("Horizontal/vertical radius around a player scanned for water+rock+lava columns.")
                .defineInRange("emergentScanRadius", 10, 2, 32);
        EMERGENT_MIN_WATER = b
                .comment("Minimum connected water cells above the rock before a setup ignites.")
                .defineInRange("emergentMinWater", 4, 1, 256);
        EMERGENT_LAVA_DEPTH = b
                .comment("How many blocks below the rock layer to look for lava (the heat source).")
                .defineInRange("emergentLavaDepth", 3, 1, 16);
        EMERGENT_MIN_SPACING = b
                .comment("Never ignite a new emergent core within this many blocks of an existing one.",
                        "Keeps one water-over-lava rig = ONE geyser instead of a swarm of overlapping",
                        "cores that fling you into orbit.")
                .defineInRange("emergentMinSpacing", 12, 1, 64);
        EMERGENT_DESTROY_RADIUS = b
                .comment("Half-width of the vertical throat an emergent eruption punches open through",
                        "its cap: 0 = 1-wide (just the plug), 1 = 3-wide, etc. It clears a column",
                        "UPWARD (not a sphere), directly (works underwater). Bedrock/fluids untouched.")
                .defineInRange("emergentDestroyRadius", 0, 0, 3);
        b.pop();

        b.push("tectonics");
        TECTONICS_ENABLED = b
                .comment("Master switch for the tectonic plate / fault-line model.",
                        "The model only READS the world (it never generates or edits blocks), so it is",
                        "safe with terrain mods like Terralith and Tectonic; plate crust types are read",
                        "from whatever biome source those mods install.")
                .define("tectonicsEnabled", true);
        PLATE_SCALE = b
                .comment("Average width of a tectonic plate, in blocks. Bigger means fewer, larger",
                        "plates and faults that are farther apart. 3000 gives continent-sized plates",
                        "that suit Terralith and Tectonic worlds.")
                .defineInRange("plateScale", 3000.0, 500.0, 100000.0);
        PLATE_JITTER = b
                .comment("How irregular the plate layout is. 0 makes a boring square grid; 1 makes",
                        "very ragged, natural-looking plates. Values above 1 are not supported because",
                        "plate centres could then leave their own cell.")
                .defineInRange("plateJitter", 0.8, 0.0, 1.0);
        FAULT_WIDTH = b
                .comment("How many blocks either side of a plate boundary count as fault zone. Inside",
                        "this band the fault type applies and tectonic stress rises toward the line;",
                        "outside it a column is plain plate interior.")
                .defineInRange("faultWidth", 220.0, 16.0, 4000.0);
        b.pop();

        b.push("hotspots");
        HOTSPOTS_ENABLED = b
                .comment("Mantle hotspots: intraplate volcanism that plate boundaries cannot explain.",
                        "Yellowstone, the richest geyser field on Earth, is a hotspot rather than a",
                        "boundary, so switching this off makes the model noticeably less realistic.")
                .define("hotspotsEnabled", true);
        HOTSPOT_SCALE = b
                .comment("Spacing of the hotspot grid, in blocks. Combined with hotspotDensity this",
                        "sets how far apart plumes end up.")
                .defineInRange("hotspotScale", 8500.0, 1000.0, 200000.0);
        HOTSPOT_DENSITY = b
                .comment("Fraction of hotspot grid cells that actually contain a plume. Low on purpose:",
                        "hotspots should be rare landmarks, not a second network of boundaries.")
                .defineInRange("hotspotDensity", 0.18, 0.0, 1.0);
        HOTSPOT_RADIUS = b
                .comment("Radius of the actively volcanic dome above a plume, in blocks.")
                .defineInRange("hotspotRadius", 700.0, 32.0, 20000.0);
        HOTSPOT_TRAIL_LENGTH = b
                .comment("Length of the land trail, the extinct chain running off the plume, in blocks.",
                        "It runs ahead of the plume, the way the plate is set to move, and only makes cones and hot",
                        "springs a little likelier there. Set 0 to remove it. The trail at sea is oceanTrailLength.")
                .defineInRange("hotspotTrailLength", 2500.0, 0.0, 60000.0);
        BIOME_ANCHORING = b
                .comment("Let the model settle on geothermal ground the world generator has already",
                        "painted. Terralith ships biomes called yellowstone and caldera; they look",
                        "exactly like where geysers belong, but our plume grid is pure seed maths and",
                        "knew nothing about them, so the two landed in different places.",
                        "With this on, a column whose biome name contains yellowstone, geyser,",
                        "caldera, hot_spring, thermal, volcan or basalt is reported as a live mantle",
                        "hotspot - which is honest geology, since Yellowstone IS a hotspot and a",
                        "caldera is what hotspot volcanism leaves behind.",
                        "Read-only and matched by name, so it needs no dependency and works with any",
                        "terrain mod. With none installed nothing matches and behaviour is unchanged.")
                .define("biomeAnchoring", true);
        HOTSPOT_BASIN_SCALE = b
                .comment("Spacing of the geyser-basin grid INSIDE a hotspot dome, in blocks.",
                        "Real geyser fields are clustered, not evenly scattered: Yellowstone's",
                        "thousand-odd vents sit in a handful of basins with quiet country between",
                        "them. So the plume dome is subdivided into basins rather than being made",
                        "uniformly rich, which is both more accurate and far more striking to find.")
                .defineInRange("hotspotBasinScale", 320.0, 32.0, 4000.0);
        HOTSPOT_BASIN_DENSITY = b
                .comment("Fraction of those grid cells that actually are a geyser basin.")
                .defineInRange("hotspotBasinDensity", 0.30, 0.0, 1.0);
        HOTSPOT_FEATURE_BOOST = b
                .comment("How much denser geysers and hot springs get inside a geyser basin.",
                        "Multiplies the placement chance, so 4.5 means roughly four and a half",
                        "times as many vents as an ordinary volcanic setting would give.")
                .defineInRange("hotspotFeatureBoost", 4.5, 1.0, 20.0);
        b.pop();

        b.push("depth");
        METRES_PER_BLOCK = b
                .comment("How many real metres one block of depth stands for, in worlds the mod did not make: what the",
                        "hammer, the core and the ore survey read. A 384-block world stands in for tens of kilometres",
                        "of crust; at the default it spans roughly 35 km. In the mod's own worlds those instruments",
                        "read the world's own scale: 10 metres a block in the tall and relief worlds, 25 in the normal",
                        "one. It never moves terrain, but in every world it sets how deep a volcano's swarm lies.")
                .defineInRange("metresPerBlock", 90.0, 1.0, 5000.0);
        METRES_PER_BLOCK_HORIZONTAL = b
                .comment("How many real metres one block of HORIZONTAL distance represents, in worlds the mod did not",
                        "make: earthquake distances (how far the shaking is felt and does damage, how long a rupture runs,",
                        "when the waves arrive) are reckoned with it. The mod's own world types use their own scale:",
                        "10 metres a block in the tall and relief worlds, 25 in the normal one.")
                .defineInRange("metresPerBlockHorizontal", 25.0, 1.0, 5000.0);
        b.pop();

        b.push("placement");
        TECTONIC_PLACEMENT = b
                .comment("Gate geothermal features on the tectonic model instead of scattering them",
                        "evenly. With this on, geysers and volcanoes only appear where real geology",
                        "would put them (subduction arcs, rifts, hotspots), collision and strike-slip",
                        "zones get hot springs but never geysers, and plate interiors stay quiet.",
                        "Only affects NEWLY generated chunks.")
                .define("tectonicPlacement", true);
        GEOLOGY_AT_GENERATION = b
                .comment("Write the geology while a chunk is being generated instead of afterwards.",
                        "A chunk made after the mod was installed then gets its boundary rock, ocean ridges,",
                        "ore, fumarole fields, basin floors and soil colour as part of world generation:",
                        "nothing on the server tick, nothing sent to players, and nothing for mods that hook",
                        "block changes to react to. Chunks that already existed still get it from the",
                        "background queue as before. Hot springs, geysers and small volcanoes always do.",
                        "Turn off only if another world generation mod misbehaves with it.")
                .define("geologyAtGeneration", true);
        RELIEF_PARALLEL_FEATURES = b
                .comment("Relief world only. Decorate chunks (ores, trees, every feature) side by side instead of",
                        "one at a time for the whole world, as C2ME does: chunks far enough apart not to touch are",
                        "decorated at once. Vanilla's one queue is what limits how fast the world generates, but",
                        "only a machine with cores to spare gains from leaving it. AUTO turns it on with twelve",
                        "or more processor threads (about eight cores), and leaves it off when C2ME is installed:",
                        "C2ME spreads the generation over the cores already, and features of other mods that keep",
                        "their own state between chunks were then run from two schedulers at once. ON and OFF",
                        "force it. A mod whose own features are not written to run side by side could break with",
                        "it on: set OFF then.")
                .defineEnum("reliefParallelFeatures", com.jeladastudios.ftsgeology.worldgen.relief.ParallelFeatures.Mode.AUTO);
        DEEP_STRUCTURE_ENABLED = b
                .comment("Generate deep geology in worlds the mod did not make: a descending slab and magma",
                        "chambers under a subduction arc, thinned and fractured crust under a rift, a thick",
                        "magma-free root under a collision belt, and a shattered vertical zone along a strike-slip",
                        "fault. The mod's own world types lay their rock with the ground and do not build these.",
                        "It replaces plain rock only, under the soil (deepStructureSoilDepth), and leaves alone rock that",
                        "touches planks, bricks, chests and the like. The bare stone walls of a room dug in an old world",
                        "can still change: back such a world up first, or turn retrogenEnabled off.")
                .define("deepStructureEnabled", true);
        DEEP_SURFACE_OUTCROP = b
                .comment("Let boundary rock reach daylight instead of hiding below Y=-30.",
                        "Squeezed into a 28-block window it was easy to tunnel straight past and never",
                        "know the geology was there. Real boundary rock does not stop at a depth: a",
                        "collision root outcrops in mountainsides, a rift's dike swarm cuts the whole",
                        "crust, a strike-slip damage zone is a scar you can walk along.",
                        "The topsoil is always left alone (see deepStructureSoilDepth), so meadows",
                        "still look like meadows and only the rock beneath them changes - which is",
                        "also what soil actually does. Player blocks are never touched either way.")
                .define("deepStructureSurfaceOutcrop", true);
        DEEP_SOIL_DEPTH = b
                .comment("How many blocks of a column's own surface are left untouched when boundary",
                        "rock reaches the top. Four keeps grass, dirt, sand and the terrain mod's own",
                        "surface texture intact while cliffs, ravines, caves and mines all show the",
                        "structure in section.")
                .defineInRange("deepStructureSoilDepth", 4, 0, 16);
        OCEANIC_RIDGE_ENABLED = b
                .comment("Build mid-ocean ridges where two oceanic plates pull apart: a basalt swell",
                        "along the boundary, an axial (median) rift down its crest, pillow lava on the",
                        "flanks and black-smoker chimneys in the valley. This is where most of the",
                        "planet's volcanism actually happens, so leaving the sea floor blank was the",
                        "biggest gap left in the model. Sea floor only; never touches player blocks.")
                .define("oceanicRidgeEnabled", true);
        ORE_GENESIS_ENABLED = b
                .comment("Lay ore down where the geology that makes it is: porphyry copper with a",
                        "malachite and azurite cap under subduction arcs, orogenic gold and skarn gems in",
                        "collision belts, massive sulphides at rifts, sulphide lenses on transform faults,",
                        "hydrothermal veins through faults and geothermal fields, and coal and ironstone",
                        "seams in the quiet basins between. Applies to chunks that have not had their",
                        "deep geology yet; it never touches player blocks.")
                .define("oreGenesisEnabled", true);
        ORE_OUTCROPS = b
                .comment("Large ore bodies that reach the ground: porphyry copper on the arcs over a pluton, its top rotted to",
                        "a rusty gossan stained green and blue with malachite and azurite, and gold-bearing quartz reefs along",
                        "the collision belts. The streams below them carry pieces of them down their banks for a few hundred",
                        "blocks, and gold into the gravel of their beds below a reef. Seen only where the ground is bare rock.",
                        "The mod's own world type, worlds made with 0.11.3 or later; off, new chunks get none.")
                .define("oreOutcrops", true);
        ROCK_ORES = b
                .comment("Vanilla's ores in the mod's rocks take the rock's look, the way Spelunkery does it for granite and",
                        "andesite: iron in gneiss, lapis in marble, coal in slate, gold in quartzite. Only the pairs that occur in",
                        "nature; any other ore in these rocks stays the stone one. The rocks also take ore where a mod has narrowed",
                        "vanilla's ores down to stone and its own rocks. New chunks only; off, they get vanilla's ores as before.")
                .define("rockOres", true);
        COAL_IN_BASINS = b
                .comment("Coal where coal forms: in the mod's world types a vein of vanilla's coal keeps to the sedimentary basins",
                        "(foreland, rift and inland basins), in their shale, slate and stone; outside them only slate holds it, as",
                        "anthracite. Mountain cores, granite, lavas and the sea floor have none. The basins also have their seams.",
                        "New chunks only; off, coal is scattered through every stone as in vanilla.")
                .define("coalWhereItForms", true);
        DISABLED_ORES = b
                .comment("Ore kinds this world has none of, for a pack that gets them elsewhere or not at all: for example",
                        "[\"iron\"] or [\"copper\", \"minecraft:diamond_ore\"]. An entry with a ':' is a block id and turns that one",
                        "block off, ore or not. An entry without one is the name of an ore and turns off every ore whose id has",
                        "that word as one of its '_'-separated parts (iron: minecraft:iron_ore, deepslate_iron_ore,",
                        "fts_geology:schist_iron_ore and any mod's iron_ore), every ore in the forge:ores/<name> tag, and the",
                        "mod's own minerals of it: copper also chalcopyrite, malachite, azurite, the porphyry and its float; lead",
                        "galena; mercury cinnabar; sulfur native sulfur; gold the reef's quartz, gneiss and schist, its gravel",
                        "and float. The mod's minerals go by their metal or their whole name only, so \"quartz\" or \"gravel\"",
                        "leaves the gold reef and the placers alone. A name only ever matches ores (forge:ores, the mod's own",
                        "ore and mineral blocks, and the raw iron, copper and gold blocks of vanilla's large veins), so \"iron\"",
                        "leaves iron blocks and bars alone. Where an ore would have gone the rock it would have sat in stays:",
                        "the mod's deposits and ore bodies, its ores in its own rocks, its sulfur by fumaroles, smokers and in",
                        "the calderas, the ore veins of vanilla and other mods (every ore feature, in every world) and",
                        "vanilla's large iron and copper veins with their raw ore blocks (the vein's granite or tuff stays).",
                        "Veins a mod places with code of its own (GregTech's, TerraFirmaCraft's) are not reached. New chunks",
                        "only: ore already in the ground stays. Empty, nothing changes.")
                .defineListAllowEmpty(java.util.List.of("disabledOres"), java.util.List::of,
                        o -> o instanceof String s && !s.isBlank());
        PETROLEUM = b
                .comment("Oil and gas fields in the sedimentary basins: a dome of reservoir sandstone under shale, gas at",
                        "its top, oil-soaked sandstone under it, water below. Broken into, its gas comes out under the",
                        "pressure of its depth. With Create Diesel Generators the pumpjack finds oil over the fields only.",
                        "New chunks only.")
                .define("petroleumFields", true);
        PETROLEUM_CHANCE = b
                .comment("Share of the 640-block grid cells in a basin that hold a field.")
                .defineInRange("petroleumFieldChance", 0.4, 0.0, 1.0);
        FOSSIL_BEDS = b
                .comment("With Jurassic Reborn, on the mod's own world type: its fossils, amber and gypsum are laid by the",
                        "geology instead of in every chunk -- bone beds of one age in the sedimentary rock of the basins (sea",
                        "creatures in shale and limestone, land animals in sandstone), rich in a few places, plant fossils over",
                        "the coal, amber with the young coal, gypsum in dry basins; the ages in order through the rock, oldest deepest.",
                        "New chunks only; the world must be restarted for a change.")
                .define("fossilBeds", true);
        VOLCANO_SPAWN_CHANCE = b
                .comment("Per-chunk chance of a natural volcano BEFORE tectonic suitability is applied.",
                        "Deliberately tiny: volcanoes are huge structures and should be landmarks.",
                        "The suitability gate then removes them entirely outside volcanic settings.",
                        "In worlds made at revision 110 and later small volcanoes stand at seeded slots instead; there any",
                        "value above 0 leaves the slots as they are and 0 turns natural small volcanoes off.")
                .defineInRange("volcanoSpawnChance", 0.0060D, 0.0D, 1.0D);
        LARGE_VOLCANOES = b
                .comment("Raise large volcanoes while new terrain generates: on subduction arcs stratovolcanoes about",
                        "120 blocks tall in the normal world and 300 in the 960-block ones, on rifts fissures about",
                        "400 and 1000 blocks long, over mantle plumes shields about 500 and 1300 blocks across. Large",
                        "calderas stand only in the sea. Only chunks generated from now on get them; nothing this",
                        "size is ever built into terrain that already exists.")
                .define("largeVolcanoes", true);
        LARGE_VOLCANO_CHANCE = b
                .comment("Share of the suitable sites that get a large volcano. Set it before exploring, not",
                        "after: a volcano straddling explored and new ground is only built on the new side.")
                .defineInRange("largeVolcanoChance", 1.0D, 0.0D, 1.0D);
        OCEAN_VOLCANOES = b
                .comment("Raise large volcanoes from the sea floor too: islands over mantle plumes and on island arcs,",
                        "and along a plume's track through the sea older islands, atolls and guyots. Like",
                        "largeVolcanoes, only terrain generated from now on gets them.")
                .define("oceanVolcanoes", true);

        OCEAN_TRAIL_LENGTH = b
                .comment("How far a plume's track runs through the sea, in blocks. It runs ahead of the plume, the way the",
                        "plate is set to move, and is laid once with the terrain: along it the islands stand older, lower",
                        "and more worn, then reefs round lagoons in warm water and drowned flat tops in cold. 0 leaves",
                        "only the live island over the plume.")
                .defineInRange("oceanTrailLength", 6000.0D, 0.0D, 60000.0D);
        b.pop();

        b.push("quakes");
        QUAKES_ENABLED = b
                .comment("Earthquakes along plate boundaries. Each fault type produces its own real",
                        "deformation: rifts open fissures, convergent faults thrust one side over the",
                        "other, strike-slip faults offset the ground sideways.")
                .define("quakesEnabled", true);
        QUAKES_BREAK_BUILDS = b
                .comment("Let the rupture itself take what players built: a build standing on ground the fault moves is",
                        "buried where the ground rises and comes down where it drops or slides. Off, a build on the fault",
                        "line is left standing and the ground under it does not move. The shaking further out is separate",
                        "(shakingLoosensBuilds).")
                .define("quakesBreakBuilds", true);
        QUAKES_BREAK_STRUCTURES = b
                .comment("Let earthquakes move villages and other world-generated structures.",
                        "A village is planks and cobblestone, so the rule that protects what a",
                        "player built protected villages too - which is why one could stand",
                        "untouched in the middle of a rupture that had moved everything around it.",
                        "With this on, anything the world generated (villages, temples, outposts,",
                        "fortresses) is treated as ground; blocks a player placed are still safe.",
                        "The honest catch: the test is the structure, not who laid the block. Move",
                        "into a village and make one of its houses yours and the quake will still",
                        "take it, because as far as the world is concerned it is still the village.")
                .define("quakesBreakStructures", true);
        BUILDING_MODS = b
                .comment("Mods whose blocks are all made things, never ground: what a quake carries, shakes and brings down",
                        "as part of a building wherever it stands, placed by whoever. A name ending in * takes every mod",
                        "whose id starts so. Single blocks can be added with the block tag fts_geology:built. Blocks that hold",
                        "contents or machinery, and blocks that do not fill their space, count as made already.")
                .defineListAllowEmpty(java.util.List.of("buildingMods"), () -> java.util.List.of("rechiseled", "rechiseledcreate",
                        "chipped", "chisel", "chiselsandbits", "buildersdelight", "createdeco", "framedblocks", "createframed",
                        "mcw*", "refurbished_furniture", "handcrafted", "decorative_blocks", "another_furniture",
                        "architects_palette", "blockus", "everycomp", "domum_ornamentum"), o -> o instanceof String);
        SHAKING_LOOSENS_BUILDS = b
                .comment("Let the shaking knock loose blocks off buildings: what players built and the villages and",
                        "other structures the world made, never the ground or a tree. A block with a face in the open",
                        "may be shaken off and fall; the weaker its material the likelier -- sand and gravel first,",
                        "then glass, which breaks, then wool, planks, cobblestone and bricks, while obsidian and",
                        "metal blocks hold. A magnitude 5 takes the odd block off a sand house; a great earthquake",
                        "near its fault brings walls down. Blocks with contents, such as chests, are left alone.",
                        "Lanterns, torches, flower pots, candles, paintings and item frames come down first, and",
                        "dust sifts from the ceiling over a player indoors.",
                        "Separate from quakesBreakBuilds, which lets the rupture itself move a build.")
                .define("shakingLoosensBuilds", true);
        RAILS_BREAK_ONLY_ON_RUPTURE = b
                .comment("Let railway lines come through the shaking: Create's tracks, stations, signals, bogeys and girders,",
                        "and those of addons built on them, are not shaken off or brought down with a building, however",
                        "hard the ground shakes. Only the rupture cuts a line, where the fault moves the ground under it",
                        "(as quakesBreakBuilds allows). Off, a line is a build like any other and the shaking may take it.")
                .define("railsBreakOnlyOnRupture", true);
        SHAKING_DAMAGE = b
                .comment("How hard the shaking is on buildings: 1 is the default, 2 about twice as many blocks,",
                        "0.5 half as many.")
                .defineInRange("shakingDamage", 1.0, 0.0, 10.0);
        ISOLATOR_SHAKING_SHARE = b
                .comment("How much of the shaking a building on seismic isolators still feels, as a share of the harm it",
                        "would take on bare ground: the odds of each of its blocks being shaken off or brought down are",
                        "multiplied by this. 0.1 is a tenth, as real rubber bearings take most of the shaking off a",
                        "building but not all of it; 0 is full protection, 1 none from the shaking at all. The ground",
                        "under the isolators still neither sinks nor slides, and a fault through them still lifts or",
                        "drops the building whole.")
                .defineInRange("isolatorShakingShare", 0.1, 0.0, 1.0);
        ISOLATOR_NEAR_FAULT = b
                .comment("How near the rupture, in blocks across, a building on seismic isolators takes",
                        "isolatorNearFaultShare instead: right by the fault the ground lurches further than the bearings",
                        "can travel. 0 turns this off.")
                .defineInRange("isolatorNearFault", 10, 0, 256);
        ISOLATOR_NEAR_FAULT_SHARE = b
                .comment("How much of the shaking a building on seismic isolators feels within isolatorNearFault of the",
                        "rupture, as isolatorShakingShare is further out.")
                .defineInRange("isolatorNearFaultShare", 0.7, 0.0, 1.0);
        SHAKING_FELLS_TREES = b
                .comment("With Dynamic Trees installed, strong shaking brings its trees down whole, falling over as",
                        "a felled tree does and leaving their logs. Only Dynamic Trees' trees: a vanilla tree stands.")
                .define("shakingFellsTrees", true);
        UNSUPPORTED_BLOCKS_FALL = b
                .comment("After the ground moves, bring down anything the quake left hanging in the",
                        "air. Nothing is destroyed: the stack is set back down on the new ground, so a",
                        "tree keeps its trunk and a wall keeps its blocks - they just end up lower.",
                        "The one exception is plant matter whose ground fell more than three blocks:",
                        "that slope did not subside, it failed, and a fresh landslide scarp is bare.")
                .define("unsupportedBlocksFall", true);
        FALLING_INCLUDES_BUILDS = b
                .comment("Whether player-placed material falls too. ON by default: a floating house is",
                        "a worse outcome than a house that settled, and falling is not breaking - every",
                        "block survives the drop. Turn OFF to leave builds hanging exactly where they",
                        "are. Independent of quakesBreakBuilds, which decides whether the quake may",
                        "deform a build in the first place; this only decides what happens to one that",
                        "has already been undermined.")
                .define("fallingIncludesPlayerBlocks", true);
        QUAKE_CAVE_COLLAPSE = b
                .comment("Let a strong earthquake bring cave roofs down along its rupture. The bottom of a",
                        "roof drops onto the cave floor as rubble and the void rises into the space it left;",
                        "where the rock above was thin it reaches the surface and a sinkhole opens. Never",
                        "moves a roof of player blocks, never buries anything standing in a cave, and leaves",
                        "flooded caves and ground under water alone.")
                .define("quakeCaveCollapse", true);
        QUAKE_PRESERVES_ORES = b
                .comment("Leave ore blocks where they are when a quake moves the ground round them. Off by",
                        "default: a fault really does offset an ore body, which is a known headache in mining.",
                        "For packs whose ore veins must stay whole.")
                .define("quakePreservesOres", false);
        CAVE_COLLAPSE_DEPTH = b
                .comment("How far below the surface, in blocks, a quake looks for caves to bring down.")
                .defineInRange("caveCollapseDepth", 48, 8, 128);
        QUAKE_BLOCKS_PER_TICK = b
                .comment("How many block edits a quake applies per tick on the server thread.",
                        "This is not just a performance budget: real ruptures travel along a fault at",
                        "kilometres per second and a large quake lasts tens of seconds, so letting the",
                        "deformation spread over a few seconds is more accurate than an instant snap.",
                        "The tick budget (tickBudgetMs) is the real brake; this only caps a fast machine.")
                .defineInRange("quakeBlocksPerTick", 400, 8, 20000);
        QUAKE_WARNING_TICKS = b
                .comment("Ticks between a quake being set off and its ground starting to move, its waves leaving the",
                        "rupture: the mod works out the rupture in this time, and nobody knows of it yet. The instruments",
                        "catch it as its P wave reaches them: a seismograph sounds its siren until the S wave's strong",
                        "shaking arrives, and a player at it is told the size and place, as real early warning works,",
                        "the alert travelling at the speed of light while the waves do not; at the rupture itself there is",
                        "hardly any warning. 20 = 1 second.")
                .defineInRange("quakeWarningTicks", 200, 0, 1200);
        QUAKE_CHAT = b
                .comment("Where a quake is told to the players who feel it. Off: a few seconds over the hotbar -- the",
                        "alert, the P wave's countdown to the strong shaking, and how hard it shook here -- and nothing",
                        "in chat. On: the alert also goes to chat, as it used to. A seismograph's own report is chat",
                        "either way.")
                .define("quakeMessagesInChat", false);
        QUAKE_FELT_RANGE = b
                .comment("The farthest from the rupture, in blocks, a quake's shaking is felt. Each player feels",
                        "it as strongly as their distance allows: a quick jolt and a rumble as the P wave arrives,",
                        "then the S wave's heavy shaking, seconds later the further out they are. A magnitude 4 is",
                        "felt some sixty kilometres out: past this range in the mod's 10-metre worlds, 2,400 blocks at 25.")
                .defineInRange("quakeFeltRange", 4000, 64, 50000);
        QUAKE_DAMAGE_RANGE = b
                .comment("The farthest from the rupture, in blocks, the shaking loosens blocks off buildings: 6000 is 60 km",
                        "in the mod's ten-metre worlds, 150 km at twenty-five. Only loaded chunks are gone through.")
                .defineInRange("quakeDamageRange", 6000, 64, 20000);
        QUAKE_LIQUEFACTION = b
                .comment("Strong shaking (about Mercalli VII and up) liquefies loose wet ground: sand, silt, gravel and",
                        "soil by a river, lake or sea, on a floodplain, or over a high water table. Here and there a sand",
                        "boil opens; what players and villages built on it settles into it, up to two blocks in one quake",
                        "and more on one side than the other, so a house leans; whoever stands on it is held fast for a",
                        "few seconds. Most sand boils are worked back into the ground within the hour: rain and roots do",
                        "it, on the game's quick clock.")
                .define("quakeLiquefaction", true);
        QUAKE_LANDSLIDES = b
                .comment("Strong shaking (about Mercalli VI and up) brings down the loose cover of steep natural slopes:",
                        "soil, scree, sand and snow slide down as one mass, trees and all, heap up at the foot and leave",
                        "a scar. Never on a slope a player or a village built on, never beside water.")
                .define("quakeLandslides", true);
        QUAKE_REPAIR_WAIT_SECONDS = b
                .comment("After a quake, how long a hot spring or a river the ground moved under waits on the slopes round",
                        "it to stop shedding before it is rebuilt anyway, in seconds of game time. Counted from when the",
                        "ground stopped moving; a later quake that moves no ground under it does not start it again.")
                .defineInRange("quakeRepairWaitSeconds", 180, 30, 1200);
        RAIN_LANDSLIDES = b
                .comment("Steep natural slopes whose ground days of rain have soaked through can come down in a downpour,",
                        "with no quake: stones roll and the ground creaks first, then the slope goes, the wet soil as mud",
                        "running on further. Seldom, only round players, never on built ground or beside water.")
                .define("rainLandslides", true);
        RAIN_LANDSLIDE_RATE = b
                .comment("How often a soaked slope gives way in rain, against the usual (1).")
                .defineInRange("rainLandslideRate", 1.0, 0.0, 20.0);
        SLOPE_SUPPORT = b
                .comment("What holds a slope up against landslides, quake or rain: a retaining wall of stone, brick or",
                        "concrete at its foot, as high as the ground it holds and set into the ground (a terrace is a stair",
                        "of them); iron bars or chains driven through the loose cover into the rock; a drain of gravel or",
                        "pipe sunk into the slope, against slides in rain; and trees, whose roots bind the soil. A thin,",
                        "low or unfounded wall holds less and can lose its top when the slope comes down against it.")
                .define("slopeSupport", true);
        QUAKE_AFTERSHOCKS = b
                .comment("After a quake of magnitude 5.5 or more the fault goes on slipping for days: the few aftershocks",
                        "worth feeling, three to five for most quakes, sooner rather than later (Omori's law), the largest",
                        "about 1.2 below the main shock. Those of 5.5 and up near a player break the ground too; the rest",
                        "are felt and recorded.",
                        "Also lets a great earthquake be announced by a foreshock minutes before it.")
                .define("quakeAftershocks", true);
        EXPERIMENT_MODE = b
                .comment("Experiment mode, for comparing quake damage between houses (/geology built, /geology quake",
                        "fixed). While on: no aftershocks or foreshocks, no volcano set off by a quake, the faults' own",
                        "quakes held back, and the chunks of every named house (/geology built mark <name>) kept loaded",
                        "while any quake runs, so a far house is shaken too. Also set with /geology experiment on|off.",
                        "This file is kept with the world, so the setting is the world's own.")
                .define("experimentMode", false);
        AFTERSHOCK_RATE = b
                .comment("How many aftershocks: 1 is the natural number for the main shock's size, 0.5 half as many.")
                .defineInRange("aftershockRate", 1.0, 0.0, 10.0);
        AFTERSHOCK_MAX = b
                .comment("The most aftershocks one quake has.")
                .defineInRange("aftershockMax", 8, 1, 500);
        AFTERSHOCK_DAYS = b
                .comment("Over how many in-game days a sequence dies away.")
                .defineInRange("aftershockDays", 3.0, 0.1, 100.0);
        FORESHOCK_SHARE = b
                .comment("Share of the great ambient earthquakes (magnitude 7 and up) that a foreshock, about two",
                        "magnitudes smaller, comes before by one to five minutes.")
                .defineInRange("foreshockShare", 0.3, 0.0, 1.0);
        QUAKE_AMBIENT_INTERVAL = b
                .comment("Ticks between rolls of the faults' clocks. Every stretch of boundary within quakeFeltRange of a",
                        "player or seismographRange of a seismograph is run on this far through its cycle at each roll;",
                        "the rate of quakes does not depend on it, only how finely their times are drawn. 0 disables",
                        "the world's own quakes entirely (the /geology quake command still works).")
                .defineInRange("quakeAmbientInterval", 1200, 0, 1728000);
        QUAKE_RECURRENCE_DAYS = b
                .comment("How often the faults break: each 256 blocks of a fully stressed boundary has a quake of",
                        "magnitude 5 or more once in sixteen times this many in-game days in a world of 25 metres a block,",
                        "and less often per stretch in the mod's tall and relief worlds (10 metres a block), where a stretch",
                        "is less fault; a sleepier boundary less often, by its stress. Every stretch keeps its own clock",
                        "(quiet after it breaks, more and more likely to go the longer it holds), and sizes follow",
                        "Gutenberg-Richter up to the boundary's largest. Their shaking is felt as far as a real quake's: a",
                        "magnitude 5 some hundred kilometres out. At 16: on a boundary a large quake is felt every week or so",
                        "of game days and shaking that does damage (Mercalli VI) comes about once in two months of game",
                        "days; a thousand blocks off they are felt as often and damage is rarer. The /geology quake",
                        "command fires one at once.")
                .defineInRange("quakeRecurrenceDays", 16.0, 0.01, 1000.0);
        STRESS_TRANSFER = b
                .comment("What a rupture lets go of is passed on to the stretches of boundary just beyond its ends: their",
                        "clocks are put forward, so they come nearer their own breaking, as each great quake on the North",
                        "Anatolian Fault from 1939 to 1999 brought on the next one west of it. Also for an experiment's fixed",
                        "quake (/geology quake fixed), whose rupture resets the clocks of the stretches it ran along; the",
                        "faults' own quakes stay held back in experiment mode. How far each stretch was put forward is kept",
                        "and shown by /geology risk and the live panel.")
                .define("stressTransfer", true);
        STRESS_TRANSFER_SHARE = b
                .comment("How far a stretch right past a rupture's end is put forward, as a share of its own mean time",
                        "between breaks: 0.33 is a third of its cycle. Less further out, in a straight line, down to nothing",
                        "at stressTransferReach stretches.")
                .defineInRange("stressTransferShare", 1.0 / 3, 0.0, 1.0);
        STRESS_TRANSFER_REACH = b
                .comment("How many stretches of 256 blocks past each end of a rupture are put forward.")
                .defineInRange("stressTransferReach", 2, 1, 8);
        SMALL_QUAKES = b
                .comment("Small quakes, magnitude 2.5 to 5, on the boundaries between the larger ones: nothing breaks,",
                        "near the fault they are felt as a faint tremor and a low rumble, and the seismographs record",
                        "them.")
                .define("smallQuakes", true);
        INDUCED_QUAKES = b
                .comment("An oil field's reservoir compacts as its oil is taken, and the faults through it slip: small quakes,",
                        "magnitude 2 to 3.6, under a producing field, the likelier the more of its oil is gone (Groningen).",
                        "Felt and recorded; the ground is left as it is.")
                .define("inducedQuakes", true);
        INDUCED_QUAKE_RATE = b
                .comment("How often a producing oil field shakes, against the usual (1).")
                .defineInRange("inducedQuakeRate", 1.0, 0.0, 100.0);
        SMALL_QUAKE_RATE = b
                .comment("How many small quakes there are: at 1, each 256 blocks of a fully stressed boundary has one",
                        "every forty game days in a world of 25 metres a block, and every eighty in the mod's 10-metre tall",
                        "and relief worlds (a sleepier one fewer, by its stress); sizes follow Gutenberg-Richter, most of",
                        "them small. At 0.5, with the large quakes, a player living on a",
                        "boundary feels about one quake an hour of play, a third of them faintly.")
                .defineInRange("smallQuakeRate", 0.5, 0.0, 50.0);
        QUAKE_FELT_FLOOR = b
                .comment("The faintest shaking felt, on the scale where 3 is a light quake felt indoors (Mercalli III):",
                        "between this and 3 a quake is only a faint tremor in the view and a far rumble, with nothing",
                        "written. 3 turns the faint ones off; 2 is felt twice as often as 2.5.")
                .defineInRange("quakeFeltFloor", 2.5, 1.0, 3.0);
        QUAKE_FAINT_AT_REST = b
                .comment("A faint quake (under Mercalli III) is felt only by a player at rest: one who has not moved for",
                        "two seconds, or is asleep. Walking, riding or flying, it passes unnoticed, as it does in life,",
                        "where only a few people sitting or lying still feel one. The seismographs record it either way.")
                .define("faintQuakesOnlyAtRest", true);
        TOPOGRAPHIC_AMPLIFICATION = b
                .comment("Hilltops and ridge crests are shaken harder than flat ground and valleys at the same distance",
                        "from the fault, as they are in life (a crest commonly has one and a half to two times the peak",
                        "acceleration of its foot; a hill in Tarzana near twice its surroundings in 1994). The ground at a",
                        "place is set against the ground in two rings round it, 16 and 32 blocks out: from 2 blocks over",
                        "them the shaking grows, up to topographicAmplificationMax at 12 blocks over them. Hollows and",
                        "flat ground are left as they are. Off: the lie of the land does not count.")
                .define("topographicAmplification", true);
        TOPOGRAPHIC_AMPLIFICATION_MAX = b
                .comment("The most a hilltop adds to the shaking, in Mercalli units. 0.6 is about one and a half times the",
                        "peak acceleration (Worden et al. 2012: MMI = 3.70 log10(PGA) - 1.60), the common crest; 1.1 would",
                        "be twice it.")
                .defineInRange("topographicAmplificationMax", 0.6, 0.0, 2.0);
        QUAKE_WAKES_SLEEPERS = b
                .comment("Shaking this strong on the Mercalli scale wakes a sleeping player, and while it goes on round them",
                        "nobody there can lie down to sleep. 6 is Mercalli VI, strong shaking that wakes everyone, as it",
                        "does in life; 4 wakes a sleeper at a light quake felt indoors. 0 turns it off: then a player sleeps",
                        "through any quake.")
                .defineInRange("quakeWakesSleepers", 6.0, 0.0, 12.0);
        QUAKE_INFO_NEEDS_INSTRUMENT = b
                .comment("A quake's size, place and depth are told only to a player near a seismograph that recorded",
                        "it (or a station terminal on the network): without one a player only feels it -- the P wave",
                        "and then the S wave and how hard it shook. The instruments' screens list every quake heard.")
                .define("quakeInfoNeedsInstrument", true);
        TICK_BUDGET_MS = b
                .comment("Milliseconds the WHOLE MOD may spend on the server thread per tick.",
                        "A hard wall-clock brake shared by everything: the quake itself, deformation",
                        "replayed into chunks that just loaded, ground settling afterwards, volcano",
                        "construction and chunk geology. When it runs out, all of it stops until the",
                        "next tick however much work is queued, so the mod can only ever make the",
                        "game a little slower and never lock it up.",
                        "",
                        "It used to be per-system, and each of the five measured it from its own",
                        "start - so a bad tick could hand the mod 32 ms of a 50 ms tick. 5 is a",
                        "tenth of a tick and leaves room for a heavily modded server; raise it if",
                        "you want geology to appear faster and have the headroom to spare.")
                .defineInRange("tickBudgetMs", 5, 1, 40);
        QUAKE_LAYERED = b
                .comment("Move the whole boundary together instead of tearing along it from one end.",
                        "An earthquake really does nucleate at a point and rip outward, but the",
                        "cumulative motion of two plates - which is what you are watching here over a",
                        "minute or two - happens everywhere along the boundary at once.",
                        "With this on, the deformation is applied one BLOCK OF MOVEMENT at a time",
                        "across the whole rupture, spread over several fronts so a tick still only",
                        "touches a handful of chunks. Costs nothing extra: the same edits, reordered.",
                        "A quake cut short by the edit cap then leaves every part of the fault moved a",
                        "little rather than half of it finished and half untouched.")
                .define("quakeLayeredApplication", true);
        QUAKE_MAX_EDITS = b
                .comment("Hard cap on how many blocks one earthquake may change.",
                        "Deformation is planned outward from the epicentre, so hitting this cap simply",
                        "shortens the rupture at its far ends rather than leaving holes in it.",
                        "Together with quakeBlocksPerTick this sets how long a quake takes to play out:",
                        "150000 edits at 300 per tick is about twenty-five seconds of ground tearing.")
                .defineInRange("quakeMaxEdits", 1000000, 1000, 4000000);
        DEEP_STRUCTURE_BUDGET = b
                .comment("Block edits the deep boundary geology may make per chunk.",
                        "This runs constantly while exploring a fault zone, so it is deliberately",
                        "sparse: the slab and the metamorphic banding stay obvious when you dig, but",
                        "the cost of travelling along a boundary stays low.")
                .defineInRange("deepStructureBudget", 2200, 0, 20000);
        QUAKE_PENDING_LIMIT = b
                .comment("How many chunks may have a quake's ground movement waiting for them to load; past it the rest",
                        "of a rupture's unloaded chunks are left as they are.",
                        "A long rupture reaches well past the loaded area; rather than force-loading",
                        "chunks, the leftovers are parked and applied as you travel along the fault, so",
                        "the scarp does not simply stop at the edge of your render distance.")
                .defineInRange("quakePendingLimit", 400000, 0, 5000000);
        QUAKE_MAX_RUPTURE = b
                .comment("Longest stretch of ground a rupture may break along a fault, in blocks.",
                        "Length is derived from magnitude with the real surface-rupture scaling",
                        "log10(L km) = 0.69 M - 3.22, converted through the horizontal scale, so a M6 tears about",
                        "830 blocks at ten metres a block and 330 at twenty-five. This clamps it from about M6.1 and",
                        "M6.7 up: an M7 would be 4000 and 1600. The shaking still comes from the full length, up to 8000 blocks past either end.")
                .defineInRange("quakeMaxRupture", 1000, 32, 20000);
        QUAKE_MAX_FISSURE_DEPTH = b
                .comment("Deepest a rift fissure may open, in blocks. Kept moderate so a quake is",
                        "dramatic without gutting the landscape.")
                .defineInRange("quakeMaxFissureDepth", 15, 2, 128);
        b.pop();

        b.comment("The settlement risk score, 0 to 100, written beside each house in the quake experiment file. The",
                "formula is a student's, for his science project; the mod only applies it, and every number of it is",
                "here to be changed:",
                "  Risk = 100 * (a*F + b*V + c*L) * M * T * I * H * G",
                "  F = faultTop / (d_fault + faultOffset)^2         d_fault: blocks to the nearest plate boundary",
                "  V = min(1, sum of P * volcanoTop / sqrt(d_volcano + volcanoOffset)) over every volcano whose",
                "      largest eruption (bombs, pyroclastic flows, lava) reaches the house; d_volcano: blocks to it, P:",
                "      its power (see volcanoMode); with none reaching, ashFloor",
                "  L = max(0, 1 - ((s - soilPeak) / soilWidth)^2)    s: the ground under the house",
                "  M = 1 / D                                        D: the strength of the house's main material, 1-10",
                "  T = 1 / (1 + h / footingScale)                   h: footing depth, blocks",
                "  I = 1 without isolators, isolatorFar with them, isolatorNear within isolatorNearFault of the fault",
                "  H = 1 + height / heightScale                     height: the house's height, blocks (a proposal,",
                "      not in the student's formula; heightScale 0 leaves it out)",
                "  G = 1 + clamp(relief - 2, 0, 10) / topographyScale  relief: blocks the ground stands over the",
                "      ground round it (a proposal, not in the student's formula; off until topographyScale is set)")
                .push("risk");
        RISK_WEIGHT_FAULT = b
                .comment("a: the weight of the fault term F. The three weights are scaled to add up to 1 if they do not.")
                .defineInRange("weightFault", 1.0 / 3, 0.0, 1.0);
        RISK_WEIGHT_VOLCANO = b
                .comment("b: the weight of the volcano term V.")
                .defineInRange("weightVolcano", 1.0 / 3, 0.0, 1.0);
        RISK_WEIGHT_GROUND = b
                .comment("c: the weight of the ground term L.")
                .defineInRange("weightGround", 1.0 / 3, 0.0, 1.0);
        RISK_FAULT_TOP = b
                .comment("The number over the line in F. The student wrote 100 (with faultOffset 10); the default",
                        "4000000 with faultOffset 2000 makes F 1 on the plate boundary and 0.25 at 2000 blocks, so the",
                        "score spreads over 0 to 100 where houses are built.")
                .defineInRange("faultTop", 4_000_000.0, 0.0, 1.0e12);
        RISK_FAULT_OFFSET = b
                .comment("What is added to the fault distance in F before it is squared, blocks. The student wrote 10.")
                .defineInRange("faultOffset", 2000.0, 0.0, 1.0e6);
        RISK_VOLCANO_TOP = b
                .comment("The number over the line in V. The student wrote 10 (with volcanoOffset 100); the default 20",
                        "with volcanoOffset 400 makes V 1 at the vent and 0.5 1200 blocks away.")
                .defineInRange("volcanoTop", 20.0, 0.0, 1.0e9);
        RISK_VOLCANO_OFFSET = b
                .comment("What is added to the volcano distance in V under the square root, blocks. The student wrote 100.")
                .defineInRange("volcanoOffset", 400.0, 0.0, 1.0e6);
        RISK_ASH_FLOOR = b
                .comment("V past the reach of the volcano's largest eruption, and where no volcano is known: ash fall,",
                        "so V never drops to 0. 0.05 is the V the default formula gives some 160 thousand blocks away.")
                .defineInRange("ashFloor", 0.05, 0.0, 10.0);
        RISK_VOLCANO_MODE = b
                .comment("How the volcanoes whose largest eruption reaches the house make V. SUM: every one counts, by its",
                        "power P: V = min(1, sum of P * volcanoTop / sqrt(d + volcanoOffset)). STRONGEST: only the one with",
                        "the largest P * volcanoTop / sqrt(d + volcanoOffset), at most 1. NEAREST_COVERING: only the nearest",
                        "of them, P left out, as the student first wrote it. In SUM and STRONGEST V is never below ashFloor.")
                .defineEnum("volcanoMode", com.jeladastudios.ftsgeology.quake.risk.RiskScore.VolcanoMode.SUM);
        RISK_VOLCANO_POWER_REACH = b
                .comment("A volcano's power P. The mod gives eruptions no VEI, so P comes from how far the volcano's largest",
                        "eruption reaches down to sea level (its bombs, pyroclastic flows or lava, whichever goes furthest),",
                        "divided by this many blocks. 1000 is about a large stratovolcano's reach, so such a volcano counts",
                        "about 1 and a small cone a few hundredths. 0 = every volcano counts 1.")
                .defineInRange("volcanoPowerReach", 1000.0, 0.0, 1.0e6);
        RISK_SOIL_PEAK = b
                .comment("The s at which the ground term L is highest.")
                .defineInRange("soilPeak", 0.6, 0.0, 10.0);
        RISK_SOIL_WIDTH = b
                .comment("How far s may be from soilPeak before L falls to 0.")
                .defineInRange("soilWidth", 0.6, 0.0, 10.0);
        RISK_SOIL_ROCK = b
                .comment("s for rock under the house: stone, ores, or less than three blocks of loose ground over rock.")
                .defineInRange("soilRock", 0.0, 0.0, 10.0);
        RISK_SOIL_SOIL = b
                .comment("s for soil: dirt, grass, clay and the like, and other mods' soils, when not wet (see soilWetSoil).",
                        "Clay and other mods' soils stay here wet or not: the game does not liquefy them.")
                .defineInRange("soilSoil", 0.3, 0.0, 10.0);
        RISK_SOIL_WET_SOIL = b
                .comment("s for wet soil: dirt, grass, podzol, farmland and the like (not sand, gravel or mud) with water",
                        "beside it, or on a river bank, beach, floodplain or swamp, which the mod liquefies in a strong",
                        "quake as it does sand.")
                .defineInRange("soilWetSoil", 0.6, 0.0, 10.0);
        RISK_SOIL_SAND = b
                .comment("s for sand, gravel or mud above the water table.")
                .defineInRange("soilSand", 0.6, 0.0, 10.0);
        RISK_SOIL_SATURATED = b
                .comment("s for sand, gravel or mud that is soaked: water within a few blocks, a river bank, beach or",
                        "swamp, or the water table within three blocks of the surface (as the mod decides where",
                        "ground liquefies).")
                .defineInRange("soilSaturated", 1.0, 0.0, 10.0);
        RISK_DURABILITY = b
                .comment("D for the material most of a house is built of, by the mod's EMS-98 building class, 1 the",
                        "weakest and 10 the strongest. LOOSE: sand, gravel, concrete powder; FRAIL: glass, wool, ice;",
                        "A: cobblestone, dirt, mud brick; B: stone, brick; C: concrete; RESISTANT: blocks tagged",
                        "quake resistant; D: wood; E: metal and very hard blocks; F: obsidian and the like, never shaken",
                        "down. In the mod wood (D) stands longer than concrete (C). The defaults (LOOSE 1, FRAIL 1.2,",
                        "A 1.5, B 2, C 3, RESISTANT 4, D 4, E 6, F 10) keep the mod's order and spread M = 1/D from 1",
                        "to 0.1. Decimals are allowed.")
                .defineListAllowEmpty(java.util.List.of("durability"),
                        () -> com.jeladastudios.ftsgeology.quake.risk.RiskScore.DURABILITY_DEFAULT, o -> o instanceof String);
        RISK_FOOTING_SCALE = b
                .comment("The footing depth, blocks, at which T is a half. (The mod's own shaking stops gaining from a",
                        "footing deeper than 8 blocks; the formula goes on.)")
                .defineInRange("footingScale", 10.0, 0.0, 1.0e6);
        RISK_HEIGHT_SCALE = b
                .comment("H = 1 + height / heightScale, the house's height in blocks. This term is not in the student's",
                        "formula: it is a proposal for him (a taller building sways more and has further to fall). With",
                        "the default 20 a five-block house gets H 1.25 and a twenty-block one 2. A bare place has H 1.",
                        "0 = no height term.")
                .defineInRange("heightScale", 20.0, 0.0, 1.0e6);
        RISK_TOPOGRAPHY_SCALE = b
                .comment("G = 1 + clamp(relief - 2, 0, 10) / topographyScale, the relief being how many blocks a place's",
                        "ground stands over the mean of the ground in two rings 16 and 32 blocks round it. This term is not",
                        "in the student's formula: it is a proposal for him, and he decides whether to take it (hilltops and",
                        "ridge crests are shaken harder than flat ground and valleys; the game's own shaking counts it,",
                        "see quakes.topographicAmplification). G has the shaking's own shape: 1 up to 2 blocks over the",
                        "rings (flat ground) and in a hollow, then growing in a straight line, and no more growth past 12",
                        "blocks. With 10 a crest 12 blocks over its surroundings or more gets G 2 and one 7 blocks over 1.5;",
                        "with 20 they get 1.5 and 1.25.",
                        "0 = no topography term (the default).")
                .defineInRange("topographyScale", 0.0, 0.0, 1.0e6);
        RISK_ISOLATOR_FAR = b
                .comment("I for a house on seismic isolators further than isolatorNearFault from the plate boundary.")
                .defineInRange("isolatorFar", 0.1, 0.0, 10.0);
        RISK_ISOLATOR_NEAR = b
                .comment("I for a house on seismic isolators within isolatorNearFault of the plate boundary.")
                .defineInRange("isolatorNear", 0.7, 0.0, 10.0);
        RISK_ISOLATOR_NEAR_FAULT = b
                .comment("How near the plate boundary, blocks, isolatorNear is used instead of isolatorFar. For the score only:",
                        "the shaking itself has a setting of the same name in the quakes section.")
                .defineInRange("isolatorNearFault", 10.0, 0.0, 1.0e6);
        RISK_ISOLATOR_SHARE = b
                .comment("The share of a house's columns that must stand over a seismic isolator for it to count as on",
                        "isolators.")
                .defineInRange("isolatorShare", 0.5, 0.0, 1.0);
        RISK_COOLDOWN = b
                .comment("Seconds a player without operator rights waits between two readings with /geology risk, which",
                        "every player may use (it only reads; a house's reading goes through its whole box). Operators",
                        "and the console never wait. 0 = no wait.")
                .defineInRange("riskCooldownSeconds", 3, 0, 3600);
        RISK_CLOCK_DAYS = b
                .comment("The window of the fault clock's chance shown beside the score (/geology risk, the live panel, the",
                        "experiment file's clock_prob): the chance the nearest stretch of boundary breaks within this many",
                        "in-game days, from its clock (Rayleigh renewal, the faults' own). Game days, as the clocks keep time.")
                .defineInRange("clockDays", 30.0, 0.01, 100000.0);
        RISK_AFTERSHOCK_WEIGHT = b
                .comment("A proposal, not in the student's formula, and off until he gives it a weight: the aftershock",
                        "term A (the aftershock rate now over its rate at the main shock, 1 straight after a quake of 5.5",
                        "or more here and falling by Omori's law) joined on as Risk x (1 + w_A A + w_K P), at most 100.",
                        "0 = left out, and the score is exactly the formula's.")
                .defineInRange("aftershockWeight", 0.0, 0.0, 100.0);
        RISK_CLOCK_WEIGHT = b
                .comment("The same for the fault clock term P, the chance the nearest stretch of boundary breaks within",
                        "clockDays. 0 = left out.")
                .defineInRange("clockWeight", 0.0, 0.0, 100.0);
        b.pop();

        b.push("panel");
        LIVE_PANEL = b
                .comment("Who may open the live data panel (a key, F7 unless changed in the controls): a side panel with the",
                        "risk score where the player stands and, while a quake is going on, its magnitude, the distance, the",
                        "P and S wave arrival times, the local intensity and the ground acceleration, each with its formula.",
                        "The server sends its numbers only to players who have it open. EVERYONE, OPERATORS (and the",
                        "single-player host), or OFF. It shows a quake's size and place, which otherwise only an instrument",
                        "near the player tells, so the default is OPERATORS; a classroom server may set EVERYONE.")
                .defineEnum("livePanel", com.jeladastudios.ftsgeology.panel.LivePanel.Access.OPERATORS);
        b.pop();

        b.push("sulfur");
        SULFUR_ENABLED = b
                .comment("Native sulfur crusts around volcanic fumaroles and vents.",
                        "Real fumaroles deposit sulfur as escaping gases oxidise (Kawah Ijen), which is",
                        "the acidic counterpart to the alkaline travertine this mod already lays down",
                        "around geyser runoff.")
                .define("sulfurEnabled", true);
        SULFUR_DEPOSIT_CHANCE = b
                .comment("Per-attempt chance that a fumarole or vent lays down a sulfur block.")
                .defineInRange("sulfurDepositChance", 0.25, 0.0, 1.0);
        b.pop();

        b.push("integration");
        TFC_COMPAT = b
                .comment("With TerraFirmaCraft loaded, build volcanoes, veins and the rest out of TFC's rock, soil and sand",
                        "instead of vanilla blocks, and read TFC's seas and rivers for the plates. Off, the mod behaves as",
                        "it does anywhere else.")
                .define("tfcCompat", true);
        SUGGEST_OPTIONAL_MODS = b
                .comment("Mention the optional mods this one works better with, once, the first time",
                        "a player joins a world without them. The mod has no hard dependencies and",
                        "never will; but water is the one place where vanilla's own physics is the",
                        "limit rather than anything here, and a player has no way of knowing that.",
                        "Turn off if you are assembling a pack and would rather say it yourself.")
                .define("suggestOptionalMods", true);
        UPDATE_NOTICE = b
                .comment("Tell a world's owner, or an operator, when they join and a newer version of the mod is",
                        "out, as Forge's update check found it. Once a session. Forge's own check can be turned",
                        "off in fml.toml (versionCheck), which silences this too.")
                .define("updateNotice", true);
        OLDER_WORLD_NOTICE = b
                .comment("Tell a world's owner, or an operator, once, when the world was made with an older",
                        "version of the mod: what a new version changes in the terrain shows only in ground",
                        "generated from then on.")
                .define("olderWorldNotice", true);
        LOW_MEMORY_NOTICE = b
                .comment("Say so when the game was given less than 3 GB of memory, with which chunks may stop loading",
                        "and the world may not close: to a single-player world's owner in chat, once each time the",
                        "game is started, and in the log, a server's too, when the world starts.")
                .define("lowMemoryNotice", true);
        DH_STATS = b.comment("Log distant terrain work and request timings at most once every thirty seconds. Also compare sample columns.")
                .define("distantHorizonsStats", false);
        DH_TERRAIN = b
                .comment("With Distant Horizons installed, draw the far terrain of the mod's world types straight from",
                        "the plate model instead of generating chunks there: many times faster and lighter on memory,",
                        "without trees' shapes, villages or caves, which appear once the ground is really generated.",
                        "Off, Distant Horizons generates the far chunks its own way.")
                .define("distantHorizonsTerrain", true);
        REMOVED_MOD_BLOCKS = b
                .comment("When a mod is taken out of a world, the blocks it laid in the ground turn to air as their",
                        "chunks load, and the hole is saved: ore and fossil pockets, crystals and rock left empty in",
                        "cave walls. On, such a block becomes the rock round it instead (deepslate for a deepslate",
                        "one, the local rock in TerraFirmaCraft) as its chunk loads, where its name reads like",
                        "rock, ore, a crystal or soil, or where rock closes round it on every side. What reads as",
                        "a build - bricks, planks, glass, lamps, doors - is left to go, as before. Chunks already",
                        "loaded and saved without the mod have lost those blocks for good; /geology fillvoids",
                        "closes the small holes they left. It cannot tell them from a small sealed room or a",
                        "one-block tunnel end a player dug: run it where the mod's blocks were, not over your own.")
                .define("removedModBlocksToRock", true);
        REMOVED_MOD_BLOCK_RULES = b
                .comment("Your own choice for a removed mod's blocks, before the rules above: \"modid:block=replacement\"",
                        "for one block or \"modid:*=replacement\" for all of a mod's, the replacement a block id or",
                        "\"air\" (to let it go) or \"rock\" (the rock round it). For example",
                        "[\"jurassicreborn:*=rock\", \"somemod:glowing_egg=air\"].")
                .defineListAllowEmpty(java.util.List.of("removedModBlockRules"), java.util.List::of,
                        o -> o instanceof String s && s.indexOf(':') > 0 && s.indexOf('=') > s.indexOf(':'));
        UNIFY_ORES = b
                .comment("One ore of a kind: where several mods add the same ore (tin, lead, silver, uranium and so on, by the",
                        "forge:ores/ tags), new chunks have only one of them, the first mod's in oreUnifyOrder, in its stone and",
                        "deepslate forms, and the others' ore of it is not placed a second time where that mod places its own,",
                        "so there is as much of it as one mod would put. What is mined drops that mod's ore. Ingots and the",
                        "like are not made one: a mod such as Almost Unified does that. GregTech's ores are left as they are.",
                        "Not in TerraFirmaCraft.")
                .define("unifyOres", true);
        UNIFY_ORES_ORDER = b
                .comment("Which mod's ore is kept, first first; mods not named come after, by name.")
                .defineListAllowEmpty(java.util.List.of("oreUnifyOrder"), () -> java.util.List.of("minecraft", "alltheores", "create",
                        "immersiveengineering", "electrodynamics", "mekanism", "thermal"), o -> o instanceof String);
        GEOLOGICAL_MOD_ORES = b
                .comment("Other mods' ores where the geology would put them, in the mod's own world types: tin, tungsten and",
                        "lithium in greisen at the roofs of granite bodies; lead, zinc, silver and fluorite in pods in platform",
                        "limestone; bauxite (aluminium) and lateritic nickel under hot wet uplands; chromite with platinum,",
                        "osmium and iridium in serpentinite; titanium, monazite and thorium in old beach sands; salt, potash and",
                        "saltpetre in desert basins; uranium in roll fronts in sandstone. Those mods' own ore of these is not",
                        "placed then. Off by default: a pack that relies on finding them everywhere will find them rarer.")
                .define("geologicalModOres", false);
        UNIFY_EXISTING_CHUNKS = b
                .comment("Also make the ores one in chunks made before, as each is next loaded. Off: those keep what they had.")
                .define("unifyOresInExistingChunks", false);
        TAN_STONE_HOUSE = b
                .comment("With Tough As Nails: a room walled and roofed mostly with volcanic stone (the block tag",
                        "fts_geology:insulating_stone: tuff, basalt, rhyolite and their cut forms, pumice and Roman concrete",
                        "where they exist) keeps its people one step nearer neutral (icy to cold, cold to neutral, hot to warm,",
                        "warm to neutral), as tuff cave houses and thick basalt walls do. It needs a roof over the player and",
                        "walls on nearly every side within tanShelterReach blocks; one open door or window gap is allowed.",
                        "Not while burning, in water or in powder snow.")
                .define("tanStoneHouse", true);
        TAN_STONE_SHARE = b
                .comment("The share of the walls and roof found round the player that must be volcanic stone. A closed door",
                        "and glass count as wall, not stone.")
                .defineInRange("tanStoneShare", 0.6D, 0.3D, 1.0D);
        TAN_SHELTER_REACH = b
                .comment("How far, blocks, the look round reaches for walls and roof: a room up to about twice this across.")
                .defineInRange("tanShelterReach", 8, 4, 16);
        TAN_VOLCANIC_WINTER = b
                .comment("With Tough As Nails: a volcanic winter makes its temperature colder, one step for every",
                        "tanWinterStepDegrees of the winter's cold where it is asked, two at the most (at the default 18 C",
                        "volcanicWinterCooling: two steps within some 5 km of the caldera, one within some 20 km, none beyond).",
                        "Not felt deep under the ground, as Tough As Nails' own seasons are not. Off: Tough As Nails does not",
                        "feel the volcanic winter at all.")
                .define("tanVolcanicWinter", true);
        TAN_WINTER_STEP = b
                .comment("Degrees C of a volcanic winter's cold for each step colder in Tough As Nails (its cold band is about",
                        "7.5 C wide).")
                .defineInRange("tanWinterStepDegrees", 7.0D, 2.0D, 30.0D);
        b.pop();

        b.push("diagnostics");
        STALL_REPORT_SECONDS = b
                .comment("If the server thread goes this many seconds without finishing a tick, write every",
                        "thread's stack to logs/fts_geology_stall.txt, once per stall. The stacks show what the",
                        "game was waiting on when it froze. Nothing else is read or written. 0 turns it off.")
                .defineInRange("stallReportSeconds", 30, 0, 3600);
        VERBOSE_LOG = b
                .comment("Write the mod's running counts and events to the log: rivers, villages and hot springs as",
                        "the world is made, retrogen, volcanoes finishing and waking, quakes, springs growing. For",
                        "testing and for bug reports; off, the log keeps only warnings and one-off notes.")
                .define("verboseLog", false);
        SERVER_REPORTS = b
                .comment("Keep a report of how the mod runs on this server, for whoever looks after it and for the mod's",
                        "makers: every serverReportMinutes a line in <world>/fts_geology/reports/ (one file a day) with the",
                        "tick time and the mod's share of it by part (volcanoes, springs, quakes, rivers, retrogen,",
                        "eruption scenes), its warnings, the players online, and what happened: quakes, eruptions, Plinian",
                        "eruptions and attempts to stop them. Players' games tell the server, while an eruption is in sight,",
                        "how fast they draw it (frames a second, the cloud's GPU time, shader pack, Distant Horizons).",
                        "/geology report hands the report to whoever asks, saved in their game folder. Nothing leaves the",
                        "server and its players' games. Off by default.")
                .define("serverReports", false);
        SERVER_REPORT_MINUTES = b
                .comment("How many minutes each line of the report (serverReports) covers.")
                .defineInRange("serverReportMinutes", 10, 1, 120);
        b.pop();

        b.push("instruments");
        SEISMOGRAPH_RANGE = b
                .comment("How far away, in blocks, a seismograph will look at an earthquake at all.",
                        "This is a housekeeping bound, not the physics: what really decides whether",
                        "a station records something is whether the trace clears the drum's noise",
                        "floor, and by that rule a large quake is detectable from absurdly far away",
                        "- which is true of real stations and not much use in a game. 4000 blocks is",
                        "40 km in the mod's ten-metre worlds and 100 km at twenty-five, comfortably wider",
                        "than anywhere a player is likely to have built a second station.")
                .defineInRange("seismographRange", 4000, 64, 100000);
        SEISMOGRAPH_SIREN = b
                .comment("The magnitude, as a station reads it, from which it sounds its siren. Smaller quakes it",
                        "records with a short chime of notes. 11 never wails.")
                .defineInRange("seismographSirenMagnitude", 6.0, 0.0, 11.0);
        TURBINE_MAX_FE = b
                .comment("Forge Energy per tick a geothermal turbine makes when its well reaches the hottest",
                        "ground: a hot spring's or geyser's deep chamber with its magma bed. A short well to a",
                        "pool's own bed makes less. Turbines within eight blocks of each other draw on the same",
                        "heat and share it, so a field of them makes little more than one well sited.")
                .defineInRange("turbineMaxFePerTick", 480, 1, 100000);
        TURBINE_MIN_FE = b
                .comment("Forge Energy per tick over the faintest heat a turbine will run on at all.")
                .defineInRange("turbineMinFePerTick", 80, 0, 100000);
        TURBINE_WELL_DEPTH = b
                .comment("How deep a turbine's well may run, in lengths of well casing. A hot spring's reservoir",
                        "sits thirty to sixty blocks under its pool; a natural geyser's chamber is down near the",
                        "bottom of the world. Yellowstone's spring chambers lie some 235 blocks down, so the default,",
                        "256, reaches them.")
                .defineInRange("turbineWellMaxDepth", 256, 1, 512);
        TURBINE_GEYSER_FACTOR = b
                .comment("How many wells at full heat a turbine capping the largest geyser (magnitude 20, an Old Faithful)",
                        "is worth. The smallest geyser (magnitude 5) is worth one; those between, straight between. What",
                        "it makes also follows the geyser's pressure: a fifth at the boil, all of it once the chamber is at",
                        "its hottest; a geyser the world made never gives less than one well.",
                        "A geyser a player built over lava is worth one well whatever its size, and nothing",
                        "under the boil. 1 makes every natural geyser worth one well.")
                .defineInRange("turbineLargestGeyserFactor", 3.0, 1.0, 10.0);
        WELL_PUMP_RATE = b
                .comment("Millibuckets a tick a well pump lifts at most. What it lifts is also what the rock at its",
                        "well's foot lets through -- gravel and sand far more than this, clay a trickle -- and what",
                        "the water standing over the foot allows: drawn down to the foot, the well runs dry.")
                .defineInRange("wellPumpRate", 100, 1, 10000);
        WELL_PUMP_ENERGY = b
                .comment("Forge Energy a well pump spends on each bucket for each block it lifts the water.")
                .defineInRange("wellPumpEnergyPerBucketBlock", 40, 0, 100000);
        CORE_DRILL_DEPTH = b
                .comment("How many blocks down the core drill bores from the block it is set on. Its core logs every",
                        "bed it went through, any deposit named for what laid it, and the water table.")
                .defineInRange("coreDrillDepth", 64, 8, 512);
        b.pop();

        b.push("heating");
        HEATING_ENABLED = b
                .comment("Heat exchangers take heat from a hot spring's floor, a geyser's vent, a steam vent or a mud pot",
                        "they touch, or a well of casing down to a hot reservoir, and send it through copper heat pipe to",
                        "radiators, as Reykjavik's district heating and Hveragerdi's greenhouses do. Hot radiators melt",
                        "snow and ice round them. Off, every exchanger stays cold.")
                .define("heatingEnabled", true);
        HEATING_PER_SOURCE = b
                .comment("How many radiators one full source keeps hot: a hot spring that has finished growing, the",
                        "smallest geyser at full steam, a well at full heat over a grown spring in the best geothermal",
                        "ground. A bare vent spring and a geyser at its faintest steam give half that; the largest geyser",
                        "turbineLargestGeyserFactor times it (so 2-4 radiators off a spring and 6-12 off an Old Faithful",
                        "by default); a steam vent half a source and a mud pot a quarter, less away from geothermal ground.",
                        "Exchangers on one spring or vent share it; on geysers and wells, exchangers and turbines within",
                        "8 blocks of each other share, as turbines do. A well reaching a spring's chamber is counted apart.")
                .defineInRange("heatingRadiatorsPerSource", 4.0, 1.0, 32.0);
        HEATING_MAX_PIPE = b
                .comment("How many blocks of copper heat pipe, radiators counted, a network reaches from its exchanger,",
                        "branches and all. Radiators past it get nothing.")
                .defineInRange("heatingMaxPipeLength", 64, 8, 256);
        HEATING_LOSS = b
                .comment("The share of the heat lost on the way for each full 16 blocks of pipe between the exchanger and a",
                        "radiator: at 0.05 a radiator 48 blocks out costs 1.17 radiators' heat. 0 loses nothing.")
                .defineInRange("heatingLossPer16Blocks", 0.05, 0.0, 0.5);
        HEATING_AMPLE = b
                .comment("The heat counts as ample -- the radiators run hot and melt one block further -- when every",
                        "radiator on the network is hot and the source gives this many times what they need.")
                .defineInRange("heatingAmpleRatio", 1.5, 1.0, 4.0);
        HEATING_MELT = b
                .comment("Snow and ice melt within this many blocks of a hot radiator, from a block under it to three over,",
                        "and no new snow lies nor ice forms there, in a volcanic winter too. Snow blocks and ice a player",
                        "placed are left alone (snow layers melt whoever laid them), and ice melts only on water. 0 turns it off.")
                .defineInRange("heatingMeltRadius", 3, 0, 8);
        HEATING_MELT_SAMPLES = b
                .comment("How many cells round each hot radiator are looked at for snow and ice every five seconds.")
                .defineInRange("heatingMeltSamples", 12, 1, 64);
        HEATING_REACH = b
                .comment("How far, blocks across and three up or down, a hot radiator warms a player in a closed room (Tough",
                        "As Nails). The player must see the radiator: one in the next room does not count. Also how far",
                        "across a hot radiator keeps crops (heatingGreenhouse).")
                .defineInRange("heatingWarmthReach", 6, 2, 16);
        HEATING_TAN = b
                .comment("With Tough As Nails: a player in a closed room with a hot radiator in sight within heatingWarmthReach",
                        "is one step warmer, two when its exchanger has heat to spare, never past warm (a neutral room",
                        "comes to warm). After the stone house (tanStoneHouse), so a tuff house with ample heat takes an",
                        "icy night to warm. A thermometer in hand shows it. Not while burning, in water or in powder snow.",
                        "Off: radiators do not warm players.")
                .define("heatingToughAsNails", true);
        TAN_GEOTHERMAL = b
                .comment("With Tough As Nails: a player near a geyser (within 12 blocks across of its vent) or a hot spring",
                        "(within 8 of its bed, soaking in it too) or a steam vent, mud pot or block geyser (within 4) is",
                        "one step warmer, never past warm, outdoors as well: the steam and the hot ground. A thermometer",
                        "in hand shows it. Off: they warm nobody.")
                .define("tanGeothermalWarmth", true);
        HEATING_GREENHOUSE = b
                .comment("Crops within heatingWarmthReach of a hot radiator in sight of them -- up to three blocks over one",
                        "or two under one; a field behind a wall is not in the room -- are kept as in Hveragerdi's",
                        "greenhouses: a volcanic winter does not slow them, and with Serene Seasons they are in season:",
                        "they grow at their summer pace, glass or not, take bone meal and are never broken. They still",
                        "need their light and a watered field. Off: radiators keep no crops.")
                .define("heatingGreenhouse", true);
        b.pop();

        b.push("materials");
        ROMAN_CONCRETE_CURE_DAYS = b
                .comment("Roman concrete mix sets into Roman concrete at once in water, as concrete powder does, and out",
                        "of water on its own in about this many game days, as lime mortar takes up water and air: in the",
                        "open, under a roof or underground alike. Only near a player, since it is a random tick. 0 sets",
                        "it only in water.")
                .defineInRange("romanConcreteCureDays", 1.0, 0.0, 30.0);
        PUMICE_FROM_TUFF_CHANCE = b
                .comment("The chance a block of tuff, mined or blown up, gives a lump of pumice besides itself. Each",
                        "level of Fortune adds half as much again; silk touch gives none. Tuff is common rock round",
                        "volcanoes, so this is kept low. 0 turns it off; pumice still comes out of deep ash.")
                .defineInRange("pumiceFromTuffChance", 0.04, 0.0, 1.0);
        b.pop();

        b.push("hydrology");
        RIVERS = b
                .comment("Trace rivers down the raw ground and fill them, in the mod's own world types only.",
                        "This is the newest and least settled thing in the mod. A river is cut by the",
                        "terrain itself, so turning this off changes the shape of the land as well as",
                        "taking the water away - in a world you have already played, the chunks you",
                        "have been to keep their channels and the ones past them do not, which leaves",
                        "a seam. Set it before a world is made, not after.",
                        "Off, the world keeps vanilla's own rivers and nothing else.")
                .define("rivers", true);
        RIVERS_REFILL = b
                .comment("The water of the mod's rivers and lakes comes back where it is lost. After a quake, a",
                        "landslide or a cave falling in, the rivers and lakes of the ground that moved are laid again",
                        "at their level, as far as their banks hold them. Near players, water taken out of a river or",
                        "drained away by another mod flows back in from the water beside it, a little at a time.",
                        "A stretch walled off from the rest of the river stays dry.")
                .define("riversRefill", true);
        RIVER_WATER = b
                .comment("Lay the rivers' water in the channels traced. Off, the channels, gorges and lake hollows are",
                        "still cut, but left dry, with no springs and no cave rivers, for a mod that runs water of its",
                        "own. New chunks only.")
                .define("riverWater", true);
        NEW_WORLD_RIVERS = b
                .comment("With Streams Reflowing installed, whose rivers a new world gets: STREAMS, the mod's big",
                        "rivers and lakes in its own water with Streams' streams drawn round them, or OURS, the mod's",
                        "own rivers with Streams still drawing its own small streams beside them; where one meets a",
                        "river the water can step by a few blocks. In single player the world creation screen",
                        "asks; this is what a dedicated server uses. A world keeps the rivers it was made with.",
                        "Without Streams every world has the mod's own. (Dynamic Waters' rivers are not chosen here:",
                        "a new world of the older types gets them whenever Dynamic Waters is installed.)")
                .defineEnum("newWorldRivers", com.jeladastudios.ftsgeology.worldgen.terrain.RiverSystem.Kind.STREAMS,
                        com.jeladastudios.ftsgeology.worldgen.terrain.RiverSystem.Kind.STREAMS,
                        com.jeladastudios.ftsgeology.worldgen.terrain.RiverSystem.Kind.OURS);
        SOIL_WATER = b
                .comment("Keep account of the water in the ground across the overworld: how wet the soil is at the top,",
                        "in the root zone and deep down, water standing on it, and how far the groundwater stands over",
                        "or under its usual level. Rain soaks in as the soil takes it, sun and plants dry it out, the",
                        "deep soil feeds the groundwater. A game day is a week of the ground's time: a shower wets the",
                        "top for half a day, a dry spell dries the root zone in three or four. Kept in the chunks' own",
                        "saves, a small share of the tick. On its own it changes no block; /geology water, the core",
                        "sample and the geothermal probe read it. Not in TerraFirmaCraft, which keeps its own.")
                .define("soilWater", true);
        SOIL_WATER_TINT = b
                .comment("Let the water in the ground show in the grass (needs soilWater). Grass, ferns and the grass",
                        "block turn towards straw as the root zone dries -- from about the third dry day, straw by the",
                        "seventh -- and green again after rain; over ground soaked through, or where the groundwater is",
                        "a few blocks down, they are a deeper green, as the bottoms stay green in a drought while the",
                        "ridges round them brown. Only the colour: no block changes.")
                .define("soilWaterTint", true);
        SOIL_WATER_GROUND = b
                .comment("Let the water in the ground change it (needs soilWater). Farmland over soil wet enough stays",
                        "moist without water beside it, as rain-fed fields do. A long drought -- the roots at the",
                        "wilting point for six game days and more -- kills the grass back to bare soil in patches, and",
                        "no grass spreads onto dry ground",
                        "meanwhile; it grows back after the rain comes. Grass within four blocks of water stays green,",
                        "and nothing a player placed is touched. A dry field's crops slow and stop; a watered one grows",
                        "as ever. Ground that stands in water two days and more, where the groundwater is up at the surface,",
                        "goes to mud in its hollows and dries out again. /geology water weather dry|wet <days>",
                        "shows what a drought or a wet spell does, without waiting. Off by default while it is new.")
                .define("soilWaterChangesGround", false);
        WATER_LOAD_COLLAPSE = b
                .comment("A cave roof may give way under water brought over it later -- a reservoir, a pond dug and filled --",
                        "or, in karst, once the wells round it have drawn the water down out of its cave: only a roof that",
                        "was nearly failing anyway, thin, wide and in soft or soluble rock. It drips and creaks a minute or",
                        "two first. The lakes and rivers the world was made with are the load the roofs grew up under, and",
                        "water that only passes (a flood, another mod's water finding its level) does not count.")
                .define("waterLoadCollapsesCaves", true);
        SINKHOLE_WARNING_DAYS = b
                .comment("Game days a cave roof in karst takes to come down once the wells round it have drawn its water out:",
                        "the ground over it cracks a third of the way, sinks a block in a ring round the middle at two thirds,",
                        "and then the sinkhole opens. A roof under water brought over it goes in a minute or two.")
                .defineInRange("sinkholeWarningDays", 1.5, 0.001, 30.0);
        SUBSIDENCE = b
                .comment("The ground settling over clay and soft soil the wells round it have drawn the water out of, as on the",
                        "Konya plain: slowly, over game days, a block at a time in rings round the wells, the soil cracking first,",
                        "and for good -- the water coming back does not lift it again. How far it settles follows the deepest the",
                        "water has been drawn and how much soft ground is under it; sand, gravel and rock hardly settle. What",
                        "a player built stays where it stands. 1 is the mod's rate, 2 twice as much, 0 none.")
                .defineInRange("groundSubsidence", 1.0, 0.0, 5.0);
        REGIONAL_RAIN = b
                .comment("Rain in storms that drift with the wind, not over the whole world at once: each region goes through",
                        "wet and dry spells lasting days to weeks, wet biomes get more rain than dry ones, a windward mountainside",
                        "more than its lee. It rains, snows, fills cauldrons and strikes lightning only under a storm, and each",
                        "player sees the weather where they stand. /weather still works: rain brings a storm over the players.",
                        "Not in TerraFirmaCraft, which keeps its own climate.")
                .define("regionalRain", true);
        RAIN_AMOUNT = b
                .comment("How much rain the storms bring, 1 as designed: about a fifth of the land under rain in a temperate",
                        "region on average, most of it in a wet spell, little in a dry one.")
                .defineInRange("rainAmount", 1.0, 0.0, 4.0);
        RAIN_STRENGTH = b
                .comment("How hard the storms rain, 1 as designed: under 1 more drizzle and fewer downpours, over 1 the other way.")
                .defineInRange("rainStrength", 1.0, 0.25, 2.0);
        STORM_LENGTH = b
                .comment("How long the storms last, 1 as designed: a shower an hour or so, a front most of a day, a wet spell's rain",
                        "days to weeks. Twice as long is half as many of them for the same amount of rain.")
                .defineInRange("stormLength", 1.0, 0.25, 4.0);
        STORM_SIZE = b
                .comment("How wide the storms are, 1 as designed: showers a few hundred blocks across, fronts a couple of thousand.",
                        "Where the land wants little rain a storm is kept small enough not to bring more than it wants.")
                .defineInRange("stormSize", 1.0, 0.25, 3.0);
        PUDDLES = b
                .comment("Puddles after rain where the ground holds water: in hollows of rock, clay, paths and soaked loam, never on",
                        "sand, in ragged shapes that shrink as the ground dries; a pixel of water a shader draws as water. Only",
                        "without Puddles & Floods, whose own puddles are told where the ground holds water instead. Needs soilWater.")
                .define("puddles", true);
        RIVER_SPILLS = b
                .comment("A river runs out through its bank where a block beside its water is taken away: its own water runs into the",
                        "gap as water does in vanilla, falling and thinning as it goes, fed from the river for as long as the gap is",
                        "open (Flowing Fluids leaves it alone). A hole under the bed closes with the river's still water.")
                .define("riverSpills", true);
        STREAMS_DRY_UP = b
                .comment("A small stream over ground the wells round it have drawn down two blocks and more runs dry there, and",
                        "fills back in from its ends once the water comes back under a block.")
                .define("streamsDryUp", true);
        RIVER_FLOODS = b
                .comment("A river over its banks where it rains hard over it on ground already soaked: a block over the low ground",
                        "beside it, two in the heaviest rain, for as long as the rain goes on, then down a layer at a time, leaving",
                        "some mud (with soilWaterChangesGround). In a narrow valley it comes as a flash flood and carries along",
                        "what stands in it. The ground is not moved. Needs soilWater. Off by default: on a shared server the",
                        "water over the banks surprised players more than it pleased them.")
                .define("riverFloods", false);
        SEASONAL_RIVERS = b
                .comment("Where Serene Seasons keeps the seasons, the rivers run high in their season: a snow-fed river as the snow",
                        "melts at the end of winter, a Mediterranean one in winter, a monsoon one in summer. The water comes up a",
                        "block over its banks, two at the height of it (a 3-block river runs 6-7 across on a plain), and goes back",
                        "down after. Without Serene Seasons nothing changes.")
                .define("seasonalRivers", true);
        SEASONAL_HIGH_WATER = b
                .comment("With seasonalRivers: whether the season's high water is laid as river water over the banks. It is laid only",
                        "round the players and chunk by chunk, so where risen water meets water that has not risen it stands a",
                        "block or two over it, a wall of water across the river. Off by default; the dry season's low water stays.")
                .define("seasonalHighWater", false);
        SEASONAL_SNOW = b
                .comment("Where Serene Seasons keeps the seasons, the mountains' snow line comes down through the autumn and winter",
                        "and goes back up through the spring and summer: in the mod's own worlds the mountain belts are warm below",
                        "the day's line and cold above it, so rain falls as snow above the line and snow settles there a layer at a",
                        "time only while it rains, and below the line it melts away a block here and there as the line climbs,",
                        "seldom in spring and oftener in summer. Nothing is laid or taken at once. The snow the world was made with,",
                        "above the summer's line, stays.",
                        "Without Serene Seasons nothing changes.")
                .define("seasonalSnow", true);
        HOLLOW_PONDS = b
                .comment("Rain the soaked ground cannot take in runs off; what runs into a closed hollow stands there as a pond,",
                        "as deep as the hollow holds up to the lowest point of its rim and no deeper than the water that gathered,",
                        "until it soaks in and dries up after the rain, a layer at a time, leaving some mud. Water is laid only",
                        "there, never over the ground at large. Needs soilWater. Off by default, like riverFloods.")
                .define("rainPondsInHollows", false);
        LAKE_LEVELS = b
                .comment("A small lake (up to ten chunks across) goes down a block in a region's long drought, its shallow shore",
                        "drying out, and comes back when the rains do, filling from the water still in it. A larger lake keeps its",
                        "level. Needs regionalRain for the region's wet and dry spells.")
                .define("lakesFallInDroughts", true);
        DAMS = b
                .comment("A river walled across fills up behind the wall, a layer at a time, as fast as the river brings water,",
                        "up to the top of the wall or the lowest gap in the valley; a wall too thin for the water it holds",
                        "(stone about as thick as the water is high, concrete a little over half, earth three times, an earth",
                        "bank not overtopped) leaks, creaks and breaks, and the reservoir runs out through the gap.")
                .define("dams", true);
        DAM_MAX_AREA = b
                .comment("The most water surface, in blocks, one layer of a dam's reservoir may cover. A reservoir whose next layer",
                        "would cover more stops rising there and says so. Larger lets large dams fill wide valleys; each layer is",
                        "looked for once, when the river has brought enough water for it, and laid a little each tick, so the",
                        "cost grows with the layer, not with the time it takes. 8000 is the old fixed limit.")
                .defineInRange("damMaxArea", 8000, 1000, 200000);
        DAM_MAX_REACH = b
                .comment("How far from its dam, in blocks along x or z, a dam's reservoir may spread. A reservoir that would",
                        "reach further stops rising there and says so. Every chunk the next layer reaches must be loaded for it",
                        "to rise. 160 is the old fixed limit.")
                .defineInRange("damMaxReach", 160, 48, 512);
        SEA_WATER_SALTY = b
                .comment("The sea is salt. Water at sea level in an ocean or on a beach waters no field, and a bucket dipped",
                        "in it comes up with sea water, which waters none wherever it is poured. River, lake, well and rain",
                        "water are fresh and water fields as ever.")
                .define("seaWaterSalty", true);
        KARST = b
                .comment("Karst, in the mod's own world types: where marble or calcite lies close under a plateau's",
                        "flat beds, a platform's or a foreland's, in the regions that have it, the ground takes its",
                        "water underground. It is pocked with sinkholes, and now and then a small river falls into a",
                        "swallow hole, runs on in a cave under its dry valley and comes out further down. Like the",
                        "rivers, it shapes the world as it is made: set it before a world is made.")
                .define("karst", true);
        WATER_TABLE_ENABLED = b
                .comment("Model a groundwater table under the world.",
                        "Nothing here places or edits a block on its own. It answers one question -",
                        "how deep is the water under this column - and the features that need an",
                        "answer (springs, wells, recovery after a quake) read it. Turned off, those",
                        "fall back to their older placement rules.")
                .define("waterTableEnabled", true);
        WATER_TABLE_SUBDUAL = b
                .comment("How much of the land's relief the water table climbs, from 0 to 1.",
                        "Groundwater is a SUBDUED replica of the topography: it rises from the",
                        "valley it drains into towards the high ground that recharges it, but",
                        "nothing like as steeply as the land does. At 0 the table is flat at the",
                        "valley floor and no water ever reaches the surface elsewhere. At 1 it",
                        "copies the land and springs break out all over the slopes. Measured on",
                        "upland terrain, the default puts spring lines on about 1% of land columns",
                        "- valley floors and breaks of slope, which is where they belong.")
                .defineInRange("waterTableSubdual", 0.50D, 0.0D, 1.0D);
        WATER_TABLE_DEPTH_TEMPERATE = b
                .comment("Blocks of dry ground above the water table in ordinary rainy country.",
                        "This is how deep a well has to be dug in a plains or forest biome.")
                .defineInRange("waterTableDepthTemperate", 8, 0, 64);
        WATER_TABLE_DEPTH_ARID = b
                .comment("Depth to water in hot biomes that get no rain at all.",
                        "Nothing recharges a desert aquifer from above, so the table sits far down",
                        "and desert wells are deep. Note that this effectively rules out desert",
                        "springs, which is correct: a real oasis is not fed by local rainfall but",
                        "by a regional aquifer recharged in mountains hundreds of kilometres away.",
                        "That is a geological exception, not a climate one, so it does not belong",
                        "in this number.")
                .defineInRange("waterTableDepthArid", 24, 0, 128);
        WATER_TABLE_DEPTH_HUMID = b
                .comment("Depth to water in hot, wet biomes - jungle, swamp, mangrove.",
                        "More rain goes in than drains away again, so the water lies close under the surface.")
                .defineInRange("waterTableDepthHumid", 3, 0, 64);
        SPRING_RENEWAL_ENABLED = b
                .comment("Let a buried hot spring work its way back to the surface.",
                        "Every spring has a source seated far below the depth an earthquake reaches",
                        "(24 blocks). A quake therefore cannot destroy a spring, only block its",
                        "outlet, and an outlet still being pushed from below does not stay blocked:",
                        "the source bores a conduit back up, lining it with sinter as it climbs, and",
                        "cuts a fresh pool wherever it gets out. That is how the 1959 Hebgen Lake",
                        "quake left Yellowstone - outlets moved, deposits left behind at the old",
                        "ones, and not one system switched off.",
                        "Turning this off freezes every source where it is. A column with anything",
                        "player-built in it is never bored through, whatever this is set to.")
                .define("springRenewalEnabled", true);
        SPRING_STAGE_ONE_DAYS = b
                .comment("In-game days a stage 1 spring takes to reach stage 2.",
                        "A hot spring has four ages, 5, 9, 15 and 21 blocks across. Stage 1 appears",
                        "the moment the water reaches daylight; these three keys are how long the",
                        "steps after it take.",
                        "Only affects springs that are GROWING - one recovering after an earthquake,",
                        "or one a quake has newly opened. Springs made with the world start at",
                        "stage 4, so a new world has old springs in it rather than day-old puddles.",
                        "Set these very low to watch the whole sequence while testing, or use",
                        "/geology place hotspring <1-4> to stand all four side by side.")
                .defineInRange("springStageOneDays", 1.0D, 0.01D, 400.0D);
        SPRING_STAGE_TWO_DAYS = b
                .comment("Days from stage 2 to stage 3, where the pool reaches 15 blocks across.",
                        "At this step the spring breaks out past the rim it built earlier and",
                        "spreads to whatever shape the ground allows.")
                .defineInRange("springStageTwoDays", 5.0D, 0.01D, 400.0D);
        SPRING_STAGE_THREE_DAYS = b
                .comment("Days from stage 3 to a finished spring with its colour bands.",
                        "The microbial mats come last for a reason: they need a big, warm, stable",
                        "pool to live in, and a spring that opened a few days ago has not got one.")
                .defineInRange("springStageThreeDays", 12.0D, 0.01D, 400.0D);
        SPRING_MAT_DAYS = b
                .comment("Days the colours round a hot spring take to fade to bare travertine or sinter once its",
                        "water has gone, and to grow back once it flows again. 0 leaves them as they are.")
                .defineInRange("springMatDays", 3.0D, 0.0D, 400.0D);
        QUAKES_OPEN_NEW_SPRINGS = b
                .comment("Let an earthquake open a hot spring where there was not one.",
                        "Shaking the crust changes how easily water moves through it: some cracks",
                        "close, others open, and water that had no way to the surface finds one.",
                        "The 1959 Hebgen Lake quake did this at Yellowstone within days.",
                        "Three things still have to line up - heat below, groundwater reaching the",
                        "surface, and no spring already there - so most ruptures produce nothing,",
                        "and at most one new spring is opened per quake.")
                .define("quakesOpenNewSprings", true);
        QUAKE_SPRING_CHANCE = b
                .comment("Chance of a new spring per point of magnitude above 3.",
                        "At the default an M4 quake has roughly a 6% chance and an M8 about 30%,",
                        "before the geological conditions above are even checked. Raise it if you",
                        "want a world that visibly rearranges itself; set quakesOpenNewSprings to",
                        "false to switch the whole thing off.")
                .defineInRange("quakeSpringChance", 0.06D, 0.0D, 1.0D);
        b.pop();

        b.comment("Terrain: the FT's Geology world type, where the plates shape the ground. Nothing here touches",
                "a world made with any other world type.").push("terrain");
        OCEAN_SHARE = b
                .comment("The share of plates that are oceanic crust, and so sea. Set when a world is made; the",
                        "plates never change afterwards.")
                .defineInRange("oceanShare", 0.4D, 0.0D, 1.0D);
        TERRAIN_BELT_FACTOR = b
                .comment("How far a mountain belt reaches from its plate boundary, in fault widths (faultWidth above).",
                        "A collision lifts a fold belt this far either side of the boundary; a subduction zone its arc",
                        "on the overriding side and a trench on the other; a rift its graben and shoulders. Everything",
                        "else the mod does is measured from the same boundary in the same units, so the mountains, the",
                        "volcanoes, the quake corridor and the ore belts line up.")
                .defineInRange("terrainBeltFactor", 2.5D, 0.5D, 10.0D);
        TERRAIN_UPLIFT = b
                .comment("How high a collision lifts the ground at the boundary, in blocks, before the peaks",
                        "the ridge noise adds on top. The crests of a belt get all of it, the passes between them",
                        "about half; too much and the highest crests reach the top of the terrain and flatten out.")
                .defineInRange("terrainUplift", 140.0D, 0.0D, 400.0D);
        DEM_HEIGHT_SCALE = b
                .comment("How tall the real mountains are laid out, against the ground they were measured on.",
                        "The mod carries crops of the Alps, the Caucasus, the Himalaya, the Karakoram and the",
                        "Appalachians. The normal and tall worlds lay a mountain belt out from them at true scale:",
                        "twenty-five metres to the block in the normal world, ten in the tall one. 1 is that true",
                        "scale; higher makes those ranges taller and steeper than the real ones, lower flattens them.",
                        "The relief world draws its ranges from a model with patches of real ground on it, and this",
                        "does not act on them.")
                .defineInRange("demHeightScale", 1.0D, 0.1D, 4.0D);
        LITHOLOGY = b
                .comment("Lay the rock the plates imply under the ground: a platform's beds over its basement, a fold",
                        "belt's gneiss and marble, an arc's ash over its plutons. Off leaves plain stone, and chunks",
                        "generate a little faster.")
                .define("lithology", true);
        LAYER_THICKNESS = b
                .comment("How thick the rock layers are: the beds of a platform, a foreland and a rift's fill, the",
                        "bands of a fold belt and a shear zone, an arc's lava and ash, a hotspot's flows. 2 doubles them,",
                        "0.5 halves them. Like every setting of the rock under here, it applies only to chunks generated",
                        "after the change: in a world already explored, new ground meets old ground at a seam.")
                .defineInRange("layerThickness", 1.0D, 0.4D, 4.0D);
        LAYER_TILT = b
                .comment("How steeply the layers dip: the bands of a fold belt, standing steep by default, and the beds",
                        "of a foreland, tilted up towards the mountains. 0 lays them flat, 2 doubles the dip.")
                .defineInRange("layerTilt", 1.0D, 0.0D, 4.0D);
        PLUTONS = b
                .comment("How much granite and diorite intrudes from below: the bodies under a fold belt's bands and",
                        "an arc's volcanoes. 0 leaves none, 2 puts one under most of a belt.")
                .defineInRange("plutons", 1.0D, 0.0D, 2.0D);
        DIKES = b
                .comment("How close together the dikes of a rift's shoulders stand. 0 leaves none, 2 halves the",
                        "spacing.")
                .defineInRange("dikes", 1.0D, 0.0D, 4.0D);
        CONTACT_WANDER = b
                .comment("How far the contacts between rocks wander: the block or two by which a bed's top steps up and",
                        "down, and how much a fold belt's bands meander. 0 makes every contact a straight line.")
                .defineInRange("contactWander", 1.0D, 0.0D, 4.0D);
        STEEP_RISE = b
                .comment("How many blocks the ground has to climb across two for a slope to shed its soil and show",
                        "its rock (worlds made with this version on; older ones keep 3). About 56 degrees: no soil",
                        "holds on steeper ground in a dry climate or over the tree line. Where it is wet enough for",
                        "plants to hold a slope, bare and green ground meet in patches near the threshold, not on a",
                        "line.")
                .defineInRange("steepRise", 3, 2, 8);
        HUMID_STEEP_RISE = b
                .comment("The same in a wet climate well under the tree line, where plants hold far steeper slopes:",
                        "Madeira's, the Na Pali coast's, the Faroes'. Between the two by how wet and how far under",
                        "the line a slope is.")
                .defineInRange("humidSteepRise", 4, 2, 10);
        TALUS_GREENING = b
                .comment("How much of the scree at the foot of the cliffs is grown over -- grass, coarse earth, mossy",
                        "stones -- in a wet climate under the tree line, as old talus is; less the drier and higher it",
                        "lies, none over the tree line. 0 leaves it all bare rubble.")
                .defineInRange("talusGreening", 0.5D, 0.0D, 1.0D);
        LEDGE_GREENING = b
                .comment("How much of the ledges on a steep face keep soil and plants in a wet climate under the tree",
                        "line: a shelf level with the ground beside it, across the slope, as the ledges of the cliffs of",
                        "Madeira or the Faroes are green. Less the drier and higher it lies, none over the tree line.",
                        "0 leaves every ledge bare rock. New worlds only.")
                .defineInRange("ledgeGreening", 1.0D, 0.0D, 1.0D);
        ALLUVIAL_CROP_GROWTH = b
                .comment("How many times as fast crops, and the plants of the fts_geology:volcanic_fertile tag rooted in",
                        "soil, ripen, and melon and pumpkin stems fruit, on the alluvial plain biome, flood or no flood.",
                        "1 grows them as anywhere else. Bone meal is not changed.")
                .defineInRange("alluvialCropGrowth", 1.5D, 1.0D, 4.0D);
        VOLCANIC_CROP_GROWTH = b
                .comment("How many times as fast crops, and the plants of the fts_geology:volcanic_fertile tag rooted in",
                        "soil (fts_geology:volcanic_fertile_soil), ripen on volcanic soil: on and round a large volcano,",
                        "in the volcanic highland and geothermal basin biomes, on Yellowstone's caldera, and wherever an",
                        "eruption's ash fell once the ash is two days old (fresh ash smothers a field: crops grow half as",
                        "often). Warm ground over a geyser basin adds a quarter; never more than 4 times in all.",
                        "1 grows them as anywhere else. Bone meal is not changed.")
                .defineInRange("volcanicCropGrowth", 3.0D, 1.0D, 4.0D);
        VOLCANIC_SOIL_EXTRA_TICKS = b
                .comment("Plants of other mods that grow in their own random tick and never ask the game's crop event --",
                        "Vinery's grapes, Farm & Charm's lettuce, onions and tomatoes -- get as many more random ticks on",
                        "volcanic soil and the alluvial plain as the two settings above ask, in the chunks round players",
                        "where the soil is rich. Their own rules and Serene Seasons' seasons still apply. Such a plant",
                        "under a solid roof is not reached and grows at its own pace; under a glass roof (up to 16 blocks",
                        "of glass and air) it is (plants that ask the crop event are sped up anywhere). Off: only plants",
                        "that ask the crop event grow faster there.")
                .define("volcanicSoilExtraTicks", true);
        ASH_FERTILISER_CHANCE = b
                .comment("Volcanic ash used on a crop or a sapling is a weak fertiliser: the chance each handful",
                        "grows it as bone meal would. The ash is used up either way. 0 turns it off.")
                .defineInRange("ashFertiliserChance", 0.5D, 0.0D, 1.0D);
        RELIEF_BIOME_SIZE = b
                .comment("How big the climate patches of a new FT's Geology (Relief) world are, against today's: the",
                        "temperature, the humidity and the weirdness the biomes are chosen by are drawn at this size, so",
                        "2 lays their warm and cold, wet and dry patches out twice as wide and 0.5 half as wide. The",
                        "ground is not changed, and most biome borders in a relief world are the ground's: the height",
                        "belts (tree line, snow, peaks), the coasts and beaches, the rivers and the mountain biomes. Those",
                        "stay where they are, so the biomes as seen change much less than this number: hardly at all",
                        "among mountains, most on wide lowland. Read once, when a world is made, and kept in the world",
                        "from then on: a later change here does nothing to a world already made (no seams). In single",
                        "player the world creation screen asks; this is what a dedicated server and defaultconfigs",
                        "give. 1 is the mod's own size.")
                .defineInRange("reliefBiomeSize", com.jeladastudios.ftsgeology.worldgen.relief.ClimatePatches.SIZE_DEFAULT,
                        com.jeladastudios.ftsgeology.worldgen.relief.ClimatePatches.SIZE_MIN,
                        com.jeladastudios.ftsgeology.worldgen.relief.ClimatePatches.SIZE_MAX);
        RELIEF_TEMPERATURE_OFFSET = b
                .comment("How much colder (below 0) or warmer (above 0) the climate of a new FT's Geology (Relief)",
                        "world runs, in the climate's own units: its temperature bands are about 0.35 wide, so 0.35",
                        "moves the world about one band (the sea some 5 to 9 C warmer), -0.5 leaves few deserts and",
                        "more taiga and snow, 0.5 more savanna and desert. The biomes, the tree and snow lines and the",
                        "seasons all read the shifted climate; the ground is not changed. Read once, when a world is",
                        "made, and kept in it, as reliefBiomeSize. 0 is the mod's own climate.")
                .defineInRange("reliefTemperatureOffset", com.jeladastudios.ftsgeology.worldgen.relief.ClimatePatches.OFFSET_DEFAULT,
                        com.jeladastudios.ftsgeology.worldgen.relief.ClimatePatches.OFFSET_MIN,
                        com.jeladastudios.ftsgeology.worldgen.relief.ClimatePatches.OFFSET_MAX);
        LONE_MASSIFS = b
                .comment("Lone mountains in a new FT's Geology (Relief) world: here and there on a continent's quiet",
                        "plain, near the front of a mountain belt, a transform fault or an old worn belt, a fault-block",
                        "massif stands up alone, as Uludag does over the plain of Bursa: long, one face steep, a broad",
                        "crest, wooded flanks and alpine meadows over the tree line. Read once, when a world is made, and",
                        "kept in it, as reliefBiomeSize: a later change does nothing to a world already made (a massif",
                        "half laid would end in a wall on a chunk's edge). Off: no lone massifs.")
                .define("loneMassifs", true);
        LONE_MASSIF_CHANCE = b
                .comment("How often a lone massif is tried: the share of the world's squares of some 80 km a side that",
                        "try for one before the ground is asked (a low plain near a belt's front, clear of volcanoes and",
                        "rifts; about one in eight of the squares that try keeps one). 0.7 is the mod's own. Read once, when",
                        "a world is made, and kept in it, as loneMassifs.")
                .defineInRange("loneMassifChance", com.jeladastudios.ftsgeology.worldgen.relief.ReliefMassifs.CHANCE, 0.0D, 1.0D);
        RELIEF_START_PLACE = b
                .comment("Where the first spawn of a new FT's Geology (Relief) world goes. RANDOM: where the world puts",
                        "it, as always. MOUNTAIN_FOOT, VOLCANO, RIFT, COAST, RIVER_PLAIN, YELLOWSTONE: on dry, level",
                        "ground near the nearest such place to the normal spawn point, 300 to 1500 blocks from it (out",
                        "of a volcano's reach; the coast and the river plain 40 to 300 blocks from the water). The",
                        "ground itself is not changed, only where the spawn is. The search has a few seconds; with",
                        "nothing found in time the spawn goes where the world puts it and the first player to join is",
                        "told. Read once, when a world is made: a later change does nothing to a world already made. In",
                        "single player the world creation screen asks; this is what a dedicated server and",
                        "defaultconfigs give.")
                .defineEnum("reliefStartPlace", com.jeladastudios.ftsgeology.worldgen.relief.StartPlace.RANDOM,
                        com.jeladastudios.ftsgeology.worldgen.relief.StartPlace.FOR_CONFIG);
        b.pop();

        b.comment("The lava flow model: lava as a Bingham sheet on block columns, written as",
                "layers of molten lava that crust over and set into basalt. Volcanoes pour it as they erupt, and",
                "/geology lava start starts a flow by hand.").push("lava");
        LAVA_FLOW_MODEL = b
                .comment("Let volcanoes pour their lava through the flow model instead of vanilla lava: each",
                        "eruption pours a flow of its own size from the summit, sized by the volcano's kind and",
                        "magnitude, and its crater's lake crusts over while it is quiet (lavaCrustQuietMinutes) and is",
                        "blown open when it wakes. With every flow slot taken (lavaMaxFlows) an eruption waits for one",
                        "and pours no vanilla lava meanwhile. On by default. Off: volcanoes pour vanilla lava and only",
                        "/geology lava start starts a flow.")
                .define("lavaFlowModel", true);
        LAVA_CRUST_QUIET_MINUTES = b
                .comment("Game minutes a volcano must be quiet before its crater's lava lake crusts over, with",
                        "lavaFlowModel on. The longer it then stays quiet, the more the lid throws when it wakes. 0 keeps",
                        "the lake open.")
                .defineInRange("lavaCrustQuietMinutes", 5.0D, 0.0D, 10000.0D);
        LAVA_TIME_SCALE = b
                .comment("Model seconds a game second: 72 makes a game day a real day, and Hawaiian fronts that creep",
                        "10 to 600 m an hour move 0.02 to 1.2 blocks a second. Lower is closer to real speed and",
                        "slower to watch. Rounded to whole substeps of 2.25 model seconds every 5 ticks.")
                .defineInRange("lavaTimeScale", 72.0D, 9.0D, 288.0D);
        LAVA_EFFUSION_SCALE = b
                .comment("Times the effusion rate a command asks for: 2 pours twice the lava in the same time.")
                .defineInRange("lavaEffusionScale", 1.0D, 0.1D, 10.0D);
        LAVA_FLOW_MS_PER_TICK = b
                .comment("Milliseconds of the server tick all lava flows together may take, at most (also held to",
                        "under a third of tickBudgetMs). A flow that needs more runs its clock slower. Three times",
                        "this while an island being born at sea pours its lava.")
                .defineInRange("lavaFlowMsPerTick", 0.5D, 0.05D, 10.0D);
        LAVA_WRITES_PER_TICK = b
                .comment("Blocks a flow may set in a tick, at most. Each block set has every player near rebuild that",
                        "part of the world's mesh, so writes are grouped by chunk section and held to this.")
                .defineInRange("lavaWritesPerTick", 16, 1, 256);
        LAVA_FRONT_FIRST = b
                .comment("Write the columns a flow's front reaches one by one, spread over the ticks until the model's next",
                        "step, nearest the vent first, rather than with the rest of their chunk section every two",
                        "seconds: the front creeps on and what it touches goes block by block. Off writes them",
                        "in batches.")
                .define("lavaFrontFirst", true);
        LAVA_FILLS_PONDS = b
                .comment("Let a lava flow run into a small shallow pond (still water, at most 256 columns and 4 blocks",
                        "deep) and fill it, its water set to basalt and obsidian in a burst of steam. A pond lined with",
                        "blocks a player placed, or beside farmland, is left alone, but a pool dug in plain ground and",
                        "filled with a bucket cannot be told from a natural one: turn this off to keep every pond a",
                        "wall. Large or deep water, flowing water and rivers stay a wall either way.")
                .define("lavaFillsPonds", true);
        LAVA_MAX_LIVE_CELLS = b
                .comment("Block columns of molten lava a flow may hold; past it the vent holds back and lava ponds at",
                        "it. A flow in a crater wider than this may hold the crater's columns and a quarter more.")
                .defineInRange("lavaMaxLiveCells", 4000, 100, 100000);
        LAVA_REACH_BLOCKS = b
                .comment("How far a lava flow may run from the edge of its crater (or from its vent, where there is no",
                        "crater), in blocks. 0, the default, sets no limit: a flow ends where its lava runs out or sets,",
                        "commonly within some hundreds of blocks. With a limit the lava turns and spreads along it,",
                        "and the vent holds back while it is heaped up there; none goes past it. Read when an eruption begins.")
                .defineInRange("lavaReachBlocks", 0, 0, 10000);
        LAVA_MAX_FLOWS = b
                .comment("Lava flows that may run at once in the whole server. They share lavaFlowMsPerTick, so more",
                        "flows cost no more time a tick; each runs its clock slower. A volcano that erupts while every",
                        "slot is taken waits for one and pours nothing if none comes free before its eruption ends. For no",
                        "such flows at all turn lavaFlowModel off: volcanoes then pour vanilla lava.")
                .defineInRange("lavaMaxFlows", 3, 1, 16);
        LAVA_THICKNESS_SCALE = b
                .comment("Times thicker a flow is written than the model's lava. At 10 m a block a 2 m Hawaiian sheet is",
                        "under two eighths of a block; the default 2 draws it twice as thick, and leaves twice the rock;",
                        "1 is the model's own thickness. Only the first 2 m are scaled, so a pond's surface stays level",
                        "with its spill point.")
                .defineInRange("lavaThicknessScale", 2.0D, 0.5D, 4.0D);
        LAVA_CRUST_COLD_DAYS = b
                .comment("Game days, on average, the glowing crust of set lava takes to go cold into its rock:",
                        "the lava crusts over in minutes, its rock shows in a few days. Shorter under /geology lava",
                        "timelapse by its factor.")
                .defineInRange("lavaCrustColdDays", 3.0D, 0.1D, 30.0D);
        LAVA_WEATHERING = b
                .comment("Let set lava flows weather back into the land: each finished flow is kept with the",
                        "world, and once an in-game day each loaded chunk of it is aged by the days since it set. Thin",
                        "basalt layers over soil break up from the edge inward, then thin rock at the edge turns to",
                        "coarse dirt and grass comes back, and thick flows take a speckle of moss and tuff. Off: flows",
                        "stay as they set.")
                .define("lavaWeathering", true);
        LAVA_WEATHER_BREAK_DAYS = b
                .comment("In-game days after a flow sets before its thin basalt layers over soil start to break up. In",
                        "nature the thin edge of a Hawaiian flow goes in a few years; here the years are days.")
                .defineInRange("lavaWeatherBreakDays", 3, 0, 10000);
        LAVA_WEATHER_SOIL_DAYS = b
                .comment("In-game days after a flow sets before thin rock at its edge turns to coarse dirt, coarse dirt",
                        "next to grass loosens to dirt, and ferns and dead bushes come up.")
                .defineInRange("lavaWeatherSoilDays", 8, 0, 10000);
        LAVA_WEATHER_MOSS_DAYS = b
                .comment("In-game days after a flow sets before the tops of its thick rock take a speckle of moss and",
                        "tuff. A flow is forgotten 60 days after the last of the three stages.")
                .defineInRange("lavaWeatherMossDays", 20, 0, 10000);
        b.pop();

        b.comment("Lahars: mudflows of ash and water that run down a volcano's valleys, the lava flow",
                "model's grid with mud's numbers. Started by nature with the first setting on, or by /geology lahar",
                "start <x> <y> <z> [volume] with it off as well.").push("lahars");
        LAHARS = b
                .comment("Let lahars break out on their own: heavy rain on the thick fresh ash of an eruption near a",
                        "player, and an eruption under a snowed summit. The mud runs down the valleys, takes plants and",
                        "loose ash with it, hurts whoever is in it, spreads where the ground levels out and leaves a",
                        "bed of mud that dries into coarse dirt and gravel. It changes the ground for good. Off by",
                        "default. Ash needs the more rain the older it is, and none starts after its fourth year (the",
                        "seasons mod's year, or 24 game days).")
                .define("lahars", false);
        LAHARS_BREAK_BUILDS = b
                .comment("Let a lahar break what players and villages built: glass and wood give way to deep fast mud,",
                        "stone and brick only to the worst of it, obsidian and metal never. Off by default: a build is a",
                        "wall to the mud, which goes round it, or over it where it stands deep enough, and never",
                        "replaces a block of it.")
                .define("laharsBreakBuilds", false);
        LAHARS_DAM_RIVERS = b
                .comment("Let a lahar's deposit that lies right across a river dam it (needs dams, under hydrology): a lake",
                        "fills behind it, and after some days, half of them within twelve, the water runs over the top and",
                        "cuts its way through, slowly at first and then in a flood. About one in seven stands for good.",
                        "Off: a river carries off all the mud that comes into it.")
                .define("laharsDamRivers", true);
        LAHAR_VOLUME_SCALE = b
                .comment("Times the volume of the lahars nature starts. The command's volume is taken as it is given.")
                .defineInRange("laharVolumeScale", 1.0D, 0.1D, 10.0D);
        LAHAR_VOLUME_MOST = b
                .comment("The most blocks of mud a lahar of nature's sets out with. It may grow to three times that by the",
                        "ash it takes up. Six tenths are left lying in the end; the rest is water.")
                .defineInRange("laharVolumeMost", 60000, 500, 150000);
        LAHAR_DRY_DAYS = b
                .comment("In-game days after a lahar has stopped before its mud dries into coarse dirt, dirt and gravel.")
                .defineInRange("laharDryDays", 2.0D, 0.0D, 1000.0D);
        LAHAR_MS_PER_TICK = b
                .comment("Milliseconds of the server tick all lahars of a world together may take, at most (also held to",
                        "under a third of tickBudgetMs). With less, the mud runs slower and ends in the same place.")
                .defineInRange("laharMsPerTick", 2.0D, 0.1D, 20.0D);
        LAHAR_WRITES_PER_TICK = b
                .comment("Blocks all lahars of a world together may set in a tick, at most.")
                .defineInRange("laharWritesPerTick", 200, 16, 4096);
        b.pop();

        SPEC = b.build();
    }

    private GeyserConfig() {}
}
