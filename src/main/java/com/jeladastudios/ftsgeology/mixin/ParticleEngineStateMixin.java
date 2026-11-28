package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.client.particle.VolcanicParticles;
import net.minecraft.client.particle.ParticleEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Puts the game's fog and depth writing back between particle render types, as Forge 1.20.1's
 * {@code ParticleRenderType.end()} did.
 *
 * <p>Our far particles ({@code VolcanicParticles.OVER_FOG}) push the fog back in their {@code begin()}, and the geyser
 * steam ({@code GeothermalParticles.STEAM}) turns depth writing off in its own. On 1.20.1 each type's {@code end()} put
 * that back the moment its particles were drawn. 1.21's render types have no {@code end()}, so without this every type
 * the engine drew after ours (vanilla's and other mods') started from our far fog and our depth mask until the
 * {@code AFTER_PARTICLES} stage restored them.</p>
 *
 * <p>So the state goes back just before the engine begins each render type, and once more when it is done: the type
 * that pushed it has been drawn by then, every next type starts from the game's own fog and depth mask, and ours set
 * their state again in their own {@code begin()}. Before each {@code begin()} rather than after each draw, because the
 * draw is skipped when nothing of a type is in view, and a restore tied to it would be skipped with it.</p>
 *
 * <p>{@code require = 0}: a mod that rewrites the particle engine may leave nothing to hook into. Then the
 * {@code AFTER_PARTICLES} restore in {@code ClientEruptions} still runs, and {@link VolcanicParticles#restoreFog} logs
 * once that the hook is missing.</p>
 */
@Mixin(ParticleEngine.class)
public abstract class ParticleEngineStateMixin {

    @Inject(method = "render(Lnet/minecraft/client/renderer/LightTexture;Lnet/minecraft/client/Camera;FLnet/minecraft/client/renderer/culling/Frustum;Ljava/util/function/Predicate;)V",
            at = {
                    @At(value = "INVOKE", target = "Lnet/minecraft/client/particle/ParticleRenderType;begin(Lcom/mojang/blaze3d/vertex/Tesselator;Lnet/minecraft/client/renderer/texture/TextureManager;)Lcom/mojang/blaze3d/vertex/BufferBuilder;"),
                    @At("RETURN")
            },
            require = 0)
    private void fts_geology$restoreParticleState(CallbackInfo ci) {
        VolcanicParticles.restoreInEngine();
    }
}
