// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The terrain fog's distances as the game set them, before any of the mod's own fogs touched them this frame.
 *
 * <p>Several of the mod's fogs can close the view at once: a downpour (ClientWeather) and the ash overhead
 * (ClientAshSky). Each used to scale the fog it was handed, so together they multiplied (a quarter off for the ash, a
 * third for the rain, and the far view was gone at half the distance), and under a shader pack, which draws its sky and
 * far terrain in the fog's colour, the whole view went one flat colour. Each now asks for its own share of the game's
 * fog and the nearest of them wins ({@link #closeTo}).</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class FogBase {

    private FogBase() {}

    private static float far = -1f, near = -1f;

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void onFog(ViewportEvent.RenderFog event) {
        far = event.getFarPlaneDistance();
        near = event.getNearPlaneDistance();
    }

    /**
     * Brings the fog in to this share of the game's own distances, unless something has already brought it nearer.
     * Cancels the event, as Forge needs for the new distances to be used.
     */
    public static void closeTo(ViewportEvent.RenderFog event, float share) {
        float baseFar = far > 0 ? far : event.getFarPlaneDistance();
        float baseNear = near >= 0 ? near : event.getNearPlaneDistance();
        event.setFarPlaneDistance(Math.min(event.getFarPlaneDistance(), baseFar * share));
        event.setNearPlaneDistance(Math.min(event.getNearPlaneDistance(), baseNear * share));
        event.setCanceled(true);
    }
}
