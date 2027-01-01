// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.client.lava.LavaRise;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A crust of molten lava drawn rising (round 400, {@link LavaRise#crustScale}): while it rises, the chunk builder's
 * call that draws its model is made again with the pose squeezed upward from the block's foot, so that its top stands
 * at the rise's height and its sides come down with it. Every other block, and a crust that does not rise, is drawn as
 * before; the check costs a map's emptiness when nothing rises.
 */
@Mixin(BlockRenderDispatcher.class)
public abstract class CrustRiseRenderMixin {

    /** The squeezed call is under way on this thread: it draws as the game does. */
    @Unique
    private static final ThreadLocal<Boolean> fts_geology$inner = ThreadLocal.withInitial(() -> Boolean.FALSE);

    @Inject(method = "renderBatched(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZLnet/minecraft/util/RandomSource;Lnet/minecraftforge/client/model/data/ModelData;Lnet/minecraft/client/renderer/RenderType;)V",
            at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void fts_geology$crustRise(BlockState state, BlockPos pos, BlockAndTintGetter level, PoseStack pose,
                                       VertexConsumer consumer, boolean checkSides, RandomSource random, ModelData data,
                                       RenderType type, CallbackInfo ci) {
        if (LavaRise.idle()) return;
        float s = LavaRise.crustScale(pos, state);
        if (s >= 1.0F || fts_geology$inner.get()) return;
        ci.cancel();
        pose.pushPose();
        pose.scale(1.0F, s, 1.0F);
        fts_geology$inner.set(Boolean.TRUE);
        try {
            ((BlockRenderDispatcher) (Object) this).renderBatched(state, pos, level, pose, consumer, checkSides, random, data, type);
        } finally {
            fts_geology$inner.set(Boolean.FALSE);
            pose.popPose();
        }
    }
}
