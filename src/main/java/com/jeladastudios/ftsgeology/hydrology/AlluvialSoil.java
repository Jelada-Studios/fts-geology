package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.StemBlock;

/**
 * Crops grow faster on a floodplain.
 *
 * <p>On Earth a river in flood spreads its silt over the plain beside it: the Nile's valley, the plain between the Tigris
 * and the Euphrates, the Ganges delta were farmed first because of it. Here the bonus is the biome's and no flood's. On
 * the mod's alluvial plain a crop or a melon or pumpkin stem on tilled soil is
 * {@code alluvialCropGrowth} times as likely to grow on each of its random ticks, so it ripens, and a stem fruits, that
 * many times as fast. Bone meal is not the soil's doing and is left as it is.</p>
 */
public final class AlluvialSoil {

    private AlluvialSoil() {}

    private static final ResourceKey<Biome> ALLUVIAL_PLAIN =
            ResourceKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath(GeysersMod.MODID, "alluvial_plain"));

    public static void grow(net.neoforged.neoforge.event.level.block.CropGrowEvent.Pre e) {
        if (e.getResult() != net.neoforged.neoforge.event.level.block.CropGrowEvent.Pre.Result.DEFAULT || !(e.getLevel() instanceof ServerLevel level)) return;
        double m = GeyserConfig.ALLUVIAL_CROP_GROWTH.get();
        if (m <= 1.0) return;
        Block block = e.getState().getBlock();
        if (!(block instanceof CropBlock) && !(block instanceof StemBlock)) return;
        BlockPos pos = e.getPos();
        if (!(level.getBlockState(pos.below()).getBlock() instanceof FarmBlock)) return;
        if (!level.getBiome(pos).is(ALLUVIAL_PLAIN)) return;
        // The tick grows the crop by the game's own roll, one in (25 / speed) + 1; letting it grow besides with the
        // chance q makes the two together m times that roll, whatever the field round it.
        double q = extraChance(m, roll(e.getState(), level, pos));
        if (level.getRandom().nextDouble() < q) e.setResult(net.neoforged.neoforge.event.level.block.CropGrowEvent.Pre.Result.GROW);
    }

    /** The game's own chance that a crop's random tick grows it here: one in (25 / speed) + 1. */
    static double roll(net.minecraft.world.level.block.state.BlockState state, BlockGetter level, BlockPos pos) {
        return 1.0 / ((int) (25.0F / Speed.of(state, level, pos)) + 1);
    }

    /** See {@link CropRate#extraChance}. */
    static double extraChance(double m, double p) {
        return CropRate.extraChance(m, p);
    }

    /** Reaches the game's own reckoning of how well a crop grows where it stands. Never made. */
    private static final class Speed extends CropBlock {
        private Speed(Properties properties) {
            super(properties);
        }

        static float of(net.minecraft.world.level.block.state.BlockState state, BlockGetter level, BlockPos pos) {
            return getGrowthSpeed(state, level, pos);
        }
    }
}
