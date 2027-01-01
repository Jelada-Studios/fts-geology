// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.block.SlabPlants;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Flowers, grass and ferns take root on the grass slab, whichever half it fills (see {@link SlabPlants}): the plant's
 * own test of its ground says yes there, for those plants alone, and the slab stays out of the dirt tag. Forge's
 * canSustainPlant asks this same test, so placing by hand, the generator's plants and a block update all agree.
 */
@Mixin(BushBlock.class)
public abstract class SlabPlantGroundMixin {

    @Inject(method = "mayPlaceOn", at = @At("HEAD"), cancellable = true)
    private void fts_geology$onGrassSlab(BlockState ground, BlockGetter level, BlockPos pos,
                                         CallbackInfoReturnable<Boolean> cir) {
        if (SlabPlants.takes(ground, (BushBlock) (Object) this)) cir.setReturnValue(true);
    }
}
