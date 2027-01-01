// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.util.SeedHash;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.features.OreFeatures;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;

/**
 * What the game puts in its mountains' rock and nowhere else, emerald and infested stone, in a volcanic arc whose climate
 * gives it no mountain's biome (LOOSE_BORDERS). The game hangs both on the biome; an arc in dry country wears the savanna
 * or the badlands round it, and its rock is a mountain's all the same. Called from a feature, as the game's own ores are: a
 * vein may run into the chunk beside its own.
 */
public final class ArcOres {

    private ArcOres() {}

    /** The game's own numbers for them: tries a chunk, and the heights emerald is tried between, likeliest midway. */
    private static final int EMERALD_TRIES = 100, EMERALD_LOW = -16, EMERALD_HIGH = 480, INFESTED_TRIES = 14, INFESTED_HIGH = 63;

    public static void generate(WorldGenLevel level, ChunkGenerator generator, ChunkPos cp) {
        if (!Relief.active() || com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.active()) return;
        boolean any = false;
        for (int i = 0; i < 4 && !any; i++) any = Scree.arc(cp.getMinBlockX() + 2 + 11 * (i & 1), cp.getMinBlockZ() + 2 + 11 * (i >> 1));
        if (!any) return;
        RandomSource random = RandomSource.create(level.getSeed() ^ cp.toLong() * 0x9E3779B97F4A7C15L ^ 0xA2C0L);
        int half = (EMERALD_HIGH - EMERALD_LOW) / 2;
        lay(level, generator, cp, random, OreFeatures.ORE_EMERALD, EMERALD_TRIES,
                () -> EMERALD_LOW + random.nextInt(half + 1) + random.nextInt(half + 1));
        lay(level, generator, cp, random, OreFeatures.ORE_INFESTED, INFESTED_TRIES,
                () -> level.getMinBuildHeight() + random.nextInt(INFESTED_HIGH + 1 - level.getMinBuildHeight()));
    }

    private static void lay(WorldGenLevel level, ChunkGenerator generator, ChunkPos cp, RandomSource random,
                            ResourceKey<ConfiguredFeature<?, ?>> what, int tries, java.util.function.IntSupplier height) {
        ConfiguredFeature<?, ?> ore = level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).get(what);
        if (ore == null) return;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i < tries; i++) {
            at.set(cp.getMinBlockX() + random.nextInt(16), height.getAsInt(), cp.getMinBlockZ() + random.nextInt(16));
            // Over the ground there is no rock, and under a mountain's own biome the game lays them itself.
            // Nor does it lay any in a cave's biome under one, the deep dark's above all.
            if (at.getY() > ReliefChunkGenerator.top(at.getX(), at.getZ()) || !Scree.arc(at.getX(), at.getZ())) continue;
            net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> biome = level.getBiome(at);
            if (biome.is(BiomeTags.IS_MOUNTAIN) || biome.is(net.minecraftforge.common.Tags.Biomes.IS_UNDERGROUND)) continue;
            // Dice of its own for each vein, so none hangs on what the one before it met.
            ore.place(level, generator, RandomSource.create(SeedHash.mix(at.asLong() ^ level.getSeed())), at.immutable());
        }
    }
}
