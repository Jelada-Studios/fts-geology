// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.client.RedSunsets;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The glow of a sunrise or sunset, redder through a volcanic winter (see {@link RedSunsets}): changed where the game
 * works it out, so everything that asks for it -- the sky's disc of it, the far fog towards the sun -- has the same one.
 * No glow stays none.
 */
@Mixin(DimensionSpecialEffects.class)
public abstract class DimensionSpecialEffectsRedSunsetMixin {

    @Inject(method = "getSunriseColor", at = @At("RETURN"), cancellable = true)
    private void fts_geology$redSunset(float timeOfDay, float partial, CallbackInfoReturnable<float[]> cir) {
        float[] game = cir.getReturnValue();
        float[] red = RedSunsets.glow(game, timeOfDay);
        if (red != game) cir.setReturnValue(red);
    }
}
