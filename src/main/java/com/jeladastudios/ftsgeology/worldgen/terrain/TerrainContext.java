// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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
        com.jeladastudios.ftsgeology.util.IdleHands.sendHome();
        seed = event.getServer().getWorldData().worldGenOptions().seed();
        known = true;
        boolean tall = isTall(event.getServer());
        TerrainContext.tall = tall;
        WorldgenRevision.open(event.getServer());
        // Alex's Caves' cave biomes (MOD_CAVE_BIOMES): told to the climate's source before any level reads it.
        com.jeladastudios.ftsgeology.compat.AlexsCavesBiomes.open(event.getServer(), seed);
        com.jeladastudios.ftsgeology.compat.TerraBlenderRegions.open(event.getServer().registryAccess(),
                overworldBiomes(event.getServer()), seed);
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
                net.minecraft.world.level.dimension.LevelStem stem = access.registryOrThrow(net.minecraft.core.registries.Registries.LEVEL_STEM)
                        .get(net.minecraft.world.level.dimension.LevelStem.OVERWORLD);
                if (stem != null) openDunes(access, stem.generator().getBiomeSource(),
                        event.getServer().getWorldData().worldGenOptions().generateStructures(), state);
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

    /** The relief world's sand seas (DESERT_DUNES) lie in the overworld's own deserts, asked of the biomes it is made with; its villages and temples clear them. */
    private static void openDunes(net.minecraft.core.RegistryAccess access, net.minecraft.world.level.biome.BiomeSource biomes,
            boolean structures, net.minecraft.world.level.levelgen.RandomState state) {
        net.minecraft.world.level.biome.Climate.Sampler sampler = state.sampler();
        com.jeladastudios.ftsgeology.worldgen.relief.Dunes.open((x, z, ground) -> biomes.getNoiseBiome(x >> 2,
                Math.max((int) Math.floor(ground), com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.SEA) >> 2, z >> 2, sampler)
                .is(net.minecraft.world.level.biome.Biomes.DESERT), built(access, biomes, structures, state));
    }

    /** How far from its middle a village, and a temple, keeps the dunes: none yet, and all of them, in blocks. */
    private static final double VILLAGE_NONE = 74.0, VILLAGE_FULL = 116.0, TEMPLE_NONE = 30.0, TEMPLE_FULL = 58.0;

    /**
     * What is built on a desert's sand that needs it flat: every structure set strewn on a grid with a village, anything
     * laid out as one is, or a temple among its structures, one that the desert may have. The grid and its thinning are the
     * seed's, so where they stand is known before a chunk is made. None in a world made without structures.
     */
    private static java.util.List<com.jeladastudios.ftsgeology.worldgen.relief.Dunes.Built> built(net.minecraft.core.RegistryAccess access,
            net.minecraft.world.level.biome.BiomeSource biomes, boolean structures, net.minecraft.world.level.levelgen.RandomState state) {
        java.util.List<com.jeladastudios.ftsgeology.worldgen.relief.Dunes.Built> out = new java.util.ArrayList<>();
        if (!structures) return out;
        var sets = access.registryOrThrow(net.minecraft.core.registries.Registries.STRUCTURE_SET);
        var sand = access.registryOrThrow(net.minecraft.core.registries.Registries.BIOME)
                .getHolderOrThrow(net.minecraft.world.level.biome.Biomes.DESERT);
        var grids = net.minecraft.world.level.chunk.ChunkGeneratorStructureState.createForFlat(state, seed, biomes, java.util.stream.Stream.empty());
        for (var set : sets) {
            if (!(set.placement() instanceof net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement grid)
                    || grid.spacing() < com.jeladastudios.ftsgeology.worldgen.relief.Dunes.SPARSE) continue;
            boolean village = false, temple = false;
            for (var one : set.structures()) {
                var s = one.structure();
                if (!s.value().biomes().contains(sand)) continue;
                String path = s.unwrapKey().map(k -> k.location().getPath()).orElse("");
                if (GeologyChunkGenerator.settlement(s)) village = true;
                else if (s.value().type() == net.minecraft.world.level.levelgen.structure.StructureType.DESERT_PYRAMID
                        || s.value().step() == net.minecraft.world.level.levelgen.GenerationStep.Decoration.SURFACE_STRUCTURES
                        && (path.contains("pyramid") || path.contains("temple"))) temple = true;
            }
            if (!village && !temple) continue;
            out.add(new com.jeladastudios.ftsgeology.worldgen.relief.Dunes.Built(grid, (cx, cz) -> grid.isStructureChunk(grids, cx, cz),
                    village ? VILLAGE_NONE : TEMPLE_NONE, village ? VILLAGE_FULL : TEMPLE_FULL));
        }
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("Dunes keep off {} structure sets of the desert", out.size());
        return out;
    }

    private static net.minecraft.world.level.biome.BiomeSource overworldBiomes(net.minecraft.server.MinecraftServer server) {
        net.minecraft.world.level.dimension.LevelStem stem = server.registryAccess()
                .registryOrThrow(net.minecraft.core.registries.Registries.LEVEL_STEM)
                .get(net.minecraft.world.level.dimension.LevelStem.OVERWORLD);
        return stem == null ? null : stem.generator().getBiomeSource();
    }

    /**
     * Sets the relief world up as {@link #onServerAboutToStart} does for a new one, with no server: for the map on the
     * world creation screen ({@link com.jeladastudios.ftsgeology.worldgen.relief.ReliefPreview}), from the seed, the
     * screen's registries and a generator of the map's own. Everything set here is what the server's opening sets again
     * for itself, and {@link #closePreview} lets it go. Never while a server runs: one world at a time.
     *
     * @param generator the map's own copy of the relief generator, never the one the world will be made with: another
     *                  mod's setup is kept in a generator's biome source, and would be the wrong seed's in the world
     */
    public static SiteWorld openPreview(net.minecraft.core.RegistryAccess access,
            net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator generator, net.minecraft.world.level.LevelHeightAccessor height,
            long worldSeed, boolean structures, double biomeSize, double temperatureOffset) {
        seed = worldSeed;
        known = true;
        tall = true;
        WorldgenRevision.openPreview();
        com.jeladastudios.ftsgeology.compat.TerraBlenderRegions.open(access, generator.getBiomeSource(), seed);
        GeologyParams.take(TALL_HORIZONTAL);
        GeologyParams.take(com.jeladastudios.ftsgeology.worldgen.relief.Relief.widen(GeologyParams.current()));
        com.jeladastudios.ftsgeology.worldgen.relief.Relief.open(seed, GeologyParams.current());
        com.jeladastudios.ftsgeology.worldgen.relief.ReliefClimate.openPreview(biomeSize, temperatureOffset);
        var noises = access.lookupOrThrow(net.minecraft.core.registries.Registries.NOISE);
        var settings = generator.generatorSettings().value();
        var climate = net.minecraft.world.level.levelgen.RandomState.create(settings, noises, seed);
        com.jeladastudios.ftsgeology.worldgen.relief.Relief.climate(climate.sampler());
        openDunes(access, generator.getBiomeSource(), structures, climate);
        TerrainCache.clear();
        GeologyWorld.clear();
        LandmarkSites.clear();
        RawGround.clear();
        RiverNetwork.clear();
        ownMetres = TerrainFields.METRES_PER_BLOCK / GeologyParams.current().horizontal();
        // Then as the level does: its router wired, which opens the rivers, and its structures' places.
        var state = net.minecraft.world.level.levelgen.RandomState.create(settings, noises, seed);
        var placed = generator.createState(access.lookupOrThrow(net.minecraft.core.registries.Registries.STRUCTURE_SET), state, seed);
        return preview = new SiteWorld(seed, generator, state, placed, height.getMinBuildHeight(), height.getHeight(), null);
    }

    /** The world {@link #openPreview} has set up, until it is let go. */
    private static volatile SiteWorld preview;

    /** The world the start map draws while none runs, for what the rivers ask of its volcanoes; null outside the map. */
    public static SiteWorld preview() {
        return preview;
    }

    /** Set while a start map that has been closed is still at work on the ground: its answers are nobody's any more. */
    private static volatile boolean previewCalledOff;

    /**
     * Calls the start map's work off, or says that it has stopped. A question about the rivers of a far country works the
     * volcanoes there out as well ({@link com.jeladastudios.ftsgeology.volcano.ConeGround}) and may take most of a minute,
     * and the world the player has just asked for waits for the map to let go of the tables. Only between a preview's
     * opening and its end, never while a server runs.
     */
    public static void callOffPreview(boolean off) {
        previewCalledOff = off;
    }

    /** Stops a start map's work once it is called off, and a helper's (IdleHands) once its world is let go; else nothing. */
    public static void previewStep() {
        if (previewCalledOff || com.jeladastudios.ftsgeology.util.IdleHands.stopped()) {
            throw new com.jeladastudios.ftsgeology.volcano.VolcanoField.GivenUp();
        }
    }

    /** Lets go of what {@link #openPreview} set and of all that was worked out from it. No thread may still be asking. */
    public static void closePreview() {
        preview = null;
        close();
        com.jeladastudios.ftsgeology.tectonics.TectonicMap.clearCache();
        com.jeladastudios.ftsgeology.tectonics.HotspotMap.clearCache();
        com.jeladastudios.ftsgeology.volcano.VolcanoField.clearCache();
        com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.clearMapPlans();
        ColumnClimate.clear();
        BeltShift.clear();
        com.jeladastudios.ftsgeology.worldgen.GeothermalBasin.clear();
        com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.clear();
        com.jeladastudios.ftsgeology.worldgen.relief.ReliefClimate.reset();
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
        close();
    }

    private static void close() {
        com.jeladastudios.ftsgeology.util.IdleHands.sendHome();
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
