// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyBiomeSource;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraftforge.fml.ModList;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * Alex's Caves' cave biomes under the mod's world types (MOD_CAVE_BIOMES, round 352). Alex's Caves (LGPL) lays its six
 * rare cave biomes through vanilla's climate source: a mixin on {@code MultiNoiseBiomeSource.getNoiseBiome} looks up the
 * quart on its own grid of rare cells, and where a cell's biome agrees with the climate at the cell's middle and with
 * the depth at the quart it answers with that biome instead of the climate's. It needs three things told to the source
 * first: the world's seed (for the grid), the dimension, and the world's biomes by name (to hand one back). It tells
 * them to the source the world's generator holds, and in the mod's worlds that is the mod's own source, which wraps the
 * climate's; the climate's source under it was never told. Asked all the same, it found its cells on the grid of seed
 * nought and, having no biomes to hand back, answered with none, and the mod's source filled each such hole from the
 * quarts round it. So none of the six was ever found.
 *
 * <p>Here the climate's source under the mod's is told the same three things, once, as the server is about to start
 * (TerrainContext, after the world's revision is read): the world's seed, the dimension, and every biome by name, read
 * off the registry as Alex's Caves reads them. That is before any level is made: a new level starts laying out its
 * strongholds' rings at once, off the server's thread, and the rings read the biomes. Its mixin then answers
 * in the mod's worlds exactly as in vanilla's: the same grid, the same conditions from its own configuration. The depth it
 * tests is the relief world's (ReliefDensity.depth: a unit for every 128 blocks under the ground with the rivers cut in),
 * on vanilla's scale and from the true ground, so its caves start a score of blocks and more under the surface and never
 * reach it. Nothing of Alex's Caves is bound to at build time: its methods are found by name on the source, where its
 * mixin has put them; without the mod, or in a world made before, nothing here runs.</p>
 */
public final class AlexsCavesBiomes {

    private AlexsCavesBiomes() {}

    /** Alex's Caves' mod id, and the namespace of its biomes. */
    public static final String MODID = "alexscaves";

    /** How many sources deep the climate's source is looked for under the mod's (a pack's own wrapper, as in {@code of}). */
    private static final int DEPTH = 3;

    private static boolean failTold;

    /**
     * Alex's Caves' biomes in the running world, where it lays them (the mod installed, a world made since
     * MOD_CAVE_BIOMES); null else. What the relief world's carvers and its caves' own ground ask after
     * (ReliefChunkGenerator, CaveBiomeGround).
     */
    private static volatile ResourceKey<Biome>[] caves;

    /** Tells the climate's source under the mod's in every level of the world about to start. See the class. */
    public static void open(MinecraftServer server, long seed) {
        caves = null;
        if (!WorldgenRevision.has(WorldgenRevision.MOD_CAVE_BIOMES) || !ModList.get().isLoaded(MODID)) return;
        Registry<Biome> registry = server.registryAccess().registryOrThrow(Registries.BIOME);
        Map<ResourceKey<Biome>, Holder<Biome>> byName = new HashMap<>();
        for (ResourceKey<Biome> key : registry.registryKeySet()) registry.getHolder(key).ifPresent(h -> byName.put(key, h));
        @SuppressWarnings("unchecked")
        ResourceKey<Biome>[] theirs = byName.keySet().stream().filter(k -> cave(k.location().getNamespace()))
                .sorted(java.util.Comparator.comparing(ResourceKey::location)).toArray(ResourceKey[]::new);
        caves = theirs.length == 0 ? null : theirs;
        Registry<LevelStem> stems = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM);
        for (ResourceKey<LevelStem> stem : stems.registryKeySet()) {
            LevelStem level = stems.get(stem);
            if (level == null) continue;
            GeologyBiomeSource ours = GeologyBiomeSource.of(level.generator().getBiomeSource());
            if (ours == null) continue;
            ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, stem.location());
            if (!climateTold(ours, seed, dimension, byName)) {
                GeysersMod.LOGGER.warn("Alex's Caves is installed, but no source under the mod's own takes its cave biomes ({}): "
                        + "they will not be found in {}", ours.parent().getClass().getName(), stem.location());
            }
        }
    }

    /** Forgets the world's biomes as its server stops. */
    public static void close() {
        caves = null;
    }

    /** Alex's Caves' biomes, where the running world lays them (see {@link #caves}); null where it does not. */
    public static ResourceKey<Biome>[] caves() {
        return caves;
    }

    /** Whether the running world lays Alex's Caves' biomes, and this is one of them. */
    public static boolean isCave(Holder<Biome> biome) {
        return caves != null && biome.unwrapKey().map(k -> cave(k.location().getNamespace())).orElse(false);
    }

    /** Whether a biome of this namespace is one of Alex's Caves'. */
    static boolean cave(String namespace) {
        return MODID.equals(namespace);
    }

    /** Tells the first source under the mod's that takes it, nearest first; whether one did. */
    private static boolean climateTold(GeologyBiomeSource ours, long seed, ResourceKey<Level> dimension,
                                       Map<ResourceKey<Biome>, Holder<Biome>> byName) {
        BiomeSource source = ours.parent();
        for (int depth = 0; depth < DEPTH && source != null; depth++) {
            if (tell(source, seed, dimension, byName)) {
                GeysersMod.LOGGER.info("Alex's Caves: its cave biomes are asked of {} in {}", source.getClass().getSimpleName(),
                        dimension.location());
                return true;
            }
            source = GeologyBiomeSource.wrappedIn(source);
        }
        return false;
    }

    /**
     * Tells a source the seed, the dimension and the biomes by name, through the methods Alex's Caves' mixins add to it
     * ({@code setLastSampledSeed}, {@code setLastSampledDimension}, {@code setResourceKeyMap}). False, and nothing told,
     * where the source has not all three: one that is not the climate's, or a version of the mod that names them
     * otherwise.
     */
    static boolean tell(Object source, long seed, Object dimension, Map<?, ?> byName) {
        Method seedTo, dimensionTo, namesTo;
        try {
            Class<?> type = source.getClass();
            seedTo = type.getMethod("setLastSampledSeed", long.class);
            dimensionTo = type.getMethod("setLastSampledDimension", ResourceKey.class);
            namesTo = type.getMethod("setResourceKeyMap", Map.class);
        } catch (NoSuchMethodException | RuntimeException | LinkageError e) {
            return false;
        }
        try {
            // The biomes first: with the seed told and no biomes to hand back, a cell would answer with none.
            namesTo.invoke(source, byName);
            dimensionTo.invoke(source, dimension);
            seedTo.invoke(source, seed);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (!failTold) {
                failTold = true;
                GeysersMod.LOGGER.warn("Alex's Caves: its cave biomes could not be set up ({})", e.toString());
            }
            return false;
        }
    }
}
