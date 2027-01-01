// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.feature.TreeFeature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.LongAdder;

/**
 * No trees, flowers or grass on the named mountains' snow (round 186, worlds since
 * {@link WorldgenRevision#SHARP_LANDMARKS}). Where the mountains are belted, a named mountain's biome is laid only on its
 * snow, over the belts' forests, meadows and scree; but it kept the trees, flowers and grass of the windswept hills it
 * was given when it covered the whole mountain, and oaks and spruces stood on K2's summit ridge and in the Matterhorn's
 * snowfields. On a named mountain's snow no feature that grows a tree is placed, whichever mod's it is, nor vanilla's
 * flowers and grass; the snow, and the lichen in the caves under it, are.
 */
public final class BareSummits {

    private BareSummits() {}

    private static final ResourceKey<Biome>[] NAMED = keys("everest", "k2", "matterhorn");
    private static final ResourceLocation FLOWERS = new ResourceLocation("minecraft", "flower_default");
    private static final ResourceLocation GRASS = new ResourceLocation("minecraft", "patch_grass_taiga_2");

    /** Whether each feature met on a named mountain grows anything; asked once a feature. */
    private static final Map<PlacedFeature, Boolean> GROWS = Collections.synchronizedMap(new IdentityHashMap<>());
    private static final LongAdder KEPT_OFF = new LongAdder();

    /** Whether a feature that would be placed here is kept off a named mountain's snow. */
    public static boolean keptOff(PlacementContext context, BlockPos pos) {
        if (!WorldgenRevision.has(WorldgenRevision.SHARP_LANDMARKS)) return false;
        Optional<PlacedFeature> feature = context.topFeature();
        if (feature.isEmpty()) return false;
        Holder<Biome> biome = context.getLevel().getBiome(pos);
        if (!named(biome)) return false;
        PlacedFeature f = feature.get();
        Boolean grows = GROWS.get(f);
        if (grows == null) {
            grows = grows(context.getLevel().registryAccess(), f);
            GROWS.put(f, grows);
        }
        if (grows) KEPT_OFF.increment();
        return grows;
    }

    /** Whether a biome is a named mountain's snow in a world that keeps it bare. */
    public static boolean bare(Holder<Biome> biome) {
        return named(biome) && WorldgenRevision.has(WorldgenRevision.SHARP_LANDMARKS);
    }

    /** Whether a biome is one of the named mountains'. */
    public static boolean named(Holder<Biome> biome) {
        for (ResourceKey<Biome> k : NAMED) {
            if (biome.is(k)) return true;
        }
        return false;
    }

    /** A tree anywhere in the feature (a random pick of trees too), or vanilla's flowers and grass. */
    private static boolean grows(RegistryAccess access, PlacedFeature f) {
        if (f.feature().value().getFeatures().anyMatch(c -> c.feature() instanceof TreeFeature
                || c.feature().getClass().getSimpleName().contains("Tree"))) {
            return true;
        }
        ResourceLocation id = access.registryOrThrow(Registries.PLACED_FEATURE).getKey(f);
        return FLOWERS.equals(id) || GRASS.equals(id);
    }

    /** How many placements were kept off the named mountains' snow, for a test to read. */
    public static long keptOff() {
        return KEPT_OFF.sum();
    }

    @SuppressWarnings("unchecked")
    private static ResourceKey<Biome>[] keys(String... names) {
        ResourceKey<Biome>[] out = new ResourceKey[names.length];
        for (int i = 0; i < names.length; i++) {
            out[i] = ResourceKey.create(Registries.BIOME, new ResourceLocation("fts_geology", names[i]));
        }
        return out;
    }
}
