package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.client.particle.GeothermalParticles;
import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaScene;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaTimeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * The caldera preview's volcanic bombs and the dust its pressure wave raises, a game tick at a time.
 *
 * <p>Each bomb is a glowing lump on its arc, and every tick it leaves puffs along the way it flew that tick: hot and
 * orange for a moment, then grey-brown smoke that swells and thins, so the trail is a ragged smoky streak, fire-tinged
 * at the bomb's end. Where it strikes the ground it throws up a last burst. The puffs are bigger the farther off they
 * are, so a trail kilometres away still reads.</p>
 *
 * <p>The puffs are this class's own, drawn after the level with the camera's own view, not handed to the particle
 * engine: renderers that cull particles by the chunks in sight (Embeddium) dropped trails hanging over chunks not in
 * view, so a trail broke off as the head turned; and a shader pack's view of the late pass put them in the wrong place.
 * The mist's sprites give them their shape.</p>
 */
final class ClientCalderaBombs {

    /** At most this many puffs at once, and this many new ones a tick. */
    private static final int MOST = 6_000, PER_TICK = 160;
    /** How many puffs the trails may fill the list with, leaving the rest for the strikes. */
    private static final int TRAILS_MOST = 4_200;
    /** Bombs farther off than this leave no trail, blocks. */
    private static final double SIGHT = 9_000;

    private static final class Puff {
        double x, y, z, vx, vy, vz;
        float from, to, hot;
        int age, life, variant;
        /** The wave's darker smoke. */
        boolean dark;
        /** A strike's ring of pale dust, its little shock wave, seen from afar. */
        boolean pale;
    }

    private static final List<Puff> PUFFS = new ArrayList<>();
    private static long listSeed = Long.MIN_VALUE;
    private static List<CalderaScene.Bomb> list = List.of();
    /** Bombs that have struck, and bombs whose whistle has been heard, this scene. */
    private static final BitSet LANDED = new BitSet(), WHISTLED = new BitSet();

    private ClientCalderaBombs() {}

    /** Forgets every puff: the scene ended or the player left. */
    static void clear() {
        PUFFS.clear();
        LANDED.clear();
        WHISTLED.clear();
        listSeed = Long.MIN_VALUE;
    }

    static void tick(ClientLevel level, CalderaPreviewPacket scene, double seconds, Vec3 eye) {
        for (int i = PUFFS.size() - 1; i >= 0; i--) {
            Puff p = PUFFS.get(i);
            if (++p.age >= p.life) {
                PUFFS.set(i, PUFFS.get(PUFFS.size() - 1));
                PUFFS.remove(PUFFS.size() - 1);
                continue;
            }
            p.x += p.vx;
            p.y += p.vy;
            p.z += p.vz;
            p.vx *= 0.92;
            p.vy *= 0.92;
            p.vz *= 0.92;
        }
        if (scene.seed() != listSeed) {
            list = CalderaScene.bombs(scene.seed(), CalderaTimeline.IGNITION_TICK / 20.0);
            listSeed = scene.seed();
            LANDED.clear();
            WHISTLED.clear();
        }
        double ox = scene.origin().getX() + 0.5, oy = scene.origin().getY(), oz = scene.origin().getZ() + 0.5;
        RandomSource rng = level.getRandom();
        int budget = PER_TICK;
        double step = 0.05;
        // Round the list from a different bomb each tick, so the trails' share of puffs goes to all of them in turn.
        int first = list.isEmpty() ? 0 : (int) (level.getGameTime() % list.size());
        for (int i = 0; i < list.size(); i++) {
            int n = (first + i) % list.size();
            CalderaScene.Bomb bomb = list.get(n);
            double t = seconds - bomb.start();
            // A bomb is watched until it is down, a little past its flight so a skipped tick does not lose its strike.
            if (t <= 0 || t > bomb.flight() + 1.0 || LANDED.get(n)) continue;
            double[] now = bomb.at(Math.min(t, bomb.flight()));
            double x = ox + now[0], y = oy + now[1], z = oz + now[2];
            double distance = Math.sqrt(eye.distanceToSqr(x, y, z));
            if (distance > SIGHT) continue;
            float size = (float) (Math.max(4, distance * 0.006) * (0.6 + 0.8 * bomb.size()));
            // Down on the ground: where the terrain is loaded, its top; elsewhere the vent's level.
            int bx = Mth.floor(x), bz = Mth.floor(z);
            double ground = level.hasChunk(bx >> 4, bz >> 4)
                    ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz) : oy;
            if (t > bomb.flight() || t > bomb.flight() * 0.5 && y <= ground) {
                LANDED.set(n);
                for (int k = 0; k < 6; k++) {
                    add(x, ground + size * 0.4, z, rng, size * 1.4f, size * 5f, 120 + rng.nextInt(60), 0.12f, 0.15);
                }
                strike(level, x, ground, z, bomb.size(), Math.sqrt(eye.distanceToSqr(x, ground, z)), eye, rng);
                continue;
            }
            // Coming down near the viewer: its whistle, a couple of seconds before it strikes.
            if (!WHISTLED.get(n) && t > bomb.flight() - 2.5 && t > bomb.flight() * 0.5) {
                double[] end = bomb.at(bomb.flight());
                double landing = Math.sqrt(eye.distanceToSqr(ox + end[0], oy, oz + end[2]));
                if (landing < 350) {
                    WHISTLED.set(n);
                    // Lower the bigger the bomb.
                    level.playLocalSound(x, y, z, com.jeladastudios.ftsgeology.registry.ModSounds.CALDERA_BOMB_WHISTLE.get(),
                            net.minecraft.sounds.SoundSource.WEATHER, 4.0f,
                            0.62f - 0.14f * (float) bomb.size() + rng.nextFloat() * 0.06f, false);
                }
            }
            // The bomb itself: a bright puff where it is, gone the next tick.
            Puff head = add(x, y, z, rng, size * 1.6f, size * 1.2f, 2, 1f, 0);
            if (head != null) head.vy = 0;
            // Only the trails share out the tick's puffs, and leave room in the list for the strikes' rings.
            if (budget <= 0 || PUFFS.size() >= TRAILS_MOST) continue;
            double[] before = bomb.at(Math.max(0, t - step));
            double bx0 = ox + before[0], by0 = oy + before[1], bz0 = oz + before[2];
            double run = Math.sqrt((x - bx0) * (x - bx0) + (y - by0) * (y - by0) + (z - bz0) * (z - bz0));
            int puffs = Math.min(4, 1 + (int) (run / (size * 0.6)));
            for (int k = 0; k < puffs && budget > 0; k++, budget--) {
                double f = (k + rng.nextDouble()) / puffs;
                add(bx0 + (x - bx0) * f, by0 + (y - by0) * f, bz0 + (z - bz0) * f, rng, size,
                        size * (3.5f + rng.nextFloat() * 3f), 60 + rng.nextInt(50), 0.2f, 0.05);
            }
        }
    }

    /**
     * A bomb striking the ground seen from the viewer: a ring of the ground's own dust thrown outwards (the bomb's small
     * shock wave), a bang heard at its distance, and near enough, a jolt. The crater itself is the server's.
     */
    private static void strike(ClientLevel level, double x, double ground, double z, double bombSize, double distance,
                               Vec3 eye, RandomSource rng) {
        if (distance > 4_000) return;
        // The impact's own shock wave, as HBM's mini-nuke impact draws it: a ring of dust racing out from it, wider the
        // bigger the bomb, its puffs bigger the farther off it is seen so a strike a few kilometres away still shows.
        float far = (float) Math.max(1, distance * 0.004);
        int smoke = 30 + (int) (60 * bombSize);
        for (int k = 0; k < smoke; k++) {
            double a = Math.PI * 2 * k / smoke;
            double start = (1.5 + rng.nextDouble() * 2) * (0.6 + bombSize) * far;
            double speed = (0.85 + rng.nextDouble() * 0.35) * (0.8 + 2.4 * bombSize) * Math.sqrt(far);
            float size = (float) (1.5 + 2.5 * bombSize) * (0.8f + rng.nextFloat() * 0.4f) * far;
            Puff p = add(x + Math.cos(a) * start, ground + 0.6 + rng.nextDouble() * 1.2, z + Math.sin(a) * start, rng,
                    size, size * 3f, 50 + rng.nextInt(30), 0f, 0);
            if (p != null) {
                p.pale = true;
                p.vx = Math.cos(a) * speed;
                p.vy = -0.02 + rng.nextDouble() * 0.08;
                p.vz = Math.sin(a) * speed;
            }
        }
        if (distance > 600) return;
        int bx = Mth.floor(x), bz = Mth.floor(z);
        if (level.hasChunk(bx >> 4, bz >> 4)) {
            net.minecraft.world.level.block.state.BlockState top = level.getBlockState(
                    new net.minecraft.core.BlockPos(bx, (int) ground - 1, bz));
            if (!top.isAir()) {
                net.minecraft.core.particles.BlockParticleOption dirt =
                        new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, top);
                int ring = 24 + (int) (40 * bombSize);
                for (int k = 0; k < ring; k++) {
                    double a = Math.PI * 2 * k / ring + rng.nextDouble() * 0.2;
                    double speed = 0.6 + 1.4 * bombSize * (0.6 + 0.4 * rng.nextDouble());
                    level.addAlwaysVisibleParticle(dirt, true, x, ground + 0.2, z,
                            Math.cos(a) * speed, 0.15 + rng.nextDouble() * 0.35, Math.sin(a) * speed);
                }
            }
        }
        float near = (float) Math.max(0, 1 - distance / (80 + 220 * bombSize));
        if (near > 0) ClientShake.add((0.3f + 1.4f * (float) bombSize) * near, 14 + (int) (16 * bombSize), 2.2f);
        // Heard where the viewer is, softer the farther off.
        float loud = (float) Math.max(0.1, 1 - distance / 600) * (0.5f + 0.5f * (float) bombSize);
        net.minecraft.sounds.SoundEvent bang = distance < 150
                ? com.jeladastudios.ftsgeology.registry.ModSounds.CALDERA_BOMB_NEAR.get()
                : com.jeladastudios.ftsgeology.registry.ModSounds.CALDERA_BOMB_FAR.get();
        level.playLocalSound(eye.x, eye.y, eye.z, bang, net.minecraft.sounds.SoundSource.WEATHER, loud,
                0.8f - 0.2f * (float) bombSize + rng.nextFloat() * 0.1f, false);
    }

    /**
     * The wave's front where the viewer can see it, as HBM's mini-nuke draws its shock wave: a ring of dark smoke rolling
     * out along the ground, a little ahead of the dust, thinning as it goes. Only the part of the ring within some
     * hundreds of blocks of the viewer, and only out to where the wave still does anything.
     */
    private static void waveRing(ClientLevel level, CalderaPreviewPacket scene, double front, Vec3 eye) {
        double reach = com.jeladastudios.ftsgeology.volcano.preview.CalderaShock.REACH;
        if (front < 30 || front > reach + 400) return;
        double ox = scene.origin().getX() + 0.5, oy = scene.origin().getY(), oz = scene.origin().getZ() + 0.5;
        double here = Math.hypot(eye.x - ox, eye.z - oz);
        double sight = 700;
        if (Math.abs(here - front) > sight) return;
        // The arc of the ring within sight of the viewer.
        double toward = Math.atan2(eye.z - oz, eye.x - ox);
        double cos = (front * front + here * here - sight * sight) / (2 * front * Math.max(1, here));
        double half = cos <= -1 ? Math.PI : Math.acos(Math.min(1, cos));
        if (half <= 0) return;
        RandomSource rng = level.getRandom();
        float fade = (float) Math.max(0.25, 1 - front / (reach + 400));
        int count = (int) (24 * fade) + 4;
        for (int k = 0; k < count; k++) {
            double a = toward + (rng.nextDouble() * 2 - 1) * half;
            double x = ox + Math.cos(a) * front, z = oz + Math.sin(a) * front;
            int bx = Mth.floor(x), bz = Mth.floor(z);
            double y = level.hasChunk(bx >> 4, bz >> 4) ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz) : oy;
            double distance = Math.sqrt(eye.distanceToSqr(x, y, z));
            float size = (float) Math.max(4, distance * 0.012) * (0.7f + rng.nextFloat() * 0.6f) * fade;
            Puff p = add(x, y + size * 0.5, z, rng, size, size * 3f, 40 + rng.nextInt(30), 0f, 0);
            if (p != null) {
                double out = 0.6 + rng.nextDouble() * 0.5;
                p.vx = Math.cos(a) * out;
                p.vy = 0.02 + rng.nextDouble() * 0.05;
                p.vz = Math.sin(a) * out;
                p.dark = true;
            }
        }
    }

    private static Puff add(double x, double y, double z, RandomSource rng, float from, float to, int life, float hot,
                            double spread) {
        if (PUFFS.size() >= MOST) return null;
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
        PUFFS.add(p);
        return p;
    }

    /**
     * Draws the puffs, after the level, with the camera's own turn and the level's projection: the view the ash cloud
     * is drawn with too, whatever a shader pack does to the late pass.
     *
     * @param daylight how much the sun lights the smoke, 0 to 1
     */
    static void render(Camera camera, Matrix4f projection, float partial, float daylight) {
        if (PUFFS.isEmpty() || GeothermalParticles.mistSprite(0) == null) return;
        Vec3 eye = camera.getPosition();
        Matrix4f view = new Matrix4f()
                .rotationZ((float) Math.toRadians(ClientShake.roll()))
                .rotateX((float) Math.toRadians(camera.getXRot()))
                .rotateY((float) Math.toRadians(camera.getYRot() + 180));
        Vector3f right = camera.rotation().transform(new Vector3f(1, 0, 0));
        Vector3f up = camera.rotation().transform(new Vector3f(0, 1, 0));
        float smoke = 0.22f + 0.78f * daylight;
        // The level's projection stops at its far plane, a few chunks past the render distance: puffs beyond it are
        // drawn with the far plane pushed out, and with no depth test (no terrain the game draws stands out there).
        float near = projection.m32() / (projection.m22() - 1), far = projection.m32() / (projection.m22() + 1);
        float edge = far * 0.9f;
        Matrix4f distant = new Matrix4f(projection);
        float reach = 40_000;
        // Their depth pinned just short of the far plane: anything the game drew in front of them, a wall, a tree, a
        // hill, still hides them; only where nothing is drawn (the sky) do they show.
        distant.m02(0).m12(0).m22(-0.99999f).m32(0);
        for (int pass = 0; pass < 2; pass++) {
            boolean outer = pass == 1;
            BufferBuilder buffer = Tesselator.getInstance().getBuilder();
            buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            int quads = 0;
            for (Puff p : PUFFS) {
                float x = (float) (p.x + p.vx * partial - eye.x), y = (float) (p.y + p.vy * partial - eye.y);
                float z = (float) (p.z + p.vz * partial - eye.z);
                if (x * x + y * y + z * z > edge * edge != outer) continue;
                float t = Math.min(1, (p.age + partial) / p.life);
                float size = Mth.lerp((float) Math.sqrt(t), p.from, p.to);
                float glow = p.hot >= 1 ? 1 : Math.max(0, 1 - t / Math.max(0.001f, p.hot));
                float tone = p.dark ? 0.6f : p.pale ? 1.5f : 1f;
                float r = Mth.lerp(glow, 0.46f * smoke * tone, 1.0f);
                float g = Mth.lerp(glow * glow, 0.43f * smoke * tone, 0.62f);
                float b = Mth.lerp(glow * glow, 0.40f * smoke * tone, 0.22f);
                float a = p.hot >= 1 ? 1.0f : 0.62f * (t < 0.45f ? 1 : 1 - (t - 0.45f) / 0.55f);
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
            draw(buffer, outer ? distant : projection);
        }
    }

    private static void draw(BufferBuilder buffer, Matrix4f projection) {
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);
        PoseStack modelView = RenderSystem.getModelViewStack();
        modelView.pushPose();
        modelView.setIdentity();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_PARTICLES);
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

    /**
     * The dust the pressure wave raises round the viewer as its front goes by: for some seconds after it passes, the
     * ground just behind the front smokes up and the dust is carried on outwards.
     */
    static void dust(ClientLevel level, CalderaPreviewPacket scene, double blastSeconds, Vec3 eye) {
        if (blastSeconds <= 0) return;
        double ox = scene.origin().getX() + 0.5, oz = scene.origin().getZ() + 0.5;
        double front = blastSeconds * CalderaTimeline.WAVE_BLOCKS_PER_SECOND;
        waveRing(level, scene, front, eye);
        double here = Math.hypot(eye.x - ox, eye.z - oz);
        // From when the front is just short of the viewer till it is some way past.
        if (front < here - 60 || front > here + 260) return;
        RandomSource rng = level.getRandom();
        for (int k = 0; k < 12; k++) {
            double a = rng.nextDouble() * Math.PI * 2, r = 4 + rng.nextDouble() * 70;
            double x = eye.x + Math.cos(a) * r, z = eye.z + Math.sin(a) * r;
            double from = Math.hypot(x - ox, z - oz);
            if (from > front || from < front - 140) continue;      // just behind the front, where it has passed
            int bx = Mth.floor(x), bz = Mth.floor(z);
            if (!level.hasChunk(bx >> 4, bz >> 4)) continue;
            double y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz) + 0.3;
            double ux = (x - ox) / Math.max(1, from), uz = (z - oz) / Math.max(1, from);
            double push = 0.25 + rng.nextDouble() * 0.25;
            net.minecraft.world.level.block.state.BlockState top = level.getBlockState(
                    new net.minecraft.core.BlockPos(bx, (int) Math.floor(y) - 1, bz));
            if (!top.isAir()) {
                net.minecraft.core.particles.BlockParticleOption dirt =
                        new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, top);
                for (int d = 0; d < 6; d++) {
                    level.addAlwaysVisibleParticle(dirt, true, x + rng.nextDouble() - 0.5, y, z + rng.nextDouble() - 0.5,
                            ux * push * 3, 0.2 + rng.nextDouble() * 0.3, uz * push * 3);
                }
            }
            if (rng.nextInt(3) == 0) {
                level.addAlwaysVisibleParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, x, y, z,
                        ux * push * 0.5, 0.02, uz * push * 0.5);
            }
        }
    }
}
