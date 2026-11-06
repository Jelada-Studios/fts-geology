package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaTimeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * A procedural sky silhouette, using a fixed number of lobes instead of a cloud of particles.
 * The sky pass draws before terrain. Scaling all camera-relative coordinates by one factor preserves
 * the view angles, including motion parallax, while keeping the geometry inside the usual projection.
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class ClientCalderaPreview {
    private static final int COLUMN_LOBES = 15, CANOPY_LOBES = 18, FRONT_LOBES = 24;
    private static final double FULL_DETAIL = 3_000, MEDIUM_DETAIL = 7_000;
    private static final int COARSE_SIDES = 8, FINE_SIDES = 16;
    private static final double TAU = Math.PI * 2;
    private static final int MESH_VARIANTS = 8, STRIDE = 5;
    private static final float[][] COARSE_MESHES = meshes(COARSE_SIDES), FINE_MESHES = meshes(FINE_SIDES);
    private static Scene active;

    private ClientCalderaPreview() {}

    /** Seeded shape parameters stay fixed while the scene grows. */
    private record Lobe(double angle, double reach, double bulk, double phase) {}

    private record Scene(CalderaPreviewPacket packet, Lobe[] column, Lobe[] canopy, Lobe[] front) {
        static Scene of(CalderaPreviewPacket packet) {
            Random random = new Random(packet.seed());
            return new Scene(packet, lobes(COLUMN_LOBES, random), lobes(CANOPY_LOBES, random),
                    lobes(FRONT_LOBES, random));
        }
    }

    private record Shell(double x, double y, double z, double rx, double ry, double rz,
                         float shade, float alpha, double phase, double depth) {}

    public static void receive(CalderaPreviewPacket packet) {
        active = packet.active() ? Scene.of(packet) : null;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        active = null;
    }

    private static Lobe[] lobes(int count, Random random) {
        Lobe[] lobes = new Lobe[count];
        for (int i = 0; i < count; i++) {
            lobes[i] = new Lobe(TAU * (i + 0.45 * random.nextDouble()) / count,
                    0.55 + 0.45 * random.nextDouble(), 0.80 + 0.40 * random.nextDouble(),
                    random.nextDouble() * TAU);
        }
        return lobes;
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        Scene scene = active;
        if (scene == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(scene.packet().dimension())) return;
        double age = level.getGameTime() - scene.packet().startTick() + event.getPartialTick();
        if (age >= CalderaTimeline.DURATION) {
            active = null;
            return;
        }
        CalderaTimeline.Frame frame = CalderaTimeline.at(age);
        if (frame.opacity() <= 0) return;

        Vec3 eye = event.getCamera().getPosition();
        double x = scene.packet().origin().getX() + 0.5 - eye.x;
        double y = scene.packet().origin().getY() - eye.y;
        double z = scene.packet().origin().getZ() + 0.5 - eye.z;
        double distance = Math.hypot(x, z);
        if (distance > CalderaTimeline.SIGHT) return;
        int step = distance < FULL_DETAIL ? 1 : distance < MEDIUM_DETAIL ? 2 : 3;
        int sides = step == 1 ? FINE_SIDES : COARSE_SIDES;
        float opacity = (float) frame.opacity();
        List<Shell> shells = new ArrayList<>(COLUMN_LOBES + CANOPY_LOBES + FRONT_LOBES + 2);
        double rise = Math.max(80, frame.rise() * CalderaTimeline.COLUMN_HEIGHT);
        double windX = scene.packet().windX() * Math.max(0, Math.min(age, 2_000));
        double windZ = scene.packet().windZ() * Math.max(0, Math.min(age, 2_000));

        // A broad dark stem under moving, increasingly wide billows. Every LOD keeps the main stem.
        add(shells, x + windX * 0.12, y + rise * 0.42, z + windZ * 0.12,
                255, rise * 0.55 + 70, 235, 0.27f, opacity * 0.92f, 0.8);
        for (int i = 0; i < scene.column().length; i += step) {
            Lobe lobe = scene.column()[i];
            double h = (i + 0.6) / scene.column().length;
            double pulse = 1 + 0.10 * Math.sin(age * 0.016 + lobe.phase());
            double bulk = (115 + 560 * h * h * frame.rise()) * lobe.bulk() * pulse;
            double drift = h * h;
            add(shells, x + windX * drift + Math.cos(lobe.angle()) * bulk * 0.45,
                    y + rise * h, z + windZ * drift + Math.sin(lobe.angle()) * bulk * 0.45,
                    bulk, Math.max(100, rise * (0.085 + 0.018 * step)) * lobe.bulk(),
                    bulk * 0.87, (float) (0.32 + 0.22 * h), opacity * 0.88f, lobe.phase());
        }

        if (frame.umbrella() > 0) {
            double radius = 360 + CalderaTimeline.UMBRELLA_RADIUS * frame.umbrella();
            double top = y + rise;
            float cloudAlpha = opacity * (float) Math.min(1, frame.umbrella() * 4);
            add(shells, x + windX, top, z + windZ, radius, 210 + 330 * frame.umbrella(),
                    radius * 0.74, 0.43f, cloudAlpha * 0.90f, 1.1);
            for (int i = 0; i < scene.canopy().length; i += step) {
                Lobe lobe = scene.canopy()[i];
                double reach = radius * lobe.reach() * 0.72;
                double bulk = radius * lobe.bulk() * (0.29 + 0.025 * step);
                add(shells, x + windX + Math.cos(lobe.angle()) * reach,
                        top + 95 + 150 * Math.sin(lobe.phase()), z + windZ + Math.sin(lobe.angle()) * reach * 0.76,
                        bulk, (200 + 340 * frame.umbrella()) * lobe.bulk(), bulk * 0.82,
                        0.55f, cloudAlpha * 0.83f, lobe.phase());
            }
        }

        if (frame.front() > 0) {
            double front = frame.front();
            float frontAlpha = opacity * (float) Math.min(1, 5 * front);
            for (int i = 0; i < scene.front().length; i += step) {
                Lobe lobe = scene.front()[i];
                double angle = lobe.angle();
                double bulk = (95 + front * (370 + 55 * step)) * lobe.bulk();
                add(shells, x + Math.cos(angle) * CalderaTimeline.FRONT_X * front,
                        y + 40 + 180 * front * lobe.bulk(), z + Math.sin(angle) * CalderaTimeline.FRONT_Z * front,
                        bulk, 70 + 175 * front * lobe.bulk(), bulk * 0.82,
                        0.35f, frontAlpha * 0.76f, lobe.phase());
            }
        }

        shells.sort(Comparator.comparingDouble(Shell::depth).reversed());
        double scale = 48 / (distance + Math.abs(y) + CalderaTimeline.UMBRELLA_RADIUS
                + CalderaTimeline.COLUMN_HEIGHT + 2_500);
        draw(event.getPoseStack().last().pose(), shells, sides, scale);
    }

    private static void add(List<Shell> shells, double x, double y, double z, double rx, double ry, double rz,
                            float shade, float alpha, double phase) {
        shells.add(new Shell(x, y, z, rx, ry, rz, shade, alpha, phase, x * x + y * y + z * z));
    }

    private static void draw(Matrix4f pose, List<Shell> shells, int sides, double scale) {
        float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        RenderSystem.disableDepthTest();
        RenderSystem.enableCull();
        RenderSystem.setShaderFogStart(128);
        RenderSystem.setShaderFogEnd(256);
        try {
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            BufferBuilder buffer = Tesselator.getInstance().getBuilder();
            buffer.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
            for (Shell shell : shells) shell(buffer, pose, shell, sides, scale);
            BufferUploader.drawWithShader(buffer.end());
        } finally {
            RenderSystem.setShaderFogStart(fogStart);
            RenderSystem.setShaderFogEnd(fogEnd);
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
        }
    }

    /** Templates are made once. A frame only stretches and colours the seeded shells. */
    private static float[][] meshes(int sides) {
        float[][] meshes = new float[MESH_VARIANTS][];
        for (int variant = 0; variant < meshes.length; variant++) {
            float[] mesh = new float[4 * sides * 6 * STRIDE];
            double phase = variant * TAU / meshes.length;
            int i = 0;
            for (int band = 0; band < 4; band++) {
                double low = Math.PI * (band / 4.0 - 0.5);
                double high = Math.PI * ((band + 1) / 4.0 - 0.5);
                for (int side = 0; side < sides; side++) {
                    double a = side * TAU / sides, b = (side + 1) * TAU / sides;
                    i = point(mesh, i, low, a, phase);
                    i = point(mesh, i, high, b, phase);
                    i = point(mesh, i, low, b, phase);
                    i = point(mesh, i, low, a, phase);
                    i = point(mesh, i, high, a, phase);
                    i = point(mesh, i, high, b, phase);
                }
            }
            meshes[variant] = mesh;
        }
        return meshes;
    }

    private static int point(float[] mesh, int i, double lat, double angle, double phase) {
        double vertical = Math.sin(lat);
        double rough = 1 + 0.13 * Math.sin(angle * 5 + phase) + 0.06 * Math.cos(angle * 9 - phase);
        double horizontal = Math.cos(lat) * rough;
        double x = Math.cos(angle) * horizontal;
        mesh[i++] = (float) x;
        mesh[i++] = (float) vertical;
        mesh[i++] = (float) (Math.sin(angle) * horizontal);
        mesh[i++] = (float) (0.81 + 0.19 * vertical + 0.10 * x);
        mesh[i++] = (float) (0.48 + 0.31 * Math.cos(lat));
        return i;
    }

    private static void shell(BufferBuilder buffer, Matrix4f pose, Shell shell, int sides, double scale) {
        float[][] meshes = sides == FINE_SIDES ? FINE_MESHES : COARSE_MESHES;
        float[] mesh = meshes[Math.min(meshes.length - 1, (int) (shell.phase() / TAU * meshes.length))];
        float x = (float) (shell.x() * scale), y = (float) (shell.y() * scale), z = (float) (shell.z() * scale);
        float rx = (float) (shell.rx() * scale), ry = (float) (shell.ry() * scale), rz = (float) (shell.rz() * scale);
        for (int i = 0; i < mesh.length; i += STRIDE) {
            float px = x + mesh[i] * rx, py = y + mesh[i + 1] * ry, pz = z + mesh[i + 2] * rz;
            float shade = shell.shade() * mesh[i + 3];
            buffer.vertex(pose.m00() * px + pose.m10() * py + pose.m20() * pz + pose.m30(),
                            pose.m01() * px + pose.m11() * py + pose.m21() * pz + pose.m31(),
                            pose.m02() * px + pose.m12() * py + pose.m22() * pz + pose.m32())
                    .color(shade, shade * 0.95f, shade * 0.91f, shell.alpha() * mesh[i + 4]).endVertex();
        }
    }
}
