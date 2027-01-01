// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.volcano.preview.WinterGate;
import com.jeladastudios.ftsgeology.worldgen.SeasonLine;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A mountain belt's temperature at a block by the day's snow line ({@link SeasonLine}), where Serene Seasons keeps the
 * seasons in the mod's own world: cold over the line, warm under it, so that vanilla's rain, snow and ice, Serene
 * Seasons' melting and a client's drawing of the weather all follow the one line. Ahead of vanilla's cache of the
 * answer, which would keep a season's answer past it.
 *
 * <p>And a volcanic winter's cold taken off any biome's answer ({@link WinterGate}): after vanilla's own, at both the
 * places it returns from, so its cache never holds the cold; 0 with no winter and on every thread but the server's
 * and the client's own.</p>
 */
@Mixin(Biome.class)
public abstract class BiomeTemperatureMixin {

    @Inject(method = "getTemperature", at = @At("HEAD"), cancellable = true)
    private void fts_geology$seasonLine(BlockPos pos, CallbackInfoReturnable<Float> cir) {
        float t = SeasonLine.temperature((Biome) (Object) this, pos);
        if (!Float.isNaN(t)) cir.setReturnValue(t - WinterGate.offset((Biome) (Object) this, pos));
    }

    @Inject(method = "getTemperature", at = @At("RETURN"), cancellable = true)
    private void fts_geology$volcanicWinter(BlockPos pos, CallbackInfoReturnable<Float> cir) {
        float off = WinterGate.offset((Biome) (Object) this, pos);
        if (off != 0f) cir.setReturnValue(cir.getReturnValueF() - off);
    }
}
