// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.client.ClientPoolTint;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.world.level.ColorResolver;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A hot spring's water in its own colour (see {@link ClientPoolTint}): the game's water colour resolver is wrapped once,
 * as the class is set up. Vanilla's blending and Embeddium's both read the resolver from this field, so both draw it.
 */
@Mixin(BiomeColors.class)
public abstract class HotPoolWaterMixin {

    @Shadow
    @Final
    @Mutable
    public static ColorResolver WATER_COLOR_RESOLVER;

    @Inject(method = "<clinit>", at = @At("RETURN"))
    private static void fts_geology$hotPools(CallbackInfo ci) {
        WATER_COLOR_RESOLVER = ClientPoolTint.wrap(WATER_COLOR_RESOLVER);
    }
}
