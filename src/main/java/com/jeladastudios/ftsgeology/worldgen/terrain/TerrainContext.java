package com.jeladastudios.ftsgeology.worldgen.terrain;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * What the terrain needs to know about the world being generated: its seed and the geology numbers. A density
 * function is built from JSON with neither, and the noise wiring keeps its own random source to itself.
 *
 * <p>{@code ServerAboutToStartEvent} is the right moment for both: Forge loads the server config just before it
 * (checked in {@code ServerLifecycleHooks.handleServerAboutToStart}), and the levels and their random state are
 * made just after. One server runs at a time.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class TerrainContext {

    private TerrainContext() {}

    private static volatile long seed;
    private static volatile boolean known;
    private static volatile boolean warned;

    /**
     * How many times wider the tall world type lays its plates, belts and plumes out. As much as its mountains are
     * taller: scaled up only in height, a 740-block peak stood on a 275-block flank as a wall.
     */
    public static final double TALL_HORIZONTAL = 2.5;

    private static volatile boolean tall;

    /** Whether the world running is the tall world type, its mountains standing far higher over the same sea. */
    public static boolean tall() {
        return tall;
    }

    /** Metres a block across in the mod's own world running: ten in the tall and relief worlds, 25 in the normal one; 0 in another's. */
    private static volatile double ownMetres;

    /** See {@link #ownMetres}: what a quake's distances are reckoned in (tectonics.DepthScale). */
    public static double ownMetresPerBlock() {
        return ownMetres;
    }

    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        seed = event.getServer().getWorldData().worldGenOptions().seed();
        known = true;
        boolean tall = isTall(event.getServer());
        TerrainContext.tall = tall;
        WorldgenRevision.open(event.getServer());
        // Alex's Caves' cave biomes (MOD_CAVE_BIOMES): told to the climate's source before any level reads it.
        com.jeladastudios.ftsgeology.compat.AlexsCavesBiomes.open(event.getServer(), seed);
        com.jeladastudios.ftsgeology.compat.TerraBlenderRegions.open(event.getServer(), seed);
        GeologyParams.take(tall ? TALL_HORIZONTAL : 1.0);
        // The relief world lays its plates wider than the tall one, at the same ten metres a block.
        if (isRelief(event.getServer())) {
            GeologyParams.take(com.jeladastudios.ftsgeology.worldgen.relief.Relief.widen(GeologyParams.current()));
            com.jeladastudios.ftsgeology.worldgen.relief.Relief.open(seed, GeologyParams.current());
            // The world's own biome size and temperature, before anything reads the climate (round 352).
            com.jeladastudios.ftsgeology.worldgen.relief.ReliefClimate.open(event.getServer());
            // The relief world's climate, for the ground to ask before any chunk is made: the same noises the biomes read.
            try {
                var access = event.getServer().registryAccess();
                var settings = access.registryOrThrow(net.minecraft.core.registries.Registries.NOISE_SETTINGS)
                        .getHolderOrThrow(com.jeladastudios.ftsgeology.worldgen.relief.Relief.SETTINGS);
                var state = net.minecraft.world.level.levelgen.RandomState.create(settings.value(),
                        access.lookupOrThrow(net.minecraft.core.registries.Registries.NOISE), seed);
                com.jeladastudios.ftsgeology.worldgen.relief.Relief.climate(state.sampler());
            } catch (RuntimeException e) {
                com.jeladastudios.ftsgeology.GeysersMod.LOGGER.warn("Relief world: no climate sampler for the ground ({})", e.toString());
            }
        } else {
            com.jeladastudios.ftsgeology.worldgen.relief.Relief.close();
            com.jeladastudios.ftsgeology.worldgen.relief.ReliefClimate.reset();
        }
        ownMetres = ownOverworld(event.getServer()) ? TerrainFields.METRES_PER_BLOCK / GeologyParams.current().horizontal() : 0.0;
        com.jeladastudios.ftsgeology.compat.ThinAirHeights.open(tall, TALL_HORIZONTAL, seaLevel(event.getServer()));
        com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.keepOut();
        TerrainCache.clear();
        GeologyWorld.clear();
        OverworldSurfaceRule.open(event.getServer());
        LandmarkSites.clear();
        // The ground and the rivers of the last world go with it: a second world opened in the same game, with the
        // rivers switched off, cut the first one's channels into its terrain.
        RawGround.clear();
        RiverNetwork.clear();
    }

    /** Whether the overworld about to be made is the tall world type: its stem is in the registry before the levels. */
    private static boolean isTall(net.minecraft.server.MinecraftServer server) {
        net.minecraft.world.level.dimension.LevelStem stem = server.registryAccess()
                .registryOrThrow(net.minecraft.core.registries.Registries.LEVEL_STEM)
                .get(net.minecraft.world.level.dimension.LevelStem.OVERWORLD);
        return stem != null
                && stem.generator() instanceof net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator noise
                && (noise.generatorSettings().is(GeologyWorld.SETTINGS_TALL)
                || noise.generatorSettings().is(com.jeladastudios.ftsgeology.worldgen.relief.Relief.SETTINGS));
    }

    /** Whether the overworld about to be made is one of the mod's own world types. */
    private static boolean ownOverworld(net.minecraft.server.MinecraftServer server) {
        net.minecraft.world.level.dimension.LevelStem stem = server.registryAccess()
                .registryOrThrow(net.minecraft.core.registries.Registries.LEVEL_STEM)
                .get(net.minecraft.world.level.dimension.LevelStem.OVERWORLD);
        return stem != null && GeologyWorld.isOwn(stem.generator());
    }

    /** Whether the overworld about to be made is the relief world (round 167). */
    static boolean isRelief(net.minecraft.server.MinecraftServer server) {
        net.minecraft.world.level.dimension.LevelStem stem = server.registryAccess()
                .registryOrThrow(net.minecraft.core.registries.Registries.LEVEL_STEM)
                .get(net.minecraft.world.level.dimension.LevelStem.OVERWORLD);
        return stem != null && stem.generator() instanceof com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator;
    }

    /** The overworld's sea level, read off its generator's settings; the vanilla 63 where it has none. */
    private static int seaLevel(net.minecraft.server.MinecraftServer server) {
        net.minecraft.world.level.dimension.LevelStem stem = server.registryAccess()
                .registryOrThrow(net.minecraft.core.registries.Registries.LEVEL_STEM)
                .get(net.minecraft.world.level.dimension.LevelStem.OVERWORLD);
        return stem != null && stem.generator() instanceof net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator noise
                ? noise.generatorSettings().value().seaLevel() : 63;
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        known = false;
        ownMetres = 0.0;
        com.jeladastudios.ftsgeology.compat.ThinAirHeights.close();
        com.jeladastudios.ftsgeology.worldgen.relief.Relief.close();
        GeologyParams.forget();
        TerrainCache.clear();
        GeologyWorld.clear();
        OverworldSurfaceRule.clear();
        com.jeladastudios.ftsgeology.compat.TerraBlenderRegions.close();
        com.jeladastudios.ftsgeology.compat.AlexsCavesBiomes.close();
        LandmarkSites.clear();
        RawGround.clear();
        RiverNetwork.clear();
    }

    /** The current world's seed, or 0 with one warning when no server has announced one. */
    public static long seed() {
        if (!known && !warned) {
            warned = true;
            GeysersMod.LOGGER.warn("Terrain asked for the world seed before a server started; using 0");
        }
        return seed;
    }

    /** The numbers the model runs on. */
    public static GeologyParams params() {
        return GeologyParams.current();
    }
}
