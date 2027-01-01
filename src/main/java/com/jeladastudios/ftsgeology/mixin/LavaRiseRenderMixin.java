// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.client.lava.LavaRise;
import net.minecraft.client.renderer.block.LiquidBlockRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A molten lava block drawn by vanilla's fluid renderer at the height of its rise (round 399, {@link LavaRise}): its own
 * surface and the corners its neighbours share with it. A block with molten lava over it stands whole, as before.
 */
@Mixin(LiquidBlockRenderer.class)
public abstract class LavaRiseRenderMixin {

    @Inject(method = "getHeight(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/world/level/material/Fluid;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;)F",
            at = @At("HEAD"), cancellable = true, require = 1)
    private void fts_geology$lavaRise(BlockAndTintGetter level, Fluid fluid, BlockPos pos, BlockState block, FluidState state,
                                      CallbackInfoReturnable<Float> cir) {
        if (!LavaRise.molten(state) || !fluid.isSame(state.getType())) return;
        if (fluid.isSame(level.getFluidState(pos.above()).getType())) return;
        cir.setReturnValue(LavaRise.height(pos, state.getOwnHeight()));
    }
}
