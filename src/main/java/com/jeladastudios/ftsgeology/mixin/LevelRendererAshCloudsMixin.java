// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.client.ClientAshSky;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The game's own clouds left out where a caldera's ash fills the sky (see {@link ClientAshSky#hidesClouds}): drawn
 * after the eruption's cloud, they covered its column and umbrella, and darkened with the ash they stood as black
 * blocks over it. Without a shader pack only; a pack draws its clouds its own way.
 */
@Mixin(value = LevelRenderer.class, priority = 900)
public abstract class LevelRendererAshCloudsMixin {

    @Inject(method = "renderClouds", at = @At("HEAD"), cancellable = true)
    private void fts_geology$ashClouds(PoseStack pose, Matrix4f projection, float partial, double camX, double camY,
                                       double camZ, CallbackInfo ci) {
        if (ClientAshSky.hidesClouds(partial)) ci.cancel();
    }
}
