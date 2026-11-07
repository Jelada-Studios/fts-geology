package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.volcano.preview.CalderaScene;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.List;

/**
 * The caldera preview's volcanic bombs: each a glowing lump on its arc with a trail of smoke behind it, the trail
 * widening and thinning as it ages. Drawn as ribbons turned to face the camera, in world space, after the ash, against
 * the terrain's depth. No entities, no particles: a few hundred quads a frame, from a list made once per scene.
 */
final class ClientCalderaBombs {

    /** Points along a trail. */
    private static final int SEGMENTS = 14;

    private static long listSeed = Long.MIN_VALUE;
    private static List<CalderaScene.Bomb> list = List.of();

    private ClientCalderaBombs() {}

    /**
     * Draws the bombs in the air at {@code seconds} after the scene's start.
     *
     * @param daylight how much the sun lights their smoke, 0 to 1
     */
    static void draw(PoseStack pose, Vec3 camera, BlockPos origin, long seed, double seconds, double ignition,
                     float daylight) {
        if (seed != listSeed) {
            list = CalderaScene.bombs(seed, ignition);
            listSeed = seed;
        }
        double ox = origin.getX() + 0.5 - camera.x, oy = origin.getY() - camera.y, oz = origin.getZ() + 0.5 - camera.z;
        Matrix4f matrix = pose.last().pose();
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        int quads = 0;
        float shade = 0.22f + 0.38f * daylight;
        for (CalderaScene.Bomb bomb : list) {
            double t = seconds - bomb.start();
            if (t <= 0 || t > bomb.flight() + CalderaScene.TRAIL) continue;
            double head = Math.min(t, bomb.flight());
            double tail = Math.max(0, t - CalderaScene.TRAIL);
            if (head <= tail) continue;
            double[] last = null;
            float lastWidth = 0, lastAlpha = 0;
            double[] lastSide = null;
            for (int k = 0; k <= SEGMENTS; k++) {
                double at = tail + (head - tail) * k / SEGMENTS;
                double[] p = bomb.at(at);
                p[0] += ox;
                p[1] += oy;
                p[2] += oz;
                // How long ago the bomb passed here: the smoke there has spread and thinned for that long.
                double age = t - at;
                float width = (float) (2.5 + 3.5 * age);
                float alpha = (float) (0.7 * Math.pow(Math.max(0, 1 - age / CalderaScene.TRAIL), 1.5));
                double[] dir = bomb.at(Math.min(at + 0.05, bomb.flight()));
                double dx = dir[0] + ox - p[0], dy = dir[1] + oy - p[1], dz = dir[2] + oz - p[2];
                // Across the trail and across the line of sight.
                double sx = dy * p[2] - dz * p[1], sy = dz * p[0] - dx * p[2], sz = dx * p[1] - dy * p[0];
                double len = Math.sqrt(sx * sx + sy * sy + sz * sz);
                if (len < 1e-9) continue;
                double[] side = {sx / len, sy / len, sz / len};
                if (last != null) {
                    quad(buffer, matrix, last, lastSide, lastWidth, lastAlpha, p, side, width, alpha, shade);
                    quads++;
                }
                last = p;
                lastSide = side;
                lastWidth = width;
                lastAlpha = alpha;
            }
            // The glowing lump itself, while it flies.
            if (t < bomb.flight() && last != null) {
                glow(buffer, matrix, last, lastSide);
                quads++;
            }
        }
        if (quads == 0) {
            buffer.end().release();
            return;
        }
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        try {
            BufferUploader.drawWithShader(buffer.end());
        } finally {
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
        }
    }

    private static void quad(BufferBuilder b, Matrix4f m, double[] a, double[] sideA, float widthA, float alphaA,
                             double[] c, double[] sideC, float widthC, float alphaC, float shade) {
        float ha = widthA / 2, hc = widthC / 2;
        vertex(b, m, a[0] - sideA[0] * ha, a[1] - sideA[1] * ha, a[2] - sideA[2] * ha, shade, alphaA);
        vertex(b, m, a[0] + sideA[0] * ha, a[1] + sideA[1] * ha, a[2] + sideA[2] * ha, shade, alphaA);
        vertex(b, m, c[0] + sideC[0] * hc, c[1] + sideC[1] * hc, c[2] + sideC[2] * hc, shade, alphaC);
        vertex(b, m, c[0] - sideC[0] * hc, c[1] - sideC[1] * hc, c[2] - sideC[2] * hc, shade, alphaC);
    }

    private static void vertex(BufferBuilder b, Matrix4f m, double x, double y, double z, float shade, float alpha) {
        b.vertex(m, (float) x, (float) y, (float) z).color(shade, shade * 0.95f, shade * 0.9f, alpha).endVertex();
    }

    private static void glow(BufferBuilder b, Matrix4f m, double[] p, double[] side) {
        // A small square facing the camera: across the trail and up the screen.
        double ux = side[1] * p[2] - side[2] * p[1], uy = side[2] * p[0] - side[0] * p[2], uz = side[0] * p[1] - side[1] * p[0];
        double len = Math.sqrt(ux * ux + uy * uy + uz * uz);
        if (len < 1e-9) return;
        double h = 7;
        ux = ux / len * h;
        uy = uy / len * h;
        uz = uz / len * h;
        double sx = side[0] * h, sy = side[1] * h, sz = side[2] * h;
        float r = 1.0f, g = 0.72f, bl = 0.38f, a = 1.0f;
        b.vertex(m, (float) (p[0] - sx - ux), (float) (p[1] - sy - uy), (float) (p[2] - sz - uz)).color(r, g, bl, a).endVertex();
        b.vertex(m, (float) (p[0] + sx - ux), (float) (p[1] + sy - uy), (float) (p[2] + sz - uz)).color(r, g, bl, a).endVertex();
        b.vertex(m, (float) (p[0] + sx + ux), (float) (p[1] + sy + uy), (float) (p[2] + sz + uz)).color(r, g, bl, a).endVertex();
        b.vertex(m, (float) (p[0] - sx + ux), (float) (p[1] - sy + uy), (float) (p[2] - sz + uz)).color(r, g, bl, a).endVertex();
    }
}
