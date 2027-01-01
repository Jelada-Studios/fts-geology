// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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
    /**
     * Its depth cannot be read by this version of it (one from before 3.3 lacks what is asked): not asked for again.
     * Its own flag, for the mod is still there and draws its terrain and its clouds: with {@link #present} let go
     * instead, the weather's clouds were drawn as if it were not, or not at all.
     */
    private static volatile boolean depthBroken;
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

    /**
     * Whether Distant Horizons has told of a frame it drew since {@code since} (System.nanoTime), when the level now
     * shown was first seen: before its first frame there (a world joined, a dimension entered, its listener bound by the
     * first asking) its depth is missing as a matter of course. True where its depth can never be read.
     */
    public static boolean hasDrawnSince(long since) {
        return depthBroken || drawnSince(drawnAt, since);
    }

    /** Whether a frame told of at {@code drawn} (0: none yet) came after {@code since}, both System.nanoTime. */
    static boolean drawnSince(long drawn, long since) {
        return drawn != 0L && drawn - since > 0L;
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
        if (depthBroken) {
            state = "its depth cannot be read in this version of it";
            return null;
        }
        try {
            return Hooks.now();
        } catch (Throwable t) {
            depthBroken = true;
            GeysersMod.LOGGER.warn("Distant Horizons' depth could not be read ({}); the eruption's ash and the weather's clouds are not drawn over its far terrain. A newer Distant Horizons is needed for that", t.toString());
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

    /**
     * Whether the player has Distant Horizons' own clouds on: its settings {@code enableGenericRendering} and
     * {@code enableCloudRendering} as the player set them, whatever this mod or another holds through its API (round
     * 383, client/CloudPass#wanted). False where it cannot say.
     */
    public static boolean playerFarClouds() {
        if (present == null) present = ModList.get().isLoaded("distanthorizons");
        if (!present) return false;
        try {
            return Hooks.playerFarClouds();
        } catch (Throwable t) {
            return false;
        }
    }

    /** The far terrain's reach last read, {render distance in chunks, its far fog's end as a share of it}, and when. */
    private static volatile int farChunks;
    private static volatile float farFogEnd;
    private static volatile long farReadAt;

    /**
     * How far Distant Horizons draws its terrain, as {@code out[0]} its render distance in chunks (0 where it cannot say
     * or its drawing is off) and {@code out[1]} where its own far fog ends, a share of that distance (1 with its fog off).
     * Read from its settings once a second at most; what the weather's far clouds reach to (client/CloudReach).
     */
    public static void farReach(float[] out) {
        out[0] = 0f;
        out[1] = 1f;
        if (present == null) present = ModList.get().isLoaded("distanthorizons");
        if (!present) return;
        long now = System.nanoTime();
        if (farReadAt == 0L || now - farReadAt > 1_000_000_000L) {
            farReadAt = now;
            try {
                Hooks.farReach();
            } catch (Throwable t) {
                farChunks = 0;
            }
        }
        out[0] = farChunks;
        out[1] = farFogEnd;
    }

    /** The far fog last read, as {@link #farFog} gives it, and when; null where it could not be. */
    private static float[] fogRead;
    private static long fogReadAt;

    /**
     * The far fog Distant Horizons lays on its terrain now, by the distance across from the eye: {where it starts, over
     * how many blocks it thickens, the least and the most of it, how dense it is, how it thickens (0 straight, 1 by a
     * falling exponential, 2 by its square), and how far off the last of its terrain is drawn, blocks}. With its fog
     * switched off, none of it up to there. Null where it draws no terrain or cannot say. As its settings stand, the
     * ash's own thickening counted in (DhAshFog); read ten times a second at most. Not to be written to.
     */
    public static float[] farFog() {
        if (!drawingOn()) return null;
        long now = System.nanoTime();
        if (fogReadAt == 0L || now - fogReadAt > 100_000_000L) {
            fogReadAt = now;
            try {
                fogRead = Hooks.farFog();
            } catch (Throwable t) {
                fogRead = null;
            }
        }
        return fogRead;
    }

    /** Distant Horizons' setting {@code overrideVanillaGraphicsSettings} and its getter, once looked up (null: not found). */
    private static Object overrideEntry;
    private static java.lang.reflect.Method overrideGet;
    private static boolean overrideLooked;

    /**
     * Whether Distant Horizons is there and switches the game's Clouds option off by itself (round 383,
     * client/CloudPass#wanted): it does so at its first frame of every launch where its setting
     * {@code overrideVanillaGraphicsSettings} is on, as it is unless the player turns it off. That setting is not in its
     * API, so it is read from its config class by name; where that cannot be done it counts as on, its default.
     */
    public static boolean switchesCloudsOff() {
        if (present == null) present = ModList.get().isLoaded("distanthorizons");
        if (!present) return false;
        if (!overrideLooked) {
            overrideLooked = true;
            try {
                Class<?> c = Class.forName("com.seibel.distanthorizons.core.config.Config$Client$Advanced$Graphics");
                Object entry = c.getField("overrideVanillaGraphicsSettings").get(null);
                overrideGet = entry.getClass().getMethod("get");
                overrideEntry = entry;
            } catch (Throwable t) {
                overrideGet = null;
                GeysersMod.LOGGER.warn("Distant Horizons' overrideVanillaGraphicsSettings could not be read ({}); the Clouds option off counts as its doing", t.toString());
            }
        }
        if (overrideGet == null) return true;
        try {
            return !Boolean.FALSE.equals(overrideGet.invoke(overrideEntry));
        } catch (Throwable t) {
            return true;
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

        static void farReach() {
            var configs = DhApi.Delayed.configs;
            if (configs == null || !Boolean.TRUE.equals(configs.graphics().renderingEnabled().getValue())) {
                farChunks = 0;
                return;
            }
            Integer chunks = configs.graphics().chunkRenderDistance().getValue();
            var fog = configs.graphics().fog();
            Float end = Boolean.TRUE.equals(fog.enableDhFog().getValue()) ? fog.farFog().farFogEndDistance().getValue() : null;
            farFogEnd = end == null ? 1f : end;
            farChunks = chunks == null ? 0 : chunks;
        }

        static float[] farFog() {
            var graphics = DhApi.Delayed.configs.graphics();
            Integer chunks = graphics.chunkRenderDistance().getValue();
            if (chunks == null || chunks <= 0) return null;
            float reach = chunks * 16f;
            if (!Boolean.TRUE.equals(graphics.fog().enableDhFog().getValue())) return new float[] {0, reach, 0, 0, 1, 0, reach};
            var fog = graphics.fog().farFog();
            float start = fog.farFogStartDistance().getValue(), end = fog.farFogEndDistance().getValue();
            var falloff = fog.farFogFalloff().getValue();
            return new float[] {start * reach, Math.max(1f, (end - start) * reach), fog.farFogMinThickness().getValue(),
                    fog.farFogMaxThickness().getValue(), fog.farFogDensity().getValue(), falloff == null ? 0 : falloff.ordinal(), reach};
        }

        static boolean playerFarClouds() {
            if (DhApi.Delayed.configs == null) return false;
            var generic = DhApi.Delayed.configs.graphics().genericRendering();
            return Boolean.TRUE.equals(generic.renderingEnabled().getTrueValue())
                    && Boolean.TRUE.equals(generic.cloudRenderingEnabled().getTrueValue());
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
