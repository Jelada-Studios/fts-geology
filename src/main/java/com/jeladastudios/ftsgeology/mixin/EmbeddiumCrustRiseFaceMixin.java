// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.client.lava.LavaRise;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The face of a block beside a crust drawn rising under its own height, drawn under Embeddium too (round 400),
 * as {@link CrustRiseFaceMixin} has it for vanilla: Embeddium asks its own cache whether a side is drawn. Without
 * Embeddium this applies to nothing.
 */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.render.chunk.compile.pipeline.BlockOcclusionCache", remap = false)
public abstract class EmbeddiumCrustRiseFaceMixin {

    @Inject(method = "shouldDrawSide", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void fts_geology$crustRiseFace(BlockState self, BlockGetter view, BlockPos pos, Direction facing,
                                           CallbackInfoReturnable<Boolean> cir) {
        if (LavaRise.idle()) return;
        if (LavaRise.crustLow(pos.relative(facing))) cir.setReturnValue(true);
    }
}
