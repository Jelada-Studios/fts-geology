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
 * reloaded with the client resources.
 */
@EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class CalderaCloudShader {
    private static ShaderInstance shader;
    private static ShaderInstance blit;
    private static ShaderInstance ashSky;

    private CalderaCloudShader() {}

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
