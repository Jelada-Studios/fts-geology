// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.placement.VegetationPlacements;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.configurations.RandomPatchConfiguration;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import java.util.List;
import java.util.Optional;

/**
 * The grass slab (ModBlocks.GRASS_SLAB): a half step of ground that takes bone meal as the grass block does. Bone meal
 * on it, lower, upper or double, grows short grass and the biome's flowers round about, on the grass slabs and the
 * grass blocks near it, the same walk as the grass block's own (GrassBlock.performBonemeal): a hundred and twenty-eight
 * tries, each a short random walk from the block above, that goes on only over grass ground and stops at a full block.
 * A plant that comes up on a lower slab stands half a block down on it, one on an upper or a double slab at a full
 * block's height ({@link SlabPlants}); saplings never come of it, as before.
 *
 * <p>The grass block's own bone meal walks onto the slabs too (GrassBonemealSlabMixin), so a slope of blocks and steps
 * greens alike whichever of them is fed.</p>
 */
public class GrassSlabBlock extends SlabBlock implements BonemealableBlock {

    public GrassSlabBlock(Properties properties) {
        super(properties);
    }

    /** The ground the bone meal walk goes on over (SlabPlants.grassGround), for a block state. */
    public static boolean grassGround(BlockState s) {
        return SlabPlants.grassGround(s.is(Blocks.GRASS_BLOCK), SlabPlants.grassSlab(s));
    }

    @Override
    public boolean isValidBonemealTarget(LevelReader level, BlockPos pos, BlockState state, boolean isClient) {
        return level.getBlockState(pos.above()).isAir();
    }

    @Override
    public boolean isBonemealSuccess(Level level, RandomSource random, BlockPos pos, BlockState state) {
        return true;
    }

    /**
     * The grass block's bone meal walk, with the slab's ground rule: from the block above, each try takes one step
     * more for every sixteen tries, and a step lands only where grass ground lies under it and no full block stands
     * in it. Short grass met on the way grows tall one time in ten; in the air the biome's first flower patch comes up
     * one time in eight, otherwise a tuft of short grass. The patches test their own ground, so a plant comes up only
     * where it may stand.
     */
    @Override
    public void performBonemeal(ServerLevel level, RandomSource random, BlockPos pos, BlockState state) {
        BlockPos start = pos.above();
        BlockState grass = Blocks.GRASS.defaultBlockState();
        Optional<Holder.Reference<PlacedFeature>> tuft = level.registryAccess()
                .registryOrThrow(Registries.PLACED_FEATURE).getHolder(VegetationPlacements.GRASS_BONEMEAL);

        tries:
        for (int i = 0; i < 128; ++i) {
            BlockPos at = start;
            for (int j = 0; j < i / 16; ++j) {
                at = at.offset(random.nextInt(3) - 1, (random.nextInt(3) - 1) * random.nextInt(3) / 2,
                        random.nextInt(3) - 1);
                if (!grassGround(level.getBlockState(at.below()))
                        || level.getBlockState(at).isCollisionShapeFullBlock(level, at)) {
                    continue tries;
                }
            }
            BlockState here = level.getBlockState(at);
            if (here.is(grass.getBlock()) && random.nextInt(10) == 0) {
                ((BonemealableBlock) grass.getBlock()).performBonemeal(level, random, at, here);
            }
            if (!here.isAir()) continue;
            Holder<PlacedFeature> patch;
            if (random.nextInt(8) == 0) {
                List<ConfiguredFeature<?, ?>> flowers = level.getBiome(at).value().getGenerationSettings()
                        .getFlowerFeatures();
                if (flowers.isEmpty()) continue;
                patch = ((RandomPatchConfiguration) flowers.get(0).config()).feature();
            } else {
                if (tuft.isEmpty()) continue;
                patch = tuft.get();
            }
            patch.value().place(level, level.getChunkSource().getGenerator(), random, at);
        }
    }
}
