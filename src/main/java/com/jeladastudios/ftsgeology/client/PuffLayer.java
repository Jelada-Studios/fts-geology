package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.client.particle.GeothermalParticles;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntSupplier;

/**
 * A list of smoke puffs drawn after the level, as the caldera preview's bombs lay them (ClientCalderaBombs) and the
 * small eruptions' bombs too (ClientVolcanoBombs): each its own owner's, made, aged and tested for sight by it, and
 * drawn here the one way.
 *
 * <p>The puffs are drawn after the level with the camera's own view, not handed to the particle engine: renderers that
 * cull particles by the chunks in sight (Embeddium) dropped trails hanging over chunks not in view, so a trail broke off
 * as the head turned; and a shader pack's view of the late pass put them in the wrong place. The mist's sprites give
 * them their shape. They are drawn farthest first, so the see-through ones do not flicker as the order they were made
 * in changes. The puffs are the same size in the world however far off they are seen; a puff smaller than a couple of
 * pixels is drawn that big and as much fainter. They are drawn with the mod's own puff shader, which hides them behind
 * Distant Horizons' far terrain where its depth can be read (its own, or the one a shader pack's pipeline keeps), and
 * under a pack behind the level's own depth as well, pixel by pixel. With distance they take the air's haze (PuffHaze),
 * so a trail far off is told from one near by.</p>
 */
final class PuffLayer {

    /** A puff drawn smaller than this many pixels across is drawn this big, and as much fainter as it was smaller. */
    private static final float LEAST_PIXELS = 2f;

    static final class Puff {
        double x, y, z, vx, vy, vz;
        float from, to, hot;
        int age, life, variant;
        /** The wave's darker smoke. */
        boolean dark;
        /** A strike's ring of pale dust, its little shock wave, seen from afar. */
        boolean pale;
        /** One of the shower's short streaks, counted apart from the trails. */
        boolean streak;
        /** A bomb's smoke trail, counted apart from the strikes' rings and dust. */
        boolean trail;
        /** How much of it is in sight, as drawn and as last tested. */
        float vis = 1, seen = 1;
        /**
         * Its bomb's best sight so far (that array at that index), over which a test never raises it: a trail laid
         * while its bomb was hidden shows once the bomb has been seen, and a landing's dust no more than its bomb was.
         */
        float[] capOf;
        int capAt;
        /** How thick it is drawn, of the usual. */
        float strength = 1;
    }

    /** The puffs; their owner ages them and takes the dead out. */
    final List<Puff> puffs = new ArrayList<>();
    /** At most this many at once. */
    private final int most;
    /**
     * The vent the puffs' bombs fly from, for the debug view that colours each puff by the side of it it is on
     * (AshDebug 2048); NaN for none.
     */
    double pivotX = Double.NaN, pivotZ = Double.NaN;
    /** The puffs to draw this frame, farthest first: each its squared distance's bits over its index. */
    private long[] order = new long[0];

    PuffLayer(int most) {
        this.most = most;
    }

    int most() {
        return most;
    }

    /** A new puff, or null with the list full. */
    Puff add(double x, double y, double z, RandomSource rng, float from, float to, int life, float hot, double spread) {
        if (puffs.size() >= most) return null;
        Puff p = new Puff();
        p.x = x;
        p.y = y;
        p.z = z;
        p.vx = (rng.nextDouble() - 0.5) * spread * from;
        p.vy = 0.015 * from;
        p.vz = (rng.nextDouble() - 0.5) * spread * from;
        p.from = from;
        p.to = to;
        p.hot = hot;
        p.life = life;
        p.variant = rng.nextInt(6);
        puffs.add(p);
        return p;
    }

    /**
     * A tick of every puff, as the caldera's bombs age theirs: older, moved on and slowed, its sight faded towards what
     * was last found; one past its life taken out.
     */
    void step() {
        for (int i = puffs.size() - 1; i >= 0; i--) {
            Puff p = puffs.get(i);
            if (++p.age >= p.life) {
                puffs.set(i, puffs.get(puffs.size() - 1));
                puffs.remove(puffs.size() - 1);
                continue;
            }
            p.x += p.vx;
            p.y += p.vy;
            p.z += p.vz;
            p.vx *= 0.92;
            p.vy *= 0.92;
            p.vz *= 0.92;
            p.vis = ClientCalderaBombs.fade(p.vis, p.seen);
        }
    }

    // === The eye the sight lines are drawn from =====================================================================

    private static double groundEye = Double.NaN;
    private static int airTicks;
    private static long eyeTick = Long.MIN_VALUE;
    private static Vec3 eyeNow;

    /**
     * The eye the bombs' sight lines are drawn from: on the ground, the camera's; in a jump (a short time in the air,
     * not far over where the player last stood), the last eye on the ground at the camera's x and z, so a jump does not
     * lift the lines over a hill and back; in a long fall or flight, the camera's. Worked out once a game tick, however
     * many ask for it.
     */
    static Vec3 sightEye(Vec3 eye, long gameTime) {
        if (gameTime == eyeTick && eyeNow != null) return eyeNow;
        eyeTick = gameTime;
        net.minecraft.client.player.LocalPlayer player = net.minecraft.client.Minecraft.getInstance().player;
        boolean steady = player == null || player.onGround() || player.isInWater() || player.getAbilities().flying
                || player.isPassenger();
        if (steady) {
            groundEye = eye.y;
            airTicks = 0;
            return eyeNow = eye;
        }
        airTicks++;
        if (!Double.isNaN(groundEye) && airTicks <= 30 && Math.abs(eye.y - groundEye) <= 2) {
            return eyeNow = new Vec3(eye.x, groundEye, eye.z);
        }
        return eyeNow = eye;
    }

    /** Forgets the eye on the ground: a scene ended or the player left. */
    static void forgetEye() {
        groundEye = Double.NaN;
        airTicks = 0;
        eyeTick = Long.MIN_VALUE;
        eyeNow = null;
    }

    // === Drawing ====================================================================================================

    /** As {@link #render(Camera, Matrix4f, float, float, IntSupplier)}, the level's depth already in hand. */
    void render(Camera camera, Matrix4f projection, float partial, float daylight, int sceneDepth) {
        render(camera, projection, partial, daylight, () -> sceneDepth);
    }

    /**
     * Draws the puffs, after the level, with the camera's own turn and the level's projection: the view the ash cloud
     * is drawn with too, whatever a shader pack does to the late pass. Farthest first, the ones beyond the level's
     * far plane before the rest, so each see-through puff is laid over what is behind it.
     *
     * @param daylight   how much the sun lights the smoke, 0 to 1
     * @param sceneDepth the level's depth as drawn (ClientCalderaPreview's snapshot of it), asked for only where it is
     *                   read: with Distant Horizons' depth (its far terrain hides a puff only where the game itself drew
     *                   no terrain), and under a shader pack for the test against the level's own depth
     */
    void render(Camera camera, Matrix4f projection, float partial, float daylight, IntSupplier sceneDepth) {
        if (puffs.isEmpty() || GeothermalParticles.mistSprite(0) == null) return;
        Vec3 eye = camera.getPosition();
        Matrix4f view = new Matrix4f()
                .rotationZ((float) Math.toRadians(ClientShake.roll()))
                .rotateX((float) Math.toRadians(camera.getXRot()))
                .rotateY((float) Math.toRadians(camera.getYRot() + 180));
        Vector3f right = camera.rotation().transform(new Vector3f(1, 0, 0));
        Vector3f up = camera.rotation().transform(new Vector3f(0, 1, 0));
        Vector3f look = camera.getLookVector();
        // Lit by the day, and darkened under the ash as the land under it is: in the dark under the umbrella a trail
        // stood out pale against the black.
        float smoke = (0.22f + 0.78f * daylight) * (1 - 0.75f * ClientAshSky.darkness(partial));
        // The game's fog, as it lay on the terrain, where it closes in well short of the render distance (a mist,
        // blindness, a mod's thick fog): as the ash cloud takes it (caldera_cloud.fsh, gameFog). The ordinary fog at
        // the render distance would have washed out every trail past it. Not under a shader pack, whose fog is its own.
        float[] fog = ClientCalderaPreview.fog();
        float reach = net.minecraft.client.Minecraft.getInstance().options.getEffectiveRenderDistance() * 16f;
        float fogThick = ShaderWater.packInUse() || fog[4] <= 0 ? 0
                : 0.85f * (1 - smoothstep(0.2f, 0.35f, fog[4] / Math.max(reach, 1)));
        // Pixels across a block one block ahead: for the puffs too small to draw whole.
        float pixels = projection.m11() * 0.5f * net.minecraft.client.Minecraft.getInstance().getWindow().getHeight();
        // Drawn with the mod's own puff shader, which hides them behind Distant Horizons' far terrain where its depth
        // can be read; under a shader pack with the game's own, as before (the pack replaces it), whose cut-off at a
        // tenth of full alpha drops the faintest: those are kept at that.
        // The mod's own under a pack too, where the pack's stand-in for the game's shader lost the
        // sprite's alpha and drew every puff as a flat grey square.
        boolean own = CalderaCloudShader.puff() != null;
        // Under a shader pack the far terrain's depth is the one the pack's pipeline keeps (OculusDhDepth), as the ash
        // cloud reads it. Without it nothing but the bombs' own sight lines hid a puff behind a far mountain there, a
        // whole puff at a time and some ticks late: trails were drawn down over the cone they had gone behind.
        boolean pack = ShaderWater.packInUse();
        boolean packDepth = pack && !AshDebug.off(512);
        float[] dh = !own ? null
                : pack ? (packDepth && com.jeladastudios.ftsgeology.compat.dh.DhDepth.drawingOn()
                        ? com.jeladastudios.ftsgeology.compat.dh.OculusDhDepth.now() : null)
                : com.jeladastudios.ftsgeology.compat.dh.DhDepth.now();
        // The air's haze with distance, in the fog's colour as the ash cloud takes it; not before the fog is read.
        boolean hazeOn = fog[4] > 0 && !AshDebug.off(1024);
        // The debug view: each puff coloured by the side of the vent it is on, as seen from the eye.
        boolean sides = AshDebug.off(2048) && !Double.isNaN(pivotX);
        double pivotOut = Math.hypot(pivotX - eye.x, pivotZ - eye.z);
        double pivotDx = sides ? (pivotX - eye.x) / Math.max(1e-6, pivotOut) : 0;
        double pivotDz = sides ? (pivotZ - eye.z) / Math.max(1e-6, pivotOut) : 0;
        // The level's projection stops at its far plane, a few chunks past the render distance: puffs beyond it are
        // drawn with the far plane pushed out, and with no depth test (no terrain the game draws stands out there).
        float far = projection.m32() / (projection.m22() + 1);
        float edge = far * 0.9f;
        Matrix4f distant = new Matrix4f(projection);
        // Their depth pinned just short of the far plane: anything the game drew in front of them, a wall, a tree, a
        // hill, still hides them; only where nothing is drawn (the sky) do they show.
        distant.m02(0).m12(0).m22(-0.99999f).m32(0);
        // Farthest first. Those out of sight, behind the eye or behind the ground, are left out.
        if (order.length < puffs.size()) order = new long[puffs.size() + 512];
        int count = 0;
        for (int i = 0; i < puffs.size(); i++) {
            Puff p = puffs.get(i);
            if (p.vis <= 0.01f) continue;
            float x = (float) (p.x + p.vx * partial - eye.x), y = (float) (p.y + p.vy * partial - eye.y);
            float z = (float) (p.z + p.vz * partial - eye.z);
            float d2 = x * x + y * y + z * z;
            // Behind the eye, by more than the puff's own size.
            float ahead = x * look.x + y * look.y + z * look.z;
            if (ahead < -Math.max(p.from, p.to) * 1.5f) continue;
            order[count++] = (long) Float.floatToIntBits(d2) << 32 | i;
        }
        if (count == 0) return;
        Arrays.sort(order, 0, count);
        // The level's depth, only where it is read: with Distant Horizons', and under a pack for the test against the
        // level's own (one snapshot a frame, however many ask). Without it neither test is made.
        int depth = own && (dh != null || packDepth) ? sceneDepth.getAsInt() : 0;
        if (depth <= 0) dh = null;
        boolean sceneTest = packDepth && depth > 0;
        for (int pass = 0; pass < 2; pass++) {
            // The ones beyond the far plane first: they are the farther.
            boolean outer = pass == 0;
            BufferBuilder buffer = Tesselator.getInstance().getBuilder();
            buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            int quads = 0;
            for (int k = count - 1; k >= 0; k--) {
                Puff p = puffs.get((int) order[k]);
                float x = (float) (p.x + p.vx * partial - eye.x), y = (float) (p.y + p.vy * partial - eye.y);
                float z = (float) (p.z + p.vz * partial - eye.z);
                if (x * x + y * y + z * z > edge * edge != outer) continue;
                float t = Math.min(1, (p.age + partial) / p.life);
                float size = Mth.lerp((float) Math.sqrt(t), p.from, p.to);
                float glow = p.hot >= 1 ? 1 : Math.max(0, 1 - t / Math.max(0.001f, p.hot));
                float dist = (float) Math.sqrt(x * x + y * y + z * z);
                // Near the eye the smoke a shade darker, far off hazed (below): near and far trails told apart.
                float tone = (p.dark ? 0.6f : p.pale ? 1.5f : 1f) * (hazeOn ? PuffHaze.shade(dist) : 1f);
                float r = Mth.lerp(glow, 0.46f * smoke * tone, 1.0f);
                float g = Mth.lerp(glow * glow, 0.43f * smoke * tone, 0.62f);
                float b = Mth.lerp(glow * glow, 0.40f * smoke * tone, 0.22f);
                float a = p.hot >= 1 ? 1.0f : 0.62f * (t < 0.45f ? 1 : 1 - (t - 0.45f) / 0.55f);
                a *= p.strength * Mth.clamp(p.vis, 0, 1);
                // A strike's dust close by fades out, its coarse sprite filling the view as flat squares
                // (the game's own smoke is drawn there instead); trails and glowing heads stay.
                if (!p.trail && !p.streak && p.hot < 1) a *= smoothstep(20, 120, dist);
                // The terrain's thick fog is a cylinder: its distance the farther of the level one and the height.
                float f = fogThick <= 0 ? 0 : fogThick * smoothstep(fog[3], Math.max(fog[4], fog[3] + 1),
                        Math.max((float) Math.sqrt(x * x + z * z), Math.abs(y)));
                // The air's haze with distance, toward the same colour: whichever of the two is the more.
                float haze = Math.max(f, hazeOn ? PuffHaze.share(dist, y, glow, pack) : 0);
                if (haze > 0) {
                    r = Mth.lerp(haze, r, fog[0]);
                    g = Mth.lerp(haze, g, fog[1]);
                    b = Mth.lerp(haze, b, fog[2]);
                }
                a *= 1 - f;
                if (hazeOn && p.hot < 1) a *= PuffHaze.alpha(dist, pack);
                if (sides) {
                    // Yellow a bomb's head, green a puff nearer than the vent, red one beyond it.
                    boolean beyond = x * pivotDx + z * pivotDz > pivotOut;
                    r = p.hot >= 1 || beyond ? 1f : 0.1f;
                    g = p.hot >= 1 || !beyond ? 0.9f : 0.1f;
                    b = 0.1f;
                    a = Math.max(a, 0.5f);
                }
                // Too small to draw whole: drawn at the least size, as much fainter.
                float across = 2 * size * pixels / Math.max(1f, dist);
                if (across < LEAST_PIXELS) {
                    float share = Math.max(0.05f, across / LEAST_PIXELS);
                    size /= share;
                    a = own ? a * share * share : Math.max(a * share * share, Math.min(a, 0.12f));
                }
                if (a <= 0.004f) continue;
                TextureAtlasSprite sprite = GeothermalParticles.mistSprite(1 + p.variant * 4 + Math.min(3, (int) (t * 4)));
                float rx = right.x * size, ry = right.y * size, rz = right.z * size;
                float ux = up.x * size, uy = up.y * size, uz = up.z * size;
                buffer.vertex(view, x - rx - ux, y - ry - uy, z - rz - uz).uv(sprite.getU1(), sprite.getV1()).color(r, g, b, a).endVertex();
                buffer.vertex(view, x - rx + ux, y - ry + uy, z - rz + uz).uv(sprite.getU1(), sprite.getV0()).color(r, g, b, a).endVertex();
                buffer.vertex(view, x + rx + ux, y + ry + uy, z + rz + uz).uv(sprite.getU0(), sprite.getV0()).color(r, g, b, a).endVertex();
                buffer.vertex(view, x + rx - ux, y + ry - uy, z + rz - uz).uv(sprite.getU0(), sprite.getV1()).color(r, g, b, a).endVertex();
                quads++;
            }
            if (quads == 0) {
                buffer.end().release();
                continue;
            }
            draw(buffer, outer ? distant : projection, own, dh, depth, sceneTest);
        }
    }

    private static float smoothstep(float a, float b, float x) {
        float t = Mth.clamp((x - a) / (b - a), 0f, 1f);
        return t * t * (3 - 2 * t);
    }

    /**
     * @param own       drawn with the mod's puff shader (else the game's own)
     * @param dh        Distant Horizons' depth (DhDepth.now, or under a shader pack OculusDhDepth.now), its far terrain
     *                  then hiding the puffs behind it; null for none
     * @param sceneTest the level's copied depth tested pixel by pixel in the shader too (under a shader pack)
     */
    private static void draw(BufferBuilder buffer, Matrix4f projection, boolean own, float[] dh, int sceneDepth,
                             boolean sceneTest) {
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);
        PoseStack modelView = RenderSystem.getModelViewStack();
        modelView.pushPose();
        modelView.setIdentity();
        RenderSystem.applyModelViewMatrix();
        net.minecraft.client.renderer.ShaderInstance puff = own ? CalderaCloudShader.puff() : null;
        if (puff != null) {
            // Without Distant Horizons' depth both samplers are the scene's, never read past the switch.
            puff.setSampler("SceneDepth", sceneDepth);
            puff.setSampler("DhDepth", dh != null ? (int) dh[0] : sceneDepth);
            puff.safeGetUniform("DhDepthParams").set(dh != null ? 1f : 0f, dh != null ? dh[1] : 0f,
                    dh != null ? dh[2] : 1f, dh != null ? dh[3] : 0f);
            if (dh != null) puff.safeGetUniform("DhDepthRow").set(dh[4], dh[5], dh[6], dh[7]);
            puff.safeGetUniform("SceneTest").set(sceneTest ? 1f : 0f);
            RenderSystem.setShader(() -> puff);
        } else {
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        }
        RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_PARTICLES);
        // The blending set here kept through the shader's own (CalderaCloudShader.settleBlend).
        CalderaCloudShader.settleBlend();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        try {
            BufferUploader.drawWithShader(buffer.end());
        } finally {
            RenderSystem.enableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
            modelView.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.restoreProjectionMatrix();
        }
    }
}
