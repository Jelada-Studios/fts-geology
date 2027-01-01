// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.client.lava.LavaRise;
import net.minecraft.client.renderer.block.LiquidBlockRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The side of open lava (or water) beside a crust that is drawn rising, under its own height (round 406): drawn, as
 * {@link CrustRiseFaceMixin} has it for blocks. The fluid renderer asks the crust's full shape whether it hides the
 * side, so a slit showed through between open lava and the crust coming up beside it.
 */
@Mixin(LiquidBlockRenderer.class)
public abstract class CrustRiseFluidMixin {

    @Inject(method = "isFaceOccludedByNeighbor", at = @At("HEAD"), cancellable = true, require = 0)
    private static void fts_geology$crustRiseFluid(BlockGetter level, BlockPos pos, Direction side, float height,
                                                   BlockState next, CallbackInfoReturnable<Boolean> cir) {
        if (LavaRise.idle()) return;
        if (LavaRise.crustLow(pos.relative(side))) cir.setReturnValue(false);
    }
}
