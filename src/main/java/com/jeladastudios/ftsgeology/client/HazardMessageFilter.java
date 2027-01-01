// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.ClientConfig;
import com.jeladastudios.ftsgeology.util.HazardMessages;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Hides the earthquake and volcano lines ({@link HazardMessages}) from the chat and from over the hotbar when the
 * player has turned hazardMessages off. The server sends them as ever; they are dropped here, as they arrive, so the
 * setting is the player's own on any server. The sounds, the shaking and the instruments' screens are left alone.
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class HazardMessageFilter {

    private HazardMessageFilter() {}

    @SubscribeEvent
    public static void onSystemLine(ClientChatReceivedEvent.System event) {
        if (ClientConfig.HAZARD_MESSAGES.get()) return;
        if (HazardMessages.anyHazard(event.getMessage(), HazardMessageFilter::key, Component::getSiblings, HazardMessages.DEPTH)) {
            event.setCanceled(true);
        }
    }

    /** A part's translation key, or null for one that is not translated. */
    private static String key(Component c) {
        return c.getContents() instanceof TranslatableContents t ? t.getKey() : null;
    }
}
