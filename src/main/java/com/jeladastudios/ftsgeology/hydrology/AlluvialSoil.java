// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Event;

/**
 * Crops grow faster on a floodplain.
 *
 * <p>On Earth a river in flood spreads its silt over the plain beside it: the Nile's valley, the plain between the Tigris
 * and the Euphrates, the Ganges delta were farmed first because of it. Here the bonus is the biome's and no flood's. On
 * the mod's alluvial plain a crop, a melon or pumpkin stem, or another mod's plant of the
 * {@code fts_geology:volcanic_fertile} tag, rooted in soil (VolcanicSoil.rooted), is
 * {@code alluvialCropGrowth} times as likely to grow on each of its random ticks, so it ripens, and a stem fruits, that
 * many times as fast. Bone meal is not the soil's doing and is left as it is.</p>
 */
public final class AlluvialSoil {

    private AlluvialSoil() {}

    private static final ResourceKey<Biome> ALLUVIAL_PLAIN =
            ResourceKey.create(Registries.BIOME, new ResourceLocation(GeysersMod.MODID, "alluvial_plain"));

    /**
     * Times as fast a crop on tilled soil grows here for the plain: {@code alluvialCropGrowth} on the alluvial plain, 1
     * elsewhere. The growth itself is let through by the one listener for rich soils, VolcanicSoil.grow, so that a
     * field on both soils takes the richer one and fresh ash smothers a field on either.
     */
    static double rate(ServerLevel level, BlockPos pos) {
        double m = GeyserConfig.ALLUVIAL_CROP_GROWTH.get();
        return m > 1.0 && level.getBiome(pos).is(ALLUVIAL_PLAIN) ? m : 1.0;
    }

    /** The game's own chance that a crop's random tick grows it here: one in (25 / speed) + 1. */
    static double roll(Block block, BlockGetter level, BlockPos pos) {
        return 1.0 / ((int) (25.0F / Speed.of(block, level, pos)) + 1);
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

        static float of(Block block, BlockGetter level, BlockPos pos) {
            return getGrowthSpeed(block, level, pos);
        }
    }
}
