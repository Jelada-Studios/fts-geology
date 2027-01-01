// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.client.lava.LavaRise;
import me.jellysquid.mods.sodium.client.model.quad.BakedQuadView;
import me.jellysquid.mods.sodium.client.render.chunk.compile.ChunkBuildBuffers;
import me.jellysquid.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A crust of molten lava drawn rising by Embeddium's block renderer (round 400), as {@link CrustRiseRenderMixin} has
 * it for vanilla's: Embeddium writes each vertex from the quad's own height, which is here squeezed by the crust's
 * share ({@link LavaRise#crustScale}). One renderer per build thread, so the share is the renderer's own field. Without
 * Embeddium this applies to nothing.
 */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer", remap = false)
public abstract class EmbeddiumCrustRiseMixin {

    @Unique
    private float fts_geology$squeeze = 1.0F;

    @Inject(method = "renderModel", at = @At("HEAD"), require = 0, remap = false)
    private void fts_geology$crustRise(BlockRenderContext ctx, ChunkBuildBuffers buffers, CallbackInfo ci) {
        fts_geology$squeeze = LavaRise.idle() ? 1.0F : LavaRise.crustScale(ctx.pos(), ctx.state());
    }

    @Redirect(method = "writeGeometry", at = @At(value = "INVOKE",
            target = "Lme/jellysquid/mods/sodium/client/model/quad/BakedQuadView;getY(I)F"), require = 0, remap = false)
    private float fts_geology$crustY(BakedQuadView quad, int i) {
        float y = quad.getY(i);
        return fts_geology$squeeze >= 1.0F ? y : y * fts_geology$squeeze;
    }
}
