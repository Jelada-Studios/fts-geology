// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.client.ClientRiverMud;
import com.jeladastudios.ftsgeology.fluid.RiverWaterFluid;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A river's water drawn as muddy as the rivers are after heavy rain (see {@link ClientRiverMud}): the water colour the
 * game asks of a place, where the water there is a river's. The colour itself is the biome's, as for any water: the
 * mod's land biomes all take vanilla's blue, so a channel (the river biome), the lake it runs into (the land's biome)
 * and the sea at its mouth are one colour, in the far terrain as near. Tinting the channel with the land's colour round
 * it, as was done before, still changed along a river and met the sea in a seam.
 */
@Mixin(BiomeColors.class)
public abstract class RiverMudMixin {

    @Inject(method = "getAverageWaterColor", at = @At("RETURN"), cancellable = true)
    private static void fts_geology$muddy(BlockAndTintGetter level, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        if (level == null || pos == null || ClientRiverMud.muddiness() <= 0f) return;
        if (!(level.getFluidState(pos).getType() instanceof RiverWaterFluid)) return;
        cir.setReturnValue(ClientRiverMud.tint(cir.getReturnValueI()));
    }
}
