// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.worldgen.BareSummits;
import com.jeladastudios.ftsgeology.worldgen.plants.WildPlants;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.BiomeFilter;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The biome check every placed feature ends with also keeps trees, flowers and grass off the named mountains' snow
 * ({@link BareSummits}), and the sea's plants off a floor too deep for light ({@link WildPlants#tooDark}). Only a placement the biome let through is asked, and it is dropped, not moved: the other
 * features' randomness is untouched.
 */
@Mixin(BiomeFilter.class)
public abstract class BiomeFilterMixin {

    @Inject(method = "shouldPlace", at = @At("RETURN"), cancellable = true)
    private void fts_geology$bareSummits(PlacementContext context, RandomSource random, BlockPos pos,
                                         CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && (BareSummits.keptOff(context, pos) || WildPlants.tooDark(context, pos))) cir.setReturnValue(false);
    }
}
