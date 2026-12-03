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
 * <p>The fog is reckoned from the eye, as a sphere (round 318). On 1.21.1 the cloud shader takes a vertex's distance
 * after the model-view matrix (rendertype_clouds.vsh: {@code fog_distance(ModelViewMat * Position)}), so it is
 * measured from the eye whatever the mesh's origin, the field's corner some 480 blocks off; but the game's fog at this
 * point of the frame is a cylinder's, the further of the distance across and along the camera's own up axis, which
 * tilts with the view: looking up, the ground's stretch and the height swap. As a sphere it is the plain distance from
 * the eye, the same with the camera turned any way, as on Forge (where the cylinder from the corner put every cell past
 * the fog's end, drawn flat in the fog's colour). And the clouds'
 * level is the world's ({@code getCloudHeight}, 320 in the relief and tall worlds by the player's setting): nothing
 * here holds it to be 192.</p>
 *
 * <p>Under Distant Horizons they are drawn from the mod's own pass at the same point of the frame (round 318,
 * {@link CloudPass}): it switches the game's Clouds option off, and the game then never asked for them. There they are
 * drawn with the mod's own copy of the game's cloud shader, which hides a cloud behind the far terrain nearer than it.</p>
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
    private final float[] fog = new float[2];
    private static final ResourceLocation WHITE = ResourceLocation.parse("textures/misc/white.png");

    private VertexBuffer clouds, glow;
    /** The cloud field last worked out: its corner cell, when, and each cell's underside and top over the cloud height (NaN where clear). */
    private int gridI = Integer.MIN_VALUE, gridJ;
    private long sampledAt;
    private final float[] base = new float[N * N], top = new float[N * N], dark = new float[N * N];
    private final float[] nextBase = new float[N * N], nextTop = new float[N * N], nextDark = new float[N * N];
    private final float[] sample = new float[4];
    /** What the mesh was last built for: the field's corner, the clouds' level, the colour and the cloud setting. */
    private int meshI = Integer.MIN_VALUE, meshJ, meshY;
    private float meshHeight;
    private Vec3 meshColor;
    private CloudStatus meshType;
    private boolean remesh;
    private long meshedAt;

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
            RenderSystem.setShader(GameRenderer::getRendertypeCloudsShader);
        }
        RenderSystem.setShaderTexture(0, WHITE);
        FogRenderer.levelFogColor();
        // From the eye, the same whichever way the camera looks (see the class's note): a sphere's distance, not a cylinder's.
        FogShape fogShape = RenderSystem.getShaderFogShape();
        RenderSystem.setShaderFogShape(FogShape.SPHERE);
        // The far cells into the fog over the same stretch of ground at any height of the clouds, brought in by whatever
        // closes the game's fog in (CloudFog). Under water or lava the game's own fog is kept as it is.
        float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
        GameRenderer game = Minecraft.getInstance().gameRenderer;
        boolean ownFog = !ShaderWater.packInUse() && game.getMainCamera().getFluidInCamera() == FogType.NONE;
        if (ownFog) {
            CloudFog.range(FADE_IN, FADE_OUT, (float) Math.abs(height - camY), game.getDepthFar(), fogStart, fogEnd,
                    Math.max(game.getRenderDistance(), 32f), fog);
            RenderSystem.setShaderFogStart(fog[0]);
            RenderSystem.setShaderFogEnd(fog[1]);
        }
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
        flashes(pose, projection, dx, dz, height);
        pose.popPose();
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
        private static long cpu, gpu, cpuMost;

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
            if (++frames < FRAMES) return;
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.debug(
                    "Cloud timing over {} frames ({} from the own pass under Distant Horizons): processor {} ms a frame (most {} ms), graphics card {} ms a frame ({} read)",
                    frames, own, String.format(java.util.Locale.ROOT, "%.3f", cpu / 1.0e6 / frames),
                    String.format(java.util.Locale.ROOT, "%.3f", cpuMost / 1.0e6),
                    gpuRead > 0 ? String.format(java.util.Locale.ROOT, "%.3f", gpu / 1.0e6 / gpuRead) : "-", gpuRead);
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
        float[] cell = new float[3];
        // Built again only if the field has changed enough to see: sampled every two seconds, a still sky was built
        // again every two seconds all the same.
        // Against the field the mesh was last built from, so a slow drift adds up and is built in its turn.
        boolean changed = moved;
        for (int j = 0; j < N; j++) {
            for (int i = 0; i < N; i++) {
                int k = j * N + i;
                cell(i0 + i, j0 + j, now, dx, dz, sample, cell);
                if (!changed && (Float.isNaN(base[k]) != Float.isNaN(cell[0]) || Math.abs(base[k] - cell[0]) > 0.25f
                        || Math.abs(top[k] - cell[1]) > 0.25f || Math.abs(dark[k] - cell[2]) > 0.02f)) changed = true;
                nextBase[k] = cell[0];
                nextTop[k] = cell[1];
                nextDark[k] = cell[2];
            }
        }
        if (!changed) return;
        System.arraycopy(nextBase, 0, base, 0, base.length);
        System.arraycopy(nextTop, 0, top, 0, top.length);
        System.arraycopy(nextDark, 0, dark, 0, dark.length);
        remesh = true;
    }

    /**
     * One cell of the field: {@code out[0]} its underside and {@code out[1]} its top over the cloud height (NaN where the
     * sky is clear), {@code out[2]} how dark.
     */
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
        if (r <= 0.02f) return 0f;
        double d = Math.hypot(x - localX, z - localZ);
        if (d <= LOCAL_FULL) return r;
        if (d >= LOCAL_REACH) return 0f;
        double t = 1.0 - (d - LOCAL_FULL) / (LOCAL_REACH - LOCAL_FULL);
        return (float) (r * t * t * (3 - 2 * t));
    }

    /** The cover and darkness of the cell being worked out; cells are worked out on the client's one thread. */
    private static final float[] DECK = new float[2];

    private static void cell(int fi, int fj, long now, double dx, double dz, float[] sample, float[] out) {
        double x = fi * CELL + CELL / 2.0 + dx, z = fj * CELL + CELL / 2.0 + dz;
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
        boolean raining = sample[3] > 0.02f || local > 0.02f;
        if (n >= line && !raining) {
            out[0] = out[1] = Float.NaN;
            out[2] = 0;
            return;
        }
        float depth = Math.max((line - n) / 0.15f, raining ? 0.3f : 0f);
        // Fair-weather heaps rise in domes; a low's deck is thick and flat-bottomed; a thunderstorm towers.
        float thick = (d > 0.35f ? 10f + 12f * depth : 6f + 13f * depth) + tower * 60f * Math.min(depth, 2f);
        // A storm's underside hangs a little lower, in soft lumps; a fair-weather cloud's is flat.
        out[0] = -8f * d - smoothNoise(fi / 3f, fj / 3f, 57) * 3f * d;
        out[1] = out[0] + Math.min(thick, 140f);
        out[2] = d;
    }

    /**
     * The cloud over a place as drawn: {@code out[0]} its underside and {@code out[1]} its top, in world height; false where
     * the sky over it is clear, or the clouds are not this mod's.
     */
    static boolean deckAt(ClientLevel level, double x, double z, float partial, float[] out) {
        float height = level.effects().getCloudHeight();
        if (Float.isNaN(height) || !ClientSky.ready()) return false;
        double dx = ClientSky.driftX(partial), dz = ClientSky.driftZ(partial);
        float[] sample = new float[4], cell = new float[3];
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
        int count = 0;
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        float r = (float) color.x, g = (float) color.y, bl = (float) color.z;
        boolean fancy = type == CloudStatus.FANCY;
        float lift = height - cy;
        for (int j = 0; j < N; j++) {
            for (int i = 0; i < N; i++) {
                int k = j * N + i;
                if (Float.isNaN(base[k])) continue;
                float x0 = (gridI + i - ci) * CELL, x1 = x0 + CELL, z0 = (gridJ + j - cj) * CELL, z1 = z0 + CELL;
                float y0 = lift + base[k], y1 = lift + top[k], d = dark[k];
                count++;
                float a = Math.min(1f, 0.85f + 0.2f * d);
                // Its underside the darker the more cloud above it.
                float under = Overcast.underShade(d, y1 - y0), over = 1f - 0.4f * d;
                // A storm's sides are nearly as dark as its underside: it is one dark mass, not a lit box.
                float sideX = Mth.lerp(d, 0.9f, under + 0.05f), sideZ = Mth.lerp(d, 0.82f, under + 0.03f);
                quad(b, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, r * under, g * under, bl * under, a, 0, -1, 0);
                if (!fancy) continue;
                quad(b, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, r * over, g * over, bl * over, a, 0, 1, 0);
                side(b, i - 1, j, k, lift, x0, z0, x0, z1, r * sideX, g * sideX, bl * sideX, a, -1, 0);
                side(b, i + 1, j, k, lift, x1, z1, x1, z0, r * sideX, g * sideX, bl * sideX, a, 1, 0);
                side(b, i, j - 1, k, lift, x1, z0, x0, z0, r * sideZ, g * sideZ, bl * sideZ, a, 0, -1);
                side(b, i, j + 1, k, lift, x0, z1, x1, z1, r * sideZ, g * sideZ, bl * sideZ, a, 0, 1);
            }
        }
        if (clouds != null) clouds.close();
        clouds = null;
        if (count == 0) {
            { com.mojang.blaze3d.vertex.MeshData m = b.build(); if (m != null) m.close(); }
            return;
        }
        clouds = new VertexBuffer(VertexBuffer.Usage.STATIC);
        clouds.bind();
        clouds.upload(b.buildOrThrow());
        VertexBuffer.unbind();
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

    private static void span(BufferBuilder b, float lift, float y0, float y1, float xa, float za, float xb, float zb,
                             float r, float g, float bl, float a, float nx, float nz) {
        if (y1 <= y0) return;
        y0 += lift;
        y1 += lift;
        // Darker low down, where less light reaches: a side shades from its top to its foot.
        float foot = 0.78f;
        b.addVertex(xa, y0, za).setUv(0.5f, 0.5f).setColor(r * foot, g * foot, bl * foot, a).setNormal(nx, 0, nz);
        b.addVertex(xb, y0, zb).setUv(0.5f, 0.5f).setColor(r * foot, g * foot, bl * foot, a).setNormal(nx, 0, nz);
        b.addVertex(xb, y1, zb).setUv(0.5f, 0.5f).setColor(r, g, bl, a).setNormal(nx, 0, nz);
        b.addVertex(xa, y1, za).setUv(0.5f, 0.5f).setColor(r, g, bl, a).setNormal(nx, 0, nz);
    }

    private static void quad(BufferBuilder b, float x0, float y0, float z0, float x1, float y1, float z1, float x2, float y2, float z2,
                             float x3, float y3, float z3, float r, float g, float bl, float a, float nx, float ny, float nz) {
        b.addVertex(x0, y0, z0).setUv(0.5f, 0.5f).setColor(r, g, bl, a).setNormal(nx, ny, nz);
        b.addVertex(x1, y1, z1).setUv(0.5f, 0.5f).setColor(r, g, bl, a).setNormal(nx, ny, nz);
        b.addVertex(x2, y2, z2).setUv(0.5f, 0.5f).setColor(r, g, bl, a).setNormal(nx, ny, nz);
        b.addVertex(x3, y3, z3).setUv(0.5f, 0.5f).setColor(r, g, bl, a).setNormal(nx, ny, nz);
    }

    /** The lightning inside the clouds: the undersides and tops round each flash lit, added onto the cloud. */
    private void flashes(PoseStack pose, Matrix4f projection, double dx, double dz, float height) {
        var list = ClientSky.flashes();
        if (list.isEmpty() || gridI == Integer.MIN_VALUE) return;
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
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
                    if (Float.isNaN(base[k])) continue;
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
            { com.mojang.blaze3d.vertex.MeshData m = b.build(); if (m != null) m.close(); }
            return;
        }
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        RenderSystem.depthMask(false);
        RenderSystem.colorMask(true, true, true, true);
        if (glow == null) glow = new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
        glow.bind();
        glow.upload(b.buildOrThrow());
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
