package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.config.ClientConfig;
import com.mojang.blaze3d.audio.Library;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * How many sounds may stream at once ({@link ClientConfig#SOUND_STREAMS}). Vanilla splits the sound card's sources into
 * a square root's worth of streams, at most eight, and the rest for plain sounds: with ambience, music and a weather
 * mod's loops in a pack all eight were held, and a loop started after that -- the rain's -- was never heard. The plain
 * sounds keep some two hundred and forty.
 *
 * <p>PMWeather raises the same cap to at least thirty-two for its own loops, by the same constant; the two cannot both
 * change it and the game keeps this one, so with PMWeather installed the cap is never set below its thirty-two.</p>
 */
@Mixin(Library.class)
public abstract class SoundStreamsMixin {

    /** The first eight in {@code init}: the cap on the streams (the second is the floor under the plain sounds). */
    @ModifyConstant(method = "init", constant = @Constant(intValue = 8, ordinal = 0), require = 0)
    private int fts_geology$moreStreams(int vanilla) {
        try {
            int streams = ClientConfig.SOUND_STREAMS.get();
            // PMWeather's own cap for its loops, kept where it is installed (the mod list is whole by now).
            boolean pmWeather = net.neoforged.fml.ModList.get() != null && net.neoforged.fml.ModList.get().isLoaded("pmweather");
            return pmWeather ? Math.max(streams, 32) : streams;
        } catch (IllegalStateException notLoadedYet) {
            return vanilla;
        }
    }
}
