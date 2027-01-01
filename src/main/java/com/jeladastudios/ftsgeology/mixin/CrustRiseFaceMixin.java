// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.client.lava.LavaRise;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The face of a block beside a crust that is drawn rising, under its own height (round 400,
 * {@link LavaRise#crustLow}): drawn, though the crust's full shape would hide it, so that no slit shows through into
 * the block beside. Since round 406 for any block, not the molten ones alone: the ground a crust rose against let the
 * sky show through it. Asked only while something rises.
 */
@Mixin(Block.class)
public abstract class CrustRiseFaceMixin {

    @Inject(method = "shouldRenderFace", at = @At("HEAD"), cancellable = true, require = 1)
    private static void fts_geology$crustRiseFace(BlockState state, BlockGetter level, BlockPos pos, Direction face,
                                                  BlockPos next, CallbackInfoReturnable<Boolean> cir) {
        if (LavaRise.idle()) return;
        if (LavaRise.crustLow(next)) cir.setReturnValue(true);
    }
}
