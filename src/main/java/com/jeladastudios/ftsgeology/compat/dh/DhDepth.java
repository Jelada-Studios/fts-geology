package com.jeladastudios.ftsgeology.compat.dh;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.config.EDhApiDepthDirection;
import com.seibel.distanthorizons.api.interfaces.render.IDhApiRenderProxy;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeRenderEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiCancelableEventParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;
import com.seibel.distanthorizons.api.objects.DhApiResult;
import net.minecraftforge.fml.ModList;

/**
 * The depth of the far terrain Distant Horizons draws, for the caldera eruption's late pass without a shader pack. Its
 * terrain is not in the game's own depth: there it reads as sky, and the ash's late pass, which draws the ash in front
 * of the terrain, left it out; the far terrain, drawn over the ash's sky pass, then stood through the ground current as
 * if the current were glass. With this depth the late pass finds that terrain too and lays the ash in front of it.
 *
 * <p>Read through Distant Horizons' API: its depth texture, the near and far planes it last drew with and which way its
 * depth runs (it draws reversed, near 1 and far 0, where it can). A frame it did not draw gives none. Client only.</p>
 */
public final class DhDepth {

    private DhDepth() {}

    private static Boolean present;
    private static boolean bound;
    /** The planes Distant Horizons last drew with, blocks, and when (System.nanoTime). */
    private static volatile float near, far;
    private static volatile long drawnAt;
    /** What the last asking came to, in a few words, for the clouds' timings in the log. */
    private static volatile String state = "not asked";

    /** What the last asking for the far terrain's depth came to: read, or why not. */
    public static String state() {
        return state;
    }

    /**
     * Its depth now: {GL texture id, near plane, far plane, 1 if reversed (near 1, far 0) else 0}, or null when there is
     * none to read (not installed, not drawing).
     */
    public static float[] now() {
        if (present == null) present = ModList.get().isLoaded("distanthorizons");
        if (!present) {
            state = "no Distant Horizons";
            return null;
        }
        try {
            return Hooks.now();
        } catch (Throwable t) {
            present = false;
            GeysersMod.LOGGER.warn("Distant Horizons' depth could not be read ({}); the eruption's ash is not laid over its far terrain", t.toString());
            return null;
        }
    }

    /** Separate so that {@link DhDepth} itself names nothing of Distant Horizons'. */
    private static final class Hooks {
        static float[] now() {
            if (!bound) {
                bound = true;
                DhApi.events.bind(DhApiBeforeRenderEvent.class, new DhApiBeforeRenderEvent() {
                    @Override
                    public void beforeRender(DhApiCancelableEventParam<DhApiRenderParam> event) {
                        near = event.value.nearClipPlane;
                        far = event.value.farClipPlane;
                        drawnAt = System.nanoTime();
                    }
                });
            }
            IDhApiRenderProxy proxy = DhApi.Delayed.renderProxy;
            if (proxy == null || DhApi.Delayed.configs == null) return none("its drawing is not ready");
            if (!Boolean.TRUE.equals(DhApi.Delayed.configs.graphics().renderingEnabled().getValue())) return none("its drawing is off");
            // Not drawn lately: its texture holds an old frame, or none.
            if (System.nanoTime() - drawnAt > 500_000_000L) return none(drawnAt == 0 ? "it has told of no frame" : "no frame of its lately");
            float n = near, f = far;
            if (!(n > 0) || !(f > n)) return none("its planes read " + n + " and " + f);
            DhApiResult<Integer> texture = proxy.getDhDepthTextureGlId();
            if (texture == null || !texture.success || texture.payload == null || texture.payload <= 0) {
                return none("no depth texture" + (texture != null && texture.message != null ? " (" + texture.message + ")" : ""));
            }
            // The depth in the texture runs with 1/distance either way (whatever its clip range): only which end is near
            // matters.
            float reversed = proxy.getDepthDirection() == EDhApiDepthDirection.REVERSE_Z ? 1f : 0f;
            state = "read, planes " + n + " to " + f + (reversed > 0 ? ", reversed" : "");
            return new float[]{texture.payload, n, f, reversed};
        }

        private static float[] none(String why) {
            state = why;
            return null;
        }
    }
}
