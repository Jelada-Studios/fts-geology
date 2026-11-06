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
import net.minecraft.client.renderer.ShaderInstance;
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
    private static final double TAU = Math.PI * 2;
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
        float opacity = (float) frame.opacity();
        List<Shell> shells = new ArrayList<>(COLUMN_LOBES + CANOPY_LOBES + FRONT_LOBES + 2);
        double rise = Math.max(80, frame.rise() * CalderaTimeline.COLUMN_HEIGHT);
        double windX = scene.packet().windX() * Math.max(0, Math.min(age, 2_000));
        double windZ = scene.packet().windZ() * Math.max(0, Math.min(age, 2_000));

        // A broad dark stem under moving, increasingly wide billows. Every LOD keeps the main stem.
        add(shells, x + windX * 0.12, y + rise * 0.42, z + windZ * 0.12,
                255, rise * 0.55 + 70, 235, 0.27f, opacity * 0.92f, 0.8);
        add(shells, x, y + 100, z, 360, 265, 345, 0.38f, opacity * 0.95f, 2.2);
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
            add(shells, x + windX, top, z + windZ, radius * 0.66, 290 + 610 * frame.umbrella(),
                    radius * 0.54, 0.43f, cloudAlpha * 0.90f, 1.1);
            for (int i = 0; i < scene.canopy().length; i += step) {
                Lobe lobe = scene.canopy()[i];
                double reach = radius * lobe.reach() * 0.72;
                double bulk = radius * lobe.bulk() * (0.29 + 0.025 * step);
                add(shells, x + windX + Math.cos(lobe.angle()) * reach,
                        top + 40 + 520 * Math.sin(lobe.phase()) * frame.umbrella(), z + windZ + Math.sin(lobe.angle()) * reach * 0.76,
                        bulk, (220 + 600 * frame.umbrella()) * lobe.bulk(), bulk * 0.82,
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
        draw(event.getPoseStack().last().pose(), shells, scale, age / 20.0, y, rise);
    }

    private static void add(List<Shell> shells, double x, double y, double z, double rx, double ry, double rz,
                            float shade, float alpha, double phase) {
        shells.add(new Shell(x, y, z, rx, ry, rz, shade, alpha, phase, x * x + y * y + z * z));
    }

    private static void draw(Matrix4f pose, List<Shell> shells, double scale, double seconds,
                             double groundY, double rise) {
        ShaderInstance shader = CalderaCloudShader.shader();
        if (shader == null) return;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        try {
            shader.safeGetUniform("PlumeTime").set((float) seconds);
            RenderSystem.setShader(() -> shader);
            BufferBuilder buffer = Tesselator.getInstance().getBuilder();
            buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            for (Shell shell : shells) billboard(buffer, pose, shell, scale, seconds, groundY, rise);
            BufferUploader.drawWithShader(buffer.end());
        } finally {
            RenderSystem.enableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
        }
    }

    /** Project each ellipsoid onto the camera plane and shade it in screen-resolution fragments. */
    private static void billboard(BufferBuilder buffer, Matrix4f pose, Shell shell, double scale,
                                  double seconds, double groundY, double rise) {
        float x = (float) ((pose.m00() * shell.x() + pose.m10() * shell.y() + pose.m20() * shell.z()) * scale
                + pose.m30());
        float y = (float) ((pose.m01() * shell.x() + pose.m11() * shell.y() + pose.m21() * shell.z()) * scale
                + pose.m31());
        float z = (float) ((pose.m02() * shell.x() + pose.m12() * shell.y() + pose.m22() * shell.z()) * scale
                + pose.m32());
        if (z >= -0.05f) return;
        float rx = extent(pose.m00(), pose.m10(), pose.m20(), shell, scale);
        float ry = extent(pose.m01(), pose.m11(), pose.m21(), shell, scale);
        float seed = (float) (shell.phase() / TAU);
        double relativeHeight = Math.abs(shell.y() - groundY) / Math.max(400, rise * 0.40);
        float heat = (float) (Math.max(0, 1 - relativeHeight) * (0.2 + 0.8 * Math.exp(-seconds / 65)));
        float opacity = shell.alpha();
        buffer.vertex(x - rx, y - ry, z).uv(0, 0).color(shell.shade(), heat, seed, opacity).endVertex();
        buffer.vertex(x + rx, y - ry, z).uv(1, 0).color(shell.shade(), heat, seed, opacity).endVertex();
        buffer.vertex(x + rx, y + ry, z).uv(1, 1).color(shell.shade(), heat, seed, opacity).endVertex();
        buffer.vertex(x - rx, y + ry, z).uv(0, 1).color(shell.shade(), heat, seed, opacity).endVertex();
    }

    private static float extent(double a, double b, double c, Shell shell, double scale) {
        double x = a * shell.rx(), y = b * shell.ry(), z = c * shell.rz();
        return (float) (Math.sqrt(x * x + y * y + z * z) * scale);
    }
}
