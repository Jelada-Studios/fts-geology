// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * The weather's own clouds, in place of vanilla's flat layer (see {@link ClientSky} for what the sky holds): boxes on a
 * twelve-block grid, as vanilla's are, but where the weather puts them. Under a high a few small white heaps; under a
 * low a grey deck; over a storm a heavy, dark and low mass with a lumpy underside, and over a thunderstorm towers heaped
 * up far higher. A cloud is thicker the further inside its patch, so it rises in a dome, and its sides darken towards
 * its foot. The field drifts on the wind aloft, and the lightning inside a thundercloud lights up the underside of the
 * cloud round it. Drawn with vanilla's cloud shader and fog, so a shader pack's cloud program applies to it as to
 * vanilla's.
 *
 * <p>Never an empty sky in fair weather (round 316): under a high the cover is held at {@link #FAIR}, a few scattered
 * heaps, where it went down to nothing and players saw no cloud at all for days. And the field goes into the fog before
 * its rim: with the fog off (Distant Horizons) or a long render distance it ended in a hard square edge some 480 blocks
 * out. Without a shader pack the clouds' own fog is drawn in from {@link #FADE_IN} to {@link #FADE_OUT} blocks round the
 * camera along the ground ({@link CloudFog}), as the game's fog takes its own clouds. Thinned by their colour's alpha
 * instead, an overcast deck showed a ring of blue sky round its middle. Under a shader pack, whose program does its own
 * fog, nothing of this changes.</p>
 *
 * <p>And the field is round, thinning out to nothing in its outer ring (round 384, {@link CloudRim}): under Distant
 * Horizons, with the game's fog off, its fogged far cells stood as a pale sheet ending in the square's straight lines.
 * Only the last ring is thinned, so an overcast deck shows no blue sky inside it.</p>
 *
 * <p>The fog is reckoned from the eye, as a sphere (round 318). The mesh is set out from the field's corner, some 480
 * blocks off on each axis, and the game's fog at this point of the frame is a cylinder's: the further of a vertex's
 * distance along the ground and its height's, each taken from the mesh's own origin (fog.glsl, {@code fog_distance}).
 * From the corner that made every vertex at least some 680 blocks away, past any fog's end: every cell was drawn flat
 * in the fog's colour, pale patches with no shade, in every world since the mesh went to the corner. And the clouds'
 * level is the world's ({@code getCloudHeight}, 320 in the relief and tall worlds by the player's setting): nothing
 * here holds it to be 192.</p>
 *
 * <p>Under Distant Horizons they are drawn from the mod's own pass at the same point of the frame (round 318,
 * {@link CloudPass}): it switches the game's Clouds option off, and the game then never asked for them. There they are
 * drawn with the mod's own copy of the game's cloud shader, which hides a cloud behind the far terrain nearer than it.</p>
 *
 * <p>And there a coarser field is drawn round this one (round 385, {@link CloudReach}): cells of four times the size, from
 * this field's rim out to Distant Horizons' own fog end or 2000 blocks, flat slabs and tall boxes for the towers,
 * sampled every ten seconds and built again only when they change. A storm the server has sent shows far off, and in
 * rain the storm's own deck ends somewhere, with clear sky or another storm past it. Both fields then go into the fog
 * over the far field's whole reach, not this field's, and the far one thins out to nothing at its end. The Java option
 * {@code -Dfts.farClouds=false} leaves it out.</p>
 */
final class CloudRenderer {

    private static final int CELL = 12, R = 40, N = 2 * R + 1;
    /** The least cover drawn, however fair the sky: about a fifth of the cells, scattered fair-weather heaps. */
    static final float FAIR = 0.18f;
    /**
     * The clouds' fog without a shader pack, blocks round the camera along the ground: from here the far cells go into it,
     * gone at the end, some 50 blocks inside the field's rim (the camera may stand four cells off its middle).
     */
    private static final float FADE_IN = 200f, FADE_OUT = (R - 6) * CELL;
    /** The field's middle, blocks from its corner along each axis: the middle of the camera's cell when it was worked out. */
    private static final float MID = (R + 0.5f) * CELL;
    /** The field's round rim, blocks from its middle, and the ring inside it over which the clouds thin out (CloudRim). */
    private static final float RIM = R * CELL, RING = 80f;
    private final float[] fog = new float[2];
    private static final ResourceLocation WHITE = new ResourceLocation("textures/misc/white.png");

    private VertexBuffer clouds, glow;
    /** The cloud field last worked out: its corner cell, when, and each cell's underside and top over the cloud height (NaN where clear). */
    private int gridI = Integer.MIN_VALUE, gridJ;
    private long sampledAt;
    private final float[] base = new float[N * N], top = new float[N * N], dark = new float[N * N];
    private final float[] nextBase = new float[N * N], nextTop = new float[N * N], nextDark = new float[N * N];
    /** Each cell's rain and thunder as far from the player's own (see {@link #cell}), for its colour (Overcast#stormTint). */
    private final float[] wet = new float[N * N], bolt = new float[N * N], nextWet = new float[N * N], nextBolt = new float[N * N];
    private final float[] sample = new float[5];
    /** The rain and thunder over the player when the clouds were last drawn, as the game greys their colour by. */
    private float rainOver, thunderOver;
    private final float[] tint = new float[3];
    /** What the mesh was last built for: the field's corner, the clouds' level, the colour and the cloud setting. */
    private int meshI = Integer.MIN_VALUE, meshJ, meshY;
    private float meshHeight;
    private Vec3 meshColor;
    private CloudStatus meshType;
    private boolean remesh;
    private long meshedAt;
    /** While the mesh is built: how many of the four cells round each corner hold cloud, (N + 1) squared; else null. */
    private byte[] corners;
    /** How many cells the mesh holds (for CloudDebug). */
    private int meshCells;
    /** The lowest underside and the highest top in the mesh, blocks from the clouds' level. */
    private float meshLow, meshHigh;

    /** Whether the far field is drawn under Distant Horizons at all (the Java option {@code fts.farClouds}, on unless false). */
    private static final boolean FAR_ON = !"false".equalsIgnoreCase(System.getProperty("fts.farClouds"));
    /** The far field's cells round its middle each way, enough for {@link CloudReach#CAP}, and across. */
    private static final int FAR_R = (int) Math.ceil(CloudReach.CAP / CloudReach.CELL) + 1, FAR_N = 2 * FAR_R + 1;
    /** Where the far field starts to thicken, blocks from the fields' middle: where this field starts to thin out. */
    private static final float FAR_INNER = RIM - RING;
    private static final int FAR_STEP = CloudReach.CELL / CELL;
    /** How far over the clouds' level the camera is reckoned above the far field (its tops then shown, not its undersides). */
    private static final float ABOVE = 16f;
    private VertexBuffer far;
    /** The far field last worked out: its corner cell (far cells), when, and each cell's underside, top and darkness. */
    private int farI = Integer.MIN_VALUE, farJ;
    private long farSampledAt;
    private final float[] farBase = new float[FAR_N * FAR_N], farTop = new float[FAR_N * FAR_N], farDark = new float[FAR_N * FAR_N];
    private final float[] farWet = new float[FAR_N * FAR_N], farBolt = new float[FAR_N * FAR_N];
    /** What the far mesh was last built for: its corner, the near field's corner (the fields' middle), reach, colour, setting. */
    private int farMeshI = Integer.MIN_VALUE, farMeshJ, farMeshGridI, farMeshGridJ;
    private float farMeshReach, farMeshHeight;
    private Vec3 farMeshColor;
    private CloudStatus farMeshType;
    private boolean farRemesh, farMeshAbove;
    /** The far cells kept, as built, and their distances from the fields' middle (to lay them far to near). */
    private final int[] farOrder = new int[FAR_N * FAR_N];
    private final float[] farKey = new float[FAR_N * FAR_N];
    private long farMeshedAt;
    private final float[] reachRead = new float[2];

    /**
     * Draws the clouds, in the game's cloud call or in the mod's own pass under Distant Horizons ({@link CloudPass}).
     *
     * @param type how they are drawn: fancy, in boxes, or fast, their undersides alone
     * @param dh   Distant Horizons' far terrain's depth as {@code DhDepth.now()} gives it, for the mod's own pass; null in
     *             the game's call, where the clouds are drawn with the game's own cloud shader
     */
    boolean render(ClientLevel level, float partial, PoseStack pose, double camX, double camY, double camZ, Matrix4f projection,
                   CloudStatus type, float[] dh) {
        float height = level.effects().getCloudHeight();
        if (Float.isNaN(height)) return true;
        drawnAt = System.nanoTime();
        long timedFrom = TIMED ? Timing.begin() : 0L;
        double dx = ClientSky.driftX(partial), dz = ClientSky.driftZ(partial);
        int ci = Mth.floor((camX - dx) / CELL), cj = Mth.floor((camZ - dz) / CELL);
        Vec3 color = level.getCloudColor(partial);
        rainOver = level.getRainLevel(partial);
        thunderOver = level.getThunderLevel(partial);
        long now = level.getGameTime();
        if (gridI == Integer.MIN_VALUE || Math.abs(ci - R - gridI) > 4 || Math.abs(cj - R - gridJ) > 4 || now - sampledAt > 40 || now < sampledAt) {
            sampleGrid(ci - R, cj - R, now, dx, dz);
        }
        // A colour drifting by a little -- the sky darkening as the rain comes on -- is taken up twice a second at most:
        // built again every frame it changed, the mesh was an eighth of the render thread's work in a storm.
        double shift = meshColor == null ? 1 : meshColor.distanceToSqr(color);
        boolean recolour = shift > 1.0E-2 || shift > 2.0E-4 && (now - meshedAt >= 10 || now < meshedAt);
        // Built from the field's own corner, not the camera's cell: built round the camera's cell, the mesh was built again
        // every time the wind carried the field a cell on, a second or two in a gale.
        // And for another level of the clouds: the player's setting changed, or a world of another height joined.
        if (remesh || gridI != meshI || gridJ != meshJ || recolour || type != meshType || height != meshHeight) {
            mesh(gridI, gridJ, 0, height, color, type);
            meshedAt = now;
        }
        // The far field under Distant Horizons, in clear air only: under water or lava the game's own fog is kept.
        boolean clearAir = !ShaderWater.packInUse() && Minecraft.getInstance().gameRenderer.getMainCamera().getFluidInCamera() == FogType.NONE;
        float reach = 0f;
        if (FAR_ON && dh != null && clearAir) {
            com.jeladastudios.ftsgeology.compat.dh.DhDepth.farReach(reachRead);
            reach = CloudReach.reach((int) reachRead[0], reachRead[1]);
        }
        if (reach > 0f) {
            farDrawnAt = System.nanoTime();
            int fi = Math.floorDiv(gridI + R, FAR_STEP) - FAR_R, fj = Math.floorDiv(gridJ + R, FAR_STEP) - FAR_R;
            if (fi != farI || fj != farJ || now - farSampledAt > 200 || now < farSampledAt) sampleFar(fi, fj, now, dx, dz);
            // A slow drift of the colour is taken up every ten seconds: the far field is faint, and built again every two
            // seconds for it all the same.
            boolean farRecolour = farMeshColor == null || farMeshColor.distanceToSqr(color) > 1.0E-2
                    || farMeshColor.distanceToSqr(color) > 2.0E-4 && (now - farMeshedAt >= 200 || now < farMeshedAt);
            boolean above = camY > height + ABOVE;
            if (farRemesh || farI != farMeshI || farJ != farMeshJ || gridI != farMeshGridI || gridJ != farMeshGridJ
                    || Math.abs(reach - farMeshReach) > CloudReach.CELL || farRecolour || type != farMeshType || height != farMeshHeight
                    || above != farMeshAbove) {
                meshFar(reach, height, color, type, above);
                farMeshedAt = now;
            }
        }
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.depthMask(true);
        // In the mod's own pass under Distant Horizons, its shader, the game's own with a test against the far terrain's
        // depth added (dh_clouds.fsh); in the game's call the game's, which a shader pack may stand in for.
        ShaderInstance farShader = dh != null ? CalderaCloudShader.dhClouds() : null;
        if (farShader != null) {
            RenderSystem.setShader(() -> farShader);
            farShader.setSampler("DhDepth", (int) dh[0]);
            farShader.safeGetUniform("DhDepthParams").set(1f, dh[1], dh[2], dh[3]);
            farShader.safeGetUniform("DhDepthRow").set(dh[4], dh[5], dh[6], dh[7]);
        } else {
            RenderSystem.setShader(GameRenderer::getPositionTexColorNormalShader);
        }
        RenderSystem.setShaderTexture(0, WHITE);
        FogRenderer.levelFogColor();
        // From the eye, not from the mesh's corner (see the class's note): a sphere's distance is the same from any origin.
        FogShape fogShape = RenderSystem.getShaderFogShape();
        RenderSystem.setShaderFogShape(FogShape.SPHERE);
        // The far cells into the fog over the same stretch of ground at any height of the clouds, brought in by whatever
        // closes the game's fog in (CloudFog). Under water or lava the game's own fog is kept as it is.
        float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
        GameRenderer game = Minecraft.getInstance().gameRenderer;
        boolean ownFog = clearAir;
        // Past the far plane at a short render distance (round 382): the picture ends at four times the render distance,
        // and clouds at 320 over the lowlands, some 250 blocks up, lay past it at five chunks or less: the rain fell from
        // an empty sky. There the far plane does not cut the clouds off (the depth is clamped to it, behind all else),
        // and their fog runs its whole length. At longer distances nothing changes.
        float gap = (float) Math.abs(height - camY);
        // With the far field drawn, both fields go into the fog over its whole reach (CloudReach), the far plane is no end.
        float fadeIn = reach > 0f ? CloudReach.FOG_IN * reach : FADE_IN, fadeOut = reach > 0f ? CloudReach.FOG_OUT * reach : FADE_OUT;
        boolean clamp = ownFog && Math.hypot(reach > 0f ? reach : FADE_OUT, gap) > game.getDepthFar() - CloudFog.INSIDE;
        if (ownFog) {
            CloudFog.range(fadeIn, fadeOut, gap, clamp ? Float.POSITIVE_INFINITY : game.getDepthFar(), fogStart, fogEnd,
                    Math.max(game.getRenderDistance(), 32f), fog);
            RenderSystem.setShaderFogStart(fog[0]);
            RenderSystem.setShaderFogEnd(fog[1]);
        }
        if (CloudDebug.ON) CloudDebug.drawn(dh != null, RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd(),
                fogStart, fogEnd, height, camY, meshCells);
        if (clamp) org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL32.GL_DEPTH_CLAMP);
        // The far field first, behind the near one: the near field's thinning rim is laid over it, not hidden by it.
        if (reach > 0f && far != null) {
            pose.pushPose();
            pose.translate(farMeshI * CloudReach.CELL + dx - camX, -camY, farMeshJ * CloudReach.CELL + dz - camZ);
            far.bind();
            for (int pass = type == CloudStatus.FANCY ? 0 : 1; pass < 2; pass++) {
                RenderSystem.colorMask(pass == 1, pass == 1, pass == 1, pass == 1);
                far.drawWithShader(pose.last().pose(), projection, RenderSystem.getShader());
            }
            VertexBuffer.unbind();
            pose.popPose();
        }
        if (CloudPass.cullsBack(clamp, type == CloudStatus.FANCY, camY, height + meshLow, height + meshHigh)) RenderSystem.enableCull();
        pose.pushPose();
        // From the field's corner, carried by the wind, to the camera.
        pose.translate(meshI * CELL + dx - camX, meshY - camY, meshJ * CELL + dz - camZ);
        if (clouds != null) {
            clouds.bind();
            // As vanilla does: depth first, then colour, so a cloud's far faces do not show through its near ones.
            for (int pass = type == CloudStatus.FANCY ? 0 : 1; pass < 2; pass++) {
                RenderSystem.colorMask(pass == 1, pass == 1, pass == 1, pass == 1);
                ShaderInstance shader = RenderSystem.getShader();
                clouds.drawWithShader(pose.last().pose(), projection, shader);
            }
            VertexBuffer.unbind();
        }
        RenderSystem.disableCull();
        flashes(pose, projection, dx, dz, height);
        pose.popPose();
        if (clamp) org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL32.GL_DEPTH_CLAMP);
        if (ownFog) {
            RenderSystem.setShaderFogStart(fogStart);
            RenderSystem.setShaderFogEnd(fogEnd);
        }
        RenderSystem.setShaderFogShape(fogShape);
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
        if (TIMED) Timing.end(timedFrom, farShader != null);
        return true;
    }

    /** When the clouds were last drawn (System.nanoTime), in either way; 0 never. */
    private static volatile long drawnAt;

    /**
     * Whether this mod's clouds are on the screen now: drawn within the last second, by the game's cloud call or by the
     * mod's own pass under Distant Horizons. What the overcast grey of the sky and the fog keys on, so that it follows
     * the clouds wherever they are drawn and is gone wherever they are not (the Clouds option off with nothing to stand
     * in for it, a shader pack that leaves clouds out).
     */
    static boolean drawnLately() {
        long at = drawnAt;
        return at != 0L && System.nanoTime() - at < 1_000_000_000L;
    }

    /** When the far field under Distant Horizons was last drawn (System.nanoTime); 0 never. */
    private static volatile long farDrawnAt;

    /** Whether the far field is on the screen now, drawn within the last second (what Overcast greys the horizon less for). */
    static boolean farDrawnLately() {
        long at = farDrawnAt;
        return at != 0L && System.nanoTime() - at < 1_000_000_000L;
    }

    /**
     * For measuring only, with the Java option {@code -Dfts.cloudTiming=true}: what drawing the clouds costs, written to
     * the log at DEBUG every two hundred frames drawn, the processor's time and the graphics card's (timer queries read
     * back a few frames late, never waited for). Off, nothing of it runs.
     */
    private static final boolean TIMED = Boolean.getBoolean("fts.cloudTiming");

    private static final class Timing {
        private static final int RING = 4, FRAMES = 200;
        private static final int[] QUERIES = new int[RING];
        private static final boolean[] USED = new boolean[RING];
        private static boolean made, supported;
        private static int slot, frames, gpuRead, own;
        private static long cpu, gpu, cpuMost, since;

        static long begin() {
            if (!made) {
                made = true;
                var caps = org.lwjgl.opengl.GL.getCapabilities();
                supported = caps.OpenGL33 || caps.GL_ARB_timer_query;
                if (supported) org.lwjgl.opengl.GL15.glGenQueries(QUERIES);
            }
            if (supported) {
                int q = QUERIES[slot];
                if (USED[slot] && org.lwjgl.opengl.GL15.glGetQueryObjecti(q, org.lwjgl.opengl.GL15.GL_QUERY_RESULT_AVAILABLE) != 0) {
                    gpu += org.lwjgl.opengl.GL33.glGetQueryObjecti64(q, org.lwjgl.opengl.GL15.GL_QUERY_RESULT);
                    gpuRead++;
                }
                org.lwjgl.opengl.GL15.glBeginQuery(org.lwjgl.opengl.GL33.GL_TIME_ELAPSED, q);
                USED[slot] = true;
            }
            return System.nanoTime();
        }

        static void end(long from, boolean ownPass) {
            long took = System.nanoTime() - from;
            if (supported) {
                org.lwjgl.opengl.GL15.glEndQuery(org.lwjgl.opengl.GL33.GL_TIME_ELAPSED);
                slot = (slot + 1) % RING;
            }
            cpu += took;
            cpuMost = Math.max(cpuMost, took);
            if (ownPass) own++;
            if (since == 0L) since = from;
            if (++frames < FRAMES) return;
            long now = System.nanoTime();
            // The frame rate over the same frames, from the clouds' own calls (one a frame while they are drawn).
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.debug(
                    "Cloud timing over {} frames ({} from the own pass under Distant Horizons): processor {} ms a frame (most {} ms), graphics card {} ms a frame ({} read), {} frames a second",
                    frames, own, String.format(java.util.Locale.ROOT, "%.3f", cpu / 1.0e6 / frames),
                    String.format(java.util.Locale.ROOT, "%.3f", cpuMost / 1.0e6),
                    gpuRead > 0 ? String.format(java.util.Locale.ROOT, "%.3f", gpu / 1.0e6 / gpuRead) : "-", gpuRead,
                    String.format(java.util.Locale.ROOT, "%.1f", frames * 1.0e9 / Math.max(1L, now - since)));
            since = now;
            frames = own = gpuRead = 0;
            cpu = gpu = cpuMost = 0L;
        }
    }

    /** Works out the cloud field round the camera: which cells hold cloud, how low its underside, how high its top. */
    private void sampleGrid(int i0, int j0, long now, double dx, double dz) {
        boolean moved = i0 != gridI || j0 != gridJ;
        gridI = i0;
        gridJ = j0;
        sampledAt = now;
        float[] cell = new float[5];
        // Built again only if the field has changed enough to see: sampled every two seconds, a still sky was built
        // again every two seconds all the same.
        // Against the field the mesh was last built from, so a slow drift adds up and is built in its turn.
        boolean changed = moved;
        for (int j = 0; j < N; j++) {
            for (int i = 0; i < N; i++) {
                int k = j * N + i;
                cell(i0 + i, j0 + j, now, dx, dz, sample, cell);
                if (!changed && (Float.isNaN(base[k]) != Float.isNaN(cell[0]) || Math.abs(base[k] - cell[0]) > 0.25f
                        || Math.abs(top[k] - cell[1]) > 0.25f || Math.abs(dark[k] - cell[2]) > 0.02f
                        || Math.abs(wet[k] - cell[3]) > 0.02f || Math.abs(bolt[k] - cell[4]) > 0.02f)) changed = true;
                nextBase[k] = cell[0];
                nextTop[k] = cell[1];
                nextDark[k] = cell[2];
                nextWet[k] = cell[3];
                nextBolt[k] = cell[4];
            }
        }
        if (!changed) return;
        System.arraycopy(nextBase, 0, base, 0, base.length);
        System.arraycopy(nextTop, 0, top, 0, top.length);
        System.arraycopy(nextDark, 0, dark, 0, dark.length);
        System.arraycopy(nextWet, 0, wet, 0, wet.length);
        System.arraycopy(nextBolt, 0, bolt, 0, bolt.length);
        remesh = true;
    }

    /** Where the player stands and the storm's rain on their ground, set each tick (see {@link #local}). */
    private static volatile double localX, localZ;
    private static volatile float localRain;
    /** How far round the player their rain closes the sky, in full and then thinning out, in blocks. */
    private static final double LOCAL_FULL = 64, LOCAL_REACH = 160;

    /** The player's place and the storm's rain over it, for the sky drawn round them. */
    static void local(double x, double z, float rain) {
        localX = x;
        localZ = z;
        localRain = rain;
    }

    /** The player's rain as it closes the sky at a place: all of it near them, none past {@link #LOCAL_REACH}. */
    private static float localRain(double x, double z) {
        float r = localRain;
        if (r < Overcast.RAIN_SEEN) return 0f;
        double d = Math.hypot(x - localX, z - localZ);
        if (d <= LOCAL_FULL) return r;
        if (d >= LOCAL_REACH) return 0f;
        double t = 1.0 - (d - LOCAL_FULL) / (LOCAL_REACH - LOCAL_FULL);
        return (float) (r * t * t * (3 - 2 * t));
    }

    /** The cover and darkness of the cell being worked out; cells are worked out on the client's one thread. */
    private static final float[] DECK = new float[2];

    /**
     * One cell of the field: {@code out[0]} its underside and {@code out[1]} its top over the cloud height (NaN where the
     * sky is clear), {@code out[2]} how dark; and {@code out[3]} the rain and {@code out[4]} the thunder there, as they
     * grey its colour past the player's own (Overcast#stormTint, round 386), none round the player, where their own rain
     * closes the sky ({@link #localRain}) and the game's colour is already theirs. {@code sample} needs room for five.
     */
    private static void cell(int fi, int fj, long now, double dx, double dz, float[] sample, float[] out) {
        cell(fi, fj, fi * CELL + CELL / 2.0 + dx, fj * CELL + CELL / 2.0 + dz, now, sample, out);
    }

    /** One cell as {@link #cell(int, int, long, double, double, float[], float[])}, its sky read at {@code x}, {@code z}. */
    private static void cell(int fi, int fj, double x, double z, long now, float[] sample, float[] out) {
        ClientSky.sample(x, z, now, sample);
        float tower = sample[2];
        // The rain falling on the player closes the sky over them, whatever the storms' outline says: the server rains
        // more on a mountain's windward side than in a storm's middle, and on a ridge at a storm's edge it rained
        // through a broken sky (Overcast.deck, which the sky's colour under the deck reads too).
        float local = localRain(x, z);
        Overcast.deck(sample[0], sample[1], local, DECK);
        float cover = DECK[0], d = DECK[1];
        float n = noise(fi, fj);
        // The noise's spread is about 0.15 round a half: this share of the cells falls under the line.
        float line = 0.5f + 0.088f * (float) Math.log(cover / (1f - cover));
        // Over the rain there is no gap: a cell the noise would leave open is still a thin cloud there.
        boolean raining = sample[3] > 0.02f || local >= Overcast.RAIN_SEEN;
        if (n >= line && !raining) {
            out[0] = out[1] = Float.NaN;
            out[2] = out[3] = out[4] = 0;
            return;
        }
        float depth = Math.max((line - n) / 0.15f, raining ? 0.3f : 0f);
        // A storm's underside hangs a little lower, in soft lumps; a fair-weather cloud's is flat. Its thickness is near
        // vanilla's (CloudCell).
        out[0] = -8f * d - smoothNoise(fi / 3f, fj / 3f, 57) * 3f * d;
        out[1] = out[0] + CloudCell.thickness(depth, d, tower);
        out[2] = d;
        // A storm seen from outside it, from clear air or a lighter rain, is greyed as its own rain and thunder would grey
        // the clouds over a player under it: a far storm is then as dark as the deck is from under it. Its rain reaches
        // only part way out, and its outer cloud, left white, stood as a white wall in front of its dark middle: so its
        // darkness counts as rain, and a thunderstorm's towering as thunder, out to its cloud's own edge.
        float away = 1f - nearPlayer(x, z);
        out[3] = Math.max(sample[3], sample[4]) * away;
        out[4] = tower * away;
    }

    /** How near a place is to the player, 1 where their rain closes the sky in full, 0 past {@link #LOCAL_REACH}. */
    private static float nearPlayer(double x, double z) {
        double d = Math.hypot(x - localX, z - localZ);
        if (d <= LOCAL_FULL) return 1f;
        if (d >= LOCAL_REACH) return 0f;
        double t = 1.0 - (d - LOCAL_FULL) / (LOCAL_REACH - LOCAL_FULL);
        return (float) (t * t * (3 - 2 * t));
    }

    /**
     * The cloud over a place as drawn: {@code out[0]} its underside and {@code out[1]} its top, in world height; false where
     * the sky over it is clear, or the clouds are not this mod's.
     */
    static boolean deckAt(ClientLevel level, double x, double z, float partial, float[] out) {
        float height = level.effects().getCloudHeight();
        if (Float.isNaN(height) || !ClientSky.ready()) return false;
        double dx = ClientSky.driftX(partial), dz = ClientSky.driftZ(partial);
        float[] sample = new float[5], cell = new float[5];
        cell(Mth.floor((x - dx) / CELL), Mth.floor((z - dz) / CELL), level.getGameTime(), dx, dz, sample, cell);
        if (Float.isNaN(cell[0])) return false;
        out[0] = height + cell[0];
        out[1] = height + cell[1];
        return true;
    }

    /** Builds the clouds' mesh from the cell {@code ci}, {@code cj} and the height {@code cy}. */
    private void mesh(int ci, int cj, int cy, float height, Vec3 color, CloudStatus type) {
        meshI = ci;
        meshJ = cj;
        meshY = cy;
        meshHeight = height;
        meshColor = color;
        meshType = type;
        remesh = false;
        meshLow = Float.POSITIVE_INFINITY;
        meshHigh = Float.NEGATIVE_INFINITY;
        int count = 0;
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        float r = (float) color.x, g = (float) color.y, bl = (float) color.z;
        boolean fancy = type == CloudStatus.FANCY;
        float lift = height - cy;
        // How many cells round each corner hold cloud, for the patches' soft rims (CloudCell.edgeAlpha).
        byte[] fill = new byte[(N + 1) * (N + 1)];
        for (int j = 0; j < N; j++) {
            for (int i = 0; i < N; i++) {
                int k = j * N + i;
                if (Float.isNaN(base[k]) || !CloudRim.keeps(i - R, j - R, R)) continue;
                fill[j * (N + 1) + i]++;
                fill[j * (N + 1) + i + 1]++;
                fill[(j + 1) * (N + 1) + i]++;
                fill[(j + 1) * (N + 1) + i + 1]++;
            }
        }
        corners = fill;
        float outside = Overcast.fromOutside(rainOver, thunderOver);
        for (int j = 0; j < N; j++) {
            for (int i = 0; i < N; i++) {
                int k = j * N + i;
                if (Float.isNaN(base[k]) || !CloudRim.keeps(i - R, j - R, R)) continue;
                float x0 = (gridI + i - ci) * CELL, x1 = x0 + CELL, z0 = (gridJ + j - cj) * CELL, z1 = z0 + CELL;
                float y0 = lift + base[k], y1 = lift + top[k], d = dark[k];
                count++;
                meshLow = Math.min(meshLow, base[k]);
                meshHigh = Math.max(meshHigh, top[k]);
                float a = Math.min(1f, 0.85f + 0.2f * d);
                // Its underside the darker the more cloud above it.
                // Shaded as a deck of the old thickness at the least, so that the underside matches the sky's grey under
                // it (Overcast.deckShade) now the cells are thin.
                float under = Overcast.underShade(d, Math.max(y1 - y0, 20f)), over = 1f - 0.4f * d;
                // A storm's sides are nearly as dark as its underside: it is one dark mass, not a lit box.
                float sideX = Mth.lerp(d, 0.9f, under + 0.05f), sideZ = Mth.lerp(d, 0.82f, under + 0.03f);
                // Its underside and sides greyed by its own rain past the player's; its sunlit top is left white.
                Overcast.stormTint(r, g, bl, wet[k] * outside, rainOver, bolt[k] * outside, thunderOver, tint);
                float sr = tint[0], sg = tint[1], sb = tint[2];
                quad(b, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, sr * under, sg * under, sb * under, a, 0, -1, 0);
                if (!fancy) continue;
                quad(b, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, r * over, g * over, bl * over, a, 0, 1, 0);
                side(b, i - 1, j, k, lift, x0, z0, x0, z1, sr * sideX, sg * sideX, sb * sideX, a, -1, 0);
                side(b, i + 1, j, k, lift, x1, z1, x1, z0, sr * sideX, sg * sideX, sb * sideX, a, 1, 0);
                side(b, i, j - 1, k, lift, x1, z0, x0, z0, sr * sideZ, sg * sideZ, sb * sideZ, a, 0, -1);
                side(b, i, j + 1, k, lift, x0, z1, x1, z1, sr * sideZ, sg * sideZ, sb * sideZ, a, 0, 1);
            }
        }
        corners = null;
        if (clouds != null) clouds.close();
        clouds = null;
        meshCells = count;
        if (count == 0) {
            b.end().release();
            return;
        }
        clouds = new VertexBuffer(VertexBuffer.Usage.STATIC);
        clouds.bind();
        clouds.upload(b.end());
        VertexBuffer.unbind();
    }

    /**
     * Works out the far field round the near one's middle (CloudReach): each far cell as a near cell at its middle would
     * be, its noise read there, so its patches follow the near field's. Cells past {@link CloudReach#CAP} are left clear.
     */
    private void sampleFar(int i0, int j0, long now, double dx, double dz) {
        boolean changed = i0 != farI || j0 != farJ;
        farI = i0;
        farJ = j0;
        farSampledAt = now;
        float[] cell = new float[5];
        int c = CloudReach.CELL;
        float most = CloudReach.CAP + c;
        for (int j = 0; j < FAR_N; j++) {
            for (int i = 0; i < FAR_N; i++) {
                int k = j * FAR_N + i;
                float ox = (i - FAR_R) * c, oz = (j - FAR_R) * c;
                if (ox * ox + oz * oz > most * most) {
                    cell[0] = cell[1] = Float.NaN;
                    cell[2] = cell[3] = cell[4] = 0f;
                } else {
                    int fi = i0 + i, fj = j0 + j;
                    cell(fi * FAR_STEP + FAR_STEP / 2, fj * FAR_STEP + FAR_STEP / 2, fi * c + c / 2.0 + dx, fj * c + c / 2.0 + dz,
                            now, sample, cell);
                }
                if (!changed && (Float.isNaN(farBase[k]) != Float.isNaN(cell[0]) || Math.abs(farBase[k] - cell[0]) > 0.5f
                        || Math.abs(farTop[k] - cell[1]) > 1f || Math.abs(farDark[k] - cell[2]) > 0.03f
                        || Math.abs(farWet[k] - cell[3]) > 0.03f || Math.abs(farBolt[k] - cell[4]) > 0.03f)) changed = true;
                farBase[k] = cell[0];
                farTop[k] = cell[1];
                farDark[k] = cell[2];
                farWet[k] = cell[3];
                farBolt[k] = cell[4];
            }
        }
        if (changed) farRemesh = true;
    }

    /**
     * Builds the far field's mesh from its corner: flat slabs, a tower a tall box, its sides only where a neighbour does
     * not cover them, thickening over the near field's rim and thinning out at {@code reach} (CloudReach#alpha).
     */
    private void meshFar(float reach, float height, Vec3 color, CloudStatus type, boolean above) {
        farMeshI = farI;
        farMeshJ = farJ;
        farMeshGridI = gridI;
        farMeshGridJ = gridJ;
        farMeshReach = reach;
        farMeshHeight = height;
        farMeshColor = color;
        farMeshType = type;
        farMeshAbove = above;
        farRemesh = false;
        int c = CloudReach.CELL, count = 0, kept = 0, greyed = 0;
        float outside = Overcast.fromOutside(rainOver, thunderOver);
        // The fields' middle, blocks from the far field's corner.
        float mx = (gridI + R + 0.5f) * CELL - farI * c, mz = (gridJ + R + 0.5f) * CELL - farJ * c;
        for (int k = 0; k < FAR_N * FAR_N; k++) {
            if (Float.isNaN(farBase[k])) continue;
            float x0 = (k % FAR_N) * c, z0 = (k / FAR_N) * c;
            if (!CloudReach.keeps(x0 - mx, z0 - mz, FAR_INNER, reach)) continue;
            float ox = x0 + c / 2f - mx, oz = z0 + c / 2f - mz;
            farOrder[kept] = k;
            farKey[kept++] = -(ox * ox + oz * oz);
        }
        sortFar(kept);
        // How many far cells round each corner hold cloud, so its patches' rims are as soft as the near field's.
        byte[] fill = new byte[(FAR_N + 1) * (FAR_N + 1)];
        for (int k = 0; k < FAR_N * FAR_N; k++) {
            if (Float.isNaN(farBase[k])) continue;
            int at = (k / FAR_N) * (FAR_N + 1) + k % FAR_N;
            fill[at]++;
            fill[at + 1]++;
            fill[at + FAR_N + 1]++;
            fill[at + FAR_N + 2]++;
        }
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        float r = (float) color.x, g = (float) color.y, bl = (float) color.z;
        boolean fancy = type == CloudStatus.FANCY;
        // Past the far plane the far cells' depth is clamped to it, all alike, so the depth cannot tell their faces apart:
        // they are laid from the furthest to the nearest, each over the ones behind it, and only the faces turned to the
        // camera are laid at all (the camera is never more than a few near cells off the fields' middle). Laid in any
        // order, a storm's light tops showed through its dark sides.
        float slack = 5f * CELL;
        for (int n = 0; n < kept; n++) {
            int k = farOrder[n], i = k % FAR_N, j = k / FAR_N;
            {
                float x0 = i * c, x1 = x0 + c, z0 = j * c, z1 = z0 + c;
                float a00 = CloudReach.alpha(x0 - mx, z0 - mz, FAR_INNER, RIM, reach), a10 = CloudReach.alpha(x1 - mx, z0 - mz, FAR_INNER, RIM, reach);
                float a11 = CloudReach.alpha(x1 - mx, z1 - mz, FAR_INNER, RIM, reach), a01 = CloudReach.alpha(x0 - mx, z1 - mz, FAR_INNER, RIM, reach);
                if (Math.max(Math.max(a00, a10), Math.max(a11, a01)) < 0.1f) continue;
                int at = j * (FAR_N + 1) + i;
                a00 *= CloudCell.edgeAlpha(fill[at]);
                a10 *= CloudCell.edgeAlpha(fill[at + 1]);
                a01 *= CloudCell.edgeAlpha(fill[at + FAR_N + 1]);
                a11 *= CloudCell.edgeAlpha(fill[at + FAR_N + 2]);
                float y0 = height + farBase[k], y1 = height + farTop[k], d = farDark[k];
                float a = Math.min(1f, 0.85f + 0.2f * d);
                float under = Overcast.underShade(d, Math.max(y1 - y0, 20f)), over = 1f - 0.4f * d;
                float sideX = Mth.lerp(d, 0.9f, under + 0.05f), sideZ = Mth.lerp(d, 0.82f, under + 0.03f);
                count++;
                // As in the near field: underside and sides greyed by the cell's own rain and thunder, the top left white.
                Overcast.stormTint(r, g, bl, farWet[k] * outside, rainOver, farBolt[k] * outside, thunderOver, tint);
                float sr = tint[0], sg = tint[1], sb = tint[2];
                if (farWet[k] * outside > rainOver || farBolt[k] * outside > thunderOver) greyed++;
                if (!above || !fancy) farQuad(b, x0, y0, z0, a * a00, x1, y0, z0, a * a10, x1, y0, z1, a * a11, x0, y0, z1, a * a01,
                        sr * under, sg * under, sb * under, 0, -1, 0);
                if (!fancy) continue;
                if (above) farQuad(b, x0, y1, z1, a * a01, x1, y1, z1, a * a11, x1, y1, z0, a * a10, x0, y1, z0, a * a00,
                        r * over, g * over, bl * over, 0, 1, 0);
                if (mx < x0 + slack) farSide(b, i - 1, j, k, height, x0, z0, a * a00, x0, z1, a * a01, sr * sideX, sg * sideX, sb * sideX, -1, 0);
                if (mx > x1 - slack) farSide(b, i + 1, j, k, height, x1, z1, a * a11, x1, z0, a * a10, sr * sideX, sg * sideX, sb * sideX, 1, 0);
                if (mz < z0 + slack) farSide(b, i, j - 1, k, height, x1, z0, a * a10, x0, z0, a * a00, sr * sideZ, sg * sideZ, sb * sideZ, 0, -1);
                if (mz > z1 - slack) farSide(b, i, j + 1, k, height, x0, z1, a * a01, x1, z1, a * a11, sr * sideZ, sg * sideZ, sb * sideZ, 0, 1);
            }
        }
        if (far != null) far.close();
        far = null;
        if (TIMED) com.jeladastudios.ftsgeology.GeysersMod.LOGGER.debug("Far clouds built: reach {} blocks, {} cells ({} greyed by their storm, rain {} thunder {} over the player)",
                (int) reach, count, greyed, String.format(java.util.Locale.ROOT, "%.2f", rainOver), String.format(java.util.Locale.ROOT, "%.2f", thunderOver));
        if (count == 0) {
            b.end().release();
            return;
        }
        far = new VertexBuffer(VertexBuffer.Usage.STATIC);
        far.bind();
        far.upload(b.end());
        VertexBuffer.unbind();
    }

    /** Sorts the first {@code n} kept far cells by their keys, smallest first (the furthest, keyed by minus their distance). */
    private void sortFar(int n) {
        // Insertion into runs of a shell sort: some thousand cells, a few times a minute at most.
        for (int gap = n / 2; gap > 0; gap /= 2) {
            for (int i = gap; i < n; i++) {
                float key = farKey[i];
                int k = farOrder[i], j = i;
                while (j >= gap && farKey[j - gap] > key) {
                    farKey[j] = farKey[j - gap];
                    farOrder[j] = farOrder[j - gap];
                    j -= gap;
                }
                farKey[j] = key;
                farOrder[j] = k;
            }
        }
    }

    /**
     * A far cell's side towards a neighbour, as in the near field ({@link #side}): all of it where the neighbour is clear,
     * else what stands above its top and what hangs below its underside. Without the lower part the thin cells of a far
     * storm, whose undersides hang at different heights, showed the sky in stripes between them.
     */
    private void farSide(BufferBuilder b, int ni, int nj, int k, float height, float xa, float za, float aa, float xb, float zb,
                         float ab, float r, float g, float bl, float nx, float nz) {
        float y0 = farBase[k], y1 = farTop[k];
        if (ni >= 0 && ni < FAR_N && nj >= 0 && nj < FAR_N) {
            int n = nj * FAR_N + ni;
            if (!Float.isNaN(farBase[n])) {
                if (farBase[n] > y0) farSpan(b, height, y0, Math.min(y1, farBase[n]), xa, za, aa, xb, zb, ab, r, g, bl, nx, nz);
                if (farTop[n] >= y1) return;
                y0 = Math.max(y0, farTop[n]);
            }
        }
        farSpan(b, height, y0, y1, xa, za, aa, xb, zb, ab, r, g, bl, nx, nz);
    }

    /** A strip of a far cell's side from {@code y0} up to {@code y1} over the clouds' height, darker low down. */
    private static void farSpan(BufferBuilder b, float height, float y0, float y1, float xa, float za, float aa, float xb, float zb,
                                float ab, float r, float g, float bl, float nx, float nz) {
        if (y1 <= y0) return;
        y0 += height;
        y1 += height;
        float foot = 0.78f;
        b.vertex(xa, y0, za).uv(0.5f, 0.5f).color(r * foot, g * foot, bl * foot, aa).normal(nx, 0, nz).endVertex();
        b.vertex(xb, y0, zb).uv(0.5f, 0.5f).color(r * foot, g * foot, bl * foot, ab).normal(nx, 0, nz).endVertex();
        b.vertex(xb, y1, zb).uv(0.5f, 0.5f).color(r, g, bl, ab).normal(nx, 0, nz).endVertex();
        b.vertex(xa, y1, za).uv(0.5f, 0.5f).color(r, g, bl, aa).normal(nx, 0, nz).endVertex();
    }

    private static void farQuad(BufferBuilder b, float x0, float y0, float z0, float a0, float x1, float y1, float z1, float a1,
                                float x2, float y2, float z2, float a2, float x3, float y3, float z3, float a3,
                                float r, float g, float bl, float nx, float ny, float nz) {
        b.vertex(x0, y0, z0).uv(0.5f, 0.5f).color(r, g, bl, a0).normal(nx, ny, nz).endVertex();
        b.vertex(x1, y1, z1).uv(0.5f, 0.5f).color(r, g, bl, a1).normal(nx, ny, nz).endVertex();
        b.vertex(x2, y2, z2).uv(0.5f, 0.5f).color(r, g, bl, a2).normal(nx, ny, nz).endVertex();
        b.vertex(x3, y3, z3).uv(0.5f, 0.5f).color(r, g, bl, a3).normal(nx, ny, nz).endVertex();
    }

    /**
     * A cell's side towards a neighbour, where the neighbour does not cover it: all of it, or above the neighbour's top,
     * and below the neighbour's underside where this cell hangs lower (else the lumpy underside of a storm shows the sky
     * through thin cracks between its cells).
     */
    private void side(BufferBuilder b, int ni, int nj, int k, float lift, float xa, float za, float xb, float zb,
                      float r, float g, float bl, float a, float nx, float nz) {
        float y0 = base[k], y1 = top[k];
        if (ni >= 0 && ni < N && nj >= 0 && nj < N) {
            int n = nj * N + ni;
            if (!Float.isNaN(base[n])) {
                if (base[n] > y0) span(b, lift, y0, Math.min(y1, base[n]), xa, za, xb, zb, r, g, bl, a, nx, nz);
                if (top[n] >= y1) return;
                y0 = Math.max(y0, top[n]);
            }
        }
        span(b, lift, y0, y1, xa, za, xb, zb, r, g, bl, a, nx, nz);
    }

    private void span(BufferBuilder b, float lift, float y0, float y1, float xa, float za, float xb, float zb,
                             float r, float g, float bl, float a, float nx, float nz) {
        if (y1 <= y0) return;
        y0 += lift;
        y1 += lift;
        // Darker low down, where less light reaches: a side shades from its top to its foot.
        float foot = 0.78f;
        float aa = a * rim(xa, za) * soft(xa, za), ab = a * rim(xb, zb) * soft(xb, zb);
        b.vertex(xa, y0, za).uv(0.5f, 0.5f).color(r * foot, g * foot, bl * foot, aa).normal(nx, 0, nz).endVertex();
        b.vertex(xb, y0, zb).uv(0.5f, 0.5f).color(r * foot, g * foot, bl * foot, ab).normal(nx, 0, nz).endVertex();
        b.vertex(xb, y1, zb).uv(0.5f, 0.5f).color(r, g, bl, ab).normal(nx, 0, nz).endVertex();
        b.vertex(xa, y1, za).uv(0.5f, 0.5f).color(r, g, bl, aa).normal(nx, 0, nz).endVertex();
    }

    private void quad(BufferBuilder b, float x0, float y0, float z0, float x1, float y1, float z1, float x2, float y2, float z2,
                             float x3, float y3, float z3, float r, float g, float bl, float a, float nx, float ny, float nz) {
        b.vertex(x0, y0, z0).uv(0.5f, 0.5f).color(r, g, bl, a * rim(x0, z0) * soft(x0, z0)).normal(nx, ny, nz).endVertex();
        b.vertex(x1, y1, z1).uv(0.5f, 0.5f).color(r, g, bl, a * rim(x1, z1) * soft(x1, z1)).normal(nx, ny, nz).endVertex();
        b.vertex(x2, y2, z2).uv(0.5f, 0.5f).color(r, g, bl, a * rim(x2, z2) * soft(x2, z2)).normal(nx, ny, nz).endVertex();
        b.vertex(x3, y3, z3).uv(0.5f, 0.5f).color(r, g, bl, a * rim(x3, z3) * soft(x3, z3)).normal(nx, ny, nz).endVertex();
    }

    /**
     * How much of a cloud's colour its patch's soft rim leaves at a corner of the mesh, blocks from the field's corner
     * (CloudCell.edgeAlpha); all of it outside the building of the mesh (the lightning's glow).
     */
    private float soft(float x, float z) {
        byte[] fill = corners;
        if (fill == null) return 1f;
        int i = Math.round(x / CELL), j = Math.round(z / CELL);
        if (i < 0 || j < 0 || i > N || j > N) return 1f;
        return CloudCell.edgeAlpha(fill[j * (N + 1) + i]);
    }

    /** How much of a cloud's colour is left at a point of the mesh, blocks from the field's corner (CloudRim). */
    private static float rim(float x, float z) {
        return CloudRim.alpha(x - MID, z - MID, RIM, RING);
    }

    /** The lightning inside the clouds: the undersides and tops round each flash lit, added onto the cloud. */
    private void flashes(PoseStack pose, Matrix4f projection, double dx, double dz, float height) {
        var list = ClientSky.flashes();
        if (list.isEmpty() || gridI == Integer.MIN_VALUE) return;
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        int quads = 0;
        float lift = height - meshY;
        for (ClientSky.Flash f : list) {
            float bright = f.now();
            if (bright < 0.05f) continue;
            int fi = Mth.floor((f.x() - dx) / CELL) - gridI, fj = Mth.floor((f.z() - dz) / CELL) - gridJ;
            int reach = 13;
            for (int j = Math.max(0, fj - reach); j <= Math.min(N - 1, fj + reach); j++) {
                for (int i = Math.max(0, fi - reach); i <= Math.min(N - 1, fi + reach); i++) {
                    int k = j * N + i;
                    if (Float.isNaN(base[k]) || !CloudRim.keeps(i - R, j - R, R)) continue;
                    float dist = Mth.sqrt((i - fi) * (i - fi) + (j - fj) * (j - fj)) / reach;
                    if (dist >= 1) continue;
                    float a = bright * (1 - dist) * (1 - dist);
                    float x0 = (gridI + i - meshI) * CELL, x1 = x0 + CELL, z0 = (gridJ + j - meshJ) * CELL, z1 = z0 + CELL;
                    float y0 = lift + base[k] - 0.05f, y1 = lift + top[k] + 0.05f;
                    quad(b, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0.85f, 0.88f, 1f, a, 0, -1, 0);
                    quad(b, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0.85f, 0.88f, 1f, a * 0.6f, 0, 1, 0);
                    quads++;
                }
            }
        }
        if (quads == 0) {
            b.end().release();
            return;
        }
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        RenderSystem.depthMask(false);
        RenderSystem.colorMask(true, true, true, true);
        if (glow == null) glow = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
        glow.bind();
        glow.upload(b.end());
        glow.drawWithShader(pose.last().pose(), projection, RenderSystem.getShader());
        VertexBuffer.unbind();
        RenderSystem.depthMask(true);
    }

    /** The cloud field's noise at a cell, about a half, spread some 0.15: broad patches and their ragged edges. */
    private static float noise(int i, int j) {
        return 0.6f * smoothNoise(i / 7f, j / 7f, 0) + 0.4f * smoothNoise(i / 2.5f, j / 2.5f, 101);
    }

    private static float smoothNoise(float x, float z, int salt) {
        int x0 = Mth.floor(x), z0 = Mth.floor(z);
        float fx = x - x0, fz = z - z0;
        fx = fx * fx * (3 - 2 * fx);
        fz = fz * fz * (3 - 2 * fz);
        float a = lattice(x0 + salt, z0), b = lattice(x0 + 1 + salt, z0), c = lattice(x0 + salt, z0 + 1), d = lattice(x0 + 1 + salt, z0 + 1);
        return Mth.lerp(fz, Mth.lerp(fx, a, b), Mth.lerp(fx, c, d));
    }

    private static float lattice(int x, int z) {
        int h = x * 374761393 + z * 668265263;
        h = (h ^ (h >>> 13)) * 1274126177;
        h ^= h >>> 16;
        return (h & 0xFFFFFF) / (float) 0x1000000;
    }
}
