// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.client.lava.LavaRise;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;

/**
 * A molten lava block drawn by Embeddium's fluid renderer at the height of its rise (round 399, {@link LavaRise}), as
 * {@link LavaRiseRenderMixin} has it for vanilla's. Without Embeddium this applies to nothing.
 */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.render.chunk.compile.pipeline.FluidRenderer", remap = false)
public abstract class EmbeddiumLavaRiseMixin {

    @Inject(method = "fluidHeight", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void fts_geology$lavaRise(net.minecraft.world.level.BlockAndTintGetter world, net.minecraft.world.level.material.Fluid fluid,
                                      BlockPos pos, net.minecraft.core.Direction direction,
                                      org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Float> cir) {
        FluidState state = world.getFluidState(pos);
        if (!LavaRise.molten(state) || !fluid.isSame(state.getType())) return;
        if (fluid.isSame(world.getFluidState(pos.above()).getType())) return;
        cir.setReturnValue(LavaRise.height(pos, state.getOwnHeight()));
    }
}
