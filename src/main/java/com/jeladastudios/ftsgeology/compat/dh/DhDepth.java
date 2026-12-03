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

    private static Boolean present, installed;
    private static boolean bound;
    /** The planes Distant Horizons last drew with, blocks, and when (System.nanoTime). */
    private static volatile float near, far;
    private static volatile long drawnAt;
    /**
     * Its projection's rows for the depth, as it last drew: clip z = a * z + b, clip w = c * z + d of the view's z; null
     * where its matrix was not a perspective that could be read. The depth is worked back through these: by the planes
     * above and the usual formula a far mountain came out some four hundred blocks off, wherever it stood.
     */
    private static volatile float[] row;
    /** What the last asking came to, in a few words, for the clouds' timings in the log. */
    private static volatile String state = "not asked";

    /** What the last asking for the far terrain's depth came to: read, or why not. */
    public static String state() {
        return state;
    }

    /** Whether Distant Horizons is there to draw terrain past the game's own (its depth may still be unreadable). */
    public static boolean installed() {
        // Its own flag: the depth hook giving up (present false) does not stop the mod drawing its terrain.
        if (installed == null) installed = ModList.get().isLoaded("distanthorizons");
        return installed;
    }

    /**
     * Its depth now: {GL texture id, near plane, far plane, 1 if reversed (near 1, far 0) else 0, and its projection's
     * four numbers for the depth (the shaders' DhDepthRow)}, or null when there is none to read (not installed, not
     * drawing).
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

    /**
     * Whether Distant Horizons is there and its drawing is switched on (its own setting). Under a shader pack its
     * depth is kept by the pack's pipeline (OculusDhDepth), in a texture nothing clears while the drawing is off: it
     * holds the last frame drawn, and a puff tested against it was cut along mountains no longer shown.
     */
    public static boolean drawingOn() {
        if (present == null) present = ModList.get().isLoaded("distanthorizons");
        if (!present) return false;
        try {
            return Hooks.drawingOn();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Whether Distant Horizons draws clouds of its own (its settings {@code enableGenericRendering} and
     * {@code enableCloudRendering}, as they stand now, the player's or another mod's through its API). This mod's weather
     * clouds are then left to the game's cloud call, as before (client/CloudPass), so the sky does not hold two kinds.
     * False where it cannot say.
     */
    public static boolean farClouds() {
        if (present == null) present = ModList.get().isLoaded("distanthorizons");
        if (!present) return false;
        try {
            return Hooks.farClouds();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Separate so that {@link DhDepth} itself names nothing of Distant Horizons'. */
    private static final class Hooks {
        static boolean drawingOn() {
            return DhApi.Delayed.configs != null
                    && Boolean.TRUE.equals(DhApi.Delayed.configs.graphics().renderingEnabled().getValue());
        }

        static boolean farClouds() {
            if (DhApi.Delayed.configs == null) return false;
            var generic = DhApi.Delayed.configs.graphics().genericRendering();
            return Boolean.TRUE.equals(generic.renderingEnabled().getValue())
                    && Boolean.TRUE.equals(generic.cloudRenderingEnabled().getValue());
        }

        static float[] now() {
            if (!bound) {
                bound = true;
                DhApi.events.bind(DhApiBeforeRenderEvent.class, new DhApiBeforeRenderEvent() {
                    @Override
                    public void beforeRender(DhApiCancelableEventParam<DhApiRenderParam> event) {
                        near = event.value.nearClipPlane;
                        far = event.value.farClipPlane;
                        row = rowOf(event.value.dhProjectionMatrix);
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
            float reversed = proxy.getDepthDirection() == EDhApiDepthDirection.REVERSE_Z ? 1f : 0f;
            float[] r = row;
            if (r == null) return none("its projection could not be read");
            // Where it draws with a clip range of nought to one, its texture holds the clip depth itself, and the shaders,
            // which read a depth as the game's (the clip depth's half plus a half), have the rows turned so that their
            // reading gives back the right distance: 2(az+b)/(cz+d) - 1. Only there: reversed or not, it draws with the
            // game's range of minus one to one where the card cannot change it (vanilla on the owner's card: far land at
            // 0.50 to 0.52 in its texture). Turned there too, every far hill read as under two hundred blocks off, the ash
            // the late pass lays in front of it stopped short, and its far terrain stood in front of the eruption (round
            // 263; the rows had been turned for any reversed depth since round 260).
            boolean zeroToOne = zeroToOne(proxy);
            if (zeroToOne) r = new float[]{2f * r[0] - r[2], 2f * r[1] - r[3], r[2], r[3]};
            state = "read, planes " + n + " to " + f + (reversed > 0 ? ", reversed" : "") + (zeroToOne ? ", 0 to 1" : ", -1 to 1") + ", depth row " + r[0] + " " + r[1]
                    + " " + r[2] + " " + r[3];
            return new float[]{texture.payload, n, f, reversed, r[0], r[1], r[2], r[3]};
        }

        /** Whether its depth's clip range is nought to one (else the game's, minus one to one); minus one to one if it cannot say. */
        private static boolean zeroToOne(IDhApiRenderProxy proxy) {
            try {
                return proxy.getDepthRange() == com.seibel.distanthorizons.api.enums.config.EDhApiDepthRange.ZERO_TO_POS_ONE;
            } catch (IllegalStateException e) {
                return false;
            }
        }

        /**
         * The four numbers of a perspective's matrix that turn the view's z into a depth, whichever way round the
         * matrix names its rows and columns: the one that carries the -1 of the divide tells.
         */
        private static float[] rowOf(com.seibel.distanthorizons.api.objects.math.DhApiMat4f m) {
            if (m == null) return null;
            if (Math.abs(m.m32 + 1f) < 1e-4f && Math.abs(m.m23 + 1f) > 1e-4f) return new float[]{m.m22, m.m23, m.m32, m.m33};
            if (Math.abs(m.m23 + 1f) < 1e-4f && Math.abs(m.m32 + 1f) > 1e-4f) return new float[]{m.m22, m.m32, m.m23, m.m33};
            return null;
        }

        private static float[] none(String why) {
            state = why;
            return null;
        }
    }
}
