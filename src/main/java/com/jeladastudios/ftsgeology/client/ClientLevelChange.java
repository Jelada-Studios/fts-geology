// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.fluid.RiverLife;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * What the client was told about one level goes with it. Through a portal, or into another world, the game puts a new
 * level in the old one's place without a word for each of its chunks: what is kept by a chunk's or a column's place alone
 * -- the dry grass, the wet ground, the hot pools' water -- was then drawn at the same place in the next dimension, and
 * the storm left behind went on there for half a minute.
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class ClientLevelChange {

    private ClientLevelChange() {}

    /** Sent before the next level is set, and at leaving a world. */
    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel() == null || !event.getLevel().isClientSide()) return;
        ClientSoilTint.clear();
        ClientSoilWet.clear();
        ClientPoolTint.clear();
        ClientWeather.forgetWeather();
        RiverLife.forget();
        RiverFoamMesh.forget();
    }

    /** The game drops every particle as its resources are loaded again (F3+T), without telling them. */
    @Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Reload {

        private Reload() {}

        @SubscribeEvent
        public static void onReloadListeners(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener((ResourceManagerReloadListener) rm -> RiverLife.forget());
        }
    }
}
