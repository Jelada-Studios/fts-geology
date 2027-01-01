// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat.dh;

import com.jeladastudios.ftsgeology.GeysersMod;

import java.lang.reflect.Method;

/**
 * Distant Horizons' far terrain's depth while a shader pack draws it (Oculus, the Forge build of Iris). Under a pack
 * Distant Horizons does not draw into its own target: Oculus has it draw into the pack's, and keeps the depth of that
 * in a texture of its own, which {@link DhDepth} never sees. Without it the eruption's cloud knew nothing of the far
 * mountains under a pack: it was cut off against the coarse ground the server sends (a cone's flank came out as a
 * curved edge standing over the real one), and a current lay at that ground's height, clear of the land it ran over.
 *
 * <p>By reflection only: Oculus is no dependency, and its inner classes are not an API. Whatever is missing or
 * renamed, this answers null and the cloud goes on as it did.</p>
 */
public final class OculusDhDepth {

    private OculusDhDepth() {}

    private static boolean looked, missing;
    private static Method pipelineManager, pipelineNullable, depthTex, nearPlane, farPlane, projection;
    /** The pipeline class whose {@code getDHCompat} was looked up last, and that method (null where it has none). */
    private static Class<?> pipelineClass;
    private static Method dhCompat;
    private static volatile String state = "not asked";

    /** Why the depth was or was not read, the last time it was asked for: for the log. */
    public static String state() {
        return state;
    }

    /**
     * The far terrain's depth now: {GL texture id, near plane, far plane, 0 (near is 0, far is 1), and its projection's
     * four numbers for the depth}, as {@link DhDepth#now()} gives it; null where there is none to read.
     */
    public static float[] now() {
        if (missing) return null;
        try {
            if (!looked) {
                looked = true;
                Class<?> iris = Class.forName("net.irisshaders.iris.Iris");
                pipelineManager = iris.getMethod("getPipelineManager");
                pipelineNullable = pipelineManager.getReturnType().getMethod("getPipelineNullable");
                Class<?> compat = Class.forName("net.irisshaders.iris.compat.dh.DHCompat");
                depthTex = compat.getMethod("getDepthTex");
                nearPlane = compat.getMethod("getNearPlane");
                farPlane = compat.getMethod("getFarPlane");
                projection = compat.getMethod("getProjection");
            }
            Object manager = pipelineManager.invoke(null);
            Object pipeline = manager == null ? null : pipelineNullable.invoke(manager);
            if (pipeline == null) return none("no pipeline");
            if (pipeline.getClass() != pipelineClass) {
                pipelineClass = pipeline.getClass();
                try {
                    dhCompat = pipelineClass.getMethod("getDHCompat");
                } catch (NoSuchMethodException e) {
                    dhCompat = null;
                }
            }
            if (dhCompat == null) return none("a pipeline with no far terrain");
            Object compat = dhCompat.invoke(pipeline);
            if (compat == null) return none("no far terrain in the pipeline");
            int texture = (Integer) depthTex.invoke(compat);
            if (texture <= 0) return none("no depth texture");
            float n = (Float) nearPlane.invoke(null), f = (Float) farPlane.invoke(null);
            if (!(n > 0) || !(f > n)) return none("its planes read " + n + " and " + f);
            // The projection the pack's pipeline has the far terrain drawn with (JOML: column first in a name).
            Object p = projection.invoke(null);
            if (!(p instanceof org.joml.Matrix4f m)) return none("no projection");
            state = "read under the pack, planes " + n + " to " + f;
            return new float[]{texture, n, f, 0f, m.m22(), m.m32(), m.m23(), m.m33()};
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            missing = true;
            state = "not readable: " + e;
            GeysersMod.LOGGER.warn("Distant Horizons' depth under the shader pack could not be read ({}); the eruption's ash "
                    + "keeps to the coarse ground over its far terrain", e.toString());
            return null;
        }
    }

    private static float[] none(String why) {
        state = why;
        return null;
    }
}
