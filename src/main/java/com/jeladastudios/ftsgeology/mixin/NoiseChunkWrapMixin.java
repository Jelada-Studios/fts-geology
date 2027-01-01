// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.worldgen.terrain.WrapMemo;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashMap;

/**
 * A noise chunk wraps each branch its router names once, however often the router uses it; see {@link WrapMemo}.
 * The setting up starts where the chunk makes its map of wrapped functions, first thing, and ends as it returns.
 * The map is only looked at as it is made (MixinExtras), not made here, so another mod touching the same map still
 * gets it. Optional: where either spot is gone, this is left out and chunks cost what they did.
 */
@Mixin(NoiseChunk.class)
public abstract class NoiseChunkWrapMixin {

    @ModifyExpressionValue(method = "<init>", at = @At(value = "NEW", target = "()Ljava/util/HashMap;"), require = 0)
    private HashMap<?, ?> fts_geology$beginWrap(HashMap<?, ?> map) {
        WrapMemo.begin();
        return map;
    }

    @Inject(method = "<init>", at = @At("RETURN"), require = 0)
    private void fts_geology$endWrap(CallbackInfo ci) {
        WrapMemo.end();
    }
}
