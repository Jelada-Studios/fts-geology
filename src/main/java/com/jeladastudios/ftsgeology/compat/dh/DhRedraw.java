// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat.dh;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.interfaces.render.IDhApiRenderProxy;

/**
 * Has Distant Horizons colour its far terrain again, after a setting of the player's that changes what a block is
 * tinted with. It keeps what it has drawn, so without this the far woods stayed as they were until the game was started
 * again. Nothing it has saved is touched, only the drawing made from it. Client only.
 */
public final class DhRedraw {

    private DhRedraw() {}

    /** Asks for the far terrain's drawing to be made anew; nothing without Distant Horizons. */
    public static void colours() {
        if (!DhDepth.installed()) return;
        try {
            Hooks.clear();
        } catch (Throwable t) {
            GeysersMod.LOGGER.warn("Distant Horizons could not be asked to colour its terrain again ({}); it does when the game is next started", t.toString());
        }
    }

    /** Kept apart, so Distant Horizons' classes are only looked for where it is installed. */
    private static final class Hooks {
        static void clear() {
            IDhApiRenderProxy proxy = DhApi.Delayed.renderProxy;
            if (proxy != null) proxy.clearRenderDataCache();
        }
    }
}
