// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.worldgen.SteepSnow;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * No snow on a cliff ({@link SteepSnow}): vanilla asks this before every layer of snow it lays, the one it freezes
 * onto a new chunk and the one each snowfall brings, and so do mods that lay snow the vanilla way.
 *
 * <p>The priority was meant to give the cliff the last word over a seasons mod's answer. At the head of a method it
 * works the other way: the injections of a lower priority come first, and the first answer given ends the question,
 * so where Serene Seasons answers every time (it does), its answer stands on a cliff too. The layers it lays there at
 * generation are swept off afterwards ({@code SnowCover}). The priority is kept as it is, since a new order would
 * change what a chunk generates with a seasons mod installed. The hot radiators' rule, which must come before the
 * season's, is its own mixin with a lower priority ({@link BiomeHeatMixin}).</p>
 */
@Mixin(value = Biome.class, priority = 1500)
public abstract class BiomeSnowMixin {

    @Inject(method = "shouldSnow", at = @At("HEAD"), cancellable = true)
    private void fts_geology$noSnowOnCliffs(LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (SteepSnow.bare(level, pos)) cir.setReturnValue(false);
    }
}
