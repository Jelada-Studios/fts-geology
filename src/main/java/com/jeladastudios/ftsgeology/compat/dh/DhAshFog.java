// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat.dh;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.interfaces.config.IDhApiConfig;
import com.seibel.distanthorizons.api.interfaces.config.IDhApiConfigValue;
import com.seibel.distanthorizons.api.interfaces.config.client.IDhApiFogConfig;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;

/**
 * Ash in the air where Distant Horizons draws the far terrain. Distant Horizons turns the game's own fog off by default,
 * which took the ash fog with it: the sky went grey and nothing closed in. While ash hangs round the viewer the game's
 * fog is turned back on through Distant Horizons' API, and its own fog over the far terrain is thickened with the ash,
 * so the mountains go grey too; when the air clears, the player's settings are handed back as they were. Nothing is
 * written to its config file. Client only.
 *
 * <p>A caldera's ash overhead ({@link #veil}: its umbrella cloud while the scene runs, and the veil it leaves for weeks
 * after) only hazes the far terrain, at half the thickness: its far fog is thickened by it, and the game's own fog is
 * left off.</p>
 *
 * <p>Its own clouds, drawn far out over its terrain as blocks, are turned off where the game's are left out under a
 * caldera's ash (ClientAshSky.hidesClouds): they stood as dark blocks all over the eruption's umbrella. And wherever
 * the weather's own clouds are drawn (round 382, client/CloudPass): its clouds know nothing of the weather, and while
 * they were on the weather's clouds were not drawn at all.</p>
 *
 * <p>Every value it sets carries the mod's name, which Distant Horizons shows on the locked option ("controlled by");
 * an older runtime without the named call gets the plain one. While one of Distant Horizons' own screens is open (its
 * config) the cloud option is let go ({@link DhScreenHold}), so the player sees and can change their own value, which
 * is the one the hold is decided on (DhDepth.playerFarClouds); the hold comes back with the next tick after it closes.
 * Let go from the screen event itself, since a paused game runs no client ticks.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class DhAshFog {

    private DhAshFog() {}

    private static Boolean present;
    /** Whether the fog is being held on, and the thickness last handed over. */
    private static boolean holding, vanilla;
    /** Whether its clouds are being held off. */
    private static boolean cloudsOff;
    private static float given = -1f;
    /** How thick a caldera's ash overhead is, umbrella or veil, 0 to 1, as last told (ClientAshSky). */
    private static volatile double veil;
    /** Which of Distant Horizons' own screens is open; its cloud option is let go meanwhile. */
    private static final DhScreenHold screens = new DhScreenHold();
    /** The name the values are set under, shown by Distant Horizons on the options it locks. */
    static final String NAME = "FT's Geology";

    /** A caldera's ash overhead, the umbrella's or the veil's, 0 to 1, taken with the next {@link #update}. */
    public static void veil(double thickness) {
        veil = thickness;
    }

    /** A screen opens: one of Distant Horizons' own lets go of its cloud option at once, before the screen is built. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onScreenOpening(ScreenEvent.Opening event) {
        Screen screen = event.getNewScreen();
        boolean dh = screen != null && DhScreenHold.dhName(screen.getClass().getName());
        if (!screens.opening(screen, dh) || !present()) return;
        try {
            Hooks.letCloudsGo();
        } catch (Throwable t) {
            present = false;
            GeysersMod.LOGGER.warn("Distant Horizons' cloud option could not be let go ({}); ash fog stays off under it", t.toString());
        }
    }

    /** A screen closes: the cloud hold comes back with the next tick once the last of its screens has gone. */
    @SubscribeEvent
    public static void onScreenClosing(ScreenEvent.Closing event) {
        screens.closing(event.getScreen());
    }

    private static boolean present() {
        if (present == null) present = ModList.get().isLoaded("distanthorizons");
        return present;
    }

    /** Called every client tick with how thick the ash is round the viewer, 0 to 1. */
    public static void update(double ash) {
        if (!present()) return;
        try {
            if (com.jeladastudios.ftsgeology.client.AshDebug.off(64)) Hooks.update(0, 0);
            else Hooks.update(ash, veil);
        } catch (Throwable t) {
            // An API that has moved on: the sky still greys, and the fog goes on being Distant Horizons' own.
            present = false;
            GeysersMod.LOGGER.warn("Distant Horizons' fog settings could not be reached ({}); ash fog stays off under it", t.toString());
        }
    }

    /** Separate so that {@link DhAshFog} itself names nothing of Distant Horizons'. */
    private static final class Hooks {
        static void update(double ash, double veil) {
            IDhApiConfig configs = DhApi.Delayed.configs;
            if (configs == null) return;
            // Its clouds off while the game's are left out under the ash, and wherever the weather's own clouds are
            // drawn (CloudStage.holdFarCloudsOff, round 382); the player's own setting back after, and while one of
            // its own screens is open, so the player can see and change it there.
            boolean hide = !screens.released()
                    && (com.jeladastudios.ftsgeology.client.ClientAshSky.hidesClouds(0f)
                    || com.jeladastudios.ftsgeology.client.CloudStage.holdFarCloudsOff());
            if (hide != cloudsOff) {
                var clouds = configs.graphics().genericRendering().cloudRenderingEnabled();
                if (hide) set(clouds, Boolean.FALSE);
                else clouds.clearValue();
                cloudsOff = hide;
            }
            IDhApiFogConfig fog = configs.graphics().fog();
            // The veil hazes the far terrain half as much as ash in the air round the viewer would.
            double haze = Math.max(ash, 0.5 * veil);
            if (haze > 0.02) {
                if (ash > 0.02 && !vanilla) {
                    set(fog.enableVanillaFog(), Boolean.TRUE);
                    vanilla = true;
                } else if (ash <= 0.02 && vanilla) {
                    fog.enableVanillaFog().clearValue();
                    vanilla = false;
                }
                holding = true;
                float thick = (float) Math.min(1.0, haze * 1.2);
                if (Math.abs(thick - given) > 0.04f) {
                    set(fog.farFog().farFogMinThickness(), thick);
                    set(fog.farFog().farFogStartDistance(), (float) (0.4 * (1.0 - haze)));
                    given = thick;
                }
            } else if (holding) {
                if (vanilla) fog.enableVanillaFog().clearValue();
                fog.farFog().farFogMinThickness().clearValue();
                fog.farFog().farFogStartDistance().clearValue();
                holding = false;
                vanilla = false;
                given = -1f;
            }
        }

        /** Whether the call that names the mod is there; false once an older runtime has refused it. */
        private static boolean named = true;

        /** Its cloud option back to the player's own value, if held off; for one of its screens opening. */
        static void letCloudsGo() {
            if (!cloudsOff) return;
            IDhApiConfig configs = DhApi.Delayed.configs;
            if (configs == null) return;
            configs.graphics().genericRendering().cloudRenderingEnabled().clearValue();
            cloudsOff = false;
        }

        private static <T> void set(IDhApiConfigValue<T> value, T to) {
            if (!value.getCanBeOverrodeByApi()) return;
            if (named) {
                try {
                    value.setValue(to, NAME);
                    return;
                } catch (IncompatibleClassChangeError e) {
                    // API before 7.2 (no such method) or a runtime that does not implement it: the plain call.
                    named = false;
                }
            }
            value.setValue(to);
        }
    }
}
