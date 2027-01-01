// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.dh.DhDepth;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The mod's own pass for the weather's clouds under Distant Horizons (see {@link CloudPass} for when and why): right
 * after the particles, the point of the frame where the game makes its cloud call, so the clouds lie where they always
 * lay among what is drawn, before the rain. Distant Horizons has drawn its far terrain by then (with the solid blocks),
 * and its depth is read for the clouds' test against it. Without Distant Horizons' far terrain, only where the Clouds
 * option is off and the game makes no cloud call (round 382), and only where Distant Horizons switched it off with its
 * own clouds on (round 383, CloudPass#wanted): drawn with the game's own cloud shader then.
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class CloudStage {

    private CloudStage() {}

    /** Whether this frame's clouds were drawn from this pass; set at every frame's pass, before the game's cloud call. */
    private static boolean tookFrame;

    /** Whether the clouds were drawn from this pass this frame, so the game's cloud call draws none. */
    static boolean tookFrame() {
        return tookFrame;
    }

    /** When Distant Horizons' depth was last asked for by this pass and could not be read, ms (Util.getMillis; 0: never). */
    private static long depthMissedAt;
    /** How long its own clouds are handed back after its depth could not be read (round 383, CloudPass#holdFarCloudsOff). */
    private static final long DEPTH_MISS_MS = 20_000L;

    /** The level last drawn and when it was first seen (System.nanoTime): Distant Horizons starts anew in each. */
    private static java.lang.ref.WeakReference<ClientLevel> levelSeen = new java.lang.ref.WeakReference<>(null);
    private static long levelSeenAt;

    private static boolean depthMissedLately() {
        return depthMissedAt != 0L && net.minecraft.Util.getMillis() - depthMissedAt < DEPTH_MISS_MS;
    }

    /**
     * Whether clouds are wanted at all (see {@link CloudPass#wanted}): the Clouds option on, or off by Distant Horizons'
     * doing with its own clouds on as the player set them. Distant Horizons is asked only where the option is off.
     */
    private static boolean wanted(boolean gameCalls) {
        return gameCalls || CloudPass.wanted(false, DhDepth.switchesCloudsOff(), DhDepth.playerFarClouds());
    }

    /**
     * Whether Distant Horizons' own clouds are to be held off now (see {@link CloudPass#holdFarCloudsOff}): the weather's
     * clouds wanted and drawn without a shader pack, and the pass able to draw them over its far terrain. Asked every
     * client tick by DhAshFog, which holds them.
     */
    public static boolean holdFarCloudsOff() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !(mc.level.effects() instanceof SkyEffects)) return false;
        boolean ours = com.jeladastudios.ftsgeology.config.ClientConfig.STORM_CLOUDS.get() && ClientSky.ready();
        if (!ours) return false;
        boolean gameCalls = mc.options.getCloudsType() != net.minecraft.client.CloudStatus.OFF;
        return CloudPass.holdFarCloudsOff(true, wanted(gameCalls), ShaderWater.packInUse(), Minecraft.useShaderTransparency(),
                DhDepth.drawingOn(), CalderaCloudShader.dhClouds() != null, depthMissedLately());
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        tookFrame = false;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;
        if (levelSeen.get() != level) {
            levelSeen = new java.lang.ref.WeakReference<>(level);
            levelSeenAt = System.nanoTime();
            depthMissedAt = 0L;
        }
        if (!(level.effects() instanceof SkyEffects sky)) return;
        float partial = event.getPartialTick();
        boolean ours = com.jeladastudios.ftsgeology.config.ClientConfig.STORM_CLOUDS.get() && ClientSky.ready()
                && !ClientAshSky.hidesClouds(partial);
        if (!ours) return;
        boolean pack = ShaderWater.packInUse(), fabulous = Minecraft.useShaderTransparency();
        boolean gameCalls = mc.options.getCloudsType() != net.minecraft.client.CloudStatus.OFF;
        // Nothing to ask of Distant Horizons where the game draws them anyway and it is not installed.
        if (gameCalls && !DhDepth.installed()) return;
        // The Clouds option off by the player's hand: no clouds (round 383).
        if (!wanted(gameCalls)) {
            if (CloudDebug.ON) CloudDebug.pass("not wanted: Clouds off, not by Distant Horizons or its clouds off");
            return;
        }
        boolean farTerrain = DhDepth.drawingOn(), farClouds = farTerrain && DhDepth.farClouds();
        // Its depth asked wherever the pass would test the clouds against it, its own clouds on or not: a miss hands them
        // back for a while (holdFarCloudsOff), and while it goes on missing they stay handed back. The asking binds a
        // listener of Distant Horizons' the first time, and nothing counts as a miss before its first frame drawn in this
        // level.
        boolean overFar = farTerrain && !pack && !fabulous && CalderaCloudShader.dhClouds() != null;
        float[] dh = overFar ? DhDepth.now() : null;
        if (CloudPass.countsMiss(overFar, dh != null, DhDepth.hasDrawnSince(levelSeenAt))) depthMissedAt = net.minecraft.Util.getMillis();
        if (CloudDebug.ON) CloudDebug.pass("ours " + ours + ", far terrain " + farTerrain + ", pack " + pack + ", fabulous "
                + fabulous + ", its clouds " + farClouds + ", depth " + (dh != null) + ", game calls " + gameCalls);
        if (!CloudPass.own(ours, farTerrain, pack, fabulous, farClouds, dh != null, gameCalls)) return;
        tookFrame = true;
        Vec3 eye = event.getCamera().getPosition();
        sky.renderOwnClouds(level, partial, event.getPoseStack(), eye.x, eye.y, eye.z, event.getProjectionMatrix(), dh);
    }
}
