package com.jeladastudios.ftsgeology.compat.pmweather;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/**
 * One line in the chat, the first time the player joins a world in a game, saying that this mod's weather has stepped
 * aside for PMWeather ({@link PmWeatherCompat}). The log says so too, but a player does not read the log, and without
 * the line our storms and clouds would seem simply gone.
 *
 * <p>Said only where the stepping aside is really on: PMWeather installed and this client's setting left on, and the
 * server's setting as well where the client can read it (a singleplayer world, or a server that sent its settings);
 * where it cannot be read, the client's own is taken as the answer. Once a game: a second world, or the same one
 * joined again, says nothing more. Client only, so it is never loaded on a dedicated server.</p>
 */
@EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class PmWeatherNotice {

    private PmWeatherNotice() {}

    /** Whether the line has been said in this game. */
    private static boolean said;

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        if (said || event.getPlayer() == null || !PmWeatherCompat.clientYields() || !serverSettingOn()) return;
        said = true;
        event.getPlayer().displayClientMessage(Component.translatable("message.fts_geology.pmweather.found"), false);
    }

    /** The server's setting where this client has it; taken as on where it has not been loaded or sent here. */
    private static boolean serverSettingOn() {
        try {
            return GeyserConfig.PMWEATHER_YIELD.get();
        } catch (RuntimeException e) {
            return true;
        }
    }
}
