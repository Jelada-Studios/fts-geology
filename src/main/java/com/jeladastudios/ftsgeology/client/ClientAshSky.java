package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.network.AshVeilPacket;
import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.volcano.preview.AshSky;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.util.Mth;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

/**
 * The sky under a caldera's ash, as the viewer sees it: under the umbrella cloud while the scene runs, and under the ash
 * veil it leaves for weeks after (see {@link AshSky}, the same reckoning the server makes). By how thick the ash is
 * overhead ({@link #darkness}, 0 to 1), smoothly in and out at the umbrella's rim and the veil's edge:
 *
 * <ul>
 *   <li>the sky's colour, the fog's and the clouds' go a brown-grey, darker the thicker the ash;</li>
 *   <li>the sun, the moon and the stars fade out behind it, and the sunrise's glow with them;</li>
 *   <li>the daylight in the light map falls, as in a thunderstorm and darker still, with no rain or thunder;</li>
 *   <li>under the veil, an overcast of ash high over the clouds, its patches drifting slowly, thinned to streaks in the
 *   veil's thin weeks;</li>
 *   <li>Distant Horizons' far fog thickened a little with it, so the far mountains go hazy too.</li>
 * </ul>
 *
 * <p>The sky's, the clouds' and the stars' colour and the light map are changed where the game asks the level for them
 * (ClientLevelAshSkyMixin); the fog's colour and distance by Forge's own events; the sun, the moon and the overcast by
 * one quad over the sky drawn straight after it, under the terrain and the umbrella cloud, a single pass of a few
 * dozen sums a pixel. Under a shader pack the pack draws its own sky after the level: there the fog's colour and the
 * light map still change (as far as the pack takes them), the sky's colour as far as the pack reads the game's, and a
 * dimming over the whole picture after the level stands in for the rest; the overcast is not drawn.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class ClientAshSky {

    private ClientAshSky() {}

    /** The ash's colour in daylight, before the dark: a brown-grey. */
    private static final float ASH_R = 0.47f, ASH_G = 0.43f, ASH_B = 0.38f;
    /** How fast the sky follows the ash overhead, the share of the way a tick: some two seconds. */
    private static final float FOLLOW = 0.03f;

    private static volatile AshVeilPacket veil;
    /** How thick the ash is overhead now and a tick ago, and of it, the veil's; eased towards where they should be. */
    private static volatile float darkness, lastDarkness, layer, lastLayer;
    /** Set when the sky is new (a world joined, a veil told): it goes straight to where it should be. */
    private static boolean snap = true;
    /** The fog's colour as the game laid it this frame, every mod's change in it. */
    private static final float[] FOG = {0.6f, 0.7f, 0.9f};
    private static final Matrix4f INVERSE_PROJECTION = new Matrix4f();
    private static final Matrix4f VIEW_TO_WORLD = new Matrix4f();

    public static void receive(AshVeilPacket packet) {
        veil = packet.active() ? packet : null;
        snap = true;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        veil = null;
        darkness = lastDarkness = layer = lastLayer = 0;
        snap = true;
        com.jeladastudios.ftsgeology.compat.dh.DhAshFog.veil(0);
    }

    /** How thick the ash is overhead this frame, 0 to 1. */
    public static float darkness(float partial) {
        return Mth.lerp(partial, lastDarkness, darkness);
    }

    /** How thick the veil's overcast is overhead this frame, 0 to 1. */
    static float layer(float partial) {
        return Mth.lerp(partial, lastLayer, layer);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            darkness = lastDarkness = layer = lastLayer = 0;
            snap = true;
            com.jeladastudios.ftsgeology.compat.dh.DhAshFog.veil(0);
            return;
        }
        if (mc.isPaused()) return;
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        double umbrella = 0, thick = 0;
        CalderaPreviewPacket scene = ClientCalderaPreview.scene();
        if (scene != null && level.dimension().location().equals(scene.dimension())) {
            double age = level.getGameTime() - scene.startTick();
            umbrella = AshSky.umbrellaAt(eye.x - (scene.origin().getX() + 0.5), eye.z - (scene.origin().getZ() + 0.5), age,
                    scene.windX(), scene.windZ());
        }
        AshVeilPacket v = veil;
        if (v != null && level.dimension().location().equals(v.dimension())) {
            thick = v.strength() * AshSky.veil(level.getGameTime() - v.start(),
                    Math.hypot(eye.x - v.x() - 0.5, eye.z - v.z() - 0.5), v.thickTicks(), v.thinTicks());
        }
        float want = (float) Mth.clamp(Math.max(umbrella, thick), 0, 1), wantLayer = (float) Mth.clamp(thick, 0, 1);
        lastDarkness = darkness;
        lastLayer = layer;
        if (snap) {
            darkness = lastDarkness = want;
            layer = lastLayer = wantLayer;
            snap = false;
        } else {
            darkness += (want - darkness) * FOLLOW;
            layer += (wantLayer - layer) * FOLLOW;
            if (Math.abs(want - darkness) < 0.0005f) darkness = want;
            if (Math.abs(wantLayer - layer) < 0.0005f) layer = wantLayer;
        }
        com.jeladastudios.ftsgeology.compat.dh.DhAshFog.veil(darkness);
    }

    // === What the level is asked (ClientLevelAshSkyMixin) =========================================

    /** The sky's colour under the ash: drawn towards a brown-grey of its own brightness, darker the thicker. */
    public static Vec3 sky(Vec3 colour, float partial) {
        float d = darkness(partial);
        if (d <= 0.001f) return colour;
        return toAsh(colour, Math.min(1f, d * 1.1f), 1.25f * (1 - 0.5f * d));
    }

    /** The clouds' colour under the ash: greyed and darkened with the sky over them. */
    public static Vec3 cloud(Vec3 colour, float partial) {
        float d = darkness(partial);
        if (d <= 0.001f) return colour;
        return toAsh(colour, d * 0.9f, 1.1f * (1 - 0.55f * d));
    }

    /** The stars behind the ash: gone a little before the sky is quite dark. */
    public static float stars(float brightness, float partial) {
        float d = darkness(partial);
        if (d <= 0.001f) return brightness;
        return brightness * Math.max(0f, 1f - d * 1.3f);
    }

    /**
     * The sky's light in the light map: vanilla's is 0.2 in the dark of night to 1 at noon, and a thunderstorm takes it
     * some halfway down; the thickest ash takes the daylight a little further, to some 0.45.
     */
    public static float skyDarken(float value, float partial) {
        float d = darkness(partial);
        if (d <= 0.001f) return value;
        return 0.2f + (value - 0.2f) * (1f - 0.7f * d);
    }

    private static Vec3 toAsh(Vec3 colour, float k, float bright) {
        float lum = (float) (colour.x * 0.3 + colour.y * 0.59 + colour.z * 0.11) * bright;
        return new Vec3(Mth.lerp(k, (float) colour.x, ASH_R * lum), Mth.lerp(k, (float) colour.y, ASH_G * lum),
                Mth.lerp(k, (float) colour.z, ASH_B * lum));
    }

    // === Fog ==============================================================================

    /** The fog's colour goes the ash's brown-grey with the sky's, outside water and lava. */
    @SubscribeEvent
    public static void onFogColour(ViewportEvent.ComputeFogColor event) {
        if (event.getCamera().getFluidInCamera() != FogType.NONE) return;
        float d = darkness((float) event.getPartialTick());
        if (d <= 0.001f) return;
        Vec3 c = toAsh(new Vec3(event.getRed(), event.getGreen(), event.getBlue()), Math.min(1f, d * 1.05f),
                1.25f * (1 - 0.5f * d));
        event.setRed((float) c.x);
        event.setGreen((float) c.y);
        event.setBlue((float) c.z);
    }

    /** The fog as every mod has left it: the colour the sky's overcast fades into at the horizon. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void keepFogColour(ViewportEvent.ComputeFogColor event) {
        FOG[0] = event.getRed();
        FOG[1] = event.getGreen();
        FOG[2] = event.getBlue();
    }

    /** Under thick ash the far view hazes in a little, by up to a quarter, over the terrain only. */
    @SubscribeEvent
    public static void onFog(ViewportEvent.RenderFog event) {
        if (event.getMode() != FogRenderer.FogMode.FOG_TERRAIN || event.getType() != FogType.NONE) return;
        float d = darkness((float) event.getPartialTick());
        if (d <= 0.01f) return;
        float k = 1f - 0.25f * d;
        event.setFarPlaneDistance(event.getFarPlaneDistance() * k);
        event.setNearPlaneDistance(event.getNearPlaneDistance() * k);
        event.setCanceled(true);
    }

    // === The sky over it ==================================================================

    /**
     * Straight after the sky (ahead of the umbrella cloud's own pass there, which draws over it): a quad over the whole
     * sky in the fog's colour, as opaque as the ash is thick, which takes the sun, the moon and the stars out with the
     * sky's blue, and the veil's overcast in it. Under a shader pack, after the level: the whole picture dimmed.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void render(RenderLevelStageEvent event) {
        boolean sky = event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY;
        boolean afterLevel = event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL;
        if (!sky && !afterLevel) return;
        boolean pack = ShaderWater.packInUse();
        if (sky == pack) return;
        float partial = event.getPartialTick();
        float d = darkness(partial);
        if (d <= 0.005f) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || level.effects().skyType() != DimensionSpecialEffects.SkyType.NORMAL) return;
        var camera = event.getCamera();
        if (camera.getFluidInCamera() != FogType.NONE) return;
        ShaderInstance shader = CalderaCloudShader.ashSky();
        if (shader == null) return;
        if (pack) {
            // Dimmed and browned a little, the more the thicker the ash: the pack's sun and sky with the rest.
            float dim = 1f - 0.4f * d;
            shader.safeGetUniform("Pass").set(1);
            shader.safeGetUniform("AshColor").set(dim, dim * Mth.lerp(d, 1f, 0.94f), dim * Mth.lerp(d, 1f, 0.85f));
            draw(shader, GlStateManager.SourceFactor.DST_COLOR, GlStateManager.DestFactor.ZERO);
            return;
        }
        Matrix4f projection = event.getProjectionMatrix();
        projection.invert(INVERSE_PROJECTION);
        VIEW_TO_WORLD.rotationYXZ((float) Math.toRadians(180 - camera.getYRot()),
                (float) Math.toRadians(-camera.getXRot()), (float) Math.toRadians(-ClientShake.roll()));
        Vec3 eye = camera.getPosition();
        // The overcast lies high, over the world's tallest ground; its patches drift a few blocks a second.
        float clouds = level.effects().getCloudHeight();
        double height = Math.max(level.getMaxBuildHeight() + 64, (Float.isNaN(clouds) ? 192 : clouds) + 128);
        double time = level.getGameTime() + partial;
        double drift = time * 0.15;
        float day = Mth.clamp(Mth.cos(level.getTimeOfDay(partial) * Mth.TWO_PI) * 2f + 0.5f, 0f, 1f);
        float lit = (0.05f + 0.9f * day) * (1f - 0.45f * d);
        shader.safeGetUniform("InverseProjection").set(INVERSE_PROJECTION);
        shader.safeGetUniform("ViewToWorld").set(VIEW_TO_WORLD);
        shader.safeGetUniform("EyeY").set((float) eye.y);
        shader.safeGetUniform("LayerHeight").set((float) height);
        shader.safeGetUniform("LayerOffset").set((float) wrap((eye.x + drift) / LAYER_SCALE),
                (float) wrap((eye.z + drift * 0.4) / LAYER_SCALE));
        shader.safeGetUniform("LayerScale").set((float) LAYER_SCALE);
        // The sun's light kept off first: by a third of the way in, half of it is gone.
        shader.safeGetUniform("Share").set(Math.min(0.98f, 1f - (1f - d) * (1f - d)));
        shader.safeGetUniform("Layer").set(layer(partial));
        shader.safeGetUniform("SkyFogColor").set(FOG[0], FOG[1], FOG[2]);
        shader.safeGetUniform("AshColor").set(ASH_R * lit * 1.1f, ASH_G * lit * 1.1f, ASH_B * lit * 1.1f);
        shader.safeGetUniform("Pass").set(0);
        draw(shader, GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
    }

    /** Blocks across one cell of the overcast's noise. */
    private static final double LAYER_SCALE = 1_500;

    /** The noise repeats every 256 cells: the offset kept small, so the sky's sums stay exact far out in the world. */
    private static double wrap(double cells) {
        return cells - Math.floor(cells / 256.0) * 256.0;
    }

    private static void draw(ShaderInstance shader, GlStateManager.SourceFactor source, GlStateManager.DestFactor dest) {
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(source, dest);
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
            RenderSystem.defaultBlendFunc();
        }
    }
}
