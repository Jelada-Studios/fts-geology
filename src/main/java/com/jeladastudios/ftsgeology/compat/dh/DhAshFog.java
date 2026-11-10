package com.jeladastudios.ftsgeology.compat.dh;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.interfaces.config.IDhApiConfig;
import com.seibel.distanthorizons.api.interfaces.config.IDhApiConfigValue;
import com.seibel.distanthorizons.api.interfaces.config.client.IDhApiFogConfig;
import net.minecraftforge.fml.ModList;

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
 * caldera's ash (ClientAshSky.hidesClouds): they stood as dark blocks all over the eruption's umbrella.</p>
 */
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

    /** A caldera's ash overhead, the umbrella's or the veil's, 0 to 1, taken with the next {@link #update}. */
    public static void veil(double thickness) {
        veil = thickness;
    }

    /** Called every client tick with how thick the ash is round the viewer, 0 to 1. */
    public static void update(double ash) {
        if (present == null) present = ModList.get().isLoaded("distanthorizons");
        if (!present) return;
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
            // Its clouds off while the game's are left out under the ash, the player's own setting back after.
            boolean hide = com.jeladastudios.ftsgeology.client.ClientAshSky.hidesClouds(0f);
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

        private static <T> void set(IDhApiConfigValue<T> value, T to) {
            if (value.getCanBeOverrodeByApi()) value.setValue(to);
        }
    }
}
