// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.block.SlabPlants;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.GrassBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The grass block's bone meal walks onto the grass slab too, whichever half it fills, as the slab's own walks onto
 * grass blocks (see GrassSlabBlock): the first block test in GrassBlock.performBonemeal, "is the ground under this step
 * grass", says yes over a grass slab as well. Only that first test: the second asks whether the step itself holds short
 * grass, and a slab must not pass for that. The rest of the walk is vanilla's.
 */
@Mixin(GrassBlock.class)
public abstract class GrassBonemealSlabMixin {

    @WrapOperation(method = "performBonemeal", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/level/block/state/BlockState;is(Lnet/minecraft/world/level/block/Block;)Z"),
            require = 0)
    private boolean fts_geology$overGrassSlab(BlockState ground, Block block, Operation<Boolean> original) {
        return original.call(ground, block) || SlabPlants.grassSlab(ground);
    }
}
