package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.dh.DhDepth;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * The mod's own pass for the weather's clouds under Distant Horizons (see {@link CloudPass} for when and why): right
 * after the particles, the point of the frame where the game makes its cloud call, so the clouds lie where they always
 * lay among what is drawn, before the rain. Distant Horizons has drawn its far terrain by then (with the solid blocks),
 * and its depth is read for the clouds' test against it. Nothing at all where Distant Horizons is not installed, and
 * nothing where PMWeather is: its own clouds fill the sky there, and this mod's are yielded to it.
 */
@EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class CloudStage {

    private CloudStage() {}

    /** Whether this frame's clouds were drawn from this pass; set at every frame's pass, before the game's cloud call. */
    private static boolean tookFrame;

    /** Whether the clouds were drawn from this pass this frame, so the game's cloud call draws none. */
    static boolean tookFrame() {
        return tookFrame;
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        tookFrame = false;
        if (!DhDepth.installed()) return;
        boolean pmWeather = com.jeladastudios.ftsgeology.compat.pmweather.PmWeatherCompat.active();
        if (pmWeather) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || !(level.effects() instanceof SkyEffects sky)) return;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        boolean ours = com.jeladastudios.ftsgeology.config.ClientConfig.STORM_CLOUDS.get() && ClientSky.ready()
                && !ClientAshSky.hidesClouds(partial);
        if (!ours) return;
        boolean pack = ShaderWater.packInUse(), fabulous = Minecraft.useShaderTransparency();
        boolean farTerrain = DhDepth.drawingOn(), farClouds = farTerrain && DhDepth.farClouds();
        // Its depth only asked for where it would be used: the asking binds a listener of Distant Horizons' the first time.
        float[] dh = farTerrain && !pack && !fabulous && !farClouds && CalderaCloudShader.dhClouds() != null ? DhDepth.now() : null;
        if (!CloudPass.own(ours, pmWeather, farTerrain, pack, fabulous, farClouds, dh != null)) return;
        tookFrame = true;
        Vec3 eye = event.getCamera().getPosition();
        // As the game hands its cloud call: the stage's bare stack, the camera's turn put on it in renderOwnClouds.
        sky.renderOwnClouds(level, partial, event.getPoseStack(), eye.x, eye.y, eye.z, event.getModelViewMatrix(),
                event.getProjectionMatrix(), dh);
    }
}
