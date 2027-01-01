// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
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
 * in changes: last frame's order put right (KeptOrder), and each corner written straight into memory rather than
 * through the game's builder's calls, which together were a millisecond a frame with the caldera's bombs in flight.
 * The puffs are the same size in the world however far off they are seen; a puff smaller than a couple of pixels is
 * drawn that big and as much fainter, and one under a pixel is left out. They are drawn with the mod's own puff shader, which hides them behind
 * Distant Horizons' far terrain where its depth can be read (its own, or the one a shader pack's pipeline keeps), and
 * under a pack behind the level's own depth as well, pixel by pixel. With distance they take the air's haze (PuffHaze),
 * so a trail far off is told from one near by.</p>
 */
final class PuffLayer {

    /**
     * A puff drawn smaller than this many pixels across is drawn this big, and as much fainter as it was smaller; one
     * under a pixel is left out (round 310; before, it too was drawn this big, and far trails were rows of faint beads).
     */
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
         * Its place from the eye this frame and its squared distance, worked out once a frame by the layer drawing it;
         * and the frames it was last seen in and last put in the order (PuffLayer.order).
         */
        float ex, ey, ez, d2;
        int seenStamp, keptStamp;
        /**
         * Its bomb's best sight so far (that array at that index), over which a test never raises it: a trail laid
         * while its bomb was hidden shows once the bomb has been seen, and a landing's dust no more than its bomb was.
         */
        float[] capOf;
        int capAt;
        /**
         * How far it lies behind the eruption's ash or in it, 0 to 1 (CalderaSight.behindCloud): its shader hides so much
         * of it as the ash's picture covers each of its pixels.
         */
        float behind;
        /**
         * One laid anew each tick by a reckoning of its own (BombTrail): its size, its alpha and its glow are what
         * {@code from}, {@code strength} and {@code hot} say, whatever its age.
         */
        boolean laid;
        /** The last pass of its owner's that laid it (BombTrails). */
        int laidAt;
        /** How thick it is drawn, of the usual. */
        float strength = 1;
        /**
         * Its own colour in full daylight, red, green, blue (white steam, grey ash); red under 0 for the bombs' smoke's
         * usual brown-grey.
         */
        float tintR = -1, tintG, tintB;
        /**
         * For an owner that moves its puffs itself (PrecursorPlume): which of its kinds it is, where it set out from,
         * how high it goes, and the wind it drifts with. The bombs' owners leave them be.
         */
        int tag;
        double baseY, top, driftX, driftZ;
    }

    /** The puffs; their owner ages them and takes the dead out. */
    final List<Puff> puffs = new ArrayList<>();
    /** Puffs drawn with them that are laid anew by their owner each tick, no part of what is aged or counted here. */
    List<Puff> laid = List.of();

    private int total() {
        return puffs.size() + laid.size();
    }

    private Puff nth(int i) {
        return i < puffs.size() ? puffs.get(i) : laid.get(i - puffs.size());
    }

    /** The ash's pictures of this frame, {late, sky's} GL textures, for puffs that say they lie behind it; null for none. */
    int[] ash;
    /** At most this many at once. */
    private final int most;
    /**
     * Puffs under a pixel across left out rather than drawn at the least size and fainter, whatever AshDebug says: for
     * an owner whose puffs stand far off by the hundred (PrecursorPlume), where the least size made rows of faint beads.
     */
    boolean dropSubPixel;
    /**
     * The vent the puffs' bombs fly from, for the debug view that colours each puff by the side of it it is on
     * (AshDebug 2048); NaN for none.
     */
    double pivotX = Double.NaN, pivotY = Double.NaN, pivotZ = Double.NaN;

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

    /** As {@link #render(Camera, Matrix4f, float, IntSupplier)}, the level's depth already in hand. */
    void render(Camera camera, Matrix4f projection, float partial, int sceneDepth) {
        render(camera, projection, partial, () -> sceneDepth);
    }

    /**
     * Draws the puffs, after the level, with the camera's own turn and the level's projection: the view the ash cloud
     * is drawn with too, whatever a shader pack does to the late pass. Farthest first, the ones beyond the level's
     * far plane before the rest, so each see-through puff is laid over what is behind it.
     *
     * @param sceneDepth the level's depth as drawn (ClientCalderaPreview's snapshot of it), asked for only where it is
     *                   read: with Distant Horizons' depth (its far terrain hides a puff only where the game itself drew
     *                   no terrain), and under a shader pack for the test against the level's own depth
     */
    void render(Camera camera, Matrix4f projection, float partial, IntSupplier sceneDepth) {
        if (total() == 0 || GeothermalParticles.mistSprite(0) == null) return;
        Vec3 eye = camera.getPosition();
        Matrix4f view = new Matrix4f()
                .rotationZ((float) Math.toRadians(ClientShake.roll()))
                .rotateX((float) Math.toRadians(camera.getXRot()))
                .rotateY((float) Math.toRadians(camera.getYRot() + 180));
        Vector3f right = camera.rotation().transform(new Vector3f(1, 0, 0));
        Vector3f up = camera.rotation().transform(new Vector3f(0, 1, 0));
        Vector3f look = camera.getLookVector();
        // Lit as the ash cloud is (EruptionLight: the sun's height and colour, sunset, the moon, rain and thunder, the
        // sky's colour), and darkened under the ash as the land under it is: in the dark under the umbrella a trail
        // stood out pale against the black.
        net.minecraft.client.multiplayer.ClientLevel level = net.minecraft.client.Minecraft.getInstance().level;
        if (level != null) EruptionLight.update(level, eye, partial);
        float smoke = 1 - 0.75f * ClientAshSky.darkness(partial);
        float lightR = EruptionLight.PUFF[0] * smoke, lightG = EruptionLight.PUFF[1] * smoke,
                lightB = EruptionLight.PUFF[2] * smoke;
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
        float[] landFog = hazeOn && !pack ? com.jeladastudios.ftsgeology.compat.dh.DhDepth.farFog() : null;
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
        // Farthest first. Those out of sight, behind the eye or behind the ground, are left out. Each one's place from
        // the eye worked out once, for the order and for both batches.
        int stamp = ++drawStamp;
        int seen = 0;
        for (int i = 0, all = total(); i < all; i++) {
            Puff p = nth(i);
            if (p.vis <= 0.01f) continue;
            float x = (float) (p.x + p.vx * partial - eye.x), y = (float) (p.y + p.vy * partial - eye.y);
            float z = (float) (p.z + p.vz * partial - eye.z);
            // Behind the eye, by more than the puff's own size.
            float ahead = x * look.x + y * look.y + z * look.z;
            if (ahead < -Math.max(p.from, p.to) * 1.5f) continue;
            p.ex = x;
            p.ey = y;
            p.ez = z;
            p.d2 = x * x + y * y + z * z;
            p.seenStamp = stamp;
            seen++;
        }
        if (seen == 0) {
            forgetOrder();
            return;
        }
        int count = order(seen, stamp, eye);
        // The level's depth, only where it is read: with Distant Horizons', and under a pack for the test against the
        // level's own (one snapshot a frame, however many ask). Without it neither test is made.
        int[] ashSeen = own ? ash : null;
        int depth = own && (dh != null || packDepth || ashSeen != null) ? sceneDepth.getAsInt() : 0;
        if (depth <= 0) ashSeen = null;
        layout(own);
        if (depth <= 0) dh = null;
        boolean sceneTest = packDepth && depth > 0;
        // The smallest left out where under a pixel across (AshDebug 16777216: drawn at the least size, as before).
        boolean dropTiny = dropSubPixel || !AshDebug.off(16_777_216);
        // The camera's right and up as the view turns them, and each puff's middle: its corners are then only sums.
        view.transformDirection(right, VIEW_RIGHT);
        view.transformDirection(up, VIEW_UP);
        Vector3f middle = MIDDLE;
        ensureRoom(count);
        long base = MemoryUtil.memAddress(VERTICES);
        for (int pass = 0; pass < 2; pass++) {
            // The ones beyond the far plane first: they are the farther.
            boolean outer = pass == 0;
            int quads = 0;
            for (int k = count - 1; k >= 0; k--) {
                Puff p = (Puff) kept[k];
                float x = p.ex, y = p.ey, z = p.ez;
                if (p.d2 > edge * edge != outer) continue;
                float t = p.laid ? 0 : Math.min(1, (p.age + partial) / p.life);
                float size = p.laid ? p.from : Mth.lerp((float) Math.sqrt(t), p.from, p.to);
                float dist = (float) Math.sqrt(p.d2);
                // Too small to draw whole: left out under a pixel, else drawn at the least size, as much fainter.
                float across = 2 * size * pixels / Math.max(1f, dist);
                if (dropTiny && across < 1f) continue;
                float glow = p.laid ? Math.min(1, p.hot) : p.hot >= 1 ? 1 : Math.max(0, 1 - t / Math.max(0.001f, p.hot));
                // Near the eye the smoke a shade darker, far off hazed (below): near and far trails told apart.
                float tone = (p.dark ? 0.6f : p.pale ? 1.5f : 1f) * (hazeOn ? PuffHaze.shade(dist) : 1f);
                boolean tinted = p.tintR >= 0;
                float r = Mth.lerp(glow, (tinted ? p.tintR : 0.46f) * lightR * tone, 1.0f);
                float g = Mth.lerp(glow * glow, (tinted ? p.tintG : 0.43f) * lightG * tone, 0.62f);
                float b = Mth.lerp(glow * glow, (tinted ? p.tintB : 0.40f) * lightB * tone, 0.22f);
                float a = p.laid ? LAID_ALPHA : p.hot >= 1 ? 1.0f : 0.62f * (t < 0.45f ? 1 : 1 - (t - 0.45f) / 0.55f);
                a *= p.strength * Mth.clamp(p.vis, 0, 1);
                // A strike's dust close by fades out, its coarse sprite filling the view as flat squares
                // (the game's own smoke is drawn there instead); trails and glowing heads stay.
                if (!p.trail && !p.streak && p.hot < 1) a *= smoothstep(20, 120, dist);
                // The terrain's thick fog is a cylinder: its distance the farther of the level one and the height.
                float f = fogThick <= 0 ? 0 : fogThick * smoothstep(fog[3], Math.max(fog[4], fog[3] + 1),
                        Math.max((float) Math.sqrt(x * x + z * z), Math.abs(y)));
                // The air's haze with distance, toward the same colour: whichever of the two is the more.
                float haze = Math.max(f, hazeOn ? PuffHaze.share(dist, y, glow, pack) : 0);
                if (hazeOn && !pack && p.d2 > 2800f * 2800f) {
                    float away = PuffHaze.far((float) Math.sqrt(x * x + z * z),
                            Double.isNaN(pivotY) ? y : (float) (p.y - pivotY), glow, EruptionLight.nightness, landFog);
                    haze = Math.max(haze, away);
                    // Their dark smoke stood out before the pale column all the same: thinner too.
                    a *= 1 - 0.5f * away;
                }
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
                if (across < LEAST_PIXELS) {
                    float share = Math.max(0.05f, across / LEAST_PIXELS);
                    size /= share;
                    a = own ? a * share * share : Math.max(a * share * share, Math.min(a, 0.12f));
                }
                if (a <= 0.004f) continue;
                TextureAtlasSprite sprite = GeothermalParticles.mistSprite(p.laid ? 1 + p.variant
                        : 1 + p.variant * 4 + Math.min(3, (int) (t * 4)));
                view.transformPosition(x, y, z, middle);
                float rx = VIEW_RIGHT.x * size, ry = VIEW_RIGHT.y * size, rz = VIEW_RIGHT.z * size;
                float ux = VIEW_UP.x * size, uy = VIEW_UP.y * size, uz = VIEW_UP.z * size;
                // The colour as the game's own builder takes a float: kept to 0 to 1 (a pale puff's white goes over),
                // times 255, cut to a byte.
                r = Mth.clamp(r, 0f, 1f);
                g = Mth.clamp(g, 0f, 1f);
                b = Mth.clamp(b, 0f, 1f);
                a = Mth.clamp(a, 0f, 1f);
                int colour = (int) (r * 255f) & 0xFF | ((int) (g * 255f) & 0xFF) << 8 | ((int) (b * 255f) & 0xFF) << 16
                        | ((int) (a * 255f) & 0xFF) << 24;
                behind = own ? (int) (255 * Mth.clamp(p.behind, 0, 1)) : 0;
                long at = base + (long) quads * 4 * STRIDE;
                corner(at, middle.x - rx - ux, middle.y - ry - uy, middle.z - rz - uz, sprite.getU1(), sprite.getV1(),
                        colour);
                corner(at + STRIDE, middle.x - rx + ux, middle.y - ry + uy, middle.z - rz + uz, sprite.getU1(),
                        sprite.getV0(), colour);
                corner(at + 2L * STRIDE, middle.x + rx + ux, middle.y + ry + uy, middle.z + rz + uz, sprite.getU0(),
                        sprite.getV0(), colour);
                corner(at + 3L * STRIDE, middle.x + rx - ux, middle.y + ry - uy, middle.z + rz - uz, sprite.getU0(),
                        sprite.getV1(), colour);
                quads++;
            }
            if (quads == 0) continue;
            VERTICES.limit(quads * 4 * STRIDE).position(0);
            BufferBuilder buffer = Tesselator.getInstance().getBuilder();
            buffer.begin(VertexFormat.Mode.QUADS, format);
            buffer.putBulkData(VERTICES);
            VERTICES.clear();
            draw(buffer, outer ? distant : projection, own, dh, depth, sceneTest, ashSeen);
        }
    }

    // === The order, kept from frame to frame =======================================================================

    /** This layer's count of frames drawn, marking the puffs seen in each. */
    private int drawStamp;
    /**
     * The puffs drawn last frame, nearest first, with their squared distances: this frame's order starts from it; and
     * this frame's once {@link #order} has laid it out. Beside it room for the new ones, the merge and the sorts.
     */
    private Object[] kept = new Object[0], fresh = new Object[0], merged = new Object[0], spareItems = new Object[0];
    private float[] keptKeys = new float[0], freshKeys = new float[0], mergedKeys = new float[0];
    private float[] spareKeys = new float[0];
    private long[] packed = new long[0];
    private int keptCount;
    private double lastEyeX = Double.NaN, lastEyeY, lastEyeZ;
    /** How far the eye may have moved since last frame and the order still be taken as nearly right, blocks. */
    private static final double KEPT_REACH = 64;

    /** No order kept: none was drawn this frame. */
    void forgetOrder() {
        java.util.Arrays.fill(kept, 0, keptCount, null);
        keptCount = 0;
    }

    /**
     * Lays this frame's puffs (those with this stamp, {@code seen} of them) out nearest first in {@link #kept}: last
     * frame's order, those still seen, put right by insertion (KeptOrder); the new ones sorted among themselves and
     * merged in. After a long move of the eye, or where the insertion has too much to do, the ordinary sort. How many.
     */
    private int order(int seen, int stamp, Vec3 eye) {
        if (fresh.length < seen) {
            int room = seen + 512;
            fresh = new Object[room];
            merged = new Object[room];
            spareItems = new Object[room];
            freshKeys = new float[room];
            mergedKeys = new float[room];
            spareKeys = new float[room];
            packed = new long[room];
            kept = java.util.Arrays.copyOf(kept, room);
            keptKeys = java.util.Arrays.copyOf(keptKeys, room);
        }
        boolean jumped = Double.isNaN(lastEyeX)
                || eye.distanceToSqr(lastEyeX, lastEyeY, lastEyeZ) > KEPT_REACH * KEPT_REACH;
        lastEyeX = eye.x;
        lastEyeY = eye.y;
        lastEyeZ = eye.z;
        // Last frame's, those still listed and seen, in its order.
        int na = 0;
        for (int k = 0; k < keptCount; k++) {
            Puff p = (Puff) kept[k];
            kept[k] = null;
            if (p.seenStamp != stamp || p.keptStamp == stamp) continue;
            p.keptStamp = stamp;
            kept[na] = p;
            keptKeys[na++] = p.d2;
        }
        // The new ones.
        int nb = 0;
        for (int i = 0, all = total(); i < all; i++) {
            Puff p = nth(i);
            if (p.seenStamp != stamp || p.keptStamp == stamp) continue;
            p.keptStamp = stamp;
            fresh[nb] = p;
            freshKeys[nb++] = p.d2;
        }
        if (jumped || !KeptOrder.insertionSort(keptKeys, kept, na, 8L * na + 64)) {
            KeptOrder.sort(keptKeys, kept, na, packed, spareKeys, spareItems);
        }
        KeptOrder.sort(freshKeys, fresh, nb, packed, spareKeys, spareItems);
        int count = KeptOrder.merge(keptKeys, kept, na, freshKeys, fresh, nb, mergedKeys, merged);
        java.util.Arrays.fill(fresh, 0, nb, null);
        java.util.Arrays.fill(kept, 0, na, null);
        // The merged run becomes the kept one; the old kept arrays the room for the next merge.
        Object[] items = kept;
        kept = merged;
        merged = items;
        float[] keys = keptKeys;
        keptKeys = mergedKeys;
        mergedKeys = keys;
        keptCount = count;
        return count;
    }

    // === The vertices, written straight =============================================================================

    /**
     * The format the mod's own puff shader draws: place, sprite, colour, and two whole numbers of which the first is how
     * far the puff lies behind the ash. None of the game's own formats, by whose look a shader pack's loader would widen
     * it with data of its own.
     */
    static final VertexFormat OWN_FORMAT = new VertexFormat(com.google.common.collect.ImmutableMap
            .<String, com.mojang.blaze3d.vertex.VertexFormatElement>builder()
            .put("Position", DefaultVertexFormat.ELEMENT_POSITION).put("UV0", DefaultVertexFormat.ELEMENT_UV0)
            .put("Color", DefaultVertexFormat.ELEMENT_COLOR).put("UV2", DefaultVertexFormat.ELEMENT_UV2).build());
    /** The longer of the two formats' corners, bytes: the corners are laid this far apart in either. */
    private static final int WIDEST = Math.max(OWN_FORMAT.getVertexSize(), DefaultVertexFormat.POSITION_TEX_COLOR.getVertexSize());
    /** The format in use this frame, its corners' length and where in one each thing lies (-1: not there). */
    private static VertexFormat format;
    private static int STRIDE, AT_PLACE, AT_SPRITE, AT_COLOUR, AT_BEHIND;
    /**
     * How thick a laid trail's puffs are: a shade more than the others' 0.62, since fewer of them lie over one another
     * than where a bomb dropped them tick by tick, and the trail stood out paler.
     */
    private static final float LAID_ALPHA = 0.92f;
    /** The puff in hand's place behind the ash, 0 to 255. */
    private static int behind;

    /** Takes up the mod's own shader's format, or the one the game's own shader for puffs reads. */
    private static void layout(boolean own) {
        VertexFormat wanted = own ? OWN_FORMAT : DefaultVertexFormat.POSITION_TEX_COLOR;
        if (wanted == format) return;
        format = wanted;
        STRIDE = wanted.getVertexSize();
        AT_PLACE = offset("Position");
        AT_SPRITE = offset("UV0");
        AT_COLOUR = offset("Color");
        AT_BEHIND = own ? offset("UV2") : -1;
    }

    /**
     * The puffs' corners, written straight into memory and handed to the game's builder in one piece a batch: the
     * builder's own calls, a place, a sprite and a colour for each of four corners of thousands of puffs, were most of
     * what the puffs cost the render thread. Kept from frame to frame, shared by every layer (all drawn on the render
     * thread), grown as needed.
     */
    private static java.nio.ByteBuffer VERTICES = MemoryUtil.memAlloc(4096 * 4 * WIDEST);
    private static final Vector3f VIEW_RIGHT = new Vector3f(), VIEW_UP = new Vector3f(), MIDDLE = new Vector3f();

    private static int offset(String name) {
        return format.getOffset(format.getElementAttributeNames().indexOf(name));
    }

    private static void ensureRoom(int quads) {
        long need = (long) quads * 4 * STRIDE;
        if (VERTICES.capacity() < need) VERTICES = MemoryUtil.memRealloc(VERTICES, (int) (need + 1024L * 4 * STRIDE));
        VERTICES.clear();
    }

    /** One corner: its place in the view, its spot on the sprite, its colour (red in the low byte, as laid out). */
    private static void corner(long at, float x, float y, float z, float u, float v, int colour) {
        MemoryUtil.memPutFloat(at + AT_PLACE, x);
        MemoryUtil.memPutFloat(at + AT_PLACE + 4, y);
        MemoryUtil.memPutFloat(at + AT_PLACE + 8, z);
        MemoryUtil.memPutFloat(at + AT_SPRITE, u);
        MemoryUtil.memPutFloat(at + AT_SPRITE + 4, v);
        MemoryUtil.memPutByte(at + AT_COLOUR, (byte) colour);
        MemoryUtil.memPutByte(at + AT_COLOUR + 1, (byte) (colour >> 8));
        MemoryUtil.memPutByte(at + AT_COLOUR + 2, (byte) (colour >> 16));
        MemoryUtil.memPutByte(at + AT_COLOUR + 3, (byte) (colour >> 24));
        if (AT_BEHIND >= 0) MemoryUtil.memPutInt(at + AT_BEHIND, behind);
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
     * @param ash       the eruption's ash as drawn ({@link #ash}), or null
     */
    private static void draw(BufferBuilder buffer, Matrix4f projection, boolean own, float[] dh, int sceneDepth,
                             boolean sceneTest, int[] ash) {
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
            int late = ash == null ? 0 : ash[0], sky = ash == null ? 0 : ash[1];
            puff.setSampler("AshLate", late > 0 ? late : sceneDepth);
            puff.setSampler("AshSky", sky > 0 ? sky : sceneDepth);
            puff.safeGetUniform("AshOn").set(late > 0 ? 1f : 0f, sky > 0 ? 1f : 0f);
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
