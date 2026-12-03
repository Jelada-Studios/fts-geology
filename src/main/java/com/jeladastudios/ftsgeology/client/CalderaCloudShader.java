package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import java.io.IOException;

/**
 * The sky preview's procedural cloud material and the pass that lays it over the scene, and the ash's sky after it,
 * reloaded with the client resources; and the weather's clouds' shader for the mod's own pass under Distant Horizons.
 */
@EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class CalderaCloudShader {
    private static ShaderInstance shader;
    private static ShaderInstance blit;
    private static ShaderInstance ashSky;
    private static ShaderInstance puff;
    private static ShaderInstance dhClouds;

    private CalderaCloudShader() {}

    /** The blending a shader with no blend of its own (as all of these) asks for when it is applied: none. */
    private static final com.mojang.blaze3d.shaders.BlendMode OPAQUE = new com.mojang.blaze3d.shaders.BlendMode();

    /**
     * Made the game's last applied blending, before a quad of these shaders is drawn with blending set by hand. A
     * shader applies its own blending only when it differs from the last one applied; under a shader pack that last one
     * may be one of the pack's see-through programs, and the quad's own (none) then switched the blending off after it
     * had been set: the ash's dimming over the frame (a multiply) filled the whole picture with its flat beige instead.
     * Call it before setting the blending.
     */
    public static void settleBlend() {
        OPAQUE.apply();
    }

    @SubscribeEvent
    public static void register(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(GeysersMod.MODID, "caldera_cloud"), DefaultVertexFormat.POSITION),
                loaded -> shader = loaded);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(GeysersMod.MODID, "caldera_blit"), DefaultVertexFormat.POSITION),
                loaded -> blit = loaded);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(GeysersMod.MODID, "ash_sky"), DefaultVertexFormat.POSITION),
                loaded -> ashSky = loaded);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(GeysersMod.MODID, "caldera_puff"), DefaultVertexFormat.POSITION_TEX_COLOR),
                loaded -> puff = loaded);
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.fromNamespaceAndPath(GeysersMod.MODID, "dh_clouds"), DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL),
                loaded -> dhClouds = loaded);
    }

    /**
     * The weather's clouds in the mod's own pass under Distant Horizons (client/CloudStage): the game's cloud shader with
     * a test against the far terrain's depth (null until loaded).
     */
    static ShaderInstance dhClouds() {
        return dhClouds;
    }

    /** The bombs' puffs, hidden behind Distant Horizons' far terrain (null until loaded). */
    static ShaderInstance puff() {
        return puff;
    }

    static ShaderInstance shader() {
        return shader;
    }

    /** Lays the half-size picture of the ash over the scene. */
    static ShaderInstance blit() {
        return blit;
    }

    /** The ash's sky: the sun and the stars kept out, and the veil's overcast (ClientAshSky). */
    static ShaderInstance ashSky() {
        return ashSky;
    }
}
