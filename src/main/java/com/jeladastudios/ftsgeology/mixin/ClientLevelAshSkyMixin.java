// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.client.ClientAshSky;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The sky the client's level tells under a caldera's ash (see {@link ClientAshSky}): its colour and the clouds' drawn
 * to a brown-grey, the stars faded out, and the sky's light in the light map dimmed. Each takes vanilla's answer,
 * whatever made it (the rain, the time of day, another mod), and changes it only while ash is overhead. A shader pack
 * that reads the game's sky colour or light map follows it too. And under the weather's shut deck, without a shader pack,
 * the sky's colour drawn towards the deck's grey (see {@code ClientWeather.overcastSky}) before the ash's. A volcanic winter's
 * purple dusk comes first of all (see {@code RedSunsets}).
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelAshSkyMixin {

    @Inject(method = "getSkyColor", at = @At("RETURN"), cancellable = true)
    private void fts_geology$ashSky(Vec3 pos, float partial, CallbackInfoReturnable<Vec3> cir) {
        // The weather's deck first (ClientWeather.overcastSky: towards its grey, under a shut deck only), the ash after,
        // so the ash's colour wins where both are overhead.
        Vec3 sky = com.jeladastudios.ftsgeology.client.ClientWeather.overcastSky((ClientLevel) (Object) this,
                com.jeladastudios.ftsgeology.client.RedSunsets.sky((ClientLevel) (Object) this, cir.getReturnValue(), partial), partial);
        cir.setReturnValue(ClientAshSky.sky(sky, partial));
    }

    @Inject(method = "getCloudColor", at = @At("RETURN"), cancellable = true)
    private void fts_geology$ashClouds(float partial, CallbackInfoReturnable<Vec3> cir) {
        cir.setReturnValue(ClientAshSky.cloud(
                com.jeladastudios.ftsgeology.client.RedSunsets.cloud((ClientLevel) (Object) this, cir.getReturnValue(), partial), partial));
    }

    @Inject(method = "getStarBrightness", at = @At("RETURN"), cancellable = true)
    private void fts_geology$ashStars(float partial, CallbackInfoReturnable<Float> cir) {
        cir.setReturnValue(ClientAshSky.stars(cir.getReturnValueF(), partial));
    }

    @Inject(method = "getSkyDarken", at = @At("RETURN"), cancellable = true)
    private void fts_geology$ashDaylight(float partial, CallbackInfoReturnable<Float> cir) {
        cir.setReturnValue(ClientAshSky.skyDarken(cir.getReturnValueF(), partial));
    }
}
