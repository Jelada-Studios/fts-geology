package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;

/** The sky preview's procedural cloud material, reloaded with the client resources. */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class CalderaCloudShader {
    private static ShaderInstance shader;

    private CalderaCloudShader() {}

    @SubscribeEvent
    public static void register(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation(GeysersMod.MODID, "caldera_cloud"), DefaultVertexFormat.POSITION_TEX_COLOR),
                loaded -> shader = loaded);
    }

    static ShaderInstance shader() {
        return shader;
    }
}
