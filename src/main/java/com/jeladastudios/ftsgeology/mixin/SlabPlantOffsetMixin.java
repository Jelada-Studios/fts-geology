// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.block.SlabPlants;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A plant standing on the lower half of the grass slab, or a dead bush on that of a sand slab, is drawn half a block down, its outline with it (see
 * {@link SlabPlants}). The block is tested first, so every other block pays one type check; only a plant reads the
 * block under it. Such a plant is also said to have an offset, as Embeddium asks that before it asks the offset; only one with no
 * collision box, since the game refuses a block with a collision box and an offset both.
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class SlabPlantOffsetMixin {

    @Shadow
    protected abstract BlockState asState();

    @Inject(method = "getOffset", at = @At("RETURN"), cancellable = true)
    private void fts_geology$downOnSlab(BlockGetter level, BlockPos pos, CallbackInfoReturnable<Vec3> cir) {
        BlockState state = asState();
        if (!SlabPlants.rides(state.getBlock())) return;
        Vec3 offset = cir.getReturnValue();
        Vec3 lowered = SlabPlants.lowered(state, level, pos, offset);
        if (lowered != offset) cir.setReturnValue(lowered);
    }

    @Inject(method = "getShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;",
            at = @At("RETURN"), cancellable = true)
    private void fts_geology$outlineOnSlab(BlockGetter level, BlockPos pos, CollisionContext context, CallbackInfoReturnable<VoxelShape> cir) {
        BlockState state = asState();
        if (!SlabPlants.rides(state.getBlock())) return;
        VoxelShape shape = cir.getReturnValue();
        VoxelShape lowered = SlabPlants.outline(state, level, pos, shape);
        if (lowered != shape) cir.setReturnValue(lowered);
    }

    @Inject(method = "hasOffsetFunction", at = @At("RETURN"), cancellable = true)
    private void fts_geology$plantsHaveOne(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) return;
        net.minecraft.world.level.block.Block block = asState().getBlock();
        if (SlabPlants.rides(block) && !((BlockCollisionAccessor) block).fts_geology$hasCollision()) cir.setReturnValue(true);
    }
}
