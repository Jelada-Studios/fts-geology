// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.WaterlilyBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A lily pad lies on the rivers' and lakes' own water as it does on the game's: the game asks for its own water by name, so
 * a lily laid on a lake of ours broke, and one the generator put there needed a block of plain water under it, which showed
 * as a square of another water. On a full block of it only, not where it runs or falls, and with nothing but air's fluid
 * over it. Only in the world itself, not while a chunk is being made: the game's own lilies of the swamps would have come
 * onto rivers they never stood on, in worlds made before.
 */
@Mixin(WaterlilyBlock.class)
public abstract class LilyOnRiverWaterMixin {

    @Inject(method = "mayPlaceOn", at = @At("RETURN"), cancellable = true)
    private void fts_geology$onRiverWater(BlockState state, BlockGetter level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() && level instanceof Level && state.is(ModBlocks.RIVER_WATER.get())
                && state.getFluidState().isSource() && level.getFluidState(pos.above()).isEmpty()) cir.setReturnValue(true);
    }
}
