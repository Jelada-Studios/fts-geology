package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaTimeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

/** Integrates a single world-space ash volume behind the terrain, independently of the chunk range. */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class ClientCalderaPreview {
    private static final double BLOCKS_PER_UNIT = 1_000;
    private static final Matrix4f INVERSE_PROJECTION = new Matrix4f();
    private static final Matrix4f VIEW_TO_WORLD = new Matrix4f();
    private static CalderaPreviewPacket active;
    private static TextureTarget depthCopy;

    private ClientCalderaPreview() {}

    public static void receive(CalderaPreviewPacket packet) {
        active = packet.active() ? packet : null;
        if (active == null) releaseDepth();
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        active = null;
        releaseDepth();
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        CalderaPreviewPacket scene = active;
        if (scene == null) return;
        boolean sky = event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY;
        boolean afterLevel = event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL;
        if (!sky && !afterLevel) return;
        boolean shaderPack = ShaderWater.packInUse();
        if (sky && shaderPack) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(scene.dimension())) return;
        double age = level.getGameTime() - scene.startTick() + event.getPartialTick();
        if (age >= CalderaTimeline.DURATION) {
            active = null;
            releaseDepth();
            return;
        }

        CalderaTimeline.Frame frame = CalderaTimeline.at(age);
        if (frame.opacity() <= 0
                || afterLevel && !shaderPack && frame.flash() + frame.terrainGlow() < 0.004) return;
        Vec3 eye = event.getCamera().getPosition();
        double x = eye.x - (scene.origin().getX() + 0.5);
        double y = eye.y - scene.origin().getY();
        double z = eye.z - (scene.origin().getZ() + 0.5);
        double distance = Math.hypot(x, z);
        if (distance > CalderaTimeline.SIGHT) return;
        ShaderInstance shader = CalderaCloudShader.shader();
        if (shader == null) return;

        // Forge's late hook can carry a different pose stack from the sky pass. Build the
        // sky basis from the camera and use the projection's focal lengths for both passes.
        Matrix4f projection = event.getProjectionMatrix();
        projection.invert(INVERSE_PROJECTION);
        var camera = event.getCamera();
        VIEW_TO_WORLD.rotationYXZ((float) Math.toRadians(180 - camera.getYRot()),
                (float) Math.toRadians(-camera.getXRot()), 0);
        shader.safeGetUniform("InverseProjection").set(INVERSE_PROJECTION);
        shader.safeGetUniform("ViewToWorld").set(VIEW_TO_WORLD);
        shader.safeGetUniform("RayScale").set(1 / projection.m00(), 1 / projection.m11());
        shader.safeGetUniform("WaveSpeed").set(units(CalderaTimeline.WAVE_BLOCKS_PER_SECOND));
        shader.safeGetUniform("Eye").set(units(x), units(y), units(z));
        double drift = Math.max(0, Math.min(age, 2_000));
        shader.safeGetUniform("Drift").set(units(scene.windX() * drift), units(scene.windZ() * drift));
        shader.safeGetUniform("Shape").set(units(CalderaTimeline.COLUMN_HEIGHT * frame.rise()),
                units(CalderaTimeline.FRONT_X * frame.front()), units(CalderaTimeline.FRONT_Z * frame.front()),
                units(CalderaTimeline.UMBRELLA_RADIUS * frame.umbrella()));
        shader.safeGetUniform("PlumeTime").set((float) (age / 20));
        shader.safeGetUniform("Opacity").set((float) frame.opacity());
        shader.safeGetUniform("Seed").set((float) (scene.seed() & 0xFFFF) / 1024);
        shader.safeGetUniform("Detail").set((float) Math.max(0, Math.min(1, (9_000 - distance) / 7_000)));
        shader.safeGetUniform("Ignition").set((float) frame.prelude(), (float) frame.flash(),
                (float) frame.blastSeconds());
        shader.safeGetUniform("TerrainGlow").set((float) frame.terrainGlow());
        shader.safeGetUniform("Pass").set(sky ? 0 : shaderPack ? 2 : 1);
        if (afterLevel) {
            RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
            if (main.getDepthTextureId() <= 0) return;
            shader.setSampler("SceneDepth", snapshotDepth(main));
            // The light falls on the ground's top, not into the caves and overhangs under it.
            refreshMask(level, eye);
            shader.setSampler("SurfaceMask", mask.getId());
            shader.safeGetUniform("MaskCorner").set((float) (maskX - (scene.origin().getX() + 0.5)),
                    (float) (scene.origin().getY() - level.getMinBuildHeight()),
                    (float) (maskZ - (scene.origin().getZ() + 0.5)));
            shader.safeGetUniform("MaskCell").set((float) MASK_CELL);
        }
        draw(shader);
    }

    /** Copy before sampling so the draw never reads the depth attachment it is drawing into. */
    private static int snapshotDepth(RenderTarget main) {
        if (depthCopy == null || depthCopy.width != main.width || depthCopy.height != main.height) {
            releaseDepth();
            depthCopy = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
        }
        depthCopy.copyDepthFrom(main);
        main.bindWrite(false);
        return depthCopy.getDepthTextureId();
    }

    private static void releaseDepth() {
        if (depthCopy != null) {
            depthCopy.destroyBuffers();
            depthCopy = null;
        }
        if (mask != null) {
            mask.close();
            mask = null;
        }
    }

    /** Texels a side of the ground mask, and blocks a texel: 512 blocks round the viewer. */
    static final int MASK_SIZE = 256, MASK_CELL = 2;
    /** Rows of the mask read again each frame, so the whole is fresh every few frames at a few thousand reads. */
    private static final int MASK_ROWS_PER_FRAME = 32;
    /** How far the viewer may walk from the mask's middle before it is laid out round them again. */
    private static final int MASK_RECENTRE = 64;
    private static DynamicTexture mask;
    private static int maskX, maskZ, maskRow;
    private static boolean maskWhole;

    /**
     * The ground's top round the viewer, from the loaded chunks' heightmaps: a texel's red and green hold the height
     * over the world floor. Read a few rows a frame; a new place is read whole before it is drawn.
     */
    private static void refreshMask(ClientLevel level, Vec3 eye) {
        int half = MASK_SIZE * MASK_CELL / 2;
        int wantX = Math.floorDiv((int) Math.floor(eye.x) - half, MASK_CELL) * MASK_CELL;
        int wantZ = Math.floorDiv((int) Math.floor(eye.z) - half, MASK_CELL) * MASK_CELL;
        if (mask == null) {
            mask = new DynamicTexture(MASK_SIZE, MASK_SIZE, false);
            maskWhole = true;
        }
        if (maskWhole || Math.abs(wantX - maskX) > MASK_RECENTRE || Math.abs(wantZ - maskZ) > MASK_RECENTRE) {
            maskX = wantX;
            maskZ = wantZ;
            maskRow = 0;
            maskWhole = false;
            readRows(level, 0, MASK_SIZE);
        } else {
            readRows(level, maskRow, MASK_ROWS_PER_FRAME);
            maskRow = (maskRow + MASK_ROWS_PER_FRAME) % MASK_SIZE;
        }
        mask.upload();
    }

    private static void readRows(ClientLevel level, int from, int rows) {
        com.mojang.blaze3d.platform.NativeImage image = mask.getPixels();
        if (image == null) return;
        int floor = level.getMinBuildHeight();
        for (int r = from; r < from + rows; r++) {
            int z = maskZ + r * MASK_CELL;
            for (int c = 0; c < MASK_SIZE; c++) {
                int x = maskX + c * MASK_CELL;
                // An unloaded column reads the world floor: everything over it counts as open, as before the mask.
                int top = Math.max(0, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - floor);
                // ABGR: red is the low byte.
                image.setPixelRGBA(c, r, 0xFF000000 | (top >> 8 & 0xFF) << 8 | top & 0xFF);
            }
        }
    }

    private static float units(double blocks) {
        return (float) (blocks / BLOCKS_PER_UNIT);
    }

    private static void draw(ShaderInstance shader) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        try {
            RenderSystem.setShader(() -> shader);
            BufferBuilder buffer = Tesselator.getInstance().getBuilder();
            buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            buffer.vertex(-1, -1, 0).endVertex();
            buffer.vertex(1, -1, 0).endVertex();
            buffer.vertex(1, 1, 0).endVertex();
            buffer.vertex(-1, 1, 0).endVertex();
            BufferUploader.drawWithShader(buffer.end());
        } finally {
            RenderSystem.enableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
        }
    }
}
