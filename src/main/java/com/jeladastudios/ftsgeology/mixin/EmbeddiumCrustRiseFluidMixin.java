// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.client.lava.LavaRise;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The side of open lava beside a crust drawn rising, drawn under Embeddium too (round 406), as
 * {@link CrustRiseFluidMixin} has it for vanilla. Without Embeddium this applies to nothing.
 */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.render.chunk.compile.pipeline.FluidRenderer", remap = false)
public abstract class EmbeddiumCrustRiseFluidMixin {

    @Inject(method = "isSideExposed", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void fts_geology$crustRiseFluid(BlockAndTintGetter world, int x, int y, int z, Direction side, float height,
                                            CallbackInfoReturnable<Boolean> cir) {
        if (LavaRise.idle()) return;
        if (LavaRise.crustLow(new BlockPos(x + side.getStepX(), y + side.getStepY(), z + side.getStepZ()))) cir.setReturnValue(true);
    }
}
